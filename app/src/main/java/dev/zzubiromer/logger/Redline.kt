package dev.zzubiromer.logger

/** Warning points for gauges. There are none but those the user sets: nothing warns on its own. */
object Redline {
    /** Key under which a user redline is stored: per parameter and units (C and F differ). */
    fun key(paramId: String, units: String) = "$paramId|$units"

    fun isOver(value: Double, line: Double?): Boolean = line != null && !value.isNaN() && value >= line

    /**
     * Where the user asked for it, knock parameters (Feedback Knock Correction, ...) warn as soon as they
     * go negative, because that means the ECU is pulling timing.
     */
    fun isKnockPull(paramName: String, value: Double): Boolean =
        paramName.contains("knock", ignoreCase = true) && !value.isNaN() && value < -KNOCK_EPSILON

    /** Whether a gauge should show its red warning. */
    fun warn(paramName: String, value: Double, line: Double?): Boolean =
        isOver(value, line) || isKnockPull(paramName, value)

    private const val KNOCK_EPSILON = 0.001

    /** Position of [value] between [min] and [max], 0..1. */
    fun fraction(value: Double, min: Double, max: Double): Float =
        if (max <= min || value.isNaN()) 0f else ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
}
