package dev.zzubiromer.logger

import java.util.Locale

/** Which of the Dashboard's gauges the deck app shows: up to two dials and four tiles. */
object DeckPage {
    const val DIALS = 2
    const val TILES = 4

    /**
     * [ids] are the gauges in the Dashboard's order. The ones made bigger there ([big]) become the dials, then the
     * first others; the tiles are the next in order. [noDial] are on/off switches, which are only ever tiles.
     */
    fun pick(ids: List<String>, big: Set<String>, noDial: Set<String> = emptySet()): Pair<List<String>, List<String>> {
        val can = ids.filter { it !in noDial }
        val chosen = (can.filter { it in big } + can.filter { it !in big }).take(DIALS)
        val dials = can.filter { it in chosen } // still in the Dashboard's order
        return dials to ids.filter { it !in dials }.take(TILES)
    }

    /**
     * The six places (two dials, then four tiles) with [id] put in [place]. If it's in another place already, the two swap.
     * [now] may be shorter than six; "" is an empty place.
     */
    fun put(now: List<String>, place: Int, id: String): List<String> {
        val six = MutableList(DIALS + TILES) { now.getOrElse(it) { "" } }
        val from = six.indexOf(id)
        if (from >= 0) six[from] = six[place]
        six[place] = id
        return six
    }

    /** One result of a run: its name, the figure, and what goes under it ("s", the trap speed, the units). */
    data class Result(val label: String, val time: String, val note: String)

    /** The run's four results the deck shows; a dash for the ones not reached. */
    fun results(run: DragResult?): List<Result> = listOf("0-100 km/h", "0-60 mph", "1/8 mile", "1/4 mile").map { label ->
        val m = run?.mark(label)
        Result(
            label,
            m?.let { String.format(Locale.US, "%.2f", it.seconds) } ?: "–",
            m?.trapKmh?.let { String.format(Locale.US, "s at %.0f km/h", it) } ?: "s",
        )
    }

    /** A road dyno pull's results beside its peak power, which [power] gives; dashes without a pull. */
    fun dynoResults(run: DynoResult?, metric: Boolean): List<Result> {
        fun n(v: Double?, decimals: Int) = if (v == null || v.isNaN()) "–" else String.format(Locale.US, "%.${decimals}f", v)
        val torque = if (metric) "Nm" else "lb-ft"
        val afr = run?.let { it.afr.getOrNull(it.kw.indexOf(it.peakKw)) }
        return listOf(
            Result("Peak torque", n(run?.let { if (metric) it.peakNm else DynoCalc.lbft(it.peakNm) }, 0), run?.let { "$torque at ${it.peakNmRpm.toInt()} rpm" } ?: torque),
            Result("Engine estimate", n(run?.let { if (metric) it.crankKw else DynoCalc.hp(it.crankKw) }, 0), if (metric) "kW" else "hp"),
            Result("Peak boost", n(run?.boostPsi?.filterNot { it.isNaN() }?.maxOrNull(), 1), "psi"),
            Result("A/F at peak power", n(afr, 2), if (run == null || run.afrSource == DynoResult.FRONT_SENSOR) "front sensor" else "wideband"),
        )
    }

    /** The peak wheel power and its units with the rpm. */
    fun power(run: DynoResult, metric: Boolean): Pair<String, String> =
        String.format(Locale.US, "%.1f", if (metric) run.peakKw else DynoCalc.hp(run.peakKw)) to
            "${if (metric) "kW" else "whp"} at ${run.peakKwRpm.toInt()} rpm"
}
