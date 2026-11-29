package ar.tallymonitor.api

import ar.tallymonitor.core.JObj
import ar.tallymonitor.core.Json

/** Esquema del manifiesto que entiende esta app. Uno mayor se ignora sin error (la app es vieja). */
const val UPDATE_SCHEMA = 1
/** Tamaño máximo de update.json: 64 KB. */
const val UPDATE_MAX_MANIFEST = 65_536
/** Tamaño máximo de update.json.sig: 2 KB. */
const val UPDATE_MAX_SIGNATURE = 2_048
/** Nombre de la aplicación dentro del manifiesto. */
const val UPDATE_APP_ID = "tally-monitor"

/** Manifiesto ya verificado y validado. [notesEs] / [notesEn] vacías = ese idioma faltaba. */
data class UpdateManifest(val version: String, val released: String?, val notesEs: List<String>, val notesEn: List<String>, val page: String) {
    /** Novedades en el idioma pedido; si falta, las del otro. */
    fun notesFor(english: Boolean): List<String> = if (english) notesEn.ifEmpty { notesEs } else notesEs.ifEmpty { notesEn }
}

/** Resultado de leer un manifiesto: válido, para ignorar sin error (esquema nuevo, otra versión u otro enlace) o inválido. */
sealed interface ManifestResult {
    data class Ok(val manifest: UpdateManifest) : ManifestResult
    data object Ignored : ManifestResult
    data object Invalid : ManifestResult
}

/** Parseo y validación de update.json (ACTUALIZACIONES_SPEC §1). Puro: se llama DESPUÉS de verificar la firma. */
object ManifestParser {
    const val MIN_NOTES = 1
    const val MAX_NOTES = 40
    const val MAX_NOTE_CHARS = 300

    /**
     * @param bytes los bytes de update.json (UTF-8, sin BOM)
     * @param tag el `tag_name` de la Release («v1.0.1»); `version` debe ser igual sin la «v»
     */
    fun parse(bytes: ByteArray, tag: String): ManifestResult {
        if (bytes.isEmpty() || bytes.size > UPDATE_MAX_MANIFEST) return ManifestResult.Invalid
        val obj: JObj = try {
            Json.parseObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            return ManifestResult.Invalid
        } catch (e: StackOverflowError) {
            return ManifestResult.Invalid                       // JSON anidado a propósito
        }
        val schema = obj["schema"] as? Long ?: return ManifestResult.Invalid
        if (schema > UPDATE_SCHEMA) return ManifestResult.Ignored          // la app es vieja y no sabe leerlo
        if (schema < 1L) return ManifestResult.Invalid
        val version = obj["version"] as? String ?: return ManifestResult.Invalid
        if (version.startsWith("v") || Versioning.parse(version) == null) return ManifestResult.Invalid
        if (version != tag.removePrefix("v")) return ManifestResult.Ignored           // no coincide con la etiqueta de la Release
        val page = obj["page"] as? String ?: return ManifestResult.Invalid
        if (!ReleaseParser.isTrustedUrl(page)) return ManifestResult.Ignored          // enlace de otro dominio
        val notes = obj["notes"] as? Map<*, *> ?: return ManifestResult.Invalid
        val es = notesList(notes["es"])
        val en = notesList(notes["en"])
        if (es == null || en == null) return ManifestResult.Invalid                   // presente pero fuera de límites
        if (es.isEmpty() && en.isEmpty()) return ManifestResult.Invalid               // sin novedades en ningún idioma
        val released = (obj["released"] as? String)?.take(32)
        return ManifestResult.Ok(UpdateManifest(version, released, es, en, page))
    }

    /** Ausente → lista vacía; presente y válida → la lista; presente pero fuera de límites o mal formada → null. */
    private fun notesList(raw: Any?): List<String>? {
        if (raw == null) return emptyList()
        val list = raw as? List<*> ?: return null
        if (list.size < MIN_NOTES || list.size > MAX_NOTES) return null
        val out = ArrayList<String>(list.size)
        for (item in list) {
            val text = item as? String ?: return null
            if (text.isBlank() || text.length > MAX_NOTE_CHARS) return null
            out += text
        }
        return out
    }
}
