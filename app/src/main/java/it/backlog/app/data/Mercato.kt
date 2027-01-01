package it.backlog.app.data

import android.content.Context
import it.backlog.core.CatalogoGamePass
import it.backlog.core.Eshop
import it.backlog.core.Eshop.Companion.gioco
import it.backlog.core.Eshop.Companion.upgrade
import it.backlog.core.EsitoFonte
import it.backlog.core.Game
import it.backlog.core.GamePass
import it.backlog.core.JSON
import it.backlog.core.Net
import it.backlog.core.NetError
import it.backlog.core.PrezzoEshop
import it.backlog.core.Stato
import it.backlog.core.Upgrade
import it.backlog.core.UsatoSearch
import it.backlog.core.Valore
import it.backlog.core.titleKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Tutto quello che riguarda i soldi: prezzi eShop, upgrade per Switch 2, Game Pass e valore dei giochi fisici. */
@Serializable
data class MercatoData(
    val prezzi: Map<String, PrezzoEshop> = emptyMap(),
    /** per quale titolo e console è stato cercato ogni gioco, e quando (se non c'è si riprova dopo una settimana) */
    val cercati: Map<String, String> = emptyMap(),
    val upgrade: Map<String, Upgrade> = emptyMap(),
    /** upgrade che l'utente ha già o non vuole vedere */
    val upgradeNascosti: Set<String> = emptySet(),
    val upgradeQuando: String = "",
    val gamePass: CatalogoGamePass = CatalogoGamePass(),
    val valori: Map<String, Valore> = emptyMap(),
    /** giochi fisici per cui gli annunci erano troppo pochi, con il giorno del tentativo */
    val senzaValore: Map<String, String> = emptyMap(),
)

class Mercato(private val ctx: Context, private val repo: Repo) {
    private val net = Net()
    private val eshop = Eshop(net)
    private val file get() = File(ctx.filesDir, "mercato.json")
    private val lock = Mutex()
    private val _data = MutableStateFlow(MercatoData())
    val data: StateFlow<MercatoData> = _data.asStateFlow()
    /** cosa si sta aggiornando adesso (vuoto = niente) */
    val busy = MutableStateFlow("")
    @Volatile private var loaded = false

    suspend fun load(): MercatoData = lock.withLock { loadNow() }
    private suspend fun loadNow(): MercatoData = withContext(Dispatchers.IO) {
        if (!loaded) { runCatching { _data.value = JSON.decodeFromString(MercatoData.serializer(), file.readText()) }; loaded = true }
        _data.value
    }

    suspend fun update(f: (MercatoData) -> MercatoData) = lock.withLock {
        val next = f(loadNow())
        if (next != _data.value) withContext(Dispatchers.IO) {
            val tmp = File(ctx.filesDir, "mercato.json.tmp")
            tmp.writeText(JSON.encodeToString(MercatoData.serializer(), next)); tmp.renameTo(file)
            _data.value = next
        }
    }

    private fun ora() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
    private fun esito(f: String, ok: Boolean, nota: String) = repo.setEsito(EsitoFonte(f, ok, nota, ora()))
    private fun why(e: Throwable) = if (e is NetError && e.code == 0) "sito non raggiungibile: controlla la connessione" else if (e is NetError) "risposta inattesa (${e.code})" else "il sito ha cambiato formato: serve un aggiornamento dell'app"
    private fun oggi() = LocalDate.now().toString()
    private fun vecchio(giorno: String?, days: Long) = giorno.isNullOrEmpty() || runCatching { LocalDate.parse(giorno.take(10)).plusDays(days).isBefore(LocalDate.now().plusDays(1)) }.getOrDefault(true)

    private fun console(g: Game) = if ("Switch 2" in g.tuttePiattaforme && g.piattaforma != "Switch") "Switch 2" else "Switch"
    fun suSwitch(g: Game) = g.tuttePiattaforme.any { it == "Switch" || it == "Switch 2" }

    /** Prezzi di oggi dei giochi indicati (di solito la wishlist). Il primo giro cerca ogni gioco sul sito, poi basta una richiesta sola. */
    suspend fun prezzi(games: List<Game>, forza: Boolean = false) = withContext(Dispatchers.IO) {
        val l = games.filter { suSwitch(it) }
        if (l.isEmpty()) return@withContext
        busy.value = "prezzi"
        try {
            val cur = load()
            val ids = HashMap<String, Pair<String, String>>() // gioco -> (nsuid, titolo del sito)
            val links = HashMap<String, String>(); val tried = HashMap<String, String>()
            for (g in l) {
                val key = titleKey(g.titolo) + "|" + console(g)
                val p = cur.prezzi[g.id]; val last = cur.cercati[g.id]
                if (p != null && last?.substringBeforeLast('@') == key) { ids[g.id] = p.nsuid to p.titolo; links[g.id] = p.link; continue }
                if (!forza && last?.substringBeforeLast('@') == key && !vecchio(last.substringAfterLast('@'), 7)) continue
                val v = eshop.trova(g.titolo, console(g))
                tried[g.id] = key + "@" + oggi()
                val id = v?.gioco ?: continue
                ids[g.id] = id to v.titolo; links[g.id] = v.link
                delay(250)
            }
            val got = eshop.prezzi(ids.values.map { it.first }, oggi())
            update { m ->
                val next = m.prezzi.toMutableMap()
                for (id in tried.keys) if (id !in ids) next.remove(id)
                for ((id, p) in ids) {
                    val n = got[p.first]?.copy(titolo = p.second, link = links[id].orEmpty()) ?: continue
                    val old = next[id]?.takeIf { it.nsuid == n.nsuid }
                    next[id] = old?.con(n) ?: n
                }
                m.copy(prezzi = next, cercati = m.cercati + tried)
            }
            esito("Prezzi eShop", true, "${got.size} prezzi letti dal negozio italiano")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { esito("Prezzi eShop", false, why(e)) } finally { busy.value = "" }
    }

    /** Giochi Switch che hai e che hanno una versione migliorata per Switch 2. -> quelli nuovi rispetto all'ultima volta */
    suspend fun upgrade(games: List<Game>, forza: Boolean = false): List<Pair<Game, Upgrade>> = withContext(Dispatchers.IO) {
        val cur = load()
        val first = cur.upgradeQuando.isEmpty()
        busy.value = "upgrade"
        try {
            val found = HashMap<String, Upgrade>()
            if (forza || vecchio(cur.upgradeQuando, 7)) {
                val ed = eshop.edizioni()
                if (ed.size < 20) throw NetError(-1, "elenco incompleto")
                for (g in games) Eshop.upgradeDi(g, ed)?.let { v -> found[g.id] = Upgrade(v.titolo, v.upgrade!!, null, v.link, v.data, cur.upgrade[g.id]?.takeIf { o -> o.nsuid == v.upgrade }?.visto ?: oggi()) }
            } else found += cur.upgrade.filterKeys { id -> games.any { it.id == id } }
            val pr = if (found.isEmpty()) emptyMap() else eshop.prezzi(found.values.map { it.nsuid }, oggi())
            val next = found.mapValues { (_, u) -> u.copy(prezzo = pr[u.nsuid]?.prezzo ?: u.prezzo) }
            update { it.copy(upgrade = next, upgradeQuando = if (forza || vecchio(cur.upgradeQuando, 7)) oggi() else it.upgradeQuando) }
            esito("Upgrade Switch 2", true, if (next.size == 1) "1 tuo gioco ha una versione migliorata" else "${next.size} tuoi giochi hanno una versione migliorata")
            next.filter { (id, u) -> first || cur.upgrade[id]?.nsuid != u.nsuid }.mapNotNull { (id, u) -> games.firstOrNull { it.id == id }?.let { it to u } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { esito("Upgrade Switch 2", false, why(e)); emptyList() } finally { busy.value = "" }
    }

    /** Catalogo di PC Game Pass. */
    suspend fun gamePass() = withContext(Dispatchers.IO) {
        if (!repo.gamePass.value) return@withContext
        busy.value = "gamepass"
        try {
            val c = GamePass(net).catalogo(load().gamePass, oggi())
            update { it.copy(gamePass = c) }
            esito("PC Game Pass", true, "${c.titoli.size} giochi, ${c.inUscita.size} in uscita")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { esito("PC Game Pass", false, why(e)) } finally { busy.value = "" }
    }

    /** Un gioco che potresti giocare senza comprarlo (non ce l'hai già in altro modo). */
    fun suGamePass(g: Game): CatalogoGamePass.Presenza? {
        if (!repo.gamePass.value || g.statoEnum == Stato.GIOCATO || g.statoEnum == Stato.ABBANDONATO) return null
        return _data.value.gamePass.cerca(g.titolo)
    }

    /** Valore di rivendita dei giochi fisici: pochi alla volta, cominciando da quelli guardati meno di recente. -> quelli scesi molto */
    suspend fun valori(games: List<Game>, max: Int = 12): List<Pair<Game, Valore>> = withContext(Dispatchers.IO) {
        val m = load()
        val todo = games.filter { Valore.rivendibile(it) }.map { it to (m.valori[it.id]?.giorno ?: m.senzaValore[it.id] ?: "") }
            .filter { vecchio(it.second, 6) }.sortedBy { it.second }.take(max).map { it.first }
        val down = ArrayList<Pair<Game, Valore>>(); var ok = 0
        for (g in todo) { val v = valore(g); if (v != null) { ok++; if (v.calo() >= 15) down += g to v }; delay(1500) }
        if (todo.isNotEmpty()) esito("Valore usato", ok > 0, "$ok giochi fisici su ${todo.size} con abbastanza annunci")
        down
    }

    suspend fun valore(g: Game): Valore? = withContext(Dispatchers.IO) {
        busy.value = "valore:" + g.id
        try {
            val v = Valore.stima(g, UsatoSearch(net).cerca(g, oggi(), conNuovo = false).second, oggi())
            update { m ->
                if (v == null) m.copy(senzaValore = m.senzaValore + (g.id to oggi()))
                else m.copy(valori = m.valori + (g.id to (m.valori[g.id]?.con(v) ?: v)), senzaValore = m.senzaValore - g.id)
            }
            _data.value.valori[g.id].takeIf { v != null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null } finally { busy.value = "" }
    }
}
