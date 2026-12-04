package at.b05.holopix.desktop

import at.b05.holopix.data.Http
import at.b05.holopix.data.fetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Updates für die Linux-Version: neue Releases auf GitHub (b05at/HOLOPIX) finden, passendes Paket (.deb/.rpm)
 * herunterladen und mit pkexec installieren (Passwortabfrage des Systems), danach HOLOPIX neu starten.
 */
object Updater {
    const val REPO = "b05at/HOLOPIX"

    data class Info(val version: String, val url: String, val fileName: String, val page: String)

    val current: String by lazy {
        try { Updater::class.java.getResource("/holopix-version.txt")?.readText()?.trim() } catch (e: Exception) { null } ?: "0.0.0"
    }

    /** Wie ist HOLOPIX installiert? "deb", "rpm" oder null (z. B. aus dem Quellcode gestartet). */
    val packageKind: String? by lazy {
        when {
            Sh.has("dpkg") && Sh.run("dpkg", "-s", "holopix") != null -> "deb"
            Sh.has("rpm") && Sh.run("rpm", "-q", "holopix") != null -> "rpm"
            else -> null
        }
    }

    private fun parts(v: String) = v.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    fun newer(a: String, b: String): Boolean {
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    suspend fun check(): Info? {
        val o = JSONObject(Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json").build().fetch())
        val tag = o.optString("tag_name").removePrefix("v")
        if (tag.isBlank() || !newer(tag, current)) return null
        val kind = packageKind ?: "deb"
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name")
            if (name.endsWith(".$kind", ignoreCase = true)) return Info(tag, a.optString("browser_download_url"), name, o.optString("html_url"))
        }
        return null
    }

    /** Herunterladen und installieren. Gibt eine Fehlermeldung zurück (null = erfolgreich). */
    suspend fun install(info: Info, progress: (Float) -> Unit): String? = withContext(Dispatchers.IO) {
        val file = File(Dirs.cache, info.fileName)
        try {
            Http.client.newCall(Request.Builder().url(info.url).build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext "Download fehlgeschlagen (HTTP ${r.code})"
                val body = r.body ?: return@withContext "Download leer"
                val total = body.contentLength().coerceAtLeast(1)
                file.outputStream().use { out ->
                    body.byteStream().use { inp ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n); done += n
                            progress((done.toFloat() / total).coerceAtMost(1f))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            return@withContext "Download fehlgeschlagen: ${e.message}"
        }
        if (!Sh.has("pkexec")) return@withContext "pkexec fehlt – Paket liegt unter ${file.absolutePath}, bitte von Hand installieren."
        val cmd = when {
            info.fileName.endsWith(".deb") && Sh.has("apt-get") -> listOf("pkexec", "apt-get", "install", "-y", "--allow-downgrades", file.absolutePath)
            info.fileName.endsWith(".deb") -> listOf("pkexec", "dpkg", "-i", file.absolutePath)
            Sh.has("dnf") -> listOf("pkexec", "dnf", "install", "-y", file.absolutePath)
            Sh.has("zypper") -> listOf("pkexec", "zypper", "--non-interactive", "install", "--allow-unsigned-rpm", file.absolutePath)
            else -> listOf("pkexec", "rpm", "-U", file.absolutePath)
        }
        val out = Sh.run(*cmd.toTypedArray(), timeoutMs = 15 * 60_000L)
        if (out == null) "Installation abgebrochen oder fehlgeschlagen (Paket: ${file.absolutePath})" else null
    }
}
