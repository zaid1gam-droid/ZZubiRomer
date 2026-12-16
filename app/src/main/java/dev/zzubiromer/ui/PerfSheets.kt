package dev.zzubiromer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import dev.zzubiromer.R
import dev.zzubiromer.logger.DragResult
import dev.zzubiromer.logger.DynoCalc
import dev.zzubiromer.logger.DynoResult
import dev.zzubiromer.logger.DynoRun
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** The pictures saved and shared from the Performance tab: a time slip and a dyno sheet. */
object PerfSheets {
    private fun fmt(v: Double, d: Int = 1) = String.format(Locale.US, "%.${d}f", v)
    private fun date(ms: Long) = SimpleDateFormat("d MMM yyyy  HH:mm", Locale.US).format(Date(ms))

    private fun watermark(context: Context, c: Canvas, box: RectF, alpha: Int, rotate: Float = 0f) {
        val logo = BitmapFactory.decodeResource(context.resources, R.drawable.logo_default) ?: return
        val w = box.width() * 0.9f
        val h = w * logo.height / logo.width
        c.save()
        c.rotate(rotate, box.centerX(), box.centerY())
        c.drawBitmap(logo, null, RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2), Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha })
        c.restore()
    }

    // ---- time slip ---------------------------------------------------------------------------

    fun slip(context: Context, r: DragResult, car: String): Bitmap {
        val w = 900
        val h = 1560
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)
        // Paper with torn top and bottom edges.
        val paper = Path().apply {
            moveTo(0f, 24f)
            var x = 0f; var up = true
            while (x < w) { x += 22f; lineTo(x, if (up) 4f else 24f); up = !up }
            lineTo(w.toFloat(), h - 24f)
            while (x > 0) { x -= 22f; lineTo(x, if (up) h - 4f else h - 24f); up = !up }
            close()
        }
        c.drawPath(paper, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(253, 250, 240) })
        watermark(context, c, RectF(60f, 520f, w - 60f, 1000f), 30, -18f)

        val ink = Color.rgb(28, 28, 32)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        fun p(size: Float, bold: Boolean = true, color: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (bold) mono else Typeface.MONOSPACE; textSize = size; this.color = color
        }
        var y = 120f
        fun centre(text: String, paint: Paint, gap: Float) { c.drawText(text, (w - paint.measureText(text)) / 2, y, paint); y += gap }
        fun rule() { c.drawLine(70f, y - 22f, w - 70f, y - 22f, Paint().apply { color = ink; strokeWidth = 3f; pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f) }); y += 28f }
        centre("ZZUBIROMER", p(64f), 64f)
        centre("ROAD TIMER", p(40f), 70f)
        rule()
        centre(date(r.startedAtMillis), p(30f, false), 46f)
        centre(car.take(34).uppercase(Locale.US), p(30f, false), 60f)
        rule()

        val line = p(38f)
        fun row(label: String, value: String) {
            c.drawText(label, 90f, y, line)
            val vw = line.measureText(value)
            val dots = p(38f, false, Color.rgb(150, 150, 150))
            var x = 90f + line.measureText(label) + 16f
            while (x < w - 90f - vw - 24f) { c.drawText(".", x, y, dots); x += 22f }
            c.drawText(value, w - 90f - vw, y, line)
            y += 62f
        }
        fun t(label: String) = r.mark(label)?.let { fmt(it.seconds, 3) } ?: "--"
        fun trap(label: String, mph: Boolean) = r.mark(label)?.trapKmh?.let { fmt(if (mph) it / 1.609344 else it, 2) } ?: "--"
        row("60'", t("60 ft"))
        row("330'", t("330 ft"))
        row("1/8 ET", t("1/8 mile"))
        row("1/8 MPH", trap("1/8 mile", true))
        row("1000'", t("1000 ft"))
        row("1/4 ET", t("1/4 mile"))
        row("1/4 MPH", trap("1/4 mile", true))
        row("1/4 KM/H", trap("1/4 mile", false))
        y += 10f
        rule()
        row("0-60 MPH", t("0-60 mph"))
        row("0-100 KM/H", t("0-100 km/h"))
        row("TOP KM/H", fmt(r.peakKmh, 0))
        if (!r.complete) { y += 6f; centre("RUN ENDED BEFORE 1/4 MILE", p(30f), 50f) }
        y = h - 220f
        rule()
        val small = p(24f, false, Color.rgb(90, 90, 96))
        for (s in listOf(
            "Timed from ECU vehicle speed",
            "(${fmt(r.samplesPerSecond, 0)} readings/s)" + if (r.rollout) ", 1 ft rollout" else "",
            "Estimate only, not an official time.",
            "Use on a track or closed road only.",
        )) centre(s, small, 34f)
        return bmp
    }

    // ---- dyno sheet ----------------------------------------------------------------------------

    fun dyno(context: Context, r: DynoResult, metric: Boolean): Bitmap {
        val w = 1800
        val hasAfr = r.afr.any { !it.isNaN() }
        val hasBoost = r.boostPsi.any { !it.isNaN() }
        val lower = (if (hasAfr) 1 else 0) + (if (hasBoost) 1 else 0)
        val h = 1170 + lower * 250
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val ink = Color.rgb(24, 28, 36)
        val sub = Color.rgb(96, 104, 118)
        val grid = Color.rgb(222, 226, 233)
        val powerColor = Color.rgb(206, 32, 41)
        val torqueColor = Color.rgb(31, 98, 214)
        fun p(size: Float, color: Int = ink, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val pu = if (metric) "kW" else "whp"
        val tu = if (metric) "Nm" else "lb-ft"
        val power = r.kw.map { if (metric) it else DynoCalc.hp(it) }
        val torque = r.nm.map { if (metric) it else DynoCalc.lbft(it) }

        // Header.
        c.drawText("ZZUBIROMER  ROAD DYNO", 70f, 90f, p(50f, ink, true))
        c.drawText(r.car.name, 70f, 145f, p(34f, ink))
        c.drawText(date(r.startedAtMillis) + "   ·   gear ${r.gear}   ·   ${r.correctionName}", 70f, 192f, p(28f, sub))
        val info = listOf(
            "Weight ${fmt(r.car.massKg, 0)} kg   Tyre ${r.car.tyre}",
            "Intake ${fmt(r.iatC, 0)} °C   Air ${fmt(r.atmKpa, 1)} kPa   ρ ${fmt(r.airDensity, 3)} kg/m³",
            "Cd ${r.car.cd}  Area ${r.car.areaM2} m²  Loss ${fmt(r.car.lossPercent, 0)} %" + if (r.correction != 1.0) "  CF ${fmt(r.correction, 3)}" else "",
        )
        info.forEachIndexed { i, s -> val q = p(26f, sub); c.drawText(s, w - 70f - q.measureText(s), 80f + i * 40f, q) }

        // Main chart.
        val box = RectF(150f, 290f, w - 150f, 1010f)
        val xMin = floor(r.rpm.first() / 500) * 500
        val xMax = ceil(r.rpm.last() / 500) * 500
        // Top of the scale: the next round step above the highest curve, without wasting half the height.
        val yMax = (maxOf(power.max(), torque.max()) * 1.1).let { top -> listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).map { it * Math.pow(10.0, floor(Math.log10(top))) }.first { it >= top } }
        fun x(rpm: Double) = (box.left + (rpm - xMin) / (xMax - xMin) * box.width()).toFloat()
        fun y(v: Double, top: Double = yMax, b: RectF = box, bottom: Double = 0.0) = (b.bottom - (v - bottom) / (top - bottom) * b.height()).toFloat()
        val gridPaint = Paint().apply { color = grid; strokeWidth = 2f }
        val axisText = p(26f, sub)
        val yStep = yMax / 10
        for (i in 0..10) {
            val v = i * yStep
            c.drawLine(box.left, y(v), box.right, y(v), gridPaint)
            val s = fmt(v, 0)
            c.drawText(s, box.left - 18f - axisText.measureText(s), y(v) + 9f, axisText)
        }
        var rv = xMin
        while (rv <= xMax + 1) {
            c.drawLine(x(rv), box.top, x(rv), box.bottom, gridPaint)
            val s = fmt(rv, 0)
            c.drawText(s, x(rv) - axisText.measureText(s) / 2, box.bottom + 40f, axisText)
            rv += 500
        }
        c.drawText("Engine speed (rpm)", box.centerX() - 120f, box.bottom + 82f, p(28f, sub))
        c.save(); c.rotate(-90f, 60f, box.centerY())
        c.drawText("$pu  /  $tu", 60f - 90f, box.centerY() + 10f, p(28f, sub)); c.restore()
        watermark(context, c, RectF(box.left + 120f, box.top + 160f, box.right - 120f, box.bottom - 160f), 34)

        fun curve(values: List<Double>, color: Int, width: Float, b: RectF = box, top: Double = yMax, bottom: Double = 0.0) {
            val path = Path()
            var started = false
            values.forEachIndexed { i, v ->
                if (v.isNaN()) { started = false; return@forEachIndexed }
                val px = x(r.rpm[i]); val py = y(v, top, b, bottom)
                if (!started) { path.moveTo(px, py); started = true } else path.lineTo(px, py)
            }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND })
        }
        curve(torque, torqueColor, 6f)
        curve(power, powerColor, 7f)
        // Peaks: a dot on each curve, with the figures in a line above the chart so they never
        // sit on a curve. (In hp and lb-ft the two curves always meet at 5252 rpm.)
        fun peakAt(values: List<Double>) = values.indexOf(values.max())
        val pi = peakAt(power); val ti = peakAt(torque)
        for ((i, values, color) in listOf(Triple(pi, power, powerColor), Triple(ti, torque, torqueColor))) {
            c.drawCircle(x(r.rpm[i]), y(values[i]), 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }
        var px = box.left
        for ((s, color) in listOf(
            "Peak  " to ink,
            "${fmt(power[pi])} $pu @ ${fmt(r.rpm[pi], 0)} rpm" to powerColor,
            "     " to ink,
            "${fmt(torque[ti])} $tu @ ${fmt(r.rpm[ti], 0)} rpm" to torqueColor,
        )) {
            val q = p(32f, color, true)
            c.drawText(s, px, box.top - 22f, q)
            px += q.measureText(s)
        }
        // Names at the ends of the lines so colour isn't the only key, pushed apart if they'd touch.
        val gap = 34f
        var yPow = y(power.last()) + 10f
        var yTor = y(torque.last()) + 10f
        if (kotlin.math.abs(yPow - yTor) < gap) {
            val mid = (yPow + yTor) / 2
            val powerHigher = power.last() >= torque.last()
            yPow = if (powerHigher) mid - gap / 2 else mid + gap / 2
            yTor = if (powerHigher) mid + gap / 2 else mid - gap / 2
        }
        c.drawText("Power", x(r.rpm.last()) + 16f, yPow, p(28f, powerColor, true))
        c.drawText("Torque", x(r.rpm.last()) + 16f, yTor, p(28f, torqueColor, true))

        // Lower panels: mixture and boost, each on its own scale, named above the panel.
        var top = 1160f
        fun panel(values: List<Double>, color: Int, name: String) {
            val b = RectF(box.left, top, box.right, top + 170f)
            val real = values.filter { !it.isNaN() }
            val lo = floor(real.min() - 0.5); val hi = ceil(real.max() + 0.5)
            for (i in 0..2) { val v = lo + (hi - lo) * i / 2; c.drawLine(b.left, y(v, hi, b, lo), b.right, y(v, hi, b, lo), gridPaint); val s = fmt(v, 1); c.drawText(s, b.left - 18f - axisText.measureText(s), y(v, hi, b, lo) + 9f, axisText) }
            c.drawText(name, b.left, b.top - 16f, p(28f, color, true))
            curve(values, color, 5f, b, hi, lo)
            top += 250f
        }
        if (hasAfr) panel(r.afr, Color.rgb(25, 135, 84), "A/F ratio (${r.afrSource})")
        if (hasBoost) panel(r.boostPsi, Color.rgb(196, 110, 0), "Boost (psi)")

        // Footer.
        val crank = if (metric) "${fmt(r.crankKw)} kW" else "${fmt(DynoCalc.hp(r.crankKw))} hp"
        val foot = "Estimated from ECU data and the car profile, not a chassis dyno. Engine estimate $crank with ${fmt(r.car.lossPercent, 0)} % drivetrain loss."
        val q = p(24f, sub)
        c.drawText(foot, (w - q.measureText(foot)) / 2, h - 34f, q)
        return bmp
    }

    // ---- compare sheet ---------------------------------------------------------------------------

    /**
     * Saved pulls on one chart, oldest first in [runs]: power red and torque blue as on the sheet, a
     * line style for each pull (the newest solid), and the average, if any, as a wide pale band.
     */
    fun compare(context: Context, runs: List<DynoRun>, average: DynoRun?, metric: Boolean): Bitmap {
        val all = runs + listOfNotNull(average)
        val w = 1800
        val rowH = 64f
        val h = (1150 + all.size * rowH + 100).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val ink = Color.rgb(24, 28, 36)
        val sub = Color.rgb(96, 104, 118)
        val grid = Color.rgb(222, 226, 233)
        val powerColor = Color.rgb(206, 32, 41)
        val torqueColor = Color.rgb(31, 98, 214)
        fun p(size: Float, color: Int = ink, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val pu = if (metric) "kW" else "whp"
        val tu = if (metric) "Nm" else "lb-ft"
        fun power(r: DynoRun) = r.kw.map { if (metric) it else DynoCalc.hp(it) }
        fun torque(r: DynoRun) = r.nm.map { if (metric) it else DynoCalc.lbft(it) }

        c.drawText("ZZUBIROMER  ROAD DYNO COMPARE", 70f, 90f, p(50f, ink, true))
        c.drawText(runs.map { it.car }.filter { it.isNotBlank() }.distinct().joinToString("  ·  ").ifBlank { "Saved pulls" }, 70f, 145f, p(34f, ink))
        c.drawText("${runs.size} pulls   ·   ${runs.map { it.correction }.distinct().joinToString(" / ")}", 70f, 192f, p(28f, sub))

        val box = RectF(150f, 290f, w - 150f, 960f)
        val xMin = floor(all.minOf { it.rpm.first() } / 500) * 500
        val xMax = ceil(all.maxOf { it.rpm.last() } / 500) * 500
        val top = all.maxOf { maxOf(power(it).filter { v -> !v.isNaN() }.maxOrNull() ?: 0.0, torque(it).filter { v -> !v.isNaN() }.maxOrNull() ?: 0.0) } * 1.1
        val yMax = listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).map { it * Math.pow(10.0, floor(Math.log10(top))) }.first { it >= top }
        fun x(rpm: Double) = (box.left + (rpm - xMin) / (xMax - xMin) * box.width()).toFloat()
        fun y(v: Double) = (box.bottom - v / yMax * box.height()).toFloat()
        val gridPaint = Paint().apply { color = grid; strokeWidth = 2f }
        val axisText = p(26f, sub)
        for (i in 0..10) {
            val v = i * yMax / 10
            c.drawLine(box.left, y(v), box.right, y(v), gridPaint)
            val s = fmt(v, 0)
            c.drawText(s, box.left - 18f - axisText.measureText(s), y(v) + 9f, axisText)
        }
        var rv = xMin
        while (rv <= xMax + 1) {
            c.drawLine(x(rv), box.top, x(rv), box.bottom, gridPaint)
            val s = fmt(rv, 0)
            c.drawText(s, x(rv) - axisText.measureText(s) / 2, box.bottom + 40f, axisText)
            rv += 500
        }
        c.drawText("Engine speed (rpm)", box.centerX() - 120f, box.bottom + 82f, p(28f, sub))
        c.save(); c.rotate(-90f, 60f, box.centerY())
        c.drawText("$pu  /  $tu", 60f - 90f, box.centerY() + 10f, p(28f, sub)); c.restore()
        watermark(context, c, RectF(box.left + 120f, box.top + 160f, box.right - 120f, box.bottom - 160f), 34)

        // The newest pull solid, older ones dashed, dotted, then dash-dot.
        val dashes = listOf(null, floatArrayOf(34f, 18f), floatArrayOf(4f, 16f), floatArrayOf(34f, 14f, 4f, 14f))
        fun stroke(color: Int, run: DynoRun): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            if (run.isAverage) { this.color = color; alpha = 70; strokeWidth = 22f }
            else {
                this.color = color; strokeWidth = 6f
                dashes[(runs.size - 1 - runs.indexOf(run)).coerceIn(0, dashes.lastIndex)]?.let { pathEffect = DashPathEffect(it, 0f) }
            }
        }
        fun curve(run: DynoRun, values: List<Double>, paint: Paint) {
            val path = Path(); var started = false
            values.forEachIndexed { i, v ->
                if (v.isNaN()) { started = false; return@forEachIndexed }
                if (!started) { path.moveTo(x(run.rpm[i]), y(v)); started = true } else path.lineTo(x(run.rpm[i]), y(v))
            }
            c.drawPath(path, paint)
        }
        for (run in listOfNotNull(average) + runs) {
            curve(run, torque(run), stroke(torqueColor, run))
            curve(run, power(run), stroke(powerColor, run))
        }
        c.drawText("Power", box.right - 220f, box.top - 22f, p(30f, powerColor, true))
        c.drawText("Torque", box.right - 110f, box.top - 22f, p(30f, torqueColor, true))

        // One row per pull: its line, its peaks, and the change from the oldest.
        val base = runs.first()
        var ly = 1150f
        val cols = floatArrayOf(70f, 270f, 760f, 1300f)
        c.drawText("Pull", cols[1], ly - 34f, p(24f, sub)); c.drawText("Peaks", cols[2], ly - 34f, p(24f, sub)); c.drawText("Against ${base.label}", cols[3], ly - 34f, p(24f, sub))
        for (run in all) {
            val sample = Path().apply { moveTo(cols[0], ly - 10f); lineTo(cols[0] + 160f, ly - 10f) }
            c.drawPath(sample, stroke(powerColor, run))
            c.drawText(run.label, cols[1], ly, p(30f, ink, true))
            val pk = power(run).filter { !it.isNaN() }.maxOrNull() ?: 0.0
            val tk = torque(run).filter { !it.isNaN() }.maxOrNull() ?: 0.0
            c.drawText("${fmt(pk)} $pu @ ${fmt(run.peakKwRpm, 0)}   ${fmt(tk, 0)} $tu @ ${fmt(run.peakNmRpm, 0)}", cols[2], ly, p(28f, ink))
            if (run === base) c.drawText("base", cols[3], ly, p(28f, sub))
            else {
                val dp = pk - (power(base).filter { !it.isNaN() }.maxOrNull() ?: 0.0)
                val dt = tk - (torque(base).filter { !it.isNaN() }.maxOrNull() ?: 0.0)
                fun signed(v: Double, d: Int) = (if (v >= 0) "+" else "") + fmt(v, d)
                val good = Color.rgb(25, 135, 84); val bad = Color.rgb(196, 40, 40)
                val a = "${signed(dp, 1)} $pu"
                c.drawText(a, cols[3], ly, p(28f, if (dp >= 0) good else bad, true))
                c.drawText("${signed(dt, 0)} $tu", cols[3] + p(28f, ink, true).measureText(a) + 40f, ly, p(28f, if (dt >= 0) good else bad, true))
            }
            ly += rowH
        }
        val foot = (if (runs.map { it.correction }.distinct().size > 1) "The pulls use different corrections, so they don't compare like with like.  " else "") +
            "Estimated from ECU data and each pull's car profile, not a chassis dyno."
        val q = p(24f, sub)
        c.drawText(foot, (w - q.measureText(foot)) / 2, h - 34f, q)
        return bmp
    }}
