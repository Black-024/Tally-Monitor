package ar.tallymonitor.services

import ar.tallymonitor.api.ReleaseParser
import ar.tallymonitor.api.UpdateManifest
import ar.tallymonitor.api.Versioning
import ar.tallymonitor.core.Json

/**
 * Lógica del aviso de versión nueva, sin Android ni SQLite (se prueba con un mapa y un reloj falso).
 * Recibe cómo leer/escribir ajustes, si la app trae clave de firma y cómo traer el manifiesto VERIFICADO de la última Release
 * (null = ignorarlo sin error); nunca descarga ni instala nada.
 */
internal class UpdateChecker(
    private val getSetting: (String) -> String,
    private val putSetting: (String, String) -> Unit,
    private val configured: () -> Boolean,
    private val fetch: () -> UpdateManifest?,
    private val nowMillis: () -> Long,
) {
    companion object {
        /** Enfriamiento entre consultas automáticas: 1 hora (ACTUALIZACIONES_SPEC §4). */
        const val INTERVAL_MS = 3600_000L
        /** «Más tarde»: la ventana «Versión nueva» reaparece tras 24 horas. */
        const val PROMPT_INTERVAL_MS = 24L * 3600_000L

        /** ¿Toca consultar? Nunca consultado, o pasó 1 h, o el reloj se atrasó (último chequeo «en el futuro»). */
        fun isDue(lastMillis: Long, nowMillis: Long): Boolean = lastMillis <= 0L || nowMillis < lastMillis || nowMillis - lastMillis >= INTERVAL_MS

        /**
         * ¿Hay que abrir la ventana «Versión nueva» de [latest]? Sí si nunca se mostró esa versión, o si la persona eligió «Más tarde»
         * ([laterAt] > 0, cuándo) y pasaron 24 h (o el reloj se atrasó).
         */
        fun promptDue(shownVersion: String, laterAt: Long, latest: String, nowMillis: Long): Boolean =
            shownVersion != latest || (laterAt > 0L && (nowMillis < laterAt || nowMillis - laterAt >= PROMPT_INTERVAL_MS))

        fun encodeNotes(notes: List<String>): String = Json.stringify(notes)

        /** Lista de textos guardada; ante cualquier problema, vacía. */
        fun decodeNotes(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            return try {
                val v = Json.parse(text) as? List<*> ?: return emptyList()
                v.filterIsInstance<String>()
            } catch (e: Exception) {
                emptyList()
            } catch (e: StackOverflowError) {
                emptyList()
            }
        }
    }

    private fun enabled(): Boolean = try { getSetting("update_check") == "1" } catch (e: Exception) { false }

    /** «Buscar ahora» (force) o chequeo automático ya autorizado: registra el intento y consulta. */
    fun check(currentVersion: String): UpdateStatus {
        if (!configured()) return UpdateStatus("unconfigured")
        // El intento se anota ANTES de consultar: aunque falle, no se vuelve a probar solo antes de 1 h.
        try { putSetting("update_last_check", nowMillis().toString()) } catch (e: Exception) { /* sin registro: igual se sigue */ }
        val manifest: UpdateManifest? = try { fetch() } catch (e: Exception) { return UpdateStatus("error") }   // un aviso nunca debe romper ni molestar
        if (manifest == null) return UpdateStatus("up_to_date")            // esquema que esta app no entiende, etc.: sin aviso y sin error
        try {
            putSetting("update_latest_notes_es", encodeNotes(manifest.notesEs))
            putSetting("update_latest_notes_en", encodeNotes(manifest.notesEn))
            putSetting("update_latest_url", manifest.page)
            putSetting("update_latest_tag", "v" + manifest.version)
        } catch (e: Exception) { /* es solo memoria para el próximo arranque */ }
        return statusFor("v" + manifest.version, manifest.page, manifest.notesEs, manifest.notesEn, currentVersion)
    }

    fun checkIfDue(currentVersion: String): UpdateStatus {
        if (!enabled()) return UpdateStatus("disabled")
        if (!configured()) return UpdateStatus("unconfigured")
        val last = try { getSetting("update_last_check").toLongOrNull() ?: 0L } catch (e: Exception) { 0L }
        if (isDue(last, nowMillis())) return check(currentVersion)
        return cached(currentVersion)
    }

    /** Lo último que se supo, comparado con la versión instalada (si ya actualizó la app, deja de avisar). Sin red. */
    private fun cached(currentVersion: String): UpdateStatus {
        val tag = try { getSetting("update_latest_tag") } catch (e: Exception) { "" }
        val url = try { getSetting("update_latest_url") } catch (e: Exception) { "" }
        if (tag.isEmpty() || url.isEmpty()) return UpdateStatus("up_to_date")
        val es = try { decodeNotes(getSetting("update_latest_notes_es")) } catch (e: Exception) { emptyList() }
        val en = try { decodeNotes(getSetting("update_latest_notes_en")) } catch (e: Exception) { emptyList() }
        return statusFor(tag, url, es, en, currentVersion)
    }

    private fun statusFor(tag: String, url: String, es: List<String>, en: List<String>, currentVersion: String): UpdateStatus {
        val shown = tag.removePrefix("v")
        // Si la etiqueta no parsea, se ignora. El enlace se vuelve a validar aunque venga de los ajustes guardados.
        return if (Versioning.isNewer(tag, currentVersion) && ReleaseParser.isTrustedUrl(url) && (es.isNotEmpty() || en.isNotEmpty())) UpdateStatus("available", shown, url, es, en)
        else UpdateStatus("up_to_date", if (Versioning.parse(tag) != null) shown else null)
    }

    /**
     * ¿Abrir ahora la ventana «Versión nueva» de [version]? Si sí, lo anota como mostrada. Nunca lanza.
     */
    fun shouldPrompt(version: String): Boolean {
        return try {
            val shown = getSetting("update_prompt_version")
            val later = getSetting("update_prompt_later_at").toLongOrNull() ?: 0L
            val due = promptDue(shown, later, version, nowMillis())
            if (due && shown != version) { putSetting("update_prompt_version", version); putSetting("update_prompt_later_at", "0") }
            due
        } catch (e: Exception) {
            false
        }
    }

    /** La persona respondió la ventana: «Más tarde» (o la cerró) vuelve a aparecer en 24 h; «Actualizar» no vuelve para esa versión. */
    fun promptAnswered(later: Boolean) {
        try { putSetting("update_prompt_later_at", if (later) nowMillis().toString() else "0") } catch (e: Exception) { /* sin registro: no pasa nada */ }
    }
}
