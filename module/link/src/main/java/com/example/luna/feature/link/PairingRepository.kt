package com.example.luna.feature.link

import com.example.luna.common.Peer
import org.json.JSONArray
import org.json.JSONObject

/** The linked devices, kept as one JSON text through [write]. Safe from any thread. */
class PairingRepository(stored: String?, private val write: (String) -> Unit) {
    private val peers = LinkedHashMap<String, Peer>()

    init {
        val list = runCatching { JSONArray(stored ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("id").ifEmpty { null } ?: continue
            peers[id] = Peer(id, o.optString("name"), o.optString("address"), o.optLong("trustedAt"))
        }
    }

    @Synchronized fun all(): List<Peer> = peers.values.toList()

    @Synchronized fun find(id: String): Peer? = peers[id]

    /** Adds or replaces a device. */
    @Synchronized fun save(peer: Peer) {
        if (peers.put(peer.id, peer) != peer) store()
    }

    /** Changes a device only if it's still linked: an answer that arrives late must not bring it back. */
    @Synchronized fun update(id: String, change: (Peer) -> Peer) {
        peers[id]?.let { save(change(it)) }
    }

    @Synchronized fun remove(id: String) {
        if (peers.remove(id) != null) store()
    }

    private fun store() = write(JSONArray(peers.values.map {
        JSONObject().put("id", it.id).put("name", it.name).put("address", it.address).put("trustedAt", it.trustedAt)
    }).toString())
}
