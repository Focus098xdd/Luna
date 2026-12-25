package com.example.luna.feature.link

import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.Timer
import java.util.TimerTask
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import kotlin.concurrent.timerTask

/** Two bare streams to another device that aren't a network socket: a Bluetooth channel. */
class RawLink(val input: InputStream, val output: OutputStream, private val whenClosed: Closeable) : Closeable {
    override fun close() = whenClosed.close()
}

/**
 * TLS over a [RawLink], so Bluetooth gets the same protection and proof of keys as the network.
 * Such streams have no timeouts: after [idleMillis] without a byte the link is closed.
 * One thread may read while another writes.
 */
internal class EngineTls(private val engine: SSLEngine, private val raw: RawLink, private val idleMillis: Long) : Closeable {
    private val received = ByteBuffer.allocate(engine.session.packetBufferSize * 2) // ready to be written to
    private var plain: ByteBuffer = ByteBuffer.allocate(engine.session.applicationBufferSize * 2).apply { limit(0) } // ready to be read
    private val packet = ByteBuffer.allocate(engine.session.packetBufferSize * 2)
    @Volatile private var lastByte = System.nanoTime()
    private val watch: TimerTask = timerTask { if (System.nanoTime() - lastByte > idleMillis * 1_000_000) close() }

    init { TIMER.schedule(watch, 1_000, 1_000) }

    fun handshake() {
        engine.beginHandshake()
        while (step()) if (engine.handshakeStatus == HandshakeStatus.NEED_UNWRAP && !unwrap()) throw EOFException()
    }

    /** Does what the handshake needs from this side; false when it needs nothing more. */
    private fun step(): Boolean {
        while (true) when (engine.handshakeStatus) {
            HandshakeStatus.NEED_TASK -> engine.delegatedTask?.run()
            HandshakeStatus.NEED_WRAP -> wrap(ByteBuffer.allocate(0))
            HandshakeStatus.NEED_UNWRAP -> return true
            else -> return false
        }
    }

    @Synchronized private fun wrap(data: ByteBuffer) {
        do {
            packet.clear()
            val result = engine.wrap(data, packet) // the packet has room for two records
            check(result.status != Status.BUFFER_OVERFLOW)
            // Android's TLS may have nothing to say here, and an empty Bluetooth packet makes the other side hang up.
            if (packet.position() > 0) raw.output.write(packet.array(), 0, packet.position())
            if (result.status == Status.CLOSED) { if (data.hasRemaining()) throw EOFException() else break }
        } while (data.hasRemaining())
        raw.output.flush()
        lastByte = System.nanoTime()
    }

    /** Reads one TLS record; false at the end. */
    private fun unwrap(): Boolean {
        plain.clear()
        while (true) {
            received.flip()
            val result = try { engine.unwrap(received, plain) } finally { received.compact() }
            when (result.status!!) {
                Status.OK -> { plain.flip(); return true }
                Status.CLOSED -> { plain.flip(); return false }
                Status.BUFFER_OVERFLOW -> plain = ByteBuffer.allocate(plain.capacity() * 2)
                Status.BUFFER_UNDERFLOW -> {
                    val count = raw.input.read(received.array(), received.position(), received.remaining())
                    if (count < 0) { plain.flip(); return false }
                    received.position(received.position() + count)
                    lastByte = System.nanoTime()
                }
            }
        }
    }

    val input = object : InputStream() {
        private val one = ByteArray(1)
        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        override fun read(to: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (!plain.hasRemaining()) {
                if (!unwrap()) return -1
                step() // TLS 1.3 sends tickets and new keys at any time
            }
            return minOf(length, plain.remaining()).also { plain.get(to, offset, it) }
        }
    }

    val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(from: ByteArray, offset: Int, length: Int) { if (length > 0) wrap(ByteBuffer.wrap(from, offset, length)) }
    }

    override fun close() {
        watch.cancel()
        runCatching { raw.close() }
    }

    private companion object { val TIMER = Timer("luna-link-idle", true) }
}
