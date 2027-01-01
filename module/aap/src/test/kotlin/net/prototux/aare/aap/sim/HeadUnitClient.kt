package net.prototux.aare.aap.sim

import net.prototux.aare.aap.SocketTransport
import net.prototux.aare.aap.cert.SelfSignedCertificate
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.net.Socket
import java.security.KeyPair
import java.security.cert.X509Certificate

/**
 * Desktop head unit: connects to a phone running AARE's head-unit server (through
 * `adb forward tcp:5277 localabstract:aare_hu`), records the projection and can tap the screen.
 *
 *   ./gradlew :aap:runHeadUnit --args="out.h264 20 1280x720 tap:640,360@8 back@12"
 *
 * Args: output file, seconds, resolution, then scripted events "tap:x,y@second", "drag:x1,y1,x2,y2@second",
 * "driving:status@second" (0 parked, 31 driving), "back@second",
 * "voice@second", "native@second" / "projected@second" (video focus).
 * The first run is refused: tap Trust in the phone's notification, then run it again.
 */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "hu.h264" })
    val seconds = args.getOrNull(1)?.toInt() ?: 15
    val (w, h) = (args.getOrNull(2) ?: "1280x720").split("x").map { it.toInt() }
    val events = args.drop(3).map { e ->
        val (what, at) = e.split("@")
        at.toDouble() to what
    }.sortedBy { it.first }

    val socket = Socket("127.0.0.1", args.getOrNull(99)?.toInt() ?: 5277)
    FileOutputStream(out).use { video ->
        val hu = HeadUnitSimulator(SocketTransport(socket), width = w, height = h, dpi = if (h >= 1080) 240 else 160, maxUnacked = 4, videoOut = video, huCert = identity())
        hu.start()
        val start = System.nanoTime()
        var next = 0
        while ((System.nanoTime() - start) / 1e9 < seconds && hu.closed.count > 0) {
            val t = (System.nanoTime() - start) / 1e9
            while (next < events.size && events[next].first <= t) {
                val what = events[next++].second
                println("[%.1fs] %s".format(t, what))
                when {
                    what.startsWith("tap:") -> what.removePrefix("tap:").split(",").let { hu.tap(it[0].toInt(), it[1].toInt()) }
                    what.startsWith("drag:") -> what.removePrefix("drag:").split(",").map(String::toInt).let { hu.drag(it[0], it[1], it[2], it[3]) }
                    what.startsWith("driving:") -> hu.drivingStatus(what.removePrefix("driving:").toInt())
                    what == "back" -> hu.key(4)
                    what == "home" -> hu.key(3)
                    what == "voice" -> hu.key(84)
                    what == "native" -> hu.requestFocusNative()
                    what == "projected" -> hu.requestFocusProjected()
                }
            }
            Thread.sleep(50)
        }
        println("frames=${hu.videoFrames.get()} bytes=${hu.videoBytes.get()} codecConfigs=${hu.codecConfigs.get()} " +
            "audio=${hu.audioChunks.get()} pings=${hu.pingsAnswered.get()} channels=${hu.openedChannels.sorted()} error=${hu.error}")
        println("phone: ${hu.phoneRequest?.deviceName} / ${hu.phoneRequest?.labelText}")
        hu.sayByeBye()
        Thread.sleep(500)
        hu.stop()
    }
}

/** Kept between runs, so the phone has to trust this head unit only once. */
private fun identity(): SelfSignedCertificate.Generated {
    val file = File("module/aap/build/head-unit-identity")
    if (!file.exists()) SelfSignedCertificate.generate("AARE simulated head unit").let { new ->
        ObjectOutputStream(file.outputStream()).use { it.writeObject(new.keyPair); it.writeObject(new.certificate) }
    }
    return ObjectInputStream(file.inputStream()).use {
        SelfSignedCertificate.Generated(it.readObject() as KeyPair, it.readObject() as X509Certificate)
    }
}
