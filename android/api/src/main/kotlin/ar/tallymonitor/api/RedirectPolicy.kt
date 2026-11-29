package ar.tallymonitor.api

import java.net.URI

/**
 * Lista blanca de redirecciones al descargar update.json y update.json.sig (ACTUALIZACIONES_SPEC §3.3).
 * GitHub redirige a su CDN: se permite SOLO hacia https y a estos hosts, hasta 3 saltos, nunca a http.
 * La integridad la garantiza la firma, no el canal. Función pura: se prueba sin red.
 */
object RedirectPolicy {
    const val MAX_HOPS = 3
    private const val MAX_URL = 4096                         // las URL firmadas de la CDN son largas
    val ALLOWED_HOSTS: Set<String> = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** @param target la URL absoluta a la que apunta `Location` @param hop número de salto (1 = la primera redirección) */
    fun isAllowed(target: String, hop: Int = 1): Boolean {
        if (hop < 1 || hop > MAX_HOPS) return false
        if (target.length > MAX_URL || target.any { it <= ' ' || it == '\u007f' || it == '\\' }) return false
        val uri = try { URI(target) } catch (e: Exception) { return false }
        if (uri.scheme?.lowercase() != "https") return false
        if (uri.rawUserInfo != null) return false             // «https://github.com@otro.com/»
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase() ?: return false
        return host in ALLOWED_HOSTS
    }
}
