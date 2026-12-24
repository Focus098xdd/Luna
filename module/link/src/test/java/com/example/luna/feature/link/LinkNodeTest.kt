package com.example.luna.feature.link

import com.example.luna.common.Peer
import java.io.File
import java.net.Socket
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two devices talking over real TLS on this computer. */
class LinkNodeTest {
    private class Device(name: String) : LinkNode.Events {
        val stored = arrayOfNulls<String>(1)
        val peers = PairingRepository(null) { stored[0] = it }
        val log = CopyOnWriteArrayList<String>()
        var time = 1_000L
        val identity = newIdentity()
        val node = LinkNode(identity, name, peers, { time }, this).apply { start(0) }
        val address get() = "127.0.0.1:${node.port}"
        override fun onLinked(peer: Peer) { log += "linked ${peer.name}" }
        override fun onUnlinked(peer: Peer) { log += "unlinked ${peer.name}" }
        override fun onHello(peer: Peer) { log += "hello ${peer.name}" }
        override fun onOfferEnded() { log += "offer ended" }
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
