package dev.zzubiromer

import dev.zzubiromer.core.rom.EcuFlashParser
import dev.zzubiromer.core.rom.MapUnit
import dev.zzubiromer.core.rom.RomDefinitionParser
import dev.zzubiromer.core.rom.RomImage
import dev.zzubiromer.core.rom.RomScaling
import dev.zzubiromer.core.rom.StorageType
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.TableValues
import dev.zzubiromer.core.rom.UnitChoice
import dev.zzubiromer.core.rom.axisPosition
import dev.zzubiromer.core.rom.hasUnits
import dev.zzubiromer.core.rom.inUnits
import dev.zzubiromer.ui.GraphMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class RomTest {

    private val defs = """
        <roms>
         <rom base="TESTBASE">
          <romid><xmlid>TEST1</xmlid><internalidaddress>10</internalidaddress><internalidstring>TEST1ROM</internalidstring>
           <ecuid>1234567890</ecuid><year>14</year><market>EDM</market><make>Subaru</make><model>Impreza</model></romid>
          <table name="Timing" storageaddress="100" sizex="3">
           <table type="X Axis" storageaddress="200"/>
           <table type="Y Axis" storageaddress="220"/>
          </table>
          <table name="Limit" storageaddress="300"/>
          <table name="Comp" storageaddress="310" sizey="2"/>
          <table name="Flag" storageaddress="330"/>
         </rom>
         <rom>
          <romid><xmlid>TESTBASE</xmlid></romid>
          <table type="3D" name="Timing" category="Ignition" storagetype="uint8" sizex="2" sizey="2" logparam="E53">
           <scaling units="deg" expression="(x*.3515625)-20" to_byte="(x+20)/.3515625" format="0.00"/>
           <table type="X Axis" name="Engine Load" storagetype="float" endian="little" logparam="E32"><scaling units="g/rev" expression="x" to_byte="x" format="0.00"/></table>
           <table type="Y Axis" name="Engine Speed" storagetype="float" logparam="P8"><scaling units="RPM" expression="x" to_byte="x" format="#"/></table>
           <description>Base timing</description>
          </table>
          <table type="1D" name="Limit" category="Misc" storagetype="uint16"><scaling units="rpm" expression="x/4" to_byte="x*4" format="#"/></table>
          <table type="2D" name="Comp" category="Misc" storagetype="int8"><scaling expression="x" to_byte="x" format="0"/>
           <table type="Static Y Axis" name="Gear" sizey="2"><data>1st</data><data>2nd</data></table></table>
          <table type="Switch" name="Flag" category="Misc"><state name="on" data="01 02"/><state name="off" data="00 00"/></table>
          <table type="3D" name="Unused" storageaddress="400" sizex="2" sizey="2"/>
         </rom>
        </roms>
    """.trimIndent()

    private fun image(): ByteArray {
        val b = ByteArray(0x1000)
        "TEST1ROM".forEachIndexed { i, c -> b[0x10 + i] = c.code.toByte() }
        fun float(at: Int, v: Float) { val bits = java.lang.Float.floatToIntBits(v); for (i in 0..3) b[at + i] = (bits shr (24 - 8 * i)).toByte() }
        floatArrayOf(0.25f, 0.4f, 0.55f).forEachIndexed { i, v -> float(0x200 + 4 * i, v) }
        floatArrayOf(800f, 1200f).forEachIndexed { i, v -> float(0x220 + 4 * i, v) }
        intArrayOf(114, 141, 141, 142, 159, 168).forEachIndexed { i, v -> b[0x100 + i] = v.toByte() }
        b[0x300] = 0x6D; b[0x301] = 0x60 // 28000 / 4 = 7000
        b[0x310] = -3; b[0x311] = 5
        b[0x330] = 1; b[0x331] = 2
        return b
    }

    private fun def(img: ByteArray) = RomDefinitionParser.forImage({ defs.byteInputStream() }, img)

    @Test fun definitionIsMatchedByIdAndMergedWithItsBase() {
        val d = def(image())!!
        assertEquals("TEST1", d.xmlId)
        assertEquals(listOf("TEST1", "TESTBASE"), d.chain)
        assertEquals("2014 EDM Impreza", d.car)
        // "Unused" has an address only in the base, but it's still a table.
        assertEquals(setOf("Timing", "Limit", "Comp", "Flag", "Unused"), d.tables.map { it.name }.toSet())
        val t = d.tables.first { it.name == "Timing" }
        assertEquals(TableKind.THREE_D, t.kind)
        assertEquals(3, t.sizeX) // the ROM's own sizex wins
        assertEquals(2, t.sizeY)
        assertEquals(0x100, t.address)
        assertEquals(0x200, t.x!!.address)
        assertEquals("E32", t.x!!.logParam)
        assertEquals("E53", t.logParam)
        assertEquals("Base timing", t.description)
        assertNull(def(ByteArray(0x1000)))
    }

    @Test fun valuesAxesSwitchesAndEdits() {
        val img = RomImage.load(image())
        val d = def(img.bytes)!!
        val timing = TableValues(d.tables.first { it.name == "Timing" }, img)
        assertEquals("20.08", timing.text(0, 0))
        assertEquals("29.57", timing.text(1, 0))
        assertEquals("1200", timing.axisText(timing.table.y!!, 1))
        assertEquals(0.4, timing.axisValue(timing.table.x!!, 1), 1e-6)
        assertEquals("7000", TableValues(d.tables.first { it.name == "Limit" }, img).text(0, 0))
        val comp = TableValues(d.tables.first { it.name == "Comp" }, img)
        assertEquals("-3", comp.text(0, 0))
        assertEquals("2nd", comp.axisText(comp.table.y!!, 1))
        val flag = TableValues(d.tables.first { it.name == "Flag" }, img)
        assertEquals("on", flag.switchState())

        assertFalse(img.anyChanged)
        assertTrue(timing.set(0, 0, 25.0))
        assertEquals("25.00", timing.text(0, 0)) // 128.0 exactly
        assertTrue(timing.changed(0, 0))
        assertFalse(timing.changed(1, 0))
        flag.setSwitch("off")
        assertEquals("off", flag.switchState())
        img.revert(timing.table.address, timing.table.length)
        assertEquals("20.08", timing.text(0, 0))
        // Values are kept within the storage type.
        img.writeRaw(0x500, StorageType.UINT8, 300.0)
        assertEquals(255.0, img.raw(0x500, StorageType.UINT8), 0.0)
        img.writeRaw(0x500, StorageType.INT16, -2.4)
        assertEquals(-2.0, img.raw(0x500, StorageType.INT16), 0.0)
    }

    @Test fun axisPositionInterpolatesAndHoldsAtTheEnds() {
        val rpm = doubleArrayOf(800.0, 1200.0, 1600.0)
        assertEquals(0.0, axisPosition(rpm, 500.0)!!, 0.0)
        assertEquals(0.5, axisPosition(rpm, 1000.0)!!, 1e-9)
        assertEquals(1.75, axisPosition(rpm, 1500.0)!!, 1e-9)
        assertEquals(2.0, axisPosition(rpm, 9000.0)!!, 0.0)
        assertEquals(0.5, axisPosition(doubleArrayOf(30.0, 20.0, 10.0), 25.0)!!, 1e-9)
        assertNull(axisPosition(rpm, Double.NaN))
    }

    @Test fun mapUnitsAreFoundAndRenamed() {
        fun renamed(u: String, to: MapUnit) = MapUnit.rename(u, to)
        assertEquals("°C", renamed("Degrees F", MapUnit.CELSIUS))
        assertEquals("Coolant Temp (°C)", renamed("Coolant Temp (Degrees F)", MapUnit.CELSIUS))
        assertEquals("CoolantTemp(°C)", renamed("CoolantTemp(DegreesF)", MapUnit.CELSIUS))
        assertEquals("°C", renamed("F", MapUnit.CELSIUS))
        assertEquals("Target Boost (bar relative sea level)", renamed("Target Boost (psi relative sea level)", MapUnit.BAR))
        assertEquals("kPa absolute", renamed("psi absolute", MapUnit.KPA))
        assertEquals("bar absolute", renamed("psia", MapUnit.BAR))
        assertEquals("bar/v", renamed("psia/v", MapUnit.BAR))
        assertEquals("Vehicle Speed (km/h)", renamed("Vehicle Speed (MPH)", MapUnit.KMH))
        // These only mention a unit: the number is something else.
        listOf(
            "Target Boost (psia) Compensation (%)", "Atmospheric Pressure (psi) Multiplier", "grams/psia", "psi/cycle", "Rev/Mile",
            "Base Ignition Timing (degrees BTDC)", "degrees", "degrees of correction", "g/rev", "RPM", "",
        ).forEach { assertNull(it, MapUnit.of(it)) }
    }

    @Test fun mapsInOtherUnitsShowAndStoreTheSameNumbers() {
        val f = RomScaling("Degrees F", "(x*1.8)+32", "(x-32)/1.8", "#", 1.0, 5.0)
        val c = f.inUnits(UnitChoice.METRIC)
        assertEquals("°C", c.units)
        assertEquals("176", f.format(f.toReal(80.0)))
        assertEquals("80", c.format(c.toReal(80.0)))
        assertEquals(80.0, c.toRaw(80.0), 1e-9)
        val psi = RomScaling("Boost Target (psi relative sea level)", "(x-760)*.01933677", "(x/.01933677)+760", "0.00", .01, .5)
        val bar = psi.inUnits(UnitChoice.METRIC)
        assertEquals("20.00", psi.format(20.0))
        assertEquals("1.379", bar.format(bar.toReal(psi.toRaw(20.0))))
        assertEquals(psi.toRaw(20.0), bar.toRaw(20.0 * 0.06894757), 1e-6)
        assertEquals(0.05, bar.coarse!!, 1e-12)
        assertEquals(0.001, bar.fine!!, 1e-12) // .01 psi is less than the last digit shown
        // Already in the unit, or nothing chosen: untouched.
        assertTrue(psi.inUnits(UnitChoice.IMPERIAL) === psi)
        assertTrue(psi.inUnits(UnitChoice()) === psi)
        assertEquals(UnitChoice.METRIC, UnitChoice.load(UnitChoice.METRIC.save()))
        assertEquals(UnitChoice(), UnitChoice.load(null))
    }

    /** Every temperature, pressure and speed in the user's ROM, there and back; skipped without it. */
    @Test fun az1n100mKeepsItsBytesThroughOtherUnits() {
        val rom = File("C:/Users/zaid1/Desktop/Car Stuff/2014 WRX STI VA/AZ1N100M.bin")
        assumeTrue(rom.exists())
        val bytes = rom.readBytes()
        val d = RomDefinitionParser.forImage({ File("src/main/assets/ecu_defs_combined.xml").inputStream() }, bytes)!!
        var cells = 0
        for (t in d.tables.filter { it.kind != TableKind.SWITCH && it.scaling.writable }) {
            val m = t.inUnits(UnitChoice.METRIC)
            if (m.scaling === t.scaling) continue
            val img = RomImage.load(bytes)
            val v = TableValues(m, img); val was = TableValues(t, RomImage.load(bytes))
            for (cy in 0 until t.sizeY) for (cx in 0 until (if (t.kind == TableKind.THREE_D) t.sizeX else 1)) {
                val before = was.value(cx, cy)
                if (!before.isFinite()) continue
                v.set(cx, cy, v.value(cx, cy))
                val after = TableValues(t, img).value(cx, cy)
                assertEquals("${t.name} $cx,$cy", before, after, 1e-3 + kotlin.math.abs(before) * 1e-5)
                cells++
            }
        }
        println("AZ1N100M: ${d.tables.count { it.hasUnits }} tables with units to change, $cells cells checked")
        assertTrue(cells > 0)
    }

    @Test fun graphsAreSpacedByTheirAxes() {
        assertEquals(listOf(0f, 0.25f, 1f), GraphMath.positions(doubleArrayOf(0.0, 1000.0, 4000.0), 3).toList())
        assertEquals(listOf(0f, 0.5f, 1f), GraphMath.positions(doubleArrayOf(0.0, 5.0, 5.0), 3).toList()) // not steady
        assertEquals(listOf(0f, 0.5f, 1f), GraphMath.positions(null, 3).toList())
        assertEquals(listOf(0f, 0.75f, 1f), GraphMath.positions(doubleArrayOf(40.0, 10.0, 0.0), 3).toList()) // falling
        assertEquals(listOf(10.0, 12.0, 14.0, 16.0), GraphMath.ticks(10.5, 15.2, 4))
        assertEquals("0.05", GraphMath.tickText(0.05, 0.01))
        assertEquals("1200", GraphMath.tickText(1200.0, 200.0))
        val flat = GraphMath.ticks(3.0, 3.0)
        assertTrue(flat.first() < 3.0 && flat.last() > 3.0)
        assertEquals(15f, GraphMath.between(floatArrayOf(0f, 10f, 20f), 1.5), 1e-6f)
        assertEquals(listOf(0, 2, 4), GraphMath.labelled(floatArrayOf(0f, 0.1f, 0.5f, 0.9f, 1f), 0.3f))
    }

    @Test fun intelHexRoundTrips() {
        val b = ByteArray(0x12345) { (it * 7).toByte() }
        val hex = RomImage.toIntelHex(b)
        val back = RomImage.load(hex)
        assertTrue(back.wasHex)
        assertTrue(b.contentEquals(back.bytes))
        assertTrue(hex.contentEquals(back.export()))
        assertFalse(RomImage.load(b).wasHex)
    }

    @Test fun subaruChecksumsAreCheckedAndFixed() {
        val b = ByteArray(0x80000)
        val t = b.size - 0x480
        fun put(o: Int, v: Int) { for (i in 0..3) b[o + i] = (v ushr (24 - 8 * i)).toByte() }
        put(t, 0x2000); put(t + 4, 0x7FAF7); put(t + 8, 0x5AA5A55A) // all zeros: right
        put(t + 12, 0x1000); put(t + 16, 0x10FF); put(t + 20, 0x5AA5A55A)
        put(t + 24, 0); put(t + 28, 0); put(t + 32, 0x5AA5A55A)
        val img = RomImage.load(b)
        assertEquals(0, img.checksumErrors())
        img.writeRaw(0x3000, StorageType.UINT32, 5.0)
        assertEquals(1, img.checksumErrors())
        assertEquals(1, img.fixChecksums())
        assertEquals(0, img.checksumErrors())
        assertNull(RomImage.load(ByteArray(0x1000)).checksumErrors())
    }

    @Test fun ecuFlashFilesAreMergedThroughTheirIncludes() {
        val base = """
            <rom><romid><xmlid>TBASE</xmlid></romid>
             <scaling name="Deg" units="degrees" toexpr="(x*.3515625)-20" frexpr="(x+20)/.3515625" format="%.2f" inc="0.2" storagetype="uint8" endian="big"/>
             <scaling name="g/rev" units="g/rev" toexpr="x" frexpr="x" format="%.2f" storagetype="float" endian="big"/>
             <scaling name="RPM" units="RPM" toexpr="x" frexpr="x" format="%.0f" storagetype="float" endian="big"/>
             <scaling name="Hex" units="id" toexpr="x" frexpr="x" format="%02x" storagetype="uint8"/>
             <scaling name="OnOff" storagetype="bloblist"><data name="Off" value="0000"/><data name="On" value="0102"/></scaling>
             <table name="Timing" category="Ignition" type="3D" scaling="Deg"><description>Base timing</description>
              <table name="Engine Load" type="X Axis" elements="2" scaling="g/rev"/>
              <table name="Engine Speed" type="Y Axis" elements="2" scaling="RPM"/></table>
             <table name="Id" category="Misc" type="1D" scaling="Hex"/>
             <table name="Flag" category="Misc" type="1D" scaling="OnOff"/>
             <table name="Gears" category="Misc" type="2D" scaling="Hex"><table type="Static Y Axis" elements="2"><data>1st</data><data>2nd</data></table></table>
             <table name="Template only" category="MerpMod" type="1D" scaling="Hex"/>
            </rom>
        """.trimIndent()
        val rom = """
            <rom><romid><xmlid>TEST1</xmlid><internalidaddress>10</internalidaddress><internalidstring>TEST1ROM</internalidstring><year>14</year><make>Subaru</make><model>Impreza</model></romid>
             <include>TBASE</include>
             <table name="Timing" address="100"><table name="Engine Load" address="200" elements="3"/><table name="Engine Speed" address="220"/></table>
             <table name="Id" address="310"/>
             <table name="Flag" address="330"/>
             <table name="Gears" address="310"/>
            </rom>
        """.trimIndent()
        val img = RomImage.load(image())
        assertTrue(EcuFlashParser.forImage(listOf({ rom.byteInputStream() }), img.bytes) is EcuFlashParser.Result.MissingIncludes)
        val r = EcuFlashParser.forImage(listOf({ base.byteInputStream() }, { rom.byteInputStream() }), img.bytes)
        val d = (r as EcuFlashParser.Result.Found).def
        assertEquals(listOf("TEST1", "TBASE"), d.chain)
        assertEquals(setOf("Timing", "Id", "Flag", "Gears"), d.tables.map { it.name }.toSet()) // no address, no table
        val t = TableValues(d.tables.first { it.name == "Timing" }, img)
        assertEquals(3, t.table.sizeX)
        assertEquals("P8", t.table.y!!.logParam)
        assertEquals("E32", t.table.x!!.logParam)
        assertEquals("20.08", t.text(0, 0))
        assertEquals("1200", t.axisText(t.table.y!!, 1))
        assertEquals("Base timing", t.table.description)
        assertEquals("fd", TableValues(d.tables.first { it.name == "Id" }, img).text(0, 0))
        assertEquals("On", TableValues(d.tables.first { it.name == "Flag" }, img).switchState())
        assertEquals("2nd", TableValues(d.tables.first { it.name == "Gears" }, img).let { it.axisText(it.table.y!!, 1) })
        assertTrue(EcuFlashParser.forImage(listOf({ base.byteInputStream() }), img.bytes) is EcuFlashParser.Result.NotFound)
    }

    @Test fun az1n100mFromEcuFlashMetadata() {
        val dir = File("C:/Program Files (x86)/OpenECU/EcuFlash/rommetadata/subaru")
        val rom = File("C:/Users/zaid1/Desktop/Car Stuff/2014 WRX STI VA/AZ1N100M.bin")
        assumeTrue(dir.exists() && rom.exists())
        val img = RomImage.load(rom.readBytes())
        val files = listOf(File(dir, "Impreza STi/AZ1N100M.xml"), File(dir, "Bases/32BITBASE.xml"))
        val d = (EcuFlashParser.forImage(files.map { f -> { f.inputStream() } }, img.bytes) as EcuFlashParser.Result.Found).def
        val t = TableValues(d.tables.first { it.name == "Base Timing Primary Cruise" }, img)
        assertEquals(19, t.table.sizeX)
        assertEquals(listOf("20.08", "29.57", "29.57", "27.11", "19.02"), (0..4).map { t.text(it, 0) })
        assertEquals("7600", t.axisText(t.table.y!!, 17))
        assertEquals("16.91", t.text(18, 17))
        val counts = d.tables.groupingBy { it.kind }.eachCount()
        println("EcuFlash AZ1N100M: ${d.tables.size} tables $counts, chain ${d.chain}; categories ${d.tables.map { it.category }.distinct().size}")
        // Every map's axes are readable, and the switches match a state.
        d.tables.filter { it.kind == TableKind.THREE_D }.forEach { m ->
            val v = TableValues(m, img)
            assertTrue(m.name, (0 until m.sizeY).all { !v.axisValue(m.y!!, it).isNaN() })
        }
        val unmatched = d.tables.filter { it.kind == TableKind.SWITCH && TableValues(it, img).switchState() == null }.map { it.name }
        println("switches matching no state: ${unmatched.size} ${unmatched.take(5)}")
    }

    /** The user's own ROM, checked against EcuFlash; skipped where the file isn't. */
    @Test fun az1n100mMatchesEcuFlash() {
        val rom = File("C:/Users/zaid1/Desktop/Car Stuff/2014 WRX STI VA/AZ1N100M.bin")
        assumeTrue(rom.exists())
        val img = RomImage.load(rom.readBytes())
        assertEquals(0, img.checksumErrors())
        val d = RomDefinitionParser.forImage({ File("src/main/assets/ecu_defs_combined.xml").inputStream() }, img.bytes)
        assertNotNull(d)
        assertEquals("AZ1N100M", d!!.xmlId)
        val t = TableValues(d.tables.first { it.name == "Base Timing Primary Cruise" }, img)
        assertEquals(19, t.table.sizeX)
        assertEquals(18, t.table.sizeY)
        assertEquals("0.25", t.axisText(t.table.x!!, 0))
        assertEquals("7600", t.axisText(t.table.y!!, 17))
        assertEquals(listOf("20.08", "29.57", "29.57", "27.11", "19.02"), (0..4).map { t.text(it, 0) })
        assertEquals("16.91", t.text(18, 17))
        // Change and fix: the checksums are right again afterwards.
        t.set(0, 0, 21.0)
        assertEquals(1, img.checksumErrors()?.coerceAtMost(1))
        img.fixChecksums()
        assertEquals(0, img.checksumErrors())
        val counts = d.tables.groupingBy { it.kind }.eachCount()
        println("AZ1N100M: ${d.tables.size} tables $counts, chain ${d.chain}")
        // + and − move at least one stored step: 0.2° on a 0.35° map.
        val before = t.value(1, 0)
        t.bump(1, 0, 0.2)
        assertEquals(before + 0.3515625, t.value(1, 0), 1e-9)
        t.bump(1, 0, -0.2)
        assertEquals(before, t.value(1, 0), 1e-9)
        // The user's own RomRaider definition, if it's there.
        val own = File("C:/Users/zaid1/Desktop/Car Stuff/2014 WRX STI VA/RR_AZ1N100M.xml")
        if (own.exists()) {
            val o = RomDefinitionParser.forImage({ own.inputStream() }, img.bytes)!!
            println("RR_AZ1N100M.xml: ${o.tables.size} tables, chain ${o.chain}, " +
                "${o.tables.count { it.category.contains("Merp", true) }} MerpMod")
            assertEquals("20.08", TableValues(o.tables.first { it.name == "Base Timing Primary Cruise" }, RomImage.load(rom.readBytes())).text(0, 0))
        }
    }
}
