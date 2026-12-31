package dev.zzubiromer.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Android USB host implementation of [BulkIo] for the OpenPort 2.0. */
class UsbBulkIo private constructor(
    private val usb: UsbManager,
    private val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val intf: UsbInterface,
    private val epIn: UsbEndpoint,
    private val epOut: UsbEndpoint,
) : BulkIo {

    override fun write(data: ByteArray, timeoutMs: Int): Int {
        var off = 0
        while (off < data.size) {
            val t = System.nanoTime()
            var n = connection.bulkTransfer(epOut, data, off, data.size - off, timeoutMs)
            if (n < 0) {
                val ms = (System.nanoTime() - t) / 1_000_000
                // An instant failure (not a timeout) usually means a stalled endpoint: clear it and
                // try once more. After a timeout some bytes may have gone, so don't resend.
                val stalled = ms < timeoutMs / 2
                val cleared = stalled && clearHalt(epOut)
                if (cleared) n = connection.bulkTransfer(epOut, data, off, data.size - off, timeoutMs)
                diagnosis = if (stalled) "failed after $ms ms, " + (if (cleared) "stall cleared, retry " + (if (n > 0) "worked" else "failed") else "cable not responding")
                else "timed out after $ms ms"
                diagnosis += if (runCatching { device.deviceName in usb.deviceList }.getOrDefault(true)) ", still plugged in"
                else ", the phone no longer sees the cable"
            }
            if (n <= 0) return if (off > 0) off else n
            off += n
        }
        return off
    }

    /** USB CLEAR_FEATURE(ENDPOINT_HALT). */
    private fun clearHalt(ep: UsbEndpoint): Boolean =
        connection.controlTransfer(0x02, 0x01, 0, ep.address, null, 0, 300) >= 0

    /**
     * Step 1 restarts the USB interface, step 2 the whole USB configuration. Both put the
     * phone and the cable back in step with each other (unlike a bare CLEAR_FEATURE, which
     * only resets the cable's side).
     */
    override fun recover(step: Int): String = runCatching {
        if (step == 1) {
            "interface restart " + if (connection.setInterface(intf)) "ok" else "failed"
        } else {
            // Nothing may hold an interface while the configuration is set, not even a driver.
            val all = (0 until device.interfaceCount).map { device.getInterface(it) }
            all.forEach { connection.claimInterface(it, true) }
            all.forEach { connection.releaseInterface(it) }
            val ok = connection.setConfiguration(device.getConfiguration(0))
            val claimed = connection.claimInterface(intf, true)
            "USB restart " + (if (ok) "ok" else "failed") + if (claimed) "" else ", interface lost"
        }
    }.getOrElse { "recovery failed: ${it.message}" }

    @Volatile override var diagnosis: String = ""
        private set

    override fun read(buffer: ByteArray, timeoutMs: Int): Int =
        connection.bulkTransfer(epIn, buffer, buffer.size, timeoutMs)

    override fun close() {
        runCatching { connection.releaseInterface(intf) }
        connection.close()
    }

    companion object {
        fun findOpenPort(usb: UsbManager): UsbDevice? = usb.deviceList.values.firstOrNull {
            it.vendorId == OpenPort2.VENDOR_ID && it.productId == OpenPort2.PRODUCT_ID
        }

        /** Same endpoint search as the Linux J2534 library: the interface with 2 bulk endpoints. */
        fun open(usb: UsbManager, device: UsbDevice): UsbBulkIo {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.endpointCount != 2) continue
                var epIn: UsbEndpoint? = null
                var epOut: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                    if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep else epOut = ep
                }
                if (epIn == null || epOut == null) continue
                val conn = usb.openDevice(device) ?: throw LinkException("Could not open the OpenPort USB device")
                if (!conn.claimInterface(intf, true)) {
                    conn.close()
                    throw LinkException("Could not claim the OpenPort USB interface")
                }
                return UsbBulkIo(usb, device, conn, intf, epIn, epOut)
            }
            throw LinkException("OpenPort USB interface with bulk endpoints not found")
        }

        private const val ACTION_USB_PERMISSION = "dev.zzubiromer.USB_PERMISSION"

        /** How many of Android's USB questions are waiting for an answer. They only show on the phone's own screen. */
        val asking = MutableStateFlow(0)

        /** Asks the user for access to [device]; returns true if granted. */
        suspend fun requestPermission(context: Context, usb: UsbManager, device: UsbDevice): Boolean {
            if (usb.hasPermission(device)) return true
            asking.update { it + 1 }
            try { return suspendCancellableCoroutine { cont ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) {
                        if (intent.action != ACTION_USB_PERMISSION) return
                        runCatching { context.unregisterReceiver(this) }
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        if (cont.isActive) cont.resume(granted || usb.hasPermission(device))
                    }
                }
                ContextCompat.registerReceiver(
                    context, receiver, IntentFilter(ACTION_USB_PERMISSION),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
                // Explicit intent + FLAG_MUTABLE: the system adds the result extras.
                val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
                val pi = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_MUTABLE)
                usb.requestPermission(device, pi)
            } } finally { asking.update { it - 1 } }
        }
    }
}
