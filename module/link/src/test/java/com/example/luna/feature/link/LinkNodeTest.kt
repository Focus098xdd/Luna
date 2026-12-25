package com.example.luna.feature.link

import com.example.luna.common.Peer
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.random.Random
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Two devices talking over real TLS on this computer. */
class LinkNodeTest {
    private class Device(name: String) : LinkNode.Events, LinkHost {
        var shared: File? = null
        var allowsScreen = false
        val stored = arrayOfNulls<String>(1)
        val peers = PairingRepository(null) { stored[0] = it }
        val log = CopyOnWriteArrayList<String>()
        var time = 1_000L
        val identity = newIdentity()
        val node = LinkNode(identity, name, peers, { time }, this, this).apply { start(0) }
        val address get() = "127.0.0.1:${node.port}"
        override fun onLinked(peer: Peer) { log += "linked ${peer.name}" }
        override fun onUnlinked(peer: Peer) { log += "unlinked ${peer.name}" }
        override fun onHello(peer: Peer) { log += "hello ${peer.name}" }
        override fun onOfferEnded() { log += "offer ended" }
        override fun onReceived(peer: Peer, file: String) { log += "received $file" }
        override fun status(): JSONObject = JSONObject().put("battery", 80)
        override fun files() = shared
        override fun shareScreen(peer: Peer, connection: LinkConnection, begin: () -> Unit): Boolean {
            if (!allowsScreen) return false
            begin()
            connection.output.write(byteArrayOf(1, 2, 3))
            log += "touch ${connection.input.readMessage()}"
            return true
        }
    }

    private val phone = Device("Phone")
    private val tablet = Device("Tablet")

    @After fun stop() { phone.node.stop(); tablet.node.stop() }

    private fun link() = assertEquals(LinkResult.OK, tablet.node.pair(phone.node.offer().code, listOf(phone.address)))

    @Test fun `the right code links both devices`() {
        link()
        assertEquals(listOf("Tablet"), phone.peers.all().map { it.name })
        assertEquals(phone.identity.id, tablet.peers.all().single().id)
        assertEquals(listOf("offer ended", "linked Tablet"), phone.log.toList())
        // Both ways, also after a restart.
        assertEquals(LinkResult.OK, tablet.node.hello(PairingRepository(tablet.stored[0]) {}.all().single()))
        assertEquals(LinkResult.OK, phone.node.ping(phone.peers.all().single()))
        assertTrue("hello Tablet" in phone.log)
    }

    @Test fun `a wrong code links nothing and five end the offer`() {
        val offer = phone.node.offer()
        val wrong = if (offer.code == "22222222") "33333333" else "22222222"
        repeat(5) { assertEquals(LinkResult.WRONG_CODE, tablet.node.pair(wrong, listOf(phone.address))) }
        assertEquals(LinkResult.NO_CODE, tablet.node.pair(offer.code, listOf(phone.address)))
        assertTrue(phone.peers.all().isEmpty() && tablet.peers.all().isEmpty())
    }

    @Test fun `a code works once and expires`() {
        val used = phone.node.offer()
        assertEquals(LinkResult.OK, tablet.node.pair(used.code, listOf(phone.address)))
        assertEquals(LinkResult.NO_CODE, tablet.node.pair(used.code, listOf(phone.address)))
        val old = phone.node.offer()
        phone.time += LinkNode.OFFER_MILLIS
        assertEquals(LinkResult.NO_CODE, tablet.node.pair(old.code, listOf(phone.address)))
    }

    @Test fun `strangers get nothing`() {
        link()
        val stranger = Device("Stranger")
        val phoneSeen = Peer(phone.identity.id, "Phone", phone.address, 0)
        assertEquals(LinkResult.UNLINKED, stranger.node.hello(phoneSeen))
        // Someone else at a linked device's address isn't that device.
        assertEquals(LinkResult.UNREACHABLE, tablet.node.hello(phoneSeen.copy(address = stranger.address)))
        // The address it was really found at is tried as well, and remembered.
        assertEquals(LinkResult.OK, tablet.node.ping(phoneSeen.copy(address = stranger.address), foundAt = phone.address))
        assertTrue(stranger.log.isEmpty() && phone.log.none { "hello" in it })
        // Not TLS at all: dropped, and the server goes on.
        Socket("127.0.0.1", phone.node.port).use { it.getOutputStream().write("hello\n\n".toByteArray()) }
        assertEquals(LinkResult.OK, tablet.node.ping(tablet.peers.all().single()))
        stranger.node.stop()
    }

    /** Pipes in place of the radio, and an address nobody answers at. */
    private fun onlyBluetooth(): Peer {
        tablet.node.bluetooth = {
            val toPhone = PipedInputStream(1 shl 16)
            val toTablet = PipedInputStream(1 shl 16)
            val fromTablet = PipedOutputStream(toPhone)
            val fromPhone = PipedOutputStream(toTablet)
            val close = Closeable { listOf(toPhone, toTablet, fromTablet, fromPhone).forEach { it.close() } }
            thread { phone.node.serve(RawLink(toPhone, fromPhone, close)) }
            RawLink(toTablet, fromTablet, close)
        }
        return tablet.peers.all().single().copy(address = "127.0.0.1:1")
    }

    @Test fun `status over the network and over Bluetooth`() {
        link()
        val seen = ArrayList<String>()
        val read = { status: JSONObject, bluetooth: Boolean -> seen += "${status.getInt("battery")} $bluetooth" }
        assertEquals(LinkResult.OK, tablet.node.status(tablet.peers.all().single(), read = read))
        val away = onlyBluetooth()
        assertEquals(LinkResult.OK, tablet.node.status(away, read = read))
        assertEquals(listOf("80 false", "80 true"), seen)
        assertEquals("the network address is kept", phone.address, tablet.peers.all().single().address)
        // The phone forgets the tablet: Bluetooth doesn't get around that.
        phone.peers.remove(tablet.identity.id)
        assertEquals(LinkResult.UNLINKED, tablet.node.status(away, read = read))
    }

    @Test fun `files are shared only when allowed and only below the root`() {
        link()
        val peer = tablet.peers.all().single()
        val root = Files.createTempDirectory("luna").toFile()
        try {
            val shared = File(root, "shared").apply { mkdir() }
            File(root, "secret.txt").writeText("no")
            File(shared, "Download").mkdir()
            val big = Random(1).nextBytes(300_000)
            File(shared, "big.bin").writeBytes(big)
            Files.createSymbolicLink(File(shared, "way-out").toPath(), root.toPath())
            assertEquals(LinkResult.REFUSED, tablet.node.list(peer, "") {})

            phone.shared = shared
            var names = emptyList<String>()
            assertEquals(LinkResult.OK, tablet.node.list(peer, "") { list -> names = list.map { it.name } })
            assertEquals(listOf("Download", "way-out", "big.bin"), names)
            for (path in listOf("../secret.txt", "way-out/secret.txt", "Download/../../secret.txt", "missing", "Download")) {
                val got = ByteArrayOutputStream()
                assertEquals(path, LinkResult.FAILED, tablet.node.get(peer, path, got) { _, _ -> })
                assertEquals(0, got.size())
            }
            assertEquals(LinkResult.FAILED, tablet.node.list(peer, "..") {})
            // Both ways, over the network and over Bluetooth. A second file never replaces the first.
            for (from in listOf(peer, onlyBluetooth())) {
                val got = ByteArrayOutputStream()
                assertEquals(LinkResult.OK, tablet.node.get(from, "big.bin", got) { _, _ -> })
                assertArrayEquals(big, got.toByteArray())
                assertEquals(LinkResult.OK, tablet.node.put(from, "Download", "../a.bin", big.size.toLong(), big.inputStream()) { _, _ -> })
            }
            // Fewer bytes than promised: nothing is left behind.
            assertEquals(LinkResult.FAILED, tablet.node.put(peer, "Download", "cut.bin", 10, ByteArray(3).inputStream()) { _, _ -> })
            waitFor { File(shared, "Download").list()!!.size == 2 }
            assertEquals(setOf("a.bin", "a (1).bin"), File(shared, "Download").list()!!.toSet())
            assertArrayEquals(big, File(shared, "Download/a (1).bin").readBytes())
            assertFalse(File(shared, "a.bin").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `the screen needs a yes and the network`() {
        link()
        val peer = tablet.peers.all().single()
        val got = ByteArray(3)
        val use = { connection: LinkConnection -> DataInputStream(connection.input).readFully(got); connection.send(JSONObject().put("x", 1)) }
        assertEquals(LinkResult.REFUSED, tablet.node.screen(peer, use))
        phone.allowsScreen = true
        assertEquals(LinkResult.OK, tablet.node.screen(peer, use))
        assertArrayEquals(byteArrayOf(1, 2, 3), got)
        waitFor { "touch {\"x\":1}" in phone.log }
        assertEquals(LinkResult.NEEDS_NETWORK, tablet.node.screen(onlyBluetooth(), use))
    }

    private fun waitFor(done: () -> Boolean) {
        repeat(100) { if (done()) return; Thread.sleep(30) }
        fail("took too long")
    }

    @Test fun `unlinking reaches the other device`() {
        link()
        tablet.node.unlink(tablet.peers.all().single())
        assertTrue(phone.peers.all().isEmpty() && tablet.peers.all().isEmpty())
        assertTrue("unlinked Tablet" in phone.log)
    }

    @Test fun `proofs fit only these two devices`() {
        val proof = PairingProof("ABCDEFGH", "server", "client", "n")
        assertNotEquals(proof.ofClient, proof.ofServer)
        assertNotEquals(proof.ofClient, PairingProof("ABCDEFGH", "other", "client", "n").ofClient)
        assertNotEquals(proof.ofServer, PairingProof("ABCDEFGH", "server", "other", "n").ofServer)
    }

    @Test fun `codes and QR texts`() {
        val code = LinkCode.create()
        assertEquals(code, LinkCode.parse(" ${LinkCode.forDisplay(code).lowercase()} "))
        assertNull(LinkCode.parse("ABCD"))
        assertNull(LinkCode.parse("ABCD0000"))

        val invite = LinkInvite(code, "My: phone", listOf("192.168.1.5", "10.0.0.2"), 48621)
        assertEquals(invite, LinkInvite.parse(invite.toString()))

        // The drawn QR code, seen by a camera whose rows are longer than its picture.
        val qr = QrCodes.create(invite.toString())
        val width = qr.width * 4
        val picture = ByteArray((width + 13) * width) { i -> val x = i % (width + 13); if (x < width && qr[x / 4, i / (width + 13) / 4]) 20 else -30 }
        assertEquals(invite.toString(), QrCodes.read(picture, width + 13, width, width))
        assertNull(LinkInvite.parse("https://example.com"))
        assertNull(LinkInvite.parse(LinkInvite(code, "x", listOf("8.8.8.8", "example.com", "10.0.0.999"), 48621).toString()))
    }

    @Test fun `gestures keep their ends and stay on the screen`() {
        val long = FloatArray(2_000) { it / 2_000f }
        val sent = RemoteStroke.write(List(10) { RemoteStroke(5, 300, long) })
        assertTrue(sent.toString().length < 8192)
        val read = RemoteStroke.read(sent)!!
        assertEquals(10, read.size)
        assertEquals(long[1_998], read[0].points[read[0].points.size - 2], 0.001f)
        val wild = RemoteStroke.read(JSONObject("""{"strokes":[{"ms":-5,"start":-1,"points":[-5,99999,3]},{"points":[]}]}"""))!!.single()
        assertArrayEquals(floatArrayOf(0f, 1f), wild.points, 0f)
        assertEquals(1L, wild.durationMillis)
        assertNull(RemoteStroke.read(JSONObject("{}")))
    }

    @Test fun `Bluetooth names change every hour`() {
        assertArrayEquals(bluetoothTag("a", 0), bluetoothTag("a", HOUR - 1))
        assertFalse(bluetoothTag("a", 0).contentEquals(bluetoothTag("a", HOUR)))
        assertFalse(bluetoothTag("a", 0).contentEquals(bluetoothTag("b", 0)))
    }

    private companion object {
        /** Android's key store makes these on a device. */
        fun newIdentity(): LinkIdentity {
            val file = File.createTempFile("luna", ".p12").apply { delete() }
            try {
                val made = ProcessBuilder("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "luna", "-keyalg", "EC",
                    "-groupname", "secp256r1", "-dname", "CN=Luna", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "secret")
                    .redirectErrorStream(true).start()
                val output = made.inputStream.bufferedReader().readText()
                check(made.waitFor() == 0) { output }
                val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "secret".toCharArray()) } }
                return LinkIdentity(store.getKey("luna", "secret".toCharArray()) as PrivateKey, store.getCertificate("luna") as X509Certificate)
            } finally {
                file.delete()
            }
        }
    }
}
