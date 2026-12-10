package dev.zzubiromer.logger

import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ssm.EcuInit

/**
 * CAN and K-line at the same time: standard parameters are read over [can], Extended ones
 * (and anything CAN is known to refuse) over [kline] by a background thread.
 *
 * The two run at different speeds, so a row combines fresh CAN values with the newest K-line
 * ones. K-line values older than [staleMs] are reported as N/A rather than shown as live.
 * If K-line can't be opened or stops answering, CAN carries on without it.
 */
class DualSession(
    val can: LoggerSession,
    private val kline: LoggerSession,
    private val canRefused: Set<String>,
    private val kFastPoll: Boolean,
    private val log: (String) -> Unit,
    private val staleMs: Long = 2000,
    private val retryDelayMs: Long = 1000,
) {
    /** The K-line session, or null if it couldn't be opened. */
    var k: LoggerSession? = null
        private set

    @Volatile var kRate = 0.0
        private set

    private class Sample(val values: Map<String, Reading>, val atNanos: Long)

    private val lock = Object()
    private var sample: Sample? = null
    @Volatile private var wanted: List<LoggerParam> = emptyList()
    @Volatile private var fast = false
    @Volatile private var conv: (String) -> Int = { 0 }
    @Volatile private var running = false
    @Volatile private var paused = false
    private var worker: Thread? = null
    private var canIds: Set<String> = emptySet()
    private var kIds: Set<String> = emptySet()

    fun connect(): EcuInit {
        val init = can.connect()
        canIds = can.supportedParams().map { it.id }.toSet()
        // Straight after the cable is plugged back in, or the ignition comes on, K-line often
        // doesn't answer the first time, so give it a few tries before giving up on it.
        var error: Exception? = null
        for (attempt in 1..K_ATTEMPTS) {
            try {
                val other = kline.connect()
                if (other.ecuId != init.ecuId) throw IllegalStateException("different ECU id ${other.ecuId}")
                kIds = kline.supportedParams().map { it.id }.toSet()
                k = kline
                startWorker(kline)
                if (attempt > 1) log("K-line opened alongside CAN on try $attempt")
                return init
            } catch (e: IllegalStateException) {
                runCatching { kline.close() }
                error = e
                break
            } catch (e: Exception) {
                runCatching { kline.close() }
                error = e
                if (attempt < K_ATTEMPTS) Thread.sleep(retryDelayMs * attempt)
            }
        }
        log("K-line could not be opened alongside CAN: ${error?.message}. Logging over CAN only.")
        return init
    }

    /** Whether [p] is read over K-line. */
    fun viaK(p: LoggerParam): Boolean =
        k != null && p.id in kIds && (p is LoggerParam.Extended || p.id in canRefused || p.id !in canIds)

    /** Parameters readable over either connection, in definition order. */
    fun supportedParams(all: List<LoggerParam>): List<LoggerParam> =
        all.filter { viaK(it) || (it.id in canIds && it.id !in canRefused) }

    fun poll(selected: List<LoggerParam>, fastPoll: Boolean, conversionIndex: (String) -> Int): Map<String, Reading> {
        val (onK, onCan) = selected.partition { viaK(it) }
        conv = conversionIndex
        fast = fastPoll && kFastPoll
        val before = synchronized(lock) { sample }
        wanted = onK
        val values = HashMap<String, Reading>()
        if (onCan.isNotEmpty()) {
            values += can.poll(onCan, fastPoll = false, conversionIndex)
        } else if (onK.isNotEmpty()) {
            // Nothing paces the loop on CAN, so wait for the next K-line sample.
            synchronized(lock) { if (sample === before) lock.wait(500) }
        }
        val now = synchronized(lock) { sample }
        val stale = now == null || System.nanoTime() - now.atNanos > staleMs * 1_000_000
        for (p in onK) {
            val c = p.conversions.getOrNull(conversionIndex(p.id))
            values[p.id] = (if (stale) null else now!!.values[p.id])
                ?: Reading(Double.NaN, "N/A", c?.units.orEmpty(), c, "No recent K-line value")
        }
        return values
    }

    val fastPollActive: Boolean get() = k?.fastPollActive == true
    val rejectedParams: Set<String> get() = can.rejectedParams + (k?.rejectedParams ?: emptySet())

    /** Stops the K-line loop while something else uses the connection, e.g. a scan or reset. */
    fun <T> pausingK(block: () -> T): T {
        paused = true
        return try {
            k?.stopFastPoll()
            block()
        } finally {
            paused = false
        }
    }

    /** Scans each parameter on the connection it is logged over. */
    fun scan(params: List<LoggerParam>, cancelled: () -> Boolean, progress: (Int, Int) -> Unit): Set<String> = pausingK {
        val (onK, onCan) = params.partition { viaK(it) }
        var canDone = 0
        val refused = can.scan(onCan, cancelled) { d, _ -> canDone = d; progress(d, params.size) }
        refused + (k?.scan(onK, cancelled) { d, _ -> progress(canDone + d, params.size) } ?: emptySet())
    }

    private fun startWorker(s: LoggerSession) {
        running = true
        worker = Thread({
            var failures = 0
            var last = 0L
            while (running) {
                val params = wanted
                if (paused || params.isEmpty()) {
                    if (params.isEmpty()) runCatching { s.stopFastPoll() }
                    kRate = 0.0
                    last = 0L
                    nap(50)
                    continue
                }
                try {
                    val values = s.poll(params, fast, conv)
                    val now = System.nanoTime()
                    if (last != 0L) {
                        val hz = 1e9 / (now - last).coerceAtLeast(1)
                        kRate = if (kRate == 0.0) hz else kRate * 0.8 + hz * 0.2
                    }
                    last = now
                    if (failures >= GIVE_UP) log("K-line is answering again")
                    failures = 0
                    synchronized(lock) {
                        sample = Sample(values, now)
                        lock.notifyAll()
                    }
                } catch (e: Exception) {
                    if (!running) break
                    kRate = 0.0
                    last = 0L
                    failures++
                    if (failures == GIVE_UP) log("K-line stopped answering: ${e.message}. CAN carries on; retrying.")
                    nap(if (failures >= GIVE_UP) 3000 else 200)
                }
            }
        }, "kline-poll").apply { isDaemon = true; start() }
    }

    private fun nap(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (running && System.currentTimeMillis() < end) Thread.sleep(20)
    }

    fun close() {
        running = false
        worker?.join(4000)
        k?.let { runCatching { it.close() } }
        k = null
        can.close()
    }

    private companion object {
        const val GIVE_UP = 5
        const val K_ATTEMPTS = 3
    }
}
