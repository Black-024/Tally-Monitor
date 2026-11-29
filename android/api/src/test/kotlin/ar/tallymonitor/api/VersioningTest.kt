package ar.tallymonitor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersioningTest {
    @Test fun parseaConYSinV() {
        assertEquals(Version(1, 2, 3), Versioning.parse("1.2.3"))
        assertEquals(Version(1, 2, 3), Versioning.parse("v1.2.3"))
        assertEquals(Version(1, 2, 3), Versioning.parse("  v1.2.3 "))
    }

    @Test fun basuraNoParsea() {
        for (t in listOf("", "   ", "abc", "v", "1", "1.2", "1.2.3.4", "1.2.x", "1.2.3-beta", "V1.2.3", "-1.2.3", "1..3", "1.2.3 ; rm", "1.2.3\n4", "9999999999.0.0"))
            assertNull("«$t» no debía parsear", Versioning.parse(t))
        assertNull(Versioning.parse(null))
    }

    @Test fun masNuevaPorPatch() {
        assertTrue(Versioning.isNewer("1.0.1", "1.0.0"))
        assertFalse(Versioning.isNewer("1.0.0", "1.0.1"))
    }

    @Test fun comparaPorNumeroNoPorTexto() {
        assertTrue(Versioning.isNewer("1.10.0", "1.9.0"))
        assertFalse(Versioning.isNewer("1.9.0", "1.10.0"))
        assertTrue(Versioning.isNewer("2.0.0", "1.99.99"))
        assertTrue(Versioning.isNewer("1.0.10", "1.0.9"))
    }

    @Test fun igualNoEsNueva() {
        assertFalse(Versioning.isNewer("1.0.0", "1.0.0"))
        assertFalse(Versioning.isNewer("v1.0.0", "1.0.0"))
    }

    @Test fun conV() {
        assertTrue(Versioning.isNewer("v1.2.0", "1.1.9"))
        assertTrue(Versioning.isNewer("1.2.0", "v1.1.9"))
        assertFalse(Versioning.isNewer("v1.1.9", "v1.2.0"))
    }

    @Test fun conBasuraNuncaEsNueva() {
        assertFalse(Versioning.isNewer("nightly", "1.0.0"))
        assertFalse(Versioning.isNewer("", "1.0.0"))
        assertFalse(Versioning.isNewer(null, "1.0.0"))
        assertFalse(Versioning.isNewer("2.0.0", "desconocida"))
        assertFalse(Versioning.isNewer("2.0.0", ""))
        assertFalse(Versioning.isNewer("2.0.0-rc1", "1.0.0"))      // las preliminares se ignoran, como en escritorio
    }

    @Test fun laVersionInstaladaToleraElSufijoDeDepuracion() {
        assertEquals(Version(1, 0, 0), Versioning.parseInstalled("1.0.0-debug"))
        assertTrue(Versioning.isNewer("1.0.1", "1.0.0-debug"))
        assertFalse(Versioning.isNewer("1.0.0", "1.0.0-debug"))
        assertNull(Versioning.parseInstalled("debug-1.0.0"))
    }
}
