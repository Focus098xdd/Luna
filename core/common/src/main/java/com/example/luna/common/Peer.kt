package com.example.luna.common

/** Trusted peer discovered/paired through LunaLink. */
data class Peer(
    val id: String,
    val name: String,
    val address: String,          // IP or pairing address
    val trustedAt: Long,          // epoch millis
    val tokenHash: String? = null // SHA-256 of the pairing token, never the raw token
)

/** Time-limited, single-use pairing token shown as QR or entered manually. */
data class PairingToken(
    val token: String,
    val expiresAt: Long,          // epoch millis
    val peerAddress: String       // address of the device showing the code
)
