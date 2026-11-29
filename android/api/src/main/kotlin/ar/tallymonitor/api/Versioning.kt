package ar.tallymonitor.api

/** Versión «x.y.z». Se compara por número (1.10.0 es mayor que 1.9.0), no como texto. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int =
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

    /** «1.2.3» (sin «v» ni sufijos). */
    val text: String get() = "$major.$minor.$patch"
}

/** Comparación de versiones «1.2.3» con o sin «v» (igual que la versión de escritorio). Sin dependencias. */
object Versioning {
    private val STRICT = Regex("^v?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})$")
    private val INSTALLED = Regex("^v?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})(?:[-+].*)?$")

    /** «1.2.3» o «v1.2.3». Cualquier otra cosa (incluidos «1.2», «1.2.3-beta» o texto suelto) da null. */
    fun parse(text: String?): Version? = toVersion(STRICT.matchEntire((text ?: "").trim()))

    /**
     * Versión de la app instalada: igual que [parse], pero tolera un sufijo tras un guion o un «+»
     * (p. ej. «1.0.0-debug», que es el versionName de la compilación de depuración).
     */
    fun parseInstalled(text: String?): Version? = toVersion(INSTALLED.matchEntire((text ?: "").trim()))

    /** La versión instalada normalizada («1.0.0-debug» → «1.0.0»), o null si no se entiende. */
    fun normalizeInstalled(text: String?): String? = parseInstalled(text)?.text

    /** true solo si las dos versiones se entienden y [candidate] es estrictamente mayor que [current]. */
    fun isNewer(candidate: String?, current: String?): Boolean {
        val a = parse(candidate) ?: return false
        val b = parseInstalled(current) ?: return false
        return a > b
    }

    private fun toVersion(m: MatchResult?): Version? {
        if (m == null) return null
        val (a, b, c) = m.destructured
        return Version(a.toInt(), b.toInt(), c.toInt())
    }
}
