package it.backlog.app.data

import android.content.Context
import it.backlog.core.BROWSER_UA
import it.backlog.core.JSON
import it.backlog.core.MediaWiki
import it.backlog.core.SavedWeb
import it.backlog.core.imageUrls
import it.backlog.core.replaceImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Copie offline delle wiki: ogni pagina è salvata già convertita (testo, tabelle, schede) in un file JSON,
 * con le immagini scaricate a parte. Un indice dei titoli permette di cercare anche senza connessione.
 * Cartella: files/offline/<wiki>/ (una per wiki, per indirizzo dell'API).
 */
class OfflineStore(private val ctx: Context) {

    @Serializable
    data class Download(
        val api: String, val siteName: String, val mode: String, val total: Int, val done: Int,
        val running: Boolean, val withImages: Boolean, val error: String? = null, val finished: Boolean = false,
    )

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    private fun key(title: String) = title.trim().replace('_', ' ').lowercase()
    private val root get() = File(ctx.filesDir, "offline").apply { mkdirs() }
    fun wikiDir(api: String) = File(root, hash(api)).apply { mkdirs() }
    private fun pageFile(api: String, title: String) = File(wikiDir(api), hash(key(title)) + ".json")
    private fun imgDir(api: String) = File(wikiDir(api), "img").apply { mkdirs() }

    // ---------- indice dei titoli (chiave minuscola -> titolo) ----------
    private val indexSer = MapSerializer(String.serializer(), String.serializer())
    private val indexes = ConcurrentHashMap<String, MutableMap<String, String>>()
    private fun indexFile(api: String) = File(wikiDir(api), "index.json")

    @Synchronized
    fun index(api: String): MutableMap<String, String> = indexes.getOrPut(api) {
        runCatching { JSON.decodeFromString(indexSer, indexFile(api).readText()).toMutableMap() }.getOrDefault(mutableMapOf())
    }

    @Synchronized
    private fun saveIndex(api: String) {
        val tmp = File(wikiDir(api), "index.json.tmp")
        tmp.writeText(JSON.encodeToString(indexSer, index(api)))
        tmp.renameTo(indexFile(api))
    }

    fun has(api: String, title: String) = index(api).containsKey(key(title))
    fun count(api: String) = index(api).size

    fun load(api: String, title: String): MediaWiki.Page? {
        val f = pageFile(api, index(api)[key(title)] ?: title)
        if (!f.exists()) return null
        return runCatching { JSON.decodeFromString(MediaWiki.Page.serializer(), f.readText()) }.getOrNull()
    }

    /** Ricerca offline: titoli che contengono tutte le parole scritte. */
    fun search(api: String, q: String, limit: Int = 50): List<String> {
        val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return index(api).filterKeys { k -> words.all { k.contains(it) } }.values
            .sortedWith(compareBy({ !it.lowercase().startsWith(words[0]) }, { it.length })).take(limit)
    }

    /** Salva una pagina (con le immagini, se richiesto). [asked] è il titolo usato per aprirla (può essere un redirect). */
    suspend fun save(api: String, page: MediaWiki.Page, asked: String?, withImages: Boolean, client: OkHttpClient) = withContext(Dispatchers.IO) {
        var blocks = page.blocks
        if (withImages) {
            val map = HashMap<String, String>()
            for (u in blocks.imageUrls()) {
                if (u.startsWith("file://")) continue
                val ext = u.substringBefore('?').substringBefore("/revision").substringAfterLast('.', "img").lowercase().filter { it.isLetter() }.take(4).ifEmpty { "img" }
                val f = File(imgDir(api), hash(u) + "." + ext)
                if (!f.exists()) runCatching {
                    client.newCall(Request.Builder().url(u).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
                        if (r.isSuccessful) f.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                    }
                }
                if (f.exists() && f.length() > 0) map[u] = "file://" + f.absolutePath
            }
            blocks = blocks.replaceImages(map)
        }
        val p = page.copy(blocks = blocks)
        pageFile(api, page.title).writeText(JSON.encodeToString(MediaWiki.Page.serializer(), p))
        synchronized(this@OfflineStore) {
            index(api)[key(page.title)] = page.title
            if (asked != null && key(asked) != key(page.title)) index(api)[key(asked)] = page.title
        }
        saveIndex(api)
    }

    fun delete(api: String, title: String) {
        val t = index(api)[key(title)] ?: return
        pageFile(api, t).delete()
        synchronized(this) { index(api).entries.removeAll { it.value == t } }
        saveIndex(api)
    }

    fun deleteWiki(api: String) {
        wikiDir(api).deleteRecursively()
        indexes.remove(api)
        setDownload(api, null)
    }

    fun sizeMb(api: String): Double = wikiDir(api).walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576.0

    // ---------- pagine web salvate dal browser interno ----------
    private val webSer = kotlinx.serialization.builtins.ListSerializer(SavedWeb.serializer())
    private val webPrefs = ctx.getSharedPreferences("offline-web", Context.MODE_PRIVATE)
    private val _web = MutableStateFlow(runCatching { JSON.decodeFromString(webSer, webPrefs.getString("pagine", "[]")!!) }.getOrDefault(emptyList()))
    val webPages: StateFlow<List<SavedWeb>> = _web.asStateFlow()
    private fun saveWeb() { webPrefs.edit().putString("pagine", JSON.encodeToString(webSer, _web.value)).apply() }

    private val webDir get() = File(root, "web").apply { mkdirs() }
    fun webArchiveFile(url: String) = File(webDir, hash(url) + ".mht")
    fun webImageFile(url: String) = File(webDir, hash(url) + "-" + System.currentTimeMillis() + ".jpg")
    /** Il browser interno apre dal telefono solo i file salvati qui. */
    fun isWebFile(uri: String) = uri.startsWith("file://") && runCatching { File(uri.removePrefix("file://")).canonicalFile.parentFile == webDir.canonicalFile }.getOrDefault(false)

    @Synchronized
    fun addWeb(p: SavedWeb) {
        val before = _web.value.firstOrNull { it.url == p.url }?.images.orEmpty()
        _web.value = SavedWeb.add(_web.value, p)
        val kept = _web.value.first().images.toSet()
        before.filter { it !in kept }.forEach { File(it).delete() }
        saveWeb()
    }

    fun webFor(vararg url: String): SavedWeb? = SavedWeb.forUrl(_web.value.filter { File(it.main).exists() }, *url)

    @Synchronized
    fun removeWeb(url: String) {
        _web.value.filter { it.url == url }.forEach { p -> (p.images + p.file).filter { it.isNotEmpty() }.forEach { File(it).delete() } }
        _web.value = _web.value.filter { it.url != url }
        saveWeb()
    }

    // ---------- stato dei download completi ----------
    private val prefs = ctx.getSharedPreferences("offline", Context.MODE_PRIVATE)
    private val dlSer = MapSerializer(String.serializer(), Download.serializer())
    private val _downloads = MutableStateFlow(runCatching { JSON.decodeFromString(dlSer, prefs.getString("downloads", "{}")!!) }.getOrDefault(emptyMap()))
    val downloads: StateFlow<Map<String, Download>> = _downloads.asStateFlow()

    @Synchronized
    fun setDownload(api: String, d: Download?) {
        _downloads.value = if (d == null) _downloads.value - api else _downloads.value + (api to d)
        prefs.edit().putString("downloads", JSON.encodeToString(dlSer, _downloads.value)).apply()
    }
}
