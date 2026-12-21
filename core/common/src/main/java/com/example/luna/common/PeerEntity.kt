package com.example.luna.common

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trusted_peers")
data class PeerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val address: String,
    val trustedAt: Long,
    val tokenHash: String?
) {
    fun toPeer(): Peer = Peer(id, name, address, trustedAt, tokenHash)
}
