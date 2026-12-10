package dev.zzubiromer.logger

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.DtcDef
import dev.zzubiromer.core.EcuAddress
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ProtocolDef
import dev.zzubiromer.core.ssm.EcuInit
import dev.zzubiromer.core.ssm.SsmException
import dev.zzubiromer.core.ssm.SsmProtocol
import dev.zzubiromer.core.ssm.SsmRejectedException
import dev.zzubiromer.core.u
import dev.zzubiromer.transport.CableException
import dev.zzubiromer.transport.EcuLink
import dev.zzubiromer.transport.LinkException

/** One converted value. */
data class Reading(
    val value: Double,
    val text: String,
    val units: String,
    val conversion: Conversion?,
    val error: String? = null,
)

/** A trouble code that is set: [current] = fault present now, [stored] = kept in memory. */
data class DtcStatus(val dtc: DtcDef, val current: Boolean, val stored: Boolean)

/**
 * Connects to the ECU over an [EcuLink], works out which parameters it supports, polls
 * selected parameters (RomRaider QueryManager, single-shot or fast poll), reads and clears
 * trouble codes, and reads arbitrary addresses for the learning-table view.
 *
 * Every public call is synchronized, so the poll loop and one-off reads can share it.
 */
class LoggerSession(
    private val link: EcuLink,
    private val ssm: SsmProtocol,
    private val protocol: ProtocolDef,
) {
    var ecuInit: EcuInit? = null
        private set

    private val byId: Map<String, LoggerParam> = protocol.params.associateBy { it.id }

    /** Addresses the ECU is currently streaming in fast-poll mode, or null. */
    @Volatile private var streaming: List<Int>? = null

    /** True if fast poll can be used on this connection (K-line + a link that supports it). */
    val fastPollAvailable: Boolean
        get() = ssm.supportsContinuousRead && link.supportsContinuous

    /** True while the last poll was served by fast poll. */
    val fastPollActive: Boolean
        get() = streaming != null // no lock: asked from other threads while a poll is running

    @Synchronized
    fun connect(): EcuInit {
        link.open()
        val frame = link.exchange(ssm.initRequest(), INIT_TIMEOUT_MS)
        val init = EcuInit(ssm.responseData(frame, ssm.initResponseCode))
        ecuInit = init
        return init
    }

    /** Asks the ECU for its id again, to see whether it answers. Throws if it doesn't. */
    @Synchronized
    fun ping() {
        stopFastPollLocked()
        val frame = link.exchange(ssm.initRequest(), INIT_TIMEOUT_MS)
        val id = EcuInit(ssm.responseData(frame, ssm.initResponseCode)).ecuId
        if (id != ecuInit?.ecuId) throw SsmException("Different ECU id $id")
    }

    /** Whether [extra] can be read along with [selected] without needing another request. */
    fun fitsWith(selected: List<LoggerParam>, extra: List<LoggerParam>): Boolean {
        val seen = LinkedHashSet<String>()
        val addresses = HashSet<Int>()
        fun add(p: LoggerParam) {
            if (!seen.add(p.id)) return
            if (p is LoggerParam.Derived) p.depends.mapNotNull { byId[it] }.forEach { add(it) }
            else addressOf(p)?.addresses?.let { addresses += it }
        }
        fun requests() = (addresses.size + ssm.maxAddressesPerRead - 1) / ssm.maxAddressesPerRead
        selected.forEach { add(it) }
        val before = requests()
        extra.forEach { add(it) }
        return requests() <= before.coerceAtLeast(1)
    }

    /** Parameters this ECU supports, in definition order. */
    fun supportedParams(): List<LoggerParam> {
        val init = ecuInit ?: return emptyList()
        val supported = LinkedHashSet<String>()
        for (p in protocol.params) {
            if (!p.isForEcu) continue
            val ok = when (p) {
                is LoggerParam.Standard ->
                    p.ecuByteIndex == null || p.ecuBit == null || init.supports(p.ecuByteIndex, p.ecuBit)
                is LoggerParam.Switch ->
                    p.ecuByteIndex == null || init.supports(p.ecuByteIndex, p.bit)
                is LoggerParam.Extended -> p.addressByEcuId.containsKey(init.ecuId.uppercase())
                is LoggerParam.Derived -> false // resolved below
                is LoggerParam.External -> false // read from its own device, not the ECU
            }
            if (ok) supported += p.id
        }
        // Derived parameters are supported when all their dependencies are (may chain).
        var changed = true
        while (changed) {
            changed = false
            for (p in protocol.params) {
                if (p is LoggerParam.Derived && p.isForEcu && p.id !in supported &&
                    p.depends.isNotEmpty() && p.depends.all { it in supported }
                ) {
                    supported += p.id
                    changed = true
                }
            }
        }
        return protocol.params.filter { it.id in supported }
    }

    /** The address this ECU uses for [p] (extended parameters depend on the ECU id). */
    fun addressOf(p: LoggerParam): EcuAddress? = when (p) {
        is LoggerParam.Standard -> p.address
        is LoggerParam.Switch -> EcuAddress(listOf(p.address), p.bit)
        is LoggerParam.Extended -> p.addressByEcuId[ecuInit?.ecuId?.uppercase()]
        is LoggerParam.Derived, is LoggerParam.External -> null
    }

    /**
     * Reads one byte from each address (any number; split into as many requests as needed).
     * Stops fast poll first if it was running.
     */
    @Synchronized
    fun readAddresses(addresses: Collection<Int>): Map<Int, Byte> {
        stopFastPollLocked()
        return readOnce(addresses.distinct())
    }

    private fun readOnce(addresses: List<Int>): Map<Int, Byte> {
        val memory = HashMap<Int, Byte>()
        for (chunk in addresses.chunked(ssm.maxAddressesPerRead)) {
            val frame = link.exchange(ssm.readAddressRequest(chunk), readTimeout(chunk.size))
            storeResponse(chunk, frame, memory)
        }
        return memory
    }

    private fun storeResponse(chunk: List<Int>, frame: ByteArray, memory: MutableMap<Int, Byte>) {
        val data = ssm.responseData(frame, SsmProtocol.READ_ADDRESS_RESPONSE)
        if (data.size < chunk.size) throw SsmException("Expected ${chunk.size} bytes, got ${data.size}")
        chunk.forEachIndexed { i, a -> memory[a] = data[i] }
    }

    /**
     * Fast poll (RomRaider SSM continuous mode): ask once, then the ECU keeps streaming the
     * same addresses. Only possible when they all fit in one request.
     */
    private fun readStreaming(addresses: List<Int>): Map<Int, Byte> {
        if (streaming != addresses) {
            stopFastPollLocked()
            link.startContinuous(ssm.readAddressRequest(addresses, continuous = true))
            streaming = addresses
        }
        val memory = HashMap<Int, Byte>()
        try {
            storeResponse(addresses, link.nextFrame(readTimeout(addresses.size)), memory)
        } catch (e: Exception) {
            stopFastPollLocked()
            throw e
        }
        return memory
    }

    @Synchronized
    fun stopFastPoll() = stopFastPollLocked()

    /** Parameters the ECU refused to read on this connection; left out of later polls. */
    @Volatile private var rejected: Set<String> = emptySet()

    val rejectedParams: Set<String>
        get() = rejected // an immutable snapshot, so no lock is needed

    /** Reads each parameter on its own to find the ones the ECU refuses. */
    private fun isolateRejected(params: Collection<LoggerParam>) {
        stopFastPollLocked()
        for (p in params) {
            if (p.id in rejected) continue
            val addrs = addressOf(p)?.addresses ?: continue
            try {
                readOnce(addrs)
            } catch (e: SsmRejectedException) {
                rejected += p.id
                lastRefusal = e.message
            }
        }
    }

    /** The ECU's last refusal, including its response code, for the log. */
    @Volatile var lastRefusal: String? = null
        private set

    // ---- parameter scan -----------------------------------------------------------------

    /**
     * Actually reads every parameter in [params] and returns the ids the ECU won't read.
     * Parameters are read in batches; a failing batch is halved until the culprit is found.
     * A missing reply only counts against a parameter if the ECU still answers an init, so
     * a dropped connection aborts the scan instead of hiding everything.
     * Locks per request, so it can be cancelled (and the link closed) part-way.
     */
    fun scan(params: List<LoggerParam>, cancelled: () -> Boolean, progress: (Int, Int) -> Unit): Set<String> {
        val todo = params.filter { addressOf(it) != null }
        val refused = LinkedHashSet<String>()
        var done = 0
        fun check(group: List<LoggerParam>, retried: Boolean = false) {
            if (cancelled()) throw SsmException("Scan cancelled")
            val ok = synchronized(this) {
                stopFastPollLocked()
                try {
                    readOnce(group.flatMap { addressOf(it)!!.addresses }.distinct())
                    true
                } catch (e: SsmRejectedException) {
                    lastRefusal = e.message
                    false
                } catch (e: CableException) {
                    throw e
                } catch (e: LinkException) {
                    // Throws (ending the scan) if the ECU has gone quiet altogether.
                    val frame = link.exchange(ssm.initRequest(), INIT_TIMEOUT_MS)
                    ssm.responseData(frame, ssm.initResponseCode)
                    if (group.size == 1 && !retried) null else false
                }
            }
            when {
                ok == null -> check(group, retried = true)
                ok -> { done += group.size; progress(done, todo.size) }
                group.size == 1 -> { refused += group[0].id; done++; progress(done, todo.size) }
                else -> {
                    check(group.subList(0, group.size / 2))
                    check(group.subList(group.size / 2, group.size))
                }
            }
        }
        todo.chunked(SCAN_BATCH).forEach { check(it) }
        synchronized(this) {
            rejected = refused.toSet()
        }
        return refused
    }

    /** [params] without [refused], and without calculated parameters that need a refused one. */
    fun withoutRefused(params: List<LoggerParam>, refused: Set<String>): List<LoggerParam> {
        val gone = refused.toMutableSet()
        while (true) {
            val more = params.filter { it is LoggerParam.Derived && it.id !in gone && it.depends.any { d -> d in gone } }
            if (more.isEmpty()) break
            more.forEach { gone += it.id }
        }
        return params.filter { it.id !in gone }
    }

    private fun stopFastPollLocked() {
        if (streaming == null) return
        streaming = null
        runCatching { link.stopContinuous() }
    }

    /**
     * Reads every selected parameter once.
     * @param conversionIndex which conversion (units) to use for a parameter id.
     * @param fastPoll use SSM continuous mode when the connection supports it.
     */
    @Synchronized
    fun poll(
        selected: List<LoggerParam>,
        fastPoll: Boolean = false,
        conversionIndex: (String) -> Int,
    ): Map<String, Reading> {
        // Expand derived parameters into the memory parameters they need.
        val memoryParams = LinkedHashMap<String, LoggerParam>()
        val visiting = HashSet<String>()
        fun need(p: LoggerParam) {
            if (!visiting.add(p.id)) return
            if (p is LoggerParam.Derived) p.depends.mapNotNull { byId[it] }.forEach { need(it) }
            else memoryParams[p.id] = p
        }
        selected.forEach { need(it) }

        fun addressesOf(params: Collection<LoggerParam>): List<Int> {
            val set = LinkedHashSet<Int>()
            for (p in params) if (p.id !in rejected) addressOf(p)?.addresses?.let { set += it }
            return set.toList()
        }
        val addresses = addressesOf(memoryParams.values)

        val memory = try {
            if (fastPoll && fastPollAvailable && addresses.isNotEmpty() &&
                addresses.size <= ssm.maxAddressesPerRead
            ) {
                readStreaming(addresses)
            } else {
                stopFastPollLocked()
                readOnce(addresses)
            }
        } catch (e: SsmRejectedException) {
            // One parameter the ECU refuses blocks the whole request: find it, drop it, carry on.
            isolateRejected(memoryParams.values)
            readOnce(addressesOf(memoryParams.values))
        }

        // Base values (first conversion) are what derived expressions refer to.
        val baseValues = HashMap<String, Double>()
        val result = LinkedHashMap<String, Reading>()

        fun bytesOf(addr: EcuAddress) = ByteArray(addr.addresses.size) { memory[addr.addresses[it]] ?: 0.toByte() }

        for (p in memoryParams.values) {
            if (p.id in rejected) {
                val conv = p.conversions.getOrNull(conversionIndex(p.id).coerceIn(0, (p.conversions.size - 1).coerceAtLeast(0)))
                result[p.id] = Reading(Double.NaN, "N/A", conv?.units.orEmpty(), conv, "The ECU refuses to read this parameter")
                continue
            }
            val addr = addressOf(p) ?: continue
            val bytes = bytesOf(addr)
            if (p is LoggerParam.Switch) {
                val on = (bytes[0].u() and (1 shl p.bit)) != 0
                baseValues[p.id] = if (on) 1.0 else 0.0
                result[p.id] = Reading(if (on) 1.0 else 0.0, if (on) "On" else "Off", "", null)
                continue
            }
            val convs = p.conversions
            if (convs.isEmpty()) {
                val raw = bytes.fold(0L) { acc, b -> (acc shl 8) or b.u().toLong() }.toDouble()
                baseValues[p.id] = raw
                result[p.id] = Reading(raw, raw.toLong().toString(), "raw", null)
                continue
            }
            runCatching { baseValues[p.id] = convs[0].convert(bytes, addr.bit) }
            val conv = convs[conversionIndex(p.id).coerceIn(0, convs.size - 1)]
            result[p.id] = runCatching {
                val v = conv.convert(bytes, addr.bit)
                Reading(v, conv.format(v), conv.units, conv)
            }.getOrElse { Reading(Double.NaN, "ERR", conv.units, conv, it.message) }
        }

        // Derived values, repeated so derived-of-derived also resolves.
        val derived = selectedDerivedClosure(selected)

        // "P8" = first conversion of P8; "P11:C" (written [P11:C]) = P11 converted to exactly C.
        fun variable(name: String): Double {
            val id = name.substringBefore(':')
            val wanted = name.substringAfter(':', "")
            if (wanted.isEmpty()) return baseValues[id] ?: throw SsmException("Missing value for $id")
            val p = byId[id] ?: throw SsmException("Unknown parameter $id")
            val conv = p.conversions.firstOrNull { it.units == wanted }
                ?: throw SsmException("$id has no conversion to $wanted")
            if (p is LoggerParam.Derived) return evalDerived(conv, ::variable)
            val addr = addressOf(p)
            if (addr == null || id in rejected || id !in memoryParams) throw SsmException("Missing value for $id")
            return conv.convert(bytesOf(addr), addr.bit)
        }
        val variables: (String) -> Double = { variable(it) }
        repeat(derived.size) {
            for (p in derived) {
                if (p.id in baseValues || p.conversions.isEmpty()) continue
                if (!p.depends.all { it in baseValues }) continue
                val vars = variables
                runCatching { baseValues[p.id] = evalDerived(p.conversions[0], vars) }
                val conv = p.conversions[conversionIndex(p.id).coerceIn(0, p.conversions.size - 1)]
                result[p.id] = runCatching {
                    val v = evalDerived(conv, vars)
                    Reading(v, conv.format(v), conv.units, conv)
                }.getOrElse { Reading(Double.NaN, "ERR", conv.units, conv, it.message) }
            }
        }

        // A calculated parameter whose inputs are unavailable says so instead of staying blank.
        for (p in derived) if (p.id !in result) {
            val missing = p.depends.filter { it !in baseValues }
            result[p.id] = Reading(
                Double.NaN, "N/A", p.conversions.firstOrNull()?.units.orEmpty(), p.conversions.firstOrNull(),
                "Needs ${missing.joinToString { byId[it]?.name ?: it }}",
            )
        }

        // Only report what was asked for (dependencies were read but not selected).
        val selectedIds = selected.map { it.id }.toSet()
        return result.filterKeys { it in selectedIds }
    }

    private fun selectedDerivedClosure(selected: List<LoggerParam>): List<LoggerParam.Derived> {
        val out = LinkedHashMap<String, LoggerParam.Derived>()
        fun visit(p: LoggerParam) {
            if (p is LoggerParam.Derived && out.put(p.id, p) == null) {
                p.depends.mapNotNull { byId[it] }.forEach { visit(it) }
            }
        }
        selected.forEach { visit(it) }
        return out.values.toList()
    }

    private fun evalDerived(conv: Conversion, vars: (String) -> Double): Double {
        val e = conv.expr ?: throw SsmException("Bad expression \"${conv.exprText}\"")
        val r = e.eval(vars)
        return if (r.isNaN() || r.isInfinite()) 0.0 else r
    }

    // ---- trouble codes (RomRaider ReadCodesManagerImpl / EcuDtcConvertorImpl) ----------

    /** Reads every trouble code in [dtcs] and returns the ones that are set. */
    @Synchronized
    fun readTroubleCodes(dtcs: List<DtcDef>): List<DtcStatus> {
        val init = ecuInit ?: throw SsmException("Not connected")
        // Older ECUs (short init reply) only know the codes before D488, as in RomRaider.
        val usable = if (init.data.size < 104) dtcs.takeWhile { it.id != "D488" } else dtcs
        if (usable.isEmpty()) return emptyList()
        stopFastPollLocked()
        val memory = readOnce(usable.flatMap { listOf(it.tmpAddr, it.memAddr) }.distinct())
        return usable.mapNotNull { d ->
            val tmp = memory[d.tmpAddr] ?: return@mapNotNull null
            val mem = memory[d.memAddr] ?: return@mapNotNull null
            if (tmp == ALL_ONES && mem == ALL_ONES) return@mapNotNull null // not supported
            val current = (tmp.u() and (1 shl d.bit)) != 0
            val stored = (mem.u() and (1 shl d.bit)) != 0
            if (current || stored) DtcStatus(d, current, stored) else null
        }
    }

    /**
     * ECU reset (RomRaider ResetManager): clears trouble codes and the ECU's learned
     * values. Throws if the ECU doesn't acknowledge it.
     */
    @Synchronized
    fun resetEcu() {
        stopFastPollLocked()
        val frame = link.exchange(ssm.ecuResetRequest(), READ_TIMEOUT_MS)
        val data = ssm.responseData(frame, SsmProtocol.WRITE_ADDRESS_RESPONSE)
        if (data.isEmpty() || data[0] != SsmProtocol.RESET_CODE) {
            throw SsmException("Unexpected reset reply ${dev.zzubiromer.core.Hex.toHex(frame, " ")}")
        }
    }

    @Synchronized
    fun close() {
        stopFastPollLocked()
        link.close()
    }

    companion object {
        private const val ALL_ONES: Byte = 0xFF.toByte()
        private const val SCAN_BATCH = 8

        /**
         * At 4800 baud each byte takes ~2 ms, and a K-line read of n addresses puts about
         * 13 + 4n bytes on the wire (request, its echo, reply). Allow for that on top of the
         * base timeout.
         */
        fun readTimeout(addresses: Int): Long = READ_TIMEOUT_MS + addresses * 10L
        const val INIT_TIMEOUT_MS = 2000L
        const val READ_TIMEOUT_MS = 1000L
    }
}
