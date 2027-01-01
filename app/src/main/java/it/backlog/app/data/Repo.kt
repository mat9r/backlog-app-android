package it.backlog.app.data

import it.backlog.core.UsatoResult
import android.content.Context
import it.backlog.core.Catalog
import it.backlog.core.EsitoFonte
import it.backlog.core.Game
import it.backlog.core.JSON
import it.backlog.core.NintendoEu
import it.backlog.core.Releases
import it.backlog.core.UsciteData
import it.backlog.core.gameFromJson
import it.backlog.core.toJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/** Tutti i dati dell'app: giochi (database sul telefono), cataloghi per la ricerca, calendario delle uscite, impostazioni. */
class Repo(private val ctx: Context) {
    private val db = BacklogDb.create(ctx)
    private val dao = db.games()
    private val prefs = ctx.getSharedPreferences("backlog", Context.MODE_PRIVATE)
    private val writeLock = Mutex()

    // ---------- giochi ----------
    val games: Flow<List<Game>> = dao.all().map { rows -> rows.mapNotNull { runCatching { gameFromJson(it.json) }.getOrNull() } }

    suspend fun allGames(): List<Game> = dao.allNow().mapNotNull { runCatching { gameFromJson(it.json) }.getOrNull() }
    suspend fun game(id: String): Game? = dao.get(id)?.let { runCatching { gameFromJson(it.json) }.getOrNull() }

    private fun changed() = it.backlog.app.widget.BacklogWidget.poke(ctx)

    suspend fun save(g: Game) = writeLock.withLock { dao.upsert(g.row()) }.also { changed() }

    /** Modifica un gioco già salvato, rileggendolo subito prima (così non si perdono modifiche fatte nel frattempo). */
    suspend fun update(id: String, f: (Game) -> Game) = writeLock.withLock {
        val cur = dao.get(id)?.let { gameFromJson(it.json) } ?: return@withLock
        val next = f(cur)
        if (next != cur) { dao.upsert(next.row()); changed() }
    }

    suspend fun delete(id: String) = writeLock.withLock { dao.delete(id) }.also { changed() }

    suspend fun importAll(list: List<Game>, replace: Boolean) = writeLock.withLock {
        val rows = list.map { it.row() }
        if (replace) dao.replaceAll(rows) else dao.upsertAll(rows)
        changed()
    }

    private fun Game.row() = GameRow(id, titolo, toJson(), System.currentTimeMillis())

    // ---------- impostazioni ----------
    private val _obiettivo = MutableStateFlow(prefs.getInt("obiettivo", 0))
    val obiettivoFlow: StateFlow<Int> = _obiettivo.asStateFlow()
    var obiettivo: Int
        get() = _obiettivo.value
        set(v) { prefs.edit().putInt("obiettivo", v).apply(); _obiettivo.value = v }

    /** Cartella del backup automatico (indirizzo del documento ad albero), null = disattivato. */
    var backupFolder: String?
        get() = prefs.getString("backupFolder", null)
        set(v) { prefs.edit().putString("backupFolder", v).apply(); _backupInfo.value = info() }
    var lastAutoBackup: String?
        get() = prefs.getString("lastAutoBackup", null)
        set(v) { prefs.edit().putString("lastAutoBackup", v).apply(); _backupInfo.value = info() }
    data class BackupInfo(val folder: String?, val last: String?)
    private fun info() = BackupInfo(prefs.getString("backupFolder", null), prefs.getString("lastAutoBackup", null))
    private val _backupInfo = MutableStateFlow(info())
    val backupInfo: StateFlow<BackupInfo> = _backupInfo.asStateFlow()

    private val _esiti = MutableStateFlow(loadEsiti())
    val esiti: StateFlow<List<EsitoFonte>> = _esiti.asStateFlow()
    private fun loadEsiti(): List<EsitoFonte> =
        runCatching { JSON.decodeFromString(ListSerializer(EsitoFonte.serializer()), prefs.getString("esiti", "[]")!!) }.getOrDefault(emptyList())

    fun setEsito(e: EsitoFonte) {
        val list = _esiti.value.filter { it.fonte != e.fonte } + e
        _esiti.value = list
        prefs.edit().putString("esiti", JSON.encodeToString(ListSerializer(EsitoFonte.serializer()), list)).apply()
    }

    var steamKey: String
        get() = prefs.getString("steamKey", "") ?: ""
        set(v) { prefs.edit().putString("steamKey", v.trim()).apply() }
    var steamProfile: String
        get() = prefs.getString("steamProfile", "") ?: ""
        set(v) {
            if (v.trim() != steamProfile) prefs.edit().remove("steamId64").apply()
            prefs.edit().putString("steamProfile", v.trim()).apply()
        }
    /** SteamID64 ricavato dal profilo (per gli obiettivi), salvato per non chiederlo ogni volta. */
    var steamId64: String?
        get() = prefs.getString("steamId64", null)
        set(v) { prefs.edit().putString("steamId64", v).apply() }

    /** Ha PC Game Pass? Se no, l'app non ne parla. */
    private val _gamePass = MutableStateFlow(prefs.getBoolean("gamePass", true))
    val gamePass: StateFlow<Boolean> = _gamePass.asStateFlow()
    fun setGamePass(on: Boolean) { prefs.edit().putBoolean("gamePass", on).apply(); _gamePass.value = on }

    /** Ore di gioco a settimana per il programma; 0 = lo decide l'app dalle sessioni. */
    private val _oreSettimana = MutableStateFlow(prefs.getFloat("oreSettimana", 0f))
    val oreSettimana: StateFlow<Float> = _oreSettimana.asStateFlow()
    fun setOreSettimana(h: Float) { prefs.edit().putFloat("oreSettimana", h).apply(); _oreSettimana.value = h }

    /** Il nome con cui si firmano le mappe condivise. */
    var autoreMappe: String
        get() = prefs.getString("autoreMappe", "") ?: ""
        set(v) { prefs.edit().putString("autoreMappe", v.trim()).apply() }

    var notificati: Set<String>
        get() = prefs.getStringSet("notificati", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("notificati", v).apply() }

    // ---------- cataloghi ----------
    private val catLock = Mutex()
    @Volatile private var catalog: Catalog? = null
    private val ninFile get() = File(ctx.filesDir, "catalogo.json")

    suspend fun catalog(): Catalog = catalog ?: catLock.withLock {
        catalog ?: withContext(Dispatchers.IO) {
            val nin = Catalog.parseNintendo(if (ninFile.exists()) ninFile.readText() else asset("catalogo.json"))
            val st = Catalog.parseSteam(asset("steam.json"))
            val rt = Catalog.parseRetro(asset("retro.json"))
            Catalog.of(nin, st, rt).also { catalog = it }
        }
    }

    /** Salva il catalogo Nintendo rigenerato dal sito (stesso formato di catalogo.json, icone come indirizzi completi). */
    suspend fun saveNintendoCatalog(docs: List<NintendoEu.Doc>) = withContext(Dispatchers.IO) {
        val rows = ArrayList<JsonArray>()
        val seen = HashSet<String>()
        for (d in docs) {
            val plats = buildList { if (d.switch1 || !d.switch2) add(0); if (d.switch2) add(1) }
            for (p in plats) {
                if (!seen.add(d.titolo.lowercase() + "|" + p)) continue
                rows += JsonArray(listOf(JsonPrimitive(d.titolo), JsonPrimitive(d.data?.year ?: 0), JsonPrimitive(d.editore),
                    JsonPrimitive(d.genere), JsonPrimitive(p), JsonPrimitive(d.img)))
            }
        }
        rows.sortBy { (it[0] as JsonPrimitive).content.lowercase() }
        val o = buildJsonObject {
            put("fonte", "sito Nintendo Europa")
            put("img", "")
            put("giochi", JsonArray(rows))
        }
        val tmp = File(ctx.filesDir, "catalogo.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(ninFile)
        catalog = null
        rows.size
    }

    // ---------- uscite ----------
    private val uscFile get() = File(ctx.filesDir, "uscite.json")
    private val _uscite = MutableStateFlow<UsciteData?>(null)
    val uscite: StateFlow<UsciteData?> = _uscite.asStateFlow()

    suspend fun loadUscite(): UsciteData {
        _uscite.value?.let { return it }
        return withContext(Dispatchers.IO) {
            val d = runCatching { JSON.decodeFromString(UsciteData.serializer(), uscFile.readText()) }.getOrNull()
                ?: Releases.parseWeb(asset("uscite.json"))
            _uscite.value = d
            d
        }
    }

    suspend fun saveUscite(d: UsciteData) = withContext(Dispatchers.IO) {
        val tmp = File(ctx.filesDir, "uscite.json.tmp")
        tmp.writeText(JSON.encodeToString(UsciteData.serializer(), d))
        tmp.renameTo(uscFile)
        _uscite.value = d
        changed()
    }

    // ---------- offerte usato ----------
    private val usatoFile get() = File(ctx.filesDir, "usato.json")
    private val usatoSer = MapSerializer(String.serializer(), UsatoResult.serializer())
    private val _usato = MutableStateFlow<Map<String, UsatoResult>>(emptyMap())
    val usato: StateFlow<Map<String, UsatoResult>> = _usato.asStateFlow()
    private val usatoLock = Mutex()

    suspend fun loadUsato(): Map<String, UsatoResult> = withContext(Dispatchers.IO) {
        if (_usato.value.isEmpty() && usatoFile.exists()) runCatching { _usato.value = JSON.decodeFromString(usatoSer, usatoFile.readText()) }
        _usato.value
    }

    suspend fun saveUsato(id: String, r: UsatoResult) = usatoLock.withLock {
        withContext(Dispatchers.IO) {
            val m = loadUsato() + (id to r)
            usatoFile.writeText(JSON.encodeToString(usatoSer, m))
            _usato.value = m
        }
    }

    private fun asset(name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }
}
