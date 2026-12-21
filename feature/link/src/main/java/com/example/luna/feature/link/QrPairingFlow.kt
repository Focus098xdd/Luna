package com.example.luna.feature.link

import com.example.luna.common.PairingToken

/**
 * QR scan integration point.
 *
 * Uses CameraX to preview the camera and ML Kit Barcode Scanning to decode
 * QR codes containing the pairing token. Returns a [PairingToken] to be
 * consumed by [PairingManager.completeQrPairing].
 *
 * No UI is implemented in this frame; the caller wires the scanner to a
 * viewfinder and forwards decoded strings here.
 */
class QrPairingFlow {

    /** Decode a scanned QR string into a [PairingToken]. */
    fun decode(tokenString: String): PairingToken? {
        // Frame: parse token string produced by the QR renderer.
        return try {
            val parts = tokenString.split("|")
            if (parts.size != 3) null else
                PairingToken(
                    token = parts[0],
                    expiresAt = parts[1].toLong(),
                    peerAddress = parts[2]
                )
        } catch (_: Exception) {
            null
        }
    }
}
