package ar.tallymonitor.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedirectPolicyTest {
    @Test fun hostsPermitidos() {
        assertTrue(RedirectPolicy.isAllowed("https://github.com/Black-024/Tally-Monitor/releases/download/v1/update.json"))
        assertTrue(RedirectPolicy.isAllowed("https://objects.githubusercontent.com/github-production-release-asset/1?X-Amz-Signature=abc&x=y"))
        assertTrue(RedirectPolicy.isAllowed("https://release-assets.githubusercontent.com/github-production-release-asset/2?sig=abc"))
        assertTrue(RedirectPolicy.isAllowed("HTTPS://GitHub.com/x"))
        assertTrue(RedirectPolicy.isAllowed("https://github.com:443/x"))
    }

    @Test fun nuncaHttp() {
        assertFalse(RedirectPolicy.isAllowed("http://github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("http://objects.githubusercontent.com/x"))
        assertFalse(RedirectPolicy.isAllowed("ftp://github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("//github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("/relativa"))
    }

    @Test fun otrosHostsSeRechazan() {
        assertFalse(RedirectPolicy.isAllowed("https://evil.example.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://github.com.evil.example/x"))
        assertFalse(RedirectPolicy.isAllowed("https://evilgithub.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://raw.githubusercontent.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://api.github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://githubusercontent.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://127.0.0.1/x"))
    }

    @Test fun trucosDeUrl() {
        assertFalse(RedirectPolicy.isAllowed("https://github.com@evil.example.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://user:pw@github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://evil.example.com\\@github.com/x"))
        assertFalse(RedirectPolicy.isAllowed("https://github.com:8443/x"))
        assertFalse(RedirectPolicy.isAllowed("https://github.com/a b"))
        assertFalse(RedirectPolicy.isAllowed("https://github.com/\u0000"))
        assertFalse(RedirectPolicy.isAllowed(""))
        assertFalse(RedirectPolicy.isAllowed("https://github.com/" + "a".repeat(5000)))
    }

    @Test fun maximoTresSaltos() {
        val u = "https://github.com/x"
        assertTrue(RedirectPolicy.isAllowed(u, 1))
        assertTrue(RedirectPolicy.isAllowed(u, 3))
        assertFalse(RedirectPolicy.isAllowed(u, 4))
        assertFalse(RedirectPolicy.isAllowed(u, 0))
    }
}
