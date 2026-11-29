package ar.tallymonitor.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ar.tallymonitor.services.RELEASE_PAGE_PREFIX

/**
 * versionName de la app (p. ej. «1.0.0»). BuildConfig no está habilitado, así que se lee del PackageManager.
 * Si no se puede leer devuelve «» y entonces el aviso nunca dice que hay una versión nueva.
 */
@Suppress("DEPRECATION")
fun appVersionName(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}

/**
 * Abre la página de la Release en el navegador (Intent ACTION_VIEW). Es lo único que hace el aviso con el enlace: nunca descarga ni instala.
 * Por las dudas, vuelve a comprobar que el enlace sea de la página del proyecto en GitHub.
 */
fun openReleasePage(context: Context, url: String, onFail: () -> Unit) {
    if (!url.startsWith(RELEASE_PAGE_PREFIX)) { onFail(); return }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (e: RuntimeException) {                 // p. ej. ActivityNotFoundException: no hay navegador
        onFail()
    }
}

private fun noBrowserText() = tr("No encontré un navegador para abrir la página.", "I couldn't find a browser to open the page.")

/** Novedades de [version] empaquetadas en la app (assets/novedades/<versión>.json). */
data class WhatsNewNotes(val version: String, val es: List<String>, val en: List<String>) {
    /** Novedades en el idioma pedido; si falta, las del otro. */
    fun notesFor(english: Boolean): List<String> = if (english) en.ifEmpty { es } else es.ifEmpty { en }
}

private val VERSION_RE = Regex("^[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}$")

/**
 * Lee assets/novedades/<versión>.json (`{"version","es":[…],"en":[…]}`) con AssetManager y org.json. No necesita red.
 * Devuelve null si el archivo no existe, no se puede leer, está mal formado o su `version` no coincide: entonces no se muestra nada.
 */
fun loadWhatsNew(context: Context, version: String): WhatsNewNotes? {
    if (!VERSION_RE.matches(version)) return null
    return try {
        val text = context.assets.open("novedades/$version.json").use { String(it.readBytes(), Charsets.UTF_8) }
        parseWhatsNew(text, version)
    } catch (e: Exception) {                         // IOException (no existe), JSONException, etc.
        null
    }
}

internal fun parseWhatsNew(text: String, version: String): WhatsNewNotes? {
    val o = org.json.JSONObject(text)
    if (o.optString("version", "") != version) return null
    val es = jsonStrings(o.optJSONArray("es"))
    val en = jsonStrings(o.optJSONArray("en"))
    if (es.isEmpty() && en.isEmpty()) return null
    return WhatsNewNotes(version, es, en)
}

private fun jsonStrings(a: org.json.JSONArray?): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until minOf(a.length(), 40)) {
        val s = a.optString(i, "")
        if (s.isNotBlank()) out += s.take(300)
    }
    return out
}

/**
 * Ventanas de actualización, una sola a la vez: primero «Versión nueva. Tally Monitor X.Y.Z — ¿Qué hay de nuevo?» (tras actualizar)
 * y, si no hay, «Tally Monitor X.Y.Z disponible» (con Actualizar / Más tarde). También dispara la comprobación de «¿Qué hay de nuevo?» al abrir.
 */
@Composable
fun UpdateDialogs(vm: MainViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.checkWhatsNewOnStart(appVersionName(ctx)) { v -> loadWhatsNew(ctx, v) } }
    val whats by vm.whatsNew.collectAsStateWithLifecycle()
    val prompt by vm.updatePrompt.collectAsStateWithLifecycle()
    val w = whats
    val p = prompt
    val english = I18n.current == Lang.EN
    if (w != null) {
        AlertDialog(
            onDismissRequest = { vm.dismissWhatsNew() },
            title = { Text(tr("Versión nueva. Tally Monitor ${w.version} — ¿Qué hay de nuevo?", "New version. Tally Monitor ${w.version} — What's new?")) },
            text = { NotesList(w.notesFor(english)) },
            confirmButton = { TextButton({ vm.dismissWhatsNew() }) { Text(tr("Entendido", "Got it"), color = t().action) } },
        )
    } else if (p != null) {
        val url = p.url
        AlertDialog(
            onDismissRequest = { vm.answerUpdatePrompt(true) },
            title = { Text(tr("Tally Monitor ${p.latest ?: ""} disponible", "Tally Monitor ${p.latest ?: ""} available")) },
            text = { NotesList(p.notesFor(english)) },
            confirmButton = {
                TextButton({
                    vm.answerUpdatePrompt(false)
                    if (url != null) openReleasePage(ctx, url) { vm.message.value = noBrowserText() }
                }) { Text(tr("Actualizar", "Update"), color = t().action) }
            },
            dismissButton = { TextButton({ vm.answerUpdatePrompt(true) }) { Text(tr("Más tarde", "Later")) } },
        )
    }
}

@Composable
private fun NotesList(notes: List<String>) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        for (n in notes) {
            Text("• $n", color = t().text)
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** Ajustes › Actualizaciones: interruptor (activado por defecto), «Buscar ahora» y, si hay versión nueva, el texto, las novedades y el botón para abrir su página. */
@Composable
fun UpdateSettingsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val on by vm.updateCheckOn.collectAsStateWithLifecycle()
    val status by vm.updateStatus.collectAsStateWithLifecycle()
    val searching by vm.updateSearching.collectAsStateWithLifecycle()
    AppCard {
        Section(tr("Actualizaciones", "Updates"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Avisarme si hay una versión nueva", "Let me know if there's a new version"), color = t().text, modifier = Modifier.weight(1f))
            Switch(on, { vm.setUpdateCheck(it) })
        }
        Spacer(Modifier.height(8.dp))
        Muted(updatePrivacyNote())
        Spacer(Modifier.height(10.dp))
        PillButton(if (searching) tr("Buscando…", "Checking…") else tr("Buscar ahora", "Check now"), { vm.checkUpdateNow(appVersionName(ctx)) }, enabled = !searching, primary = false)
        val s = status
        if (s != null && !searching) {
            Spacer(Modifier.height(10.dp))
            when (s.state) {
                "available" -> {
                    Text(tr("Hay una versión nueva: ${s.latest ?: ""}", "A new version is available: ${s.latest ?: ""}"), color = t().text, fontWeight = FontWeight.Bold)
                    for (n in s.notesFor(I18n.current == Lang.EN)) Muted("• $n")
                    val url = s.url
                    if (url != null) {
                        Spacer(Modifier.height(8.dp))
                        PillButton(tr("Actualizar", "Update"), { openReleasePage(ctx, url) { vm.message.value = noBrowserText() } })
                    }
                }
                "up_to_date" -> Muted(tr("Tenés la última versión.", "You have the latest version."))
                "unconfigured" -> Muted(tr("Las actualizaciones todavía no están configuradas en esta versión de la app.", "Updates are not set up yet in this version of the app."))
                "error" -> Muted(tr("No se pudo consultar ahora. Probá de nuevo más tarde.", "Couldn't check right now. Try again later."))
                else -> {}
            }
        }
    }
}

/** Nota de privacidad de Ajustes › Actualizaciones. */
fun updatePrivacyNote(): String = tr(
    "Consulta la lista pública de versiones en GitHub (GitHub ve tu dirección IP); no se envía ningún dato tuyo, ni tu API Key. Solo muestra lo que viene firmado por Tally Monitor y, como mucho, consulta una vez por hora al abrir la app. Nunca descarga ni instala nada: «Actualizar» abre la página de la versión en tu navegador. Podés apagarla.",
    "It looks up the public list of releases on GitHub (GitHub sees your IP address); none of your data is sent, not even your API Key. It only shows what is signed by Tally Monitor and checks at most once an hour when you open the app. It never downloads or installs anything: «Update» opens the release page in your browser. You can turn it off.")

/** Inicio: tarjeta discreta, mientras el aviso esté activado y haya una versión nueva (sigue hasta actualizar). */
@Composable
fun UpdateHomeCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val on by vm.updateCheckOn.collectAsStateWithLifecycle()
    val status by vm.updateStatus.collectAsStateWithLifecycle()
    val s = status
    val url = s?.url
    if (!on || s == null || s.state != "available" || url == null) return
    AppCard {
        Text(tr("Hay una versión nueva: ${s.latest ?: ""}", "A new version is available: ${s.latest ?: ""}"), color = t().text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Muted(tr("La app no descarga ni instala nada: la página de la versión se abre en tu navegador.", "The app doesn't download or install anything: the release page opens in your browser."))
        Spacer(Modifier.height(10.dp))
        PillButton(tr("Actualizar", "Update"), { openReleasePage(ctx, url) { vm.message.value = noBrowserText() } }, primary = false)
    }
}
