package dev.zzubiromer.transport

import java.io.Closeable

open class LinkException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The cable itself stopped taking data (as opposed to the ECU not answering). */
class CableException(message: String) : LinkException(message)

/** A connection that carries SSM requests to the ECU and returns the ECU's response frame. */
interface EcuLink : Closeable {
    val description: String

    fun open()

    /**
     * Sends [request] and returns the ECU's response frame (K-line: 80 F0 10 ...,
     * CAN: 00 00 07 E8 ...). Throws [LinkException] on timeout.
     */
    fun exchange(request: ByteArray, timeoutMs: Long): ByteArray

    /** True if this link can do SSM continuous reads (fast poll). */
    val supportsContinuous: Boolean get() = false

    /** Sends a continuous read request; responses are then fetched with [nextFrame]. */
    fun startContinuous(request: ByteArray): Unit = throw UnsupportedOperationException("Fast poll not supported")

    /** Returns the newest response frame the ECU has streamed. Throws [LinkException] on timeout. */
    fun nextFrame(timeoutMs: Long): ByteArray = throw UnsupportedOperationException("Fast poll not supported")

    /** Stops continuous mode and clears any frames still arriving (RomRaider clearLine). */
    fun stopContinuous() {}
}

/** Raw bulk USB pipe, so the OpenPort code can be unit tested without a device. */
interface BulkIo : Closeable {
    /** What went wrong with the last failed write, for the log. */
    val diagnosis: String get() = ""

    /**
     * Tries to revive a cable that takes data but doesn't answer; a higher [step] is more
     * drastic. Returns what was done, for the log.
     */
    fun recover(step: Int): String = ""

    /** Returns bytes written, or < 0 on error. */
    fun write(data: ByteArray, timeoutMs: Int): Int

    /** Returns bytes read, 0 or < 0 on timeout. */
    fun read(buffer: ByteArray, timeoutMs: Int): Int
}
