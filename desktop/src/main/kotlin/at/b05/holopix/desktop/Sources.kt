package at.b05.holopix.desktop

import at.b05.holopix.data.Folders
import at.b05.holopix.data.LoadedPhoto
import at.b05.holopix.data.Photo
import at.b05.holopix.data.PhotoSource
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties

/** Fotoliste als JSON zwischenspeichern, damit der Bildschirmschoner nach dem Start sofort Fotos hat. */
private class IndexCache(name: String) {
    private val file = File(Dirs.cache, name)
    val ageMs: Long get() = if (file.exists()) System.currentTimeMillis() - file.lastModified() else Long.MAX_VALUE
    fun load(key: String): List<Photo> = try {
        val o = JSONObject(file.readText())
        if (o.optString("root") != key) emptyList() else {
            val a = o.getJSONArray("p")
            (0 until a.length()).map { val p = a.getJSONArray(it); Photo(p.getString(0), p.getString(1), p.getString(2)) }
        }
    } catch (e: Exception) { emptyList() }
    fun save(key: String, list: List<Photo>) {
        try {
            val a = JSONArray()
            list.forEach { a.put(JSONArray().put(it.url).put(it.folder).put(it.name)) }
            file.writeText(JSONObject().put("root", key).put("p", a).toString())
        } catch (e: Exception) { }
    }
}

private fun readUpTo(input: InputStream, max: Int): ByteArray {
    val buf = ByteArray(max)
    var n = 0
    while (n < max) {
        val r = input.read(buf, n, max - n)
        if (r < 0) break
        n += r
    }
    return buf.copyOf(n)
}

private fun isSkippedName(name: String) =
    name.startsWith(".") || name.startsWith("@") || name == "#recycle" || name == "\$RECYCLE.BIN" || name == "lost+found"

// ---------------------------------------------------------------- Ordner am Rechner

/**
 * Fotos aus Ordnern am Rechner (auch eingebundene Netzlaufwerke, z. B. /mnt/nas oder GVFS).
 * Photo.url = file:///…/foto.jpg, Photo.folder = file:///…/Ordner/ (Schlüssel für Gruppierung und Ausnahmen).
 */
class LocalSource(private val prefs: Prefs) : PhotoSource {
    private val cache = IndexCache("local_index.json")
    val ready: Boolean get() = prefs.localFolders.isNotEmpty()
    @Volatile override var lastError: String? = null
    override val cacheAgeMs: Long get() = cache.ageMs
    private fun key() = prefs.localFolders.joinToString("|")

    override fun loadCachedIndex(): List<Photo> = cache.load(key())

    override suspend fun listPhotos(maxFiles: Int, maxDepth: Int, onBatch: (List<Photo>) -> Unit): List<Photo> = withContext(Dispatchers.IO) {
        val out = ArrayList<Photo>()
        val skip = prefs.excludedFolders
        var lastReport = 0
        var missing = 0
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || out.size >= maxFiles) return
            val folder = folderKey(dir)
            if (skip.isNotEmpty() && Folders.isExcluded(folder, skip)) return
            val children = dir.listFiles() ?: return
            val dirs = ArrayList<File>()
            for (c in children.sortedBy { it.name }) {
                if (isSkippedName(c.name)) continue
                if (c.isDirectory) dirs += c
                else if (c.extension.lowercase() in Images.EXTENSIONS) out += Photo("file://" + c.absolutePath, folder, c.name)
                if (out.size >= maxFiles) break
            }
            if (out.size - lastReport >= 40 || (lastReport == 0 && out.isNotEmpty())) { lastReport = out.size; onBatch(ArrayList(out)) }
            dirs.shuffled().forEach { walk(it, depth + 1) }
        }
        for (path in prefs.localFolders) {
            val d = File(path)
            if (!d.isDirectory) { missing++; lastError = "Ordner nicht gefunden: $path"; continue }
            walk(d, 0)
        }
        if (out.isEmpty() && missing > 0) throw java.io.IOException(lastError)
        cache.save(key(), out)
        out
    }

    override suspend fun probeAspect(photo: Photo): Double? = withContext(Dispatchers.IO) {
        try {
            val head = File(photo.url.removePrefix("file://")).inputStream().use { readUpTo(it, 256 * 1024) }
            Images.aspectFromHead(head) ?: load(photo, 400, null)?.aspect?.toDouble()
        } catch (e: Throwable) {
            lastError = "${photo.name}: ${e.message ?: e.javaClass.simpleName}"; null
        }
    }

    override suspend fun load(photo: Photo, maxEdge: Int, onProgress: ((Long, Long) -> Unit)?): LoadedPhoto? = withContext(Dispatchers.IO) {
        try {
            val f = File(photo.url.removePrefix("file://"))
            if (f.length() > 60L * 1024 * 1024) { lastError = "${photo.name}: Datei größer als 60 MB"; return@withContext null }
            Images.decode(f.readBytes(), photo, maxEdge) ?: run { lastError = "${photo.name}: Bildformat nicht lesbar"; null }
        } catch (e: OutOfMemoryError) {
            lastError = "${photo.name}: zu groß"; null
        } catch (e: Throwable) {
            lastError = "${photo.name}: ${e.message ?: e.javaClass.simpleName}"; null
        }
    }

    companion object {
        /** Ordner-Schlüssel (siehe Folders): file:///pfad/ordner/ */
        fun folderKey(dir: File): String = "file://" + dir.absolutePath.trimEnd('/') + "/"
    }
}

// ---------------------------------------------------------------- SMB-Freigabe

data class SmbStep(val title: String, val ok: Boolean?, val detail: String)

data class SmbTarget(val host: String, val share: String, val path: String) {
    val url: String
        get() = buildString {
            append("smb://").append(host).append('/')
            if (share.isNotEmpty()) append(share).append('/')
            if (path.isNotEmpty()) append(path).append('/')
        }
}

/** SMB-Freigabe (SMB2/3, optional SMB1) über jcifs-ng – wie in der Android-App. */
class SmbSource(private val prefs: Prefs) : PhotoSource {
    private val cache = IndexCache("smb_index.json")
    private var cachedCtx: CIFSContext? = null
    private var ctxKey = ""

    companion object {
        fun parse(hostField: String, shareField: String, pathField: String): SmbTarget {
            val parts = hostField.trim().removePrefix("smb://").removePrefix("SMB://")
                .replace('\\', '/').trim('/').split('/').filter { it.isNotBlank() }
            val host = parts.firstOrNull() ?: ""
            val extra = parts.drop(1) +
                shareField.replace('\\', '/').split('/').filter { it.isNotBlank() } +
                pathField.replace('\\', '/').split('/').filter { it.isNotBlank() }
            return SmbTarget(host, extra.firstOrNull() ?: "", extra.drop(1).joinToString("/"))
        }

        fun explain(e: Throwable): String {
            val chain = generateSequence(e) { it.cause }.take(4).toList()
            val raw = chain.mapNotNull { it.message }.joinToString(" → ").ifBlank { e.javaClass.simpleName }
            val lower = raw.lowercase()
            val hint = when {
                "logon failure" in lower || "bad password" in lower -> "Benutzername oder Passwort falsch."
                "network name cannot be found" in lower || "bad_network_name" in lower -> "Freigabe nicht gefunden – Freigabename prüfen."
                "access is denied" in lower || "access_denied" in lower -> "Zugriff verweigert – Rechte des Benutzers auf die Freigabe prüfen."
                "cannot find the file" in lower || "cannot find the path" in lower || "object_name_not_found" in lower -> "Ordner nicht gefunden – Unterordner prüfen."
                "unknownhost" in lower || e is java.net.UnknownHostException -> "Servername nicht auflösbar – besser die IP-Adresse eintragen."
                "timed out" in lower || "timeout" in lower -> "Zeitüberschreitung – Server nicht erreichbar oder Firewall."
                "connection refused" in lower -> "Verbindung abgelehnt – SMB ist am Server nicht aktiv."
                "dialect" in lower || ("protocol" in lower && "negotiat" in lower) -> "SMB-Version passt nicht – ggf. „Alte NAS (SMB1) erlauben“ einschalten."
                else -> null
            }
            return if (hint != null) "$hint\n($raw)" else raw
        }
    }

    private fun target() = parse(prefs.smbHost, prefs.smbShare, prefs.smbPath)

    /** Alle Netzwerkzugriffe nacheinander – jcifs-ng verträgt viele gleichzeitige Zugriffe schlecht. */
    private val net = java.util.concurrent.Semaphore(1, true)
    private inline fun <T> serial(block: () -> T): T { net.acquire(); try { return block() } finally { net.release() } }

    private fun buildContext(guest: Boolean): CIFSContext {
        val props = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", if (prefs.smbAllowSmb1) "SMB1" else "SMB202")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "15000")
            setProperty("jcifs.smb.client.connTimeout", "8000")
            setProperty("jcifs.smb.client.soTimeout", "20000")
            setProperty("jcifs.resolveOrder", "DNS,BCAST")
            setProperty("jcifs.smb.client.ipcSigningEnforced", "false")
            setProperty("jcifs.smb.client.dfs.disabled", "true")
        }
        val base = BaseContext(PropertyConfiguration(props))
        return when {
            prefs.smbUser.isNotBlank() -> base.withCredentials(NtlmPasswordAuthenticator(prefs.smbDomain.ifBlank { null }, prefs.smbUser, prefs.smbPassword))
            guest -> base.withGuestCrendentials()
            else -> base.withAnonymousCredentials()
        }
    }

    private fun context(): CIFSContext {
        val key = listOf(prefs.smbHost, prefs.smbShare, prefs.smbUser, prefs.smbPassword, prefs.smbDomain, prefs.smbAllowSmb1, prefs.smbGuest).joinToString("|")
        cachedCtx?.let { if (key == ctxKey) return it }
        return buildContext(prefs.smbGuest).also { cachedCtx = it; ctxKey = key }
    }

    @Volatile override var lastError: String? = null
    override val cacheAgeMs: Long get() = cache.ageMs
    override fun loadCachedIndex(): List<Photo> = cache.load(target().url)

    override suspend fun listPhotos(maxFiles: Int, maxDepth: Int, onBatch: (List<Photo>) -> Unit): List<Photo> = withContext(Dispatchers.IO) {
        val ctx = context()
        val out = ArrayList<Photo>()
        var lastReport = 0
        val skip = prefs.excludedFolders
        fun walk(url: String, depth: Int) {
            if (depth > maxDepth || out.size >= maxFiles) return
            if (skip.isNotEmpty() && Folders.isExcluded(Folders.key(url), skip)) return
            val dir = SmbFile(url, ctx)
            val children = try { serial { dir.listFiles() } } catch (e: Exception) { if (depth == 0) throw e else emptyArray() }
            val dirs = ArrayList<String>()
            for (c in children) {
                val name = c.name.trimEnd('/')
                if (isSkippedName(name)) { c.close(); continue }
                if (c.name.endsWith("/")) dirs += c.path
                else if (name.substringAfterLast('.', "").lowercase() in Images.EXTENSIONS) out += Photo(c.path, url, name)
                c.close()
                if (out.size >= maxFiles) break
            }
            dir.close()
            if (out.size - lastReport >= 40 || (lastReport == 0 && out.isNotEmpty())) { lastReport = out.size; onBatch(ArrayList(out)) }
            dirs.shuffled().forEach { walk(it, depth + 1) }
        }
        walk(target().url, 0)
        cache.save(target().url, out)
        out
    }

    private fun file(photo: Photo, ctx: CIFSContext): SmbFile =
        if (photo.folder.isNotBlank()) SmbFile(SmbFile(photo.folder, ctx), photo.name) else SmbFile(photo.url, ctx)

    override suspend fun probeAspect(photo: Photo): Double? = try {
        kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            val head = serial { file(photo, context()).use { f -> f.inputStream.use { readUpTo(it, 192 * 1024) } } }
            Images.aspectFromHead(head)
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        lastError = "${photo.name}: " + explain(e); null
    }

    override suspend fun load(photo: Photo, maxEdge: Int, onProgress: ((Long, Long) -> Unit)?): LoadedPhoto? = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        try {
            val bytes = serial {
                file(photo, context()).use { f ->
                    val len = f.length()
                    if (len > 60L * 1024 * 1024) return@use null
                    if (len <= 0) return@use f.inputStream.use { it.readBytes() }
                    val out = ByteArray(len.toInt())
                    var n = 0
                    f.inputStream.use { input ->
                        while (n < out.size) {
                            if (Thread.interrupted()) throw InterruptedException()
                            val r = input.read(out, n, minOf(out.size - n, 1 shl 20))
                            if (r < 0) break
                            n += r
                            onProgress?.invoke(n.toLong(), len)
                        }
                    }
                    if (n < out.size) out.copyOf(n) else out
                }
            } ?: run { lastError = "${photo.name}: Datei größer als 60 MB"; return@runInterruptible null }
            Images.decode(bytes, photo, maxEdge) ?: run { lastError = "${photo.name}: Bildformat nicht lesbar"; null }
        } catch (e: InterruptedException) {
            null
        } catch (e: Throwable) {
            lastError = "${photo.name}: " + explain(e); null
        }
    }

    /** Verbindungstest Schritt für Schritt (Server, Port 445, Anmeldung, Ordner, Testbild). */
    suspend fun diagnose(report: (List<SmbStep>) -> Unit) = withContext(Dispatchers.IO) {
        val steps = ArrayList<SmbStep>()
        fun push(s: SmbStep) {
            if (steps.isNotEmpty() && steps.last().ok == null) steps[steps.lastIndex] = s else steps += s
            report(ArrayList(steps))
        }
        val t = target()
        if (t.host.isBlank()) { push(SmbStep("Eingaben", false, "Kein Server eingetragen.")); return@withContext }
        push(SmbStep("Eingaben", true, "Adresse: ${t.url}"))
        push(SmbStep("Server finden", null, "…"))
        val ip = try { InetAddress.getByName(t.host).hostAddress } catch (e: Exception) {
            push(SmbStep("Server finden", false, "„${t.host}“ nicht gefunden – IP-Adresse statt Namen verwenden.")); return@withContext
        }
        push(SmbStep("Server finden", true, "${t.host} → $ip"))
        push(SmbStep("SMB-Port 445", null, "…"))
        try { Socket().use { it.connect(InetSocketAddress(ip, 445), 4000) } } catch (e: Exception) {
            push(SmbStep("SMB-Port 445", false, "nicht erreichbar (${e.message}) – SMB am Server aktiv? Firewall?")); return@withContext
        }
        push(SmbStep("SMB-Port 445", true, "erreichbar"))
        if (t.share.isBlank()) { push(SmbStep("Freigabe", false, "Bitte eine Freigabe eintragen.")); return@withContext }
        push(SmbStep("Anmeldung & Ordner", null, "…"))
        cachedCtx = null
        val entries = try { SmbFile(t.url, context()).use { it.listFiles().toList() } } catch (e: Exception) {
            push(SmbStep("Anmeldung & Ordner", false, explain(e))); return@withContext
        }
        val dirs = entries.filter { it.name.endsWith("/") }
        val imgs = entries.filter { !it.name.endsWith("/") && it.name.substringAfterLast('.', "").lowercase() in Images.EXTENSIONS }
        push(SmbStep("Anmeldung & Ordner", true, "${imgs.size} Fotos, ${dirs.size} Unterordner direkt im Ordner"))
        val test = imgs.firstOrNull()
        if (test == null) { push(SmbStep("Testbild", true, "Kein Foto direkt im Ordner – Unterordner werden beim Einlesen durchsucht.")); return@withContext }
        push(SmbStep("Testbild", null, "…"))
        val p = Photo(test.path, t.url, test.name.trimEnd('/'))
        val img = load(p, 800, null)
        push(if (img != null) SmbStep("Testbild", true, "${p.name} geladen (${img.image.width}×${img.image.height})")
             else SmbStep("Testbild", false, lastError ?: "nicht lesbar"))
    }
}

// ---------------------------------------------------------------- beide zusammen

/** Ordner am Rechner und SMB-Freigabe zusammen – jeweils nur, wenn eingerichtet. */
class MultiSource(private val smb: SmbSource, val local: LocalSource, private val prefs: Prefs) : PhotoSource {
    private fun isLocal(p: Photo) = p.url.startsWith("file://")
    val ready: Boolean get() = prefs.smbConfigured || local.ready

    override var lastError: String?
        get() = local.lastError ?: smb.lastError
        set(v) { smb.lastError = v; local.lastError = v }

    override val cacheAgeMs: Long get() = maxOf(if (prefs.smbConfigured) smb.cacheAgeMs else 0L, if (local.ready) local.cacheAgeMs else 0L)

    override fun loadCachedIndex(): List<Photo> =
        (if (local.ready) local.loadCachedIndex() else emptyList()) + (if (prefs.smbConfigured) smb.loadCachedIndex() else emptyList())

    override suspend fun listPhotos(maxFiles: Int, maxDepth: Int, onBatch: (List<Photo>) -> Unit): List<Photo> {
        var localList = emptyList<Photo>()
        var firstError: Exception? = null
        if (local.ready) try {
            localList = local.listPhotos(maxFiles, maxDepth, onBatch)
            if (localList.isNotEmpty()) onBatch(localList)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { firstError = e }
        var smbList = emptyList<Photo>()
        if (prefs.smbConfigured) try {
            smbList = smb.listPhotos(maxFiles, maxDepth) { b -> onBatch(localList + b) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (localList.isEmpty()) throw e }
        if (localList.isEmpty() && smbList.isEmpty()) firstError?.let { throw it }
        return localList + smbList
    }

    override suspend fun probeAspect(photo: Photo): Double? = if (isLocal(photo)) local.probeAspect(photo) else smb.probeAspect(photo)
    override suspend fun load(photo: Photo, maxEdge: Int, onProgress: ((Long, Long) -> Unit)?): LoadedPhoto? =
        if (isLocal(photo)) local.load(photo, maxEdge, onProgress) else smb.load(photo, maxEdge, onProgress)
}
