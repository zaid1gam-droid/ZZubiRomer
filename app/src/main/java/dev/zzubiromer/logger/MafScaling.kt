package dev.zzubiromer.logger

import kotlin.math.abs

/**
 * Works out how far the MAF scaling is off at each MAF voltage, from logs.
 *
 * Closed loop (CL/OL Fueling 8): the ECU trims the fuel to hit 14.7, so A/F Correction #1 plus A/F
 * Learning #1 is how much more (or less) air there really was than the MAF said.
 * Open loop (CL/OL Fueling 10): the wideband against the A/F the ECU commanded (Final Fueling Base),
 * plus A/F Learning #1, which the ECU also applies in open loop. Leaner than commanded = more air.
 */
object MafScaling {
    enum class Mode(val label: String) { CLOSED("Closed loop"), OPEN("Open loop (wideband)"), BOTH("Both") }

    data class Filters(
        /** Readings with the engine colder than this are left out. */
        val minCoolantC: Double = 75.0,
        /** Closed loop: airflow changing faster than this (% a second, over ±0.5 s) is left out. */
        val maxAirflowChange: Double = 10.0,
        /** Closed loop: seconds left out after the throttle moves. */
        val settleSeconds: Double = 2.0,
        /**
         * Open loop: the accelerator (or throttle, without a pedal reading) at least this far down, also
         * when the wideband reading is taken. After a lift the ECU stays in open loop while it cuts or
         * trims fuel, and the wideband reads nothing like the commanded mixture (seen in the user's logs).
         */
        val minOpenPedal: Double = 80.0,
        /** Open loop: seconds in open loop before readings count. */
        val openSettleSeconds: Double = 1.0,
        /** Open loop: how much later the wideband shows a change than the ECU (exhaust travel and the sensor). */
        val widebandDelaySeconds: Double = 0.3,
        /** A MAF voltage needs at least this many readings to be changed. */
        val minRows: Int = 10,
    )

    const val CL = 8.0
    const val OL = 10.0

    /** The columns used, found by name in a log (RomRaider's names; some have a "*" or "(4-byte)" after them). */
    class Columns(private val log: LogFile) {
        private fun find(vararg ok: (String) -> Boolean): LogFile.Channel? =
            ok.firstNotNullOfOrNull { test -> log.channels.firstOrNull { it.hasData && test(it.name.lowercase()) } }

        val volts = find({ it.startsWith("mass airflow sensor voltage") })
        val airflow = find({ it.startsWith("mass airflow") && !it.contains("voltage") })
        val correction = find({ it.startsWith("a/f correction #1") })
        val learning = find({ it == "a/f learning #1" }, { it.startsWith("a/f learning #1 (current)") }, { it.startsWith("a/f learning #1") && !it.contains("stored") })
        val clol = find({ it.startsWith("cl/ol fueling") })
        val coolant = find({ it.startsWith("coolant temperature") })
        val throttle = find({ it.startsWith("throttle opening angle") }, { it.startsWith("accelerator pedal angle") })
        /** The driver's foot: the pedal, or the throttle plate if the log has no pedal. */
        val pedal = find({ it.startsWith("accelerator pedal angle") }, { it.startsWith("throttle opening angle") })
        val commanded = find({ it.startsWith("final fueling base") })
        val wideband = find({ it.contains("wideband") }, { it.contains("afr") && !it.contains("correction") && !it.contains("learning") })

        /** What [mode] needs that the log doesn't have. */
        fun missing(mode: Mode): List<String> {
            val m = ArrayList<String>()
            if (volts == null) m += "Mass Airflow Sensor Voltage"
            if (clol == null) m += "CL/OL Fueling"
            if (learning == null) m += "A/F Learning #1"
            if (coolant == null) m += "Coolant Temperature"
            if (mode != Mode.OPEN) {
                if (correction == null) m += "A/F Correction #1"
                if (throttle == null) m += "Throttle Opening Angle"
            }
            if (mode != Mode.CLOSED) {
                if (commanded == null) m += "Final Fueling Base"
                if (wideband == null) m += "a wideband"
                if (pedal == null) m += "Accelerator Pedal Angle"
            }
            return m
        }
    }

    /** One reading: its MAF voltage, how far the MAF was off there (%), and whether it was in open loop. */
    data class Point(val volts: Double, val percent: Double, val open: Boolean)

    class Result(val points: List<Point>, val rows: Int, val missing: List<String>)

    /** The readings in [logs] that pass the [filters] for [mode]. */
    fun points(logs: List<LogFile>, mode: Mode, filters: Filters): Result {
        val out = ArrayList<Point>()
        val missing = LinkedHashSet<String>()
        var rows = 0
        for (log in logs) {
            rows += log.rows
            val c = Columns(log)
            val gaps = c.missing(mode)
            val canClosed = mode != Mode.OPEN && c.missing(Mode.CLOSED).isEmpty()
            val canOpen = mode != Mode.CLOSED && c.missing(Mode.OPEN).isEmpty()
            if (!canClosed && !canOpen) { missing += gaps; continue }
            if (mode == Mode.BOTH) missing += gaps
            val t = log.timeMs
            val v = c.volts!!.values
            val flow = (c.airflow ?: c.volts).values
            val status = c.clol!!.values
            val learn = c.learning!!.values
            val ect = c.coolant!!.values
            var lastMove = Double.NEGATIVE_INFINITY
            var olSince = Double.NaN
            for (i in 0 until log.rows) {
                // When the throttle last moved: more than 2 % over the last quarter second.
                c.throttle?.values?.let { thr ->
                    val j = log.indexAt(t[i] - 250)
                    if (!thr[i].isNaN() && !thr[j].isNaN() && abs(thr[i] - thr[j]) > 2) lastMove = t[i]
                }
                val st = status[i]
                if (st == OL) { if (olSince.isNaN()) olSince = t[i] } else olSince = Double.NaN
                if (v[i].isNaN() || learn[i].isNaN() || ect[i].isNaN() || ect[i] < filters.minCoolantC) continue
                if (st == CL && canClosed) {
                    val corr = c.correction!!.values[i]
                    if (corr.isNaN()) continue
                    if (t[i] - lastMove < filters.settleSeconds * 1000) continue
                    val a = log.indexAt(t[i] - 500); val b = log.indexAt(t[i] + 500)
                    val span = (t[b] - t[a]) / 1000
                    if (span <= 0 || flow[i].isNaN() || flow[i] <= 0 || flow[a].isNaN() || flow[b].isNaN()) continue
                    if (abs(flow[b] - flow[a]) / span / flow[i] * 100 > filters.maxAirflowChange) continue
                    out += Point(v[i], corr + learn[i], open = false)
                } else if (st == OL && canOpen) {
                    if (t[i] - olSince < filters.openSettleSeconds * 1000) continue
                    val later = log.indexAt(t[i] + filters.widebandDelaySeconds * 1000)
                    if (status[later] != OL) continue
                    val foot = c.pedal!!.values
                    if (foot[i].isNaN() || foot[i] < filters.minOpenPedal || foot[later].isNaN() || foot[later] < filters.minOpenPedal) continue
                    val wb = c.wideband!!.values[later]
                    val cmd = c.commanded!!.values[i]
                    if (wb.isNaN() || cmd.isNaN() || cmd <= 0 || wb < 9 || wb > 18) continue
                    out += Point(v[i], (wb / cmd - 1) * 100 + learn[i], open = true)
                }
            }
        }
        return Result(out, rows, missing.toList())
    }

    /** A MAF voltage of the table: its readings, the change worked out, and the values now and after. */
    data class Bin(val volts: Double, val rows: Int, val percent: Double?, val now: Double?, val new: Double?) {
        val changes get() = percent != null && now != null && new != null && new != now
    }

    /**
     * Puts each reading at its nearest table voltage and averages them (leaving out the lowest and
     * highest tenth, so a few odd readings don't pull it). Voltages with fewer than [minRows] stay as
     * they are. [smooth] evens the changes out over neighbours; [limit] caps each change, in %.
     */
    fun bins(points: List<Point>, volts: DoubleArray, now: DoubleArray?, minRows: Int, smooth: Boolean, limit: Double?): List<Bin> {
        if (volts.isEmpty()) return emptyList()
        val groups = List(volts.size) { ArrayList<Double>() }
        for (p in points) {
            var best = 0
            for (k in volts.indices) if (abs(volts[k] - p.volts) < abs(volts[best] - p.volts)) best = k
            groups[best] += p.percent
        }
        val avg: List<Double?> = groups.map { g ->
            if (g.size < minRows) null else {
                val s = g.sorted(); val cut = s.size / 10
                s.subList(cut, s.size - cut).average()
            }
        }
        val used = if (!smooth) avg else avg.indices.map { k ->
            if (avg[k] == null) null else listOfNotNull(avg.getOrNull(k - 1), avg[k], avg[k], avg.getOrNull(k + 1)).average()
        }
        return volts.indices.map { k ->
            val pct = used[k]?.let { p -> limit?.let { p.coerceIn(-it, it) } ?: p }
            val n = now?.getOrNull(k)
            Bin(volts[k], groups[k].size, pct, n, if (n != null && pct != null) n * (1 + pct / 100) else n)
        }
    }

    /** The voltages where the new scaling doesn't go up (it must, or the ECU's airflow would jump back). */
    fun notRising(bins: List<Bin>): List<Double> =
        bins.zipWithNext().filter { (a, b) -> a.new != null && b.new != null && b.new <= a.new }.map { it.second.volts }

    /** A plain spread of voltages, when no ROM is open to give the table's own. */
    val DEFAULT_VOLTS = DoubleArray(41) { 0.5 + it * 0.1 }
}
