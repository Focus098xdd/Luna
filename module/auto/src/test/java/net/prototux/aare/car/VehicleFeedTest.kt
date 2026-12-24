package net.prototux.aare.car

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleFeedTest {
    private fun state(json: String, from: CarData.State = CarData.State()) = from.withFeed(JSONObject(json), 5)

    @Test fun readsValuesInPlainUnits() {
        val s = state("""{"speed_kmh":36,"gear":"R","fuel_percent":81,"turn":"left","tires_kpa":[230,231.5],"battery_v":12.6,"trouble_codes":["P0300","junk"]}""")
        assertTrue(s.connected)
        assertEquals(10f, s.speed!!.value.metersPerSecond, 0.001f)
        assertEquals("reverse", s.gearName)
        assertEquals(81, s.fuel!!.value.levelPercent)
        assertEquals(CarData.Turn.LEFT, s.lights!!.value.turn)
        assertEquals(listOf(230f, 231.5f), s.tirePressuresKpa!!.value)
        assertEquals(listOf("P0300"), s.troubleCodes!!.value)
        assertEquals(5L, s.batteryVolts!!.atMillis)
    }

    @Test fun aPartialMessageKeepsTheRest() {
        val s = state("""{"range_km":300}""", state("""{"fuel_percent":81,"rpm":900}"""))
        assertEquals(CarData.Fuel(81, 300, null), s.fuel!!.value)
        assertEquals(900f, s.rpm!!.value, 0f)
    }

    @Test fun nonsenseChangesNothing() {
        val before = state("""{"speed_kmh":50}""")
        assertEquals(before, state("""{"speed_kmh":9999,"rpm":"fast","gear":"X","tires_kpa":["a"],"parking_brake":1,"unknown":true}""", before))
    }

    @Test fun theCarsOwnValueWinsOverTheFeed() {
        val merged = state("""{"rpm":1000}""").orElse(state("""{"rpm":2000,"speed_kmh":36}"""))
        assertEquals(1000f, merged.rpm!!.value, 0f)
        assertEquals(10f, merged.speed!!.value.metersPerSecond, 0.001f)
    }

    /** Runs a sender against [serveFeed]; returns the reply to its proof, its accepted name and the values received. */
    private fun talk(senderCode: String, vararg lines: String): Triple<JSONObject, String?, List<JSONObject>> {
        val toServer = PipedOutputStream(); val serverIn = PipedInputStream(toServer, 64 * 1024)
        val toSender = PipedOutputStream(); val senderIn = PipedInputStream(toSender).bufferedReader()
        var peer: String? = null
        val values = ArrayList<JSONObject>()
        val server = thread { runCatching { serveFeed(serverIn, toSender, "RIGHTCODE", { peer = it }) { values += it } } }
        val nonce = JSONObject(senderIn.readLine()).getString("nonce")
        toServer.write("""{"auth":"${feedProof(senderCode, nonce)}","name":"Box"}""".toByteArray() + '\n'.code.toByte())
        lines.forEach { toServer.write("$it\n".toByteArray()) }
        toServer.close()
        val reply = JSONObject(senderIn.readLine())
        server.join(5000)
        return Triple(reply, peer, values)
    }

    @Test fun aSenderWithTheCodeIsHeard() {
        val (reply, peer, values) = talk("RIGHTCODE", """{"rpm":900}""", "{}")
        assertTrue(reply.getBoolean("ok"))
        assertEquals("Box", peer)
        assertEquals(2, values.size)
    }

    @Test fun aSenderWithoutTheCodeIsNot() {
        val (reply, peer, values) = talk("WRONG", """{"rpm":900}""")
        assertFalse(reply.getBoolean("ok"))
        assertNull(peer)
        assertTrue(values.isEmpty())
    }

    @Test fun aBrokenOrEndlessLineEndsTheConnection() {
        assertEquals(1, talk("RIGHTCODE", """{"rpm":900}""", "not json", """{"rpm":901}""").third.size)
        assertEquals(0, talk("RIGHTCODE", "{" + " ".repeat(9000) + "}").third.size)
    }

    @Test fun onlyLocalAddressesMayConnect() {
        listOf("127.0.0.1", "192.168.1.5", "10.0.0.2", "fe80::1", "fd00::1").forEach { assertTrue(it, isLocal(InetAddress.getByName(it))) }
        listOf("8.8.8.8", "2001:4860:4860::8888").forEach { assertFalse(it, isLocal(InetAddress.getByName(it))) }
    }
}
