package com.example.luna.common

/** A device linked through LunaConnect. */
data class Peer(
    val id: String,       // SHA-256 of its public key: proven by TLS on every connection
    val name: String,
    val address: String,  // "host:port" where it was last reached
    val trustedAt: Long,  // epoch millis
)
