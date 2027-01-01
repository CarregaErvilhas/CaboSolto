package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test fun `reads the app's version from the address of its release`() {
        val page = "https://github.com/CarregaErvilhas/CaboSolto/releases"
        assertEquals("0.3.0", appVersionIn("$page/tag/android-v0.3.0"))
        assertNull("a release of the engine", appVersionIn("$page/tag/v1.4.0"))
        assertNull(appVersionIn("$page/tag/android-v0.4.0-beta"))
        assertNull("no release at all", appVersionIn(page))
    }

    // workers/download/test has the other side of this address.
    @Test fun `downloads a version by its number`() {
        assertEquals("https://download.ocarroeletrico.com/cabosolto-0.8.1.apk", apkUrl("0.8.1"))
    }

    @Test fun `compares numbers, not text`() {
        assertTrue(isNewer("0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.0", "0.99.99"))
        assertFalse(isNewer("0.3.0", "0.3.0"))
        assertFalse(isNewer("0.2.9", "0.3.0"))
        assertFalse(isNewer("0.3.0", "0.3.0-prototipo"))
    }
}
