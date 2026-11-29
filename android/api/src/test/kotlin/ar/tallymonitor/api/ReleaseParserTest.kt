package ar.tallymonitor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseParserTest {
    private val dl = "https://github.com/Black-024/Tally-Monitor/releases/download/v1.2.0/"
    private fun asset(name: String, url: String = dl + name, size: String = "100") = "{\"name\": \"$name\", \"browser_download_url\": \"$url\", \"size\": $size}"
    private fun json(tag: String? = "v1.2.0", assets: List<String> = listOf(asset("update.json"), asset("update.json.sig"), asset("app.apk", size = "9999999"))): String {
        val parts = ArrayList<String>()
        if (tag != null) parts += "\"tag_name\": \"$tag\""
        parts += "\"assets\": [" + assets.joinToString(", ") + "]"
        return "{" + parts.joinToString(", ") + "}"
    }

    @Test fun respuestaValida() {
        assertEquals(ReleaseInfo("v1.2.0", dl + "update.json", dl + "update.json.sig"), ReleaseParser.parse(json()))
    }

    @Test fun faltaUnAsset() {
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = emptyList())))
        assertNull(ReleaseParser.parse("{\"tag_name\": \"v1.2.0\"}"))
    }

    @Test fun nombreDebeSerExacto() {
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("Update.json"), asset("update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json"), asset("update.json.sig.txt")))))
    }

    @Test fun assetRepetidoEsAmbiguo() {
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json"), asset("update.json"), asset("update.json.sig")))))
    }

    @Test fun urlDeOtroLugarSeRechaza() {
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json", "https://evil.example.com/update.json"), asset("update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json"), asset("update.json.sig", "http://github.com/Black-024/Tally-Monitor/releases/download/v1/update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json", "https://github.com/Otro/Tally-Monitor/releases/download/v1.2.0/update.json"), asset("update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json", dl + "../../x/update.json"), asset("update.json.sig")))))
    }

    @Test fun tamanoDeclaradoExcesivo() {
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json", size = "65537"), asset("update.json.sig")))))
        assertNull(ReleaseParser.parse(json(assets = listOf(asset("update.json"), asset("update.json.sig", size = "2049")))))
        assertNotNull(ReleaseParser.parse(json(assets = listOf(asset("update.json", size = "65536"), asset("update.json.sig", size = "2048")))))
    }

    @Test fun etiquetaInvalida() {
        assertNull(ReleaseParser.parse(json(tag = null)))
        assertNull(ReleaseParser.parse(json(tag = "nightly")))
        assertNull(ReleaseParser.parse(json(tag = "v1.2")))
        assertNull(ReleaseParser.parse("{\"tag_name\": 12, \"assets\": []}"))
    }

    @Test fun jsonRotoOQueNoEsObjeto() {
        for (b in listOf("", "no es json", "{\"tag_name\": \"v1.2.0\", ", "[]", "null", "42", "<html>502</html>")) assertNull(b, ReleaseParser.parse(b))
        assertNull(ReleaseParser.parse("[".repeat(100_000)))
    }

    @Test fun prefijoInyectable() {
        val p = "http://127.0.0.1:1234/dl/"
        val body = json(assets = listOf(asset("update.json", p + "a"), asset("update.json.sig", p + "b")))
        assertNotNull(ReleaseParser.parse(body, p))
        assertNull(ReleaseParser.parse(body))
    }

    @Test fun enlaceDeConfianza() {
        val ok = "https://github.com/Black-024/Tally-Monitor/releases/tag/v1.2.0"
        assertTrue(ReleaseParser.isTrustedUrl(ok))
        assertFalse(ReleaseParser.isTrustedUrl(null))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/"))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/Black-024/Tally-Monitor"))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/Black-024/Tally-Monitor-falso/releases"))
        assertFalse(ReleaseParser.isTrustedUrl("http://github.com/Black-024/Tally-Monitor/releases"))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/Black-024/Tally-Monitor/../Otro"))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/Black-024/Tally-Monitor/a b"))
        assertFalse(ReleaseParser.isTrustedUrl("https://github.com/Black-024/Tally-Monitor/" + "a".repeat(400)))
    }

    @Test fun constantes() {
        assertEquals("https://github.com/Black-024/Tally-Monitor/", UPDATE_URL_PREFIX)
        assertEquals("https://github.com/Black-024/Tally-Monitor/releases/download/", UPDATE_ASSET_PREFIX)
        assertEquals("TallyMonitor-update-check", UPDATE_USER_AGENT)
        assertEquals(262_144, UPDATE_MAX_BODY)
        assertEquals(65_536, UPDATE_MAX_MANIFEST)
        assertEquals(2_048, UPDATE_MAX_SIGNATURE)
    }
}
