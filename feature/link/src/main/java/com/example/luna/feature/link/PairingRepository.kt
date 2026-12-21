package com.example.luna.feature.link

import com.example.luna.common.Peer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Persists trusted peers and pairing state.
 *
 * Frame phase: in-memory storage. Room persistence can be added here when
 * LunaLink is fully implemented.
 */
class PairingRepository {

    private val peers = MutableStateFlow(emptyList<Peer>())
    private val lock = Mutex()

    suspend fun saveTrustedPeer(peer: Peer) {
        lock.withLock {
            val updated = (peers.value + peer).distinctBy { it.id }
            peers.value = updated
        }
    }

    suspend fun findTrustedPeer(id: String): Peer? {
        return peers.value.firstOrNull { it.id == id }
    }

    suspend fun allTrustedPeers(): List<Peer> {
        return peers.value.toList()
    }

    fun watchTrustedPeers(): Flow<List<Peer>> {
        return peers.asStateFlow()
    }
}
