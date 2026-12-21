package com.example.luna.feature.link

/**
 * Manual code entry fallback for pairing.
 *
 * User types a short code shown on the peer device. The flow validates the
 * code against an expected format and delegates to PairingManager to
 * establish trust.
 */
class ManualCodeFlow {

    /** Validate that the entered code matches the expected short-code format. */
    fun isWellFormed(code: String): Boolean {
        return code.isNotBlank() && code.length >= 6 && code.length <= 12
    }
}
