package dev.zzubiromer

import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProlificSerialDriver
import dev.zzubiromer.transport.OpenPort2
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class UsbFilterTest {
    /** Android asks for USB access at every plug-in for a device that isn't in the filter. */
    @Test fun everyAdapterWeCanOpenIsInTheFilter() {
        val xml = File("src/main/res/xml/device_filter.xml").readText()
        val listed = Regex("""vendor-id="(\d+)" product-id="(\d+)"""").findAll(xml)
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toSet()
        val drivers = listOf(FtdiSerialDriver::class, ProlificSerialDriver::class, Ch34xSerialDriver::class, Cp21xxSerialDriver::class)
        val expected = drivers.flatMap { driver ->
            val byVendor = driver.java.getMethod("getSupportedDevices").invoke(null) as Map<*, *>
            byVendor.flatMap { (vendor, products) -> (products as IntArray).map { vendor as Int to it } }
        }.toSet() + (OpenPort2.VENDOR_ID to OpenPort2.PRODUCT_ID)
        assertEquals(expected, listed)
    }
}
