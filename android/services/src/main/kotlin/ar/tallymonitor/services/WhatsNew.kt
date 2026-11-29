package ar.tallymonitor.services

import ar.tallymonitor.api.Versioning

/** Qué hacer con la ventana «¿Qué hay de nuevo?» al abrir la app: nada, solo guardar la versión, o mostrarla y guardar. */
data class WhatsNewPlan(val action: Action, val version: String) {
    enum class Action { NONE, SAVE_ONLY, SHOW }
}

/** Reglas de la ventana «¿Qué hay de nuevo?» (ACTUALIZACIONES_SPEC §5). Puras: la interfaz lee los archivos empaquetados. */
object WhatsNew {
    /** «1.0.0-debug» → «1.0.0»; «» si no se entiende. */
    fun normalize(versionName: String?): String = Versioning.normalizeInstalled(versionName) ?: ""

    /**
     * @param lastSeen ajuste `last_seen_version` («» = primera instalación)
     * @param versionName versionName instalado (PackageManager)
     * Primera instalación → solo guardar; distinta de la instalada → mostrar las novedades de la instalada; igual → nada.
     */
    fun plan(lastSeen: String, versionName: String?): WhatsNewPlan {
        val installed = normalize(versionName)
        if (installed.isEmpty()) return WhatsNewPlan(WhatsNewPlan.Action.NONE, "")
        if (lastSeen.isEmpty()) return WhatsNewPlan(WhatsNewPlan.Action.SAVE_ONLY, installed)
        if (lastSeen == installed) return WhatsNewPlan(WhatsNewPlan.Action.NONE, installed)
        return WhatsNewPlan(WhatsNewPlan.Action.SHOW, installed)
    }
}
