package dev.zzubiromer

import dev.zzubiromer.logger.CarProfile
import dev.zzubiromer.logger.DragTimer
import dev.zzubiromer.logger.DynoCalc
import dev.zzubiromer.logger.DynoPull
import dev.zzubiromer.logger.DynoSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sqrt

class PerformanceTest {
    /** Steady 5 m/s² from rest, read like the ECU: whole km/h, 60 samples a second. */
    private fun steadyRun(timer: DragTimer, rate: Double = 60.0, a: Double = 5.0, phase: Double = 0.4) {
        var t = 0.0
        repeat(30) { timer.feed(t, 0.0); t += 1 / rate } // standing still
        val launch = t - phase / rate
        while (timer.phase != DragTimer.Phase.DONE && t < 40) {
            val v = maxOf(0.0, (t - launch) * a) * 3.6
            timer.feed(t, floor(v))
            t += 1 / rate
        }
    }

    @Test fun timesASteadyRun() {
        val timer = DragTimer()
        steadyRun(timer)
        val r = timer.result!!
        assertTrue(r.complete)
        assertEquals(100 / 3.6 / 5, r.mark("0-100 km/h")!!.seconds, 0.06)
        assertEquals(60 * 1.609344 / 3.6 / 5, r.mark("0-60 mph")!!.seconds, 0.06)
        // With a one-foot rollout, as at a strip.
        val et = sqrt(2 * (402.336 + 0.3048) / 5) - sqrt(2 * 0.3048 / 5)
        assertEquals(et, r.mark("1/4 mile")!!.seconds, 0.05)
        val trap = (sqrt(2 * (402.336 + 0.3048) / 5) - sqrt(2 * (402.336 + 0.3048 - 20.1168) / 5)).let { 20.1168 / it * 3.6 }
        assertEquals(trap, r.mark("1/4 mile")!!.trapKmh!!, 1.0)
        assertEquals(listOf("0-60 mph", "0-100 km/h", "60 ft", "330 ft", "1/8 mile", "1000 ft", "1/4 mile"), r.marks.map { it.label })
    }

    @Test fun withoutRolloutTheQuarterTakesLonger() {
        val timer = DragTimer(rolloutM = 0.0)
        steadyRun(timer)
        assertEquals(sqrt(2 * 402.336 / 5), timer.result!!.mark("1/4 mile")!!.seconds, 0.05)
    }

    @Test fun mustStopFirstAndEndsWhenLifting() {
        val timer = DragTimer()
        timer.feed(0.0, 30.0)
        assertEquals(DragTimer.Phase.STOP_FIRST, timer.phase)
        timer.feed(0.1, 0.0)
        assertEquals(DragTimer.Phase.READY, timer.phase)
        var t = 0.1
        for (v in listOf(5, 20, 40, 60, 70, 75, 70, 66)) { t += 0.5; timer.feed(t, v.toDouble()) }
        val r = timer.result!!
        assertFalse(r.complete)
        assertEquals(75.0, r.peakKmh, 0.01)
        assertNull(r.mark("0-100 km/h"))
        assertNotNull(r.mark("60 ft"))
    }

    @Test fun speedCorrectionScalesSpeeds() {
        val timer = DragTimer(speedFactor = 1.02)
        steadyRun(timer)
        assertEquals(100 / 3.6 / 5 / 1.02, timer.result!!.mark("0-100 km/h")!!.seconds, 0.06)
    }

    @Test fun tyresAndGears() {
        assertEquals((18 * 25.4 / 2 + 245 * 0.40) / 1000 * 0.97, CarProfile.tyreRadius("245/40R18")!!, 1e-9)
        assertNotNull(CarProfile.tyreRadius("245/40 ZR 18"))
        assertNull(CarProfile.tyreRadius("big ones"))
        val car = CarProfile.STI
        assertTrue(car.problems().toString(), car.problems().isEmpty())
        assertEquals(car, CarProfile.decode(car.name, car.encode()))
        // 3rd gear: about 32 rpm per km/h on an STI.
        assertEquals(1.761 * 3.9 * 60 / (2 * PI * car.radius()!! * 3.6), car.rpmPerKmh(3)!!, 1e-9)
        assertTrue(car.copy(massKg = 50.0, tyre = "x").problems().size == 2)
    }

    /** A car with a known, steady 150 kW at the wheels, pulling in 3rd as the ECU would report it. */
    private fun simulatedPull(car: CarProfile, kw: Double = 150.0, gear: Int = 3, rate: Double = 70.0): List<DynoSample> {
        val ratio = car.gears[gear - 1] * car.finalDrive
        val r = car.radius()!!
        val mEff = car.massKg * (1.04 + 0.0025 * ratio * ratio)
        val rho = 101.3 * 1000 / (287.05 * (25 + 273.15))
        var rpm = 2500.0
        var t = 0.0
        val out = ArrayList<DynoSample>()
        val dt = 1 / rate
        while (rpm < 6800) {
            val v = rpm * 2 * PI * r / (60 * ratio)
            val force = kw * 1000 / v - 0.5 * rho * car.cd * car.areaM2 * v * v - car.rollingResistance * car.massKg * 9.80665
            val a = force / mEff
            out += DynoSample(t, Math.round(rpm * 4) / 4.0, floor(v * 3.6), 100.0, 25.0, 101.3, 11.5, 15.0)
            rpm += a * dt * 60 * ratio / (2 * PI * r)
            t += dt
        }
        return out
    }

    @Test fun dynoFindsTheKnownPower() {
        val car = CarProfile.STI
        val samples = simulatedPull(car)
        val pull = DynoPull()
        pull.feed(DynoSample(-0.1, 2400.0, 70.0, 40.0)) // not yet full throttle
        samples.forEach { pull.feed(it) }
        pull.feed(DynoSample(99.0, 6700.0, 200.0, 10.0)) // lifted
        pull.feed(DynoSample(99.1, 6700.0, 200.0, 5.0))
        assertEquals(DynoPull.Phase.DONE, pull.phase)
        assertTrue(pull.endReason, pull.endReason.startsWith("throttle dropped"))
        val r = DynoCalc.compute(pull.samples, car, null, sae = false).getOrThrow()
        assertEquals(3, r.gear)
        assertTrue("${r.kw}", r.kw.all { it in 145.0..155.0 })
        assertEquals(150.0, r.peakKw, 3.0)
        // Torque at the engine: power / engine speed.
        val i = r.rpm.indexOfFirst { it > 4000 }
        assertEquals(r.kw[i] * 1000 / (r.rpm[i] * 2 * PI / 60), r.nm[i], 0.01)
        assertEquals(11.5, r.afr[i], 0.01)
        assertEquals(150.0 / 0.8, r.crankKw, 4.0)
    }

    @Test fun dynoNamesWhereItsAfrCameFrom() {
        val car = CarProfile.STI
        val samples = simulatedPull(car)
        val ecu = DynoCalc.compute(samples, car, 3, sae = false).getOrThrow()
        assertEquals("front sensor", ecu.afrSource)
        val wb = DynoCalc.compute(samples, car, 3, sae = false, afrSource = "Innovate Wideband AFR").getOrThrow()
        assertEquals("Innovate Wideband AFR", wb.afrSource)
        assertTrue(dev.zzubiromer.ui.PerfCsv.dyno(wb).contains("lb-ft,AFR (Innovate Wideband AFR),Boost psi"))
    }

    @Test fun widebandPluginsAreOfferedForTheDynoInGasolineAfr() {
        val wb = dev.zzubiromer.ui.PerfController.widebands()
        val innovate = wb.first { it.id == "X_INNOVATE_AFR" }
        assertEquals("AFR Gasoline", innovate.conversions[dev.zzubiromer.ui.PerfController.afrUnit(innovate)].units)
        // A lambda-first device (TXS Tuner Pro) is still read in AFR.
        val txs = wb.first { it.id == "X_TXST_PRO_AFR" }
        assertEquals("AFR Gasoline", txs.conversions[dev.zzubiromer.ui.PerfController.afrUnit(txs)].units)
        // Sensors that aren't mixture readings aren't offered.
        assertTrue(wb.none { s -> s.conversions.none { it.units.startsWith("AFR") } })
    }

    @Test fun oneOddReadingDoesNotEndAPull() {
        val pull = DynoPull()
        pull.feed(DynoSample(0.0, 2500.0, 70.0, 100.0))
        pull.feed(DynoSample(0.1, 2600.0, 72.0, 100.0))
        pull.feed(DynoSample(0.2, 2000.0, 72.0, 40.0)) // a glitch
        pull.feed(DynoSample(0.3, 2700.0, 75.0, 100.0))
        assertEquals(DynoPull.Phase.PULLING, pull.phase)
        assertEquals(3, pull.samples.size) // the glitch isn't kept
        pull.feed(DynoSample(0.4, 2300.0, 75.0, 100.0)) // clutch in
        pull.feed(DynoSample(0.5, 2100.0, 75.0, 100.0))
        assertEquals(DynoPull.Phase.DONE, pull.phase)
        assertTrue(pull.endReason, pull.endReason.startsWith("rpm dropped from 2700"))
    }

    @Test fun timeOnTheLimiterIsLeftOut() {
        val car = CarProfile.STI
        val s = simulatedPull(car)
        val last = s.last()
        val held = s + (1..40).map { last.copy(seconds = last.seconds + it * 0.02, rpm = last.rpm - (it % 2) * 30) }
        val r = DynoCalc.compute(held, car, 3, false).getOrThrow()
        assertTrue("${r.kw}", r.kw.all { it in 145.0..155.0 })
        assertEquals(held.size, r.samples.size) // all readings are still kept for the CSV
    }

    @Test fun dynoRefusesBadPulls() {
        val car = CarProfile.STI
        assertTrue(DynoCalc.compute(simulatedPull(car).take(10), car, 3, false).isFailure)
        val noSpeed = simulatedPull(car).map { it.copy(kmh = Double.NaN) }
        assertTrue(DynoCalc.compute(noSpeed, car, null, false).exceptionOrNull()!!.message!!.contains("Choose the gear"))
        assertTrue(DynoCalc.compute(noSpeed, car, 3, false).isSuccess)
    }

    @Test fun saeCorrectionRaisesPowerOnAHotDay() {
        val car = CarProfile.STI
        val s = simulatedPull(car).map { it.copy(iatC = 35.0, atmKpa = 95.0) }
        val raw = DynoCalc.compute(s, car, 3, false).getOrThrow()
        val sae = DynoCalc.compute(s, car, 3, true).getOrThrow()
        assertTrue(sae.correction > 1.0)
        assertEquals(raw.peakKw * sae.correction, sae.peakKw, 1.5)
    }
}

class PerfCsvTest {
    /** The seconds table names its A/F source, as the per-rpm table does (the user couldn't tell it was the plugin's). */
    @Test fun readingsNameTheirAfrSource() {
        val s = listOf(dev.zzubiromer.logger.DynoSample(1.0, 3000.0, 50.0, 100.0, afr = 12.5))
        val csv = dev.zzubiromer.ui.PerfCsv.readings(s, pedal = true, afrSource = "Innovate Wideband AFR")
        org.junit.Assert.assertTrue(csv, csv.contains("Air kPa,AFR (Innovate Wideband AFR),Boost psi"))
        org.junit.Assert.assertTrue(dev.zzubiromer.ui.PerfCsv.readings(s, pedal = true).contains("AFR (" + dev.zzubiromer.logger.DynoResult.FRONT_SENSOR + ")"))
    }
}
