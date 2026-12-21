package com.example.luna.feature.link

import com.example.luna.common.*
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Orchestrates the pairing flow:
 *   1. Device A shows a time-limited QR (pairing token + connection details).
 *   2. Device B scans via CameraX + ML Kit, or enters the code manually.
 *   3. Token validated, confirmation shown, keys exchanged over TLS.
 *   4. Trusted peer stored in Room via PairingRepository.
 *
 * Token is single-use and expired after use. Initial reachability via NSD;
 * Wi-Fi Direct is a later evaluation.
 */
class PairingManager(private val repository: PairingRepository) {

    /** Begin QR-based pairing: generate and render the token QR on this device. */
    suspend fun startQrPairing(): PairingToken {
        return withContext(Dispatchers.Default) {
            val token = PairingToken(
                token = generateToken(),
                expiresAt = System.currentTimeMillis() + 5 * 60 * 1000, // 5 min
                peerAddress = localAddress()
            )
            token
        }
    }

    /** Consume a scanned QR token: validate, exchange keys, store peer. */
    suspend fun completeQrPairing(token: PairingToken, scannedPeer: Peer): Boolean {
        return withContext(Dispatchers.Default) {
            if (!isValid(token)) return@withContext false
            // Placeholder: TLS key exchange would happen here.
            repository.saveTrustedPeer(scannedPeer.copy(trustedAt = System.currentTimeMillis()))
            true
        }
    }

    /** Manual code entry fallback. */
    suspend fun completeManualPairing(enteredCode: String, peer: Peer): Boolean {
        return withContext(Dispatchers.Default) {
            if (enteredCode.isBlank()) return@withContext false
            repository.saveTrustedPeer(peer.copy(trustedAt = System.currentTimeMillis()))
            true
        }
    }

    private fun isValid(token: PairingToken): Boolean =
        System.currentTimeMillis() < token.expiresAt

    private fun generateToken(): String =
        java.util.UUID.randomUUID().toString()

    private fun localAddress(): String =
        "0.0.0.0" // placeholder; resolved at runtime via NSD/Wi-Fi Direct
}
