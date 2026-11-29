package ar.tallymonitor.api

import ar.tallymonitor.core.ApiException
import ar.tallymonitor.core.ErrorCode
import ar.tallymonitor.core.TallyMonitorException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "[::1]", "::1")
private val REDIRECT_STATUS = setOf(301, 302, 303, 307, 308)

/**
 * Consulta pública de la última versión en GitHub (ACTUALIZACIONES_SPEC §3):
 *  1. GET /repos/Black-024/Tally-Monitor/releases/latest (sin redirecciones);
 *  2. GET de update.json y update.json.sig (redirecciones solo según [RedirectPolicy], máximo 3 saltos);
 *  3. la firma se verifica ANTES de leer el contenido; con firma ausente o inválida se descarta todo.
 * Sin API Key, sin cookies, sin Authorization, con tiempo límite y cuerpos acotados. Nunca descarga ni instala nada más.
 * Los errores no incluyen la URL ni el cuerpo.
 *
 * @param publicKeyB64 clave pública de verificación; por defecto la de la app ([UpdateKey]); vacía = «sin configurar»
 * @param assetPrefix prefijo que deben tener las URL de descarga (las pruebas lo apuntan al servidor falso)
 * @param redirectAllowed decide si se sigue una redirección (URL destino, número de salto); las pruebas amplían la lista
 */
class UpdateClient(
    baseUrl: String = UPDATE_BASE_URL,
    private val timeoutMs: Int = 8_000,
    private val publicKeyB64: String = UpdateKey.PUBLIC_KEY_B64,
    private val assetPrefix: String = UPDATE_ASSET_PREFIX,
    private val redirectAllowed: (String, Int) -> Boolean = { url, hop -> RedirectPolicy.isAllowed(url, hop) },
) {
    private val base: String

    init {
        val u = URI(baseUrl)
        require(u.scheme == "https" || (u.scheme == "http" && u.host in LOCAL_HOSTS)) { "Solo HTTPS (HTTP únicamente hacia localhost en pruebas)." }
        base = baseUrl.trimEnd('/')
    }

    /** false = la app no trae clave pública: el aviso queda «sin configurar» y no se consulta nada. */
    val isConfigured: Boolean get() = UpdateVerifier.isConfigured(publicKeyB64)

    /**
     * Trae y verifica el manifiesto de la última Release. Devuelve null si hay que ignorarlo sin error (esquema más nuevo
     * que el que entiende la app, versión distinta de la etiqueta, enlace de otro dominio). Lanza [ApiException] ante un
     * fallo de red, una firma ausente o inválida o un manifiesto mal formado.
     */
    fun latestUpdate(): UpdateManifest? {
        if (!isConfigured) throw ApiException(ErrorCode.INTERNAL)
        val api = get("$base/repos/$UPDATE_REPO/releases/latest", "application/vnd.github+json", UPDATE_MAX_BODY, 0)
        val info = ReleaseParser.parse(String(api, Charsets.UTF_8), assetPrefix) ?: throw ApiException(ErrorCode.BAD_RESPONSE, 200)
        val manifest = get(info.manifestUrl, "application/octet-stream", UPDATE_MAX_MANIFEST, RedirectPolicy.MAX_HOPS)
        val signature = get(info.signatureUrl, "application/octet-stream", UPDATE_MAX_SIGNATURE, RedirectPolicy.MAX_HOPS)
        if (!UpdateVerifier.verify(manifest, String(signature, Charsets.UTF_8), publicKeyB64)) throw ApiException(ErrorCode.BAD_RESPONSE, 200)
        val parsed = ManifestParser.parse(manifest, info.tag)
        if (parsed is ManifestResult.Ok) return parsed.manifest
        if (parsed is ManifestResult.Ignored) return null
        throw ApiException(ErrorCode.BAD_RESPONSE, 200)
    }

    /** Un cuerpo o una redirección (nunca las dos cosas). */
    private class Hop(val body: ByteArray?, val location: String?)

    /** GET de [startUrl] siguiendo a mano, como mucho [maxHops] redirecciones que [redirectAllowed] apruebe. Cada pedido es nuevo y limpio. */
    private fun get(startUrl: String, accept: String, maxBytes: Int, maxHops: Int): ByteArray {
        var current = startUrl
        var hops = 0
        while (true) {
            val hop = request(current, accept, maxBytes, maxHops > 0)
            val body = hop.body
            if (body != null) return body
            val location = hop.location ?: throw ApiException(ErrorCode.BAD_RESPONSE)
            hops++
            val next = try { URI(current).resolve(location).toString() } catch (e: Exception) { throw ApiException(ErrorCode.BAD_RESPONSE) }
            if (hops > maxHops || !redirectAllowed(next, hops)) throw ApiException(ErrorCode.BAD_RESPONSE, 302)      // sin conectar al destino
            current = next
        }
    }

    private fun request(url: String, accept: String, maxBytes: Int, canRedirect: Boolean): Hop {
        val conn = try { URL(url).openConnection() as HttpURLConnection } catch (e: IOException) { throw ApiException(ErrorCode.NETWORK) }
        try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("User-Agent", UPDATE_USER_AGENT)
            val status = conn.responseCode
            if (status in 200..299) return Hop(readBody(conn, status, maxBytes), null)
            if (canRedirect && status in REDIRECT_STATUS) return Hop(null, conn.getHeaderField("Location"))
            throw when {
                status == 403 || status == 429 -> ApiException(ErrorCode.RATE_LIMITED, status)
                status == 404 -> ApiException(ErrorCode.NOT_FOUND, status)
                status >= 500 -> ApiException(ErrorCode.SERVER_ERROR, status)
                else -> ApiException(ErrorCode.BAD_RESPONSE, status)          // incluye 3xx cuando no se admiten redirecciones
            }
        } catch (e: TallyMonitorException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ApiException(ErrorCode.TIMEOUT)
        } catch (e: IOException) {
            throw ApiException(ErrorCode.NETWORK)                                  // nunca se propaga el mensaje (podría incluir la URL)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, status: Int, maxBytes: Int): ByteArray {
        conn.inputStream.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) throw ApiException(ErrorCode.RESPONSE_TOO_LARGE, status)
            }
            return out.toByteArray()
        }
    }
}
