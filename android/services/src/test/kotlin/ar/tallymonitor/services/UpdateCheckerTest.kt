package ar.tallymonitor.services

import ar.tallymonitor.api.UpdateManifest
import ar.tallymonitor.core.ApiException
import ar.tallymonitor.core.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    private val url = "https://github.com/Black-024/Tally-Monitor/releases/tag/v1.2.0"
    private val hour = 3600_000L

    private fun manifest(version: String = "1.2.0", page: String = url) = UpdateManifest(version, "2026-12-01", listOf("Nota uno", "Nota dos"), listOf("Note one"), page)
    private fun available(latest: String = "1.2.0", u: String = url) = UpdateStatus("available", latest, u, listOf("Nota uno", "Nota dos"), listOf("Note one"))

    private class Env(var release: () -> UpdateManifest?, var now: Long = 1_000_000_000_000L, enabled: Boolean? = true, var configured: Boolean = true) {
        val settings = HashMap<String, String>().apply { if (enabled != null) put("update_check", if (enabled) "1" else "0") }
        var calls = 0
        private fun read(k: String): String = settings[k] ?: when (k) {
            "update_check" -> "1"                                  // por defecto ACTIVADO
            "update_last_check", "update_prompt_later_at" -> "0"
            else -> ""
        }
        val checker = UpdateChecker({ read(it) }, { k, v -> settings[k] = v }, { configured }, { calls++; release() }, { now })
    }

    private fun env(m: UpdateManifest? = manifest(), enabled: Boolean? = true) = Env({ m }, enabled = enabled)

    @Test fun apagadoNoTocaLaRed() {
        val e = env(enabled = false)
        assertEquals(UpdateStatus("disabled"), e.checker.checkIfDue("1.0.0"))
        assertEquals(0, e.calls)
        assertNull(e.settings["update_last_check"])
    }

    @Test fun sinPreferenciaGuardadaEstaActivado() {
        val e = env(enabled = null)
        assertEquals(available(), e.checker.checkIfDue("1.0.0"))
        assertEquals(1, e.calls)
    }

    @Test fun buscarAhoraConsultaAunqueEsteApagado() {
        val e = env(enabled = false)
        assertEquals(available(), e.checker.check("1.0.0"))
        assertEquals(1, e.calls)
    }

    @Test fun sinClaveNoConsultaNada() {
        val e = env(); e.configured = false
        assertEquals(UpdateStatus("unconfigured"), e.checker.checkIfDue("1.0.0"))
        assertEquals(UpdateStatus("unconfigured"), e.checker.check("1.0.0"))
        assertEquals(0, e.calls)
        assertNull(e.settings["update_last_check"])
    }

    @Test fun apagadoGanaSobreSinConfigurar() {
        val e = env(enabled = false); e.configured = false
        assertEquals("disabled", e.checker.checkIfDue("1.0.0").state)
    }

    @Test fun mismaVersionEstaAlDia() {
        assertEquals(UpdateStatus("up_to_date", "1.0.0"), env(manifest("1.0.0")).checker.checkIfDue("1.0.0"))
    }

    @Test fun laVersionDeDepuracionSeComparaSinSufijo() {
        assertEquals("available", env(manifest("1.0.1")).checker.checkIfDue("1.0.0-debug").state)
        assertEquals("up_to_date", env(manifest("1.0.0")).checker.checkIfDue("1.0.0-debug").state)
    }

    @Test fun manifiestoIgnoradoNoEsErrorNiAviso() {
        val e = env(null)
        assertEquals(UpdateStatus("up_to_date"), e.checker.checkIfDue("1.0.0"))
        assertNull(e.settings["update_latest_tag"])
    }

    @Test fun versionInstaladaDesconocidaNuncaAvisa() {
        assertEquals("up_to_date", env().checker.checkIfDue("").state)
    }

    @Test fun errorDeRedOFirmaEsSilencioso() {
        val e = Env({ throw ApiException(ErrorCode.NETWORK) })
        assertEquals(UpdateStatus("error"), e.checker.checkIfDue("1.0.0"))
        assertEquals(UpdateStatus("error"), e.checker.check("1.0.0"))
        assertEquals("error", Env({ throw IllegalStateException("x") }).checker.check("1.0.0").state)
    }

    @Test fun elIntentoFallidoTambienCuentaParaLaHora() {
        val e = Env({ throw ApiException(ErrorCode.TIMEOUT) })
        e.checker.checkIfDue("1.0.0")
        assertEquals(1, e.calls)
        e.now += hour - 1
        e.checker.checkIfDue("1.0.0")
        assertEquals(1, e.calls)
        e.now += 2
        e.checker.checkIfDue("1.0.0")
        assertEquals(2, e.calls)
    }

    @Test fun unErrorNoBorraLoUltimoGuardado() {
        val e = env()
        e.checker.checkIfDue("1.0.0")
        e.release = { throw ApiException(ErrorCode.NETWORK) }
        e.now += 2 * hour
        assertEquals("error", e.checker.checkIfDue("1.0.0").state)
        e.now += hour / 2
        assertEquals(available(), e.checker.checkIfDue("1.0.0"))                  // dentro de la hora: sale de lo guardado
    }

    @Test fun dentroDeLaHoraNoConsultaYRecuerdaTodo() {
        val e = env()
        assertEquals("available", e.checker.checkIfDue("1.0.0").state)
        e.now += hour / 2
        assertEquals(available(), e.checker.checkIfDue("1.0.0"))
        assertEquals(1, e.calls)
    }

    @Test fun pasadaLaHoraVuelveAConsultar() {
        val e = env()
        e.checker.checkIfDue("1.0.0")
        e.now += hour
        e.checker.checkIfDue("1.0.0")
        assertEquals(2, e.calls)
    }

    @Test fun siActualizoLaAppDejaDeAvisarSinConsultar() {
        val e = env()
        e.checker.checkIfDue("1.0.0")
        e.now += hour / 2
        assertEquals(UpdateStatus("up_to_date", "1.2.0"), e.checker.checkIfDue("1.2.0"))
        assertEquals(1, e.calls)
    }

    @Test fun apagarYEncenderNoSaltaElLimite() {
        val e = env()
        e.checker.checkIfDue("1.0.0")
        e.settings["update_check"] = "0"
        assertEquals("disabled", e.checker.checkIfDue("1.0.0").state)
        e.settings["update_check"] = "1"
        e.checker.checkIfDue("1.0.0")
        assertEquals(1, e.calls)
    }

    @Test fun enlaceGuardadoQueNoEsDeConfianzaNoSeOfrece() {
        val e = env()
        e.settings["update_last_check"] = e.now.toString()
        e.settings["update_latest_tag"] = "v9.0.0"
        e.settings["update_latest_url"] = "https://evil.example.com/x"
        e.settings["update_latest_notes_es"] = "[\"x\"]"
        assertEquals("up_to_date", e.checker.checkIfDue("1.0.0").state)
    }

    @Test fun notasGuardadasRotasNoRompen() {
        val e = env()
        e.settings["update_last_check"] = e.now.toString()
        e.settings["update_latest_tag"] = "v9.0.0"
        e.settings["update_latest_url"] = url
        e.settings["update_latest_notes_es"] = "no es json"
        e.settings["update_latest_notes_en"] = "[\"ok\", 5]"
        assertEquals(UpdateStatus("available", "9.0.0", url, emptyList(), listOf("ok")), e.checker.checkIfDue("1.0.0"))
    }

    @Test fun limiteDeLaHora() {
        val t = 1_000_000_000_000L
        assertTrue(UpdateChecker.isDue(0, t))
        assertFalse(UpdateChecker.isDue(t, t))
        assertFalse(UpdateChecker.isDue(t - hour + 1, t))
        assertTrue(UpdateChecker.isDue(t - hour, t))
        assertTrue(UpdateChecker.isDue(t + hour, t))            // reloj atrasado: no se queda bloqueado
    }

    @Test fun guardaElUltimoResultadoValido() {
        val e = env()
        e.checker.check("1.0.0")
        assertEquals(e.now.toString(), e.settings["update_last_check"])
        assertEquals("v1.2.0", e.settings["update_latest_tag"])
        assertEquals(url, e.settings["update_latest_url"])
        assertEquals(listOf("Nota uno", "Nota dos"), UpdateChecker.decodeNotes(e.settings["update_latest_notes_es"]!!))
        assertEquals(listOf("Note one"), UpdateChecker.decodeNotes(e.settings["update_latest_notes_en"]!!))
    }

    @Test fun notasConComillasYTildesIdaYVuelta() {
        val l = listOf("Dijo \"hola\" — ñandú ¿ok?", "línea\ncon salto")
        assertEquals(l, UpdateChecker.decodeNotes(UpdateChecker.encodeNotes(l)))
    }

    @Test fun ventanaVersionNuevaUnaVezPorVersion() {
        val e = env()
        assertTrue(e.checker.shouldPrompt("1.2.0"))
        assertEquals("1.2.0", e.settings["update_prompt_version"])
        e.now += 100 * hour
        assertFalse(e.checker.shouldPrompt("1.2.0"))              // sin «Más tarde» no vuelve
        assertTrue(e.checker.shouldPrompt("1.3.0"))               // otra versión: de nuevo
    }

    @Test fun masTardeReapareceA24Horas() {
        val e = env()
        assertTrue(e.checker.shouldPrompt("1.2.0"))
        e.checker.promptAnswered(true)
        e.now += 23 * hour
        assertFalse(e.checker.shouldPrompt("1.2.0"))
        e.now += 2 * hour
        assertTrue(e.checker.shouldPrompt("1.2.0"))
        e.checker.promptAnswered(false)                           // «Actualizar»: ya no vuelve
        e.now += 100 * hour
        assertFalse(e.checker.shouldPrompt("1.2.0"))
    }

    @Test fun reglaDeLaVentana() {
        val t = 1_000_000_000_000L
        assertTrue(UpdateChecker.promptDue("", 0, "1.2.0", t))
        assertFalse(UpdateChecker.promptDue("1.2.0", 0, "1.2.0", t))
        assertFalse(UpdateChecker.promptDue("1.2.0", t, "1.2.0", t + 24 * hour - 1))
        assertTrue(UpdateChecker.promptDue("1.2.0", t, "1.2.0", t + 24 * hour))
        assertTrue(UpdateChecker.promptDue("1.2.0", t + hour, "1.2.0", t))     // reloj atrasado
    }
}
