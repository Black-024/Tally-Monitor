package ar.tallymonitor.api

import ar.tallymonitor.core.JObj
import ar.tallymonitor.core.Json

/** Repositorio público donde se publican las versiones. Es lo único que consulta el aviso de versión nueva. */
const val UPDATE_REPO = "Black-024/Tally-Monitor"
const val UPDATE_BASE_URL = "https://api.github.com"
const val UPDATE_USER_AGENT = "TallyMonitor-update-check"
/** Único prefijo de enlace que se acepta para abrir en el navegador (la `page` del manifiesto). */
const val UPDATE_URL_PREFIX = "https://github.com/$UPDATE_REPO/"
/** Único prefijo que se acepta para descargar update.json y update.json.sig. */
const val UPDATE_ASSET_PREFIX = "https://github.com/$UPDATE_REPO/releases/download/"
/** Nombres EXACTOS de los dos archivos extra de cada Release. */
const val UPDATE_MANIFEST_NAME = "update.json"
const val UPDATE_SIGNATURE_NAME = "update.json.sig"
/** Tamaño máximo del cuerpo de la respuesta de la API: 256 KB. */
const val UPDATE_MAX_BODY = 262_144

/** Lo que se necesita de la última Release: su etiqueta («v1.2.0») y dónde están el manifiesto y su firma. */
data class ReleaseInfo(val tag: String, val manifestUrl: String, val signatureUrl: String)

/** Parseo y validación de la respuesta de `GET /repos/{repo}/releases/latest`. Puro: sin red ni Android. */
object ReleaseParser {
    private const val MAX_URL = 300

    /**
     * Devuelve la etiqueta y las URL de update.json y update.json.sig, o null si la respuesta no sirve: JSON roto o que no
     * es un objeto, `tag_name` que no es «vX.Y.Z», falta alguno de los dos assets (o está repetido), su URL no empieza con
     * [assetPrefix] o su tamaño declarado excede el máximo.
     */
    fun parse(body: String, assetPrefix: String = UPDATE_ASSET_PREFIX): ReleaseInfo? {
        val obj: JObj = try {
            Json.parseObject(body)
        } catch (e: Exception) {
            return null
        } catch (e: StackOverflowError) {
            return null                               // JSON anidado a propósito: se descarta
        }
        val tag = (obj["tag_name"] as? String)?.trim() ?: return null
        if (Versioning.parse(tag) == null) return null
        val assets = obj["assets"] as? List<*> ?: return null
        val manifest = pick(assets, UPDATE_MANIFEST_NAME, UPDATE_MAX_MANIFEST, assetPrefix) ?: return null
        val signature = pick(assets, UPDATE_SIGNATURE_NAME, UPDATE_MAX_SIGNATURE, assetPrefix) ?: return null
        return ReleaseInfo(tag, manifest, signature)
    }

    /** La URL del asset llamado exactamente [name] (uno solo), validada; null si falta, está repetido o no sirve. */
    private fun pick(assets: List<*>, name: String, maxSize: Int, prefix: String): String? {
        var found: Map<*, *>? = null
        for (a in assets) {
            val m = a as? Map<*, *> ?: continue
            if (m["name"] != name) continue
            if (found != null) return null            // dos assets con el mismo nombre: ambiguo
            found = m
        }
        val asset = found ?: return null
        val url = asset["browser_download_url"] as? String ?: return null
        if (!isSafeUrl(url, prefix)) return null
        val size = asset["size"]
        if (size != null && (size !is Long || size < 1L || size > maxSize)) return null
        return url
    }

    /** Solo enlaces de la página del proyecto en GitHub ([UPDATE_URL_PREFIX]), con las reglas de [isSafeUrl]. */
    fun isTrustedUrl(url: String?): Boolean = isSafeUrl(url, UPDATE_URL_PREFIX)

    /**
     * Solo enlaces que empiecen con [prefix], sin espacios ni caracteres de control, sin «..» ni «\» (para que no se
     * pueda «salir» a otro repositorio) y de largo razonable.
     */
    fun isSafeUrl(url: String?, prefix: String): Boolean {
        if (url == null || url.length > MAX_URL || !url.startsWith(prefix)) return false
        if (url.any { it <= ' ' || it == '\u007f' || it == '\\' }) return false
        return !url.contains("..")
    }
}
