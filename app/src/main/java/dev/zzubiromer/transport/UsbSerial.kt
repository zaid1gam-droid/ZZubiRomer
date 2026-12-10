package dev.zzubiromer.transport

import android.content.Context
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.Closeable

/** An open serial line to an external sensor. */
interface SerialIo : Closeable {
    /** Reads what has come, waiting up to [timeoutMs]. Returns the count (0 if nothing came). */
    fun read(buf: ByteArray, timeoutMs: Int): Int
    fun write(bytes: ByteArray)
}

/** A USB-to-serial adapter that is plugged in (Prolific, FTDI, CH340, CP210x or CDC). */
class SerialAdapter(
    /** Stays the same while it's plugged in. */
    val key: String,
    val label: String,
    val open: suspend (baud: Int) -> SerialIo,
)

object UsbSerial {

    /** Every USB-to-serial adapter plugged in, not counting the OpenPort. */
    fun adapters(context: Context): List<SerialAdapter> {
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        return UsbSerialProber.getDefaultProber().findAllDrivers(usb)
            .filterNot { it.device.vendorId == OpenPort2.VENDOR_ID && it.device.productId == OpenPort2.PRODUCT_ID }
            .map { driver ->
                val d = driver.device
                val chip = driver.javaClass.simpleName.removeSuffix("SerialDriver").ifBlank { "USB serial" }
                val label = listOfNotNull(d.manufacturerNameOrNull(), d.productNameOrNull()).joinToString(" ").ifBlank { "$chip adapter" }
                SerialAdapter(d.deviceName, "$label ($chip)") { baud ->
                    if (!UsbBulkIo.requestPermission(context, usb, d)) throw IllegalStateException("USB permission denied")
                    val conn = usb.openDevice(d) ?: throw IllegalStateException("Couldn't open the adapter")
                    val port = driver.ports.first()
                    try {
                        port.open(conn)
                        port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                    } catch (e: Exception) {
                        runCatching { port.close() }
                        throw e
                    }
                    object : SerialIo {
                        override fun read(buf: ByteArray, timeoutMs: Int): Int = port.read(buf, timeoutMs).coerceAtLeast(0)
                        override fun write(bytes: ByteArray) = port.write(bytes, 500)
                        override fun close() { runCatching { port.close() } }
                    }
                }
            }
    }

    // Reading these can throw on some phones if permission hasn't been given yet.
    private fun android.hardware.usb.UsbDevice.manufacturerNameOrNull() = runCatching { manufacturerName }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    private fun android.hardware.usb.UsbDevice.productNameOrNull() = runCatching { productName }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
