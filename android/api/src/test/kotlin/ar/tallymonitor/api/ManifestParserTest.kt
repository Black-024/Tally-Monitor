package ar.tallymonitor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestParserTest {
    private val page = "https://github.com/Black-024/Tally-Monitor/releases/tag/v1.0.1"
    private fun m(schema: String = "1", version: String = "1.0.1", pageUrl: String = page, notes: String = "{\"es\":[\"Uno\",\"Dos\"],\"en\":[\"One\",\"Two\"]}", extra: String = ""): ByteArray =
        ("{\"schema\":$schema,\"app\":\"tally-monitor\",\"version\":\"$version\",\"released\":\"2026-12-01\",\"notes\":$notes,\"page\":\"$pageUrl\"$extra}").toByteArray(Charsets.UTF_8)

    private fun ok(r: ManifestResult): UpdateManifest { assertTrue(r.toString(), r is ManifestResult.Ok); return (r as ManifestResult.Ok).manifest }

    @Test fun manifiestoValido() {
        val x = ok(ManifestParser.parse(m(), "v1.0.1"))
        assertEquals("1.0.1", x.version)
        assertEquals(listOf("Uno", "Dos"), x.notesEs)
        assertEquals(listOf("One", "Two"), x.notesEn)
        assertEquals(page, x.page)
        assertEquals("2026-12-01", x.released)
    }

    @Test fun camposDesconocidosSeIgnoran() {
        ok(ManifestParser.parse(m(extra = ",\"assets\":{\"windows\":{\"sha256\":\"x\"}},\"otro\":1"), "v1.0.1"))
    }

    @Test fun esquemaMayorSeIgnora() {
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(schema = "2"), "v1.0.1"))
        assertEquals(ManifestResult.Ignored, ManifestParser.parse("{\"schema\":2,\"cosa\":\"rara\"}".toByteArray(), "v1.0.1"))
    }

    @Test fun esquemaInvalido() {
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(schema = "0"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(schema = "\"1\""), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse("{\"version\":\"1.0.1\"}".toByteArray(), "v1.0.1"))
    }

    @Test fun versionDistintaDeLaEtiquetaSeIgnora() {
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(version = "1.0.2"), "v1.0.1"))
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(), "v1.0.2"))
    }

    @Test fun versionConVOMalFormada() {
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(version = "v1.0.1"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(version = "1.0"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(version = "1.0.1-beta"), "v1.0.1"))
    }

    @Test fun paginaDeOtroDominioSeIgnora() {
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(pageUrl = "https://evil.example.com/Black-024/Tally-Monitor/releases/tag/v1.0.1"), "v1.0.1"))
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(pageUrl = "http://github.com/Black-024/Tally-Monitor/releases/tag/v1.0.1"), "v1.0.1"))
        assertEquals(ManifestResult.Ignored, ManifestParser.parse(m(pageUrl = "https://github.com/Otro/Tally-Monitor/releases/tag/v1.0.1"), "v1.0.1"))
    }

    @Test fun notasFueraDeLimites() {
        val long = "a".repeat(301)
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":[\"$long\"],\"en\":[\"x\"]}"), "v1.0.1"))
        ok(ManifestParser.parse(m(notes = "{\"es\":[\"${"a".repeat(300)}\"],\"en\":[\"x\"]}"), "v1.0.1"))
        val forty = (1..40).joinToString(",") { "\"n$it\"" }
        val fortyOne = (1..41).joinToString(",") { "\"n$it\"" }
        ok(ManifestParser.parse(m(notes = "{\"es\":[$forty],\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":[$fortyOne],\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":[],\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":[1],\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":[\"\"],\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{\"es\":\"texto\",\"en\":[\"x\"]}"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "[]"), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(m(notes = "{}"), "v1.0.1"))
    }

    @Test fun faltaUnIdiomaUsaElOtro() {
        val soloEs = ok(ManifestParser.parse(m(notes = "{\"es\":[\"Uno\"]}"), "v1.0.1"))
        assertEquals(listOf("Uno"), soloEs.notesFor(english = true))
        assertEquals(listOf("Uno"), soloEs.notesFor(english = false))
        val soloEn = ok(ManifestParser.parse(m(notes = "{\"en\":[\"One\"]}"), "v1.0.1"))
        assertEquals(listOf("One"), soloEn.notesFor(english = false))
        assertEquals(listOf("One"), soloEn.notesFor(english = true))
        val ambos = ok(ManifestParser.parse(m(), "v1.0.1"))
        assertEquals(listOf("One", "Two"), ambos.notesFor(true))
        assertEquals(listOf("Uno", "Dos"), ambos.notesFor(false))
    }

    @Test fun tamanoYJsonRoto() {
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(ByteArray(0), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(ByteArray(65_537) { 'a'.code.toByte() }, "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse("no es json".toByteArray(), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse("[]".toByteArray(), "v1.0.1"))
        assertEquals(ManifestResult.Invalid, ManifestParser.parse("[".repeat(30_000).toByteArray(), "v1.0.1"))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + m()
        assertEquals(ManifestResult.Invalid, ManifestParser.parse(bom, "v1.0.1"))
    }

    @Test fun elManifiestoDeLosFixtures() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("update-fixtures/update.json")!!.use { it.readBytes() }
        val x = ok(ManifestParser.parse(bytes, "v1.0.1"))
        assertEquals("Arreglamos un error con ñ y tildes: ¿ok?", x.notesEs[0])
    }
}
