package com.example.luna.feature.apple

import org.junit.Assert.assertEquals
import org.junit.Test

class ApplePrefsTest {
    @Test fun nameIsOneLineAndFitsInFiftyBytes() {
        assertEquals("Living room", ApplePrefs.fitName("  Living \n room "))
        assertEquals("", ApplePrefs.fitName("   "))
        assertEquals("a".repeat(50), ApplePrefs.fitName("a".repeat(60)))
        assertEquals("ก".repeat(16), ApplePrefs.fitName("ก".repeat(30))) // 3 bytes each
        assertEquals("a" + "😀".repeat(12), ApplePrefs.fitName("a" + "😀".repeat(20))) // 4 bytes, 2 chars each
    }
}
