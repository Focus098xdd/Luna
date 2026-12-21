package com.example.luna.feature.link

import com.example.luna.common.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asLiveData

/** Persists trusted peers and pairing state. */
class PairingRepository(private val peerDao: PeerDao) {
    suspend fun saveTrustedPeer(peer: Peer) {
        peerDao.insert(PeerEntity(
            id = peer.id,
            name = peer.name,
            address = peer.address,
            trustedAt = peer.trustedAt,
            tokenHash = peer.tokenHash
        ))
    }

    suspend fun findTrustedPeer(id: String): Peer? {
        return peerDao.findById(id)?.toPeer()
    }

    suspend fun allTrustedPeers(): List<Peer> {
        return peerDao.getAll().map { it.toPeer() }
    }

    fun watchTrustedPeers(): Flow<List<Peer>> {
        return peerDao.watchAll().map { it.map { it.toPeer() } }
    }
}
