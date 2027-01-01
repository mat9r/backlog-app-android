package it.backlog.app

import it.backlog.core.fold
import it.backlog.core.Catalog
import it.backlog.core.SteamLibrary
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import it.backlog.app.work.Updater
import it.backlog.core.CatalogHit
import it.backlog.core.Game
import it.backlog.core.NintendoEu
import it.backlog.core.Net
import it.backlog.core.Steam
import it.backlog.core.Uscita
import it.backlog.core.exportBackup
import it.backlog.core.parseBackup
import it.backlog.core.titleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app
    val repo = (app as BacklogApp).repo
    private val net = Net()
    private val nintendo = NintendoEu(net)
    private val steam = Steam(net)

    val games: StateFlow<List<Game>?> = repo.games.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val uscite = repo.uscite
    val esiti = repo.esiti

    private val wm = WorkManager.getInstance(app)
    /** true mentre un aggiornamento (manuale o settimanale) o il completamento dei giochi è in corso. */
    val updating: StateFlow<Boolean> = combine(
        wm.getWorkInfosForUniqueWorkFlow(Updater.NOW),
        wm.getWorkInfosForUniqueWorkFlow(Updater.WEEKLY),
    ) { a, b -> (a + b).any { it.state == WorkInfo.State.RUNNING } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val enriching: StateFlow<Boolean> = wm.getWorkInfosForUniqueWorkFlow(Updater.ENRICH)
        .map { l -> l.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Messaggio in basso; [undo] mostra il pulsante "Annulla". */
    data class Msg(val text: String, val undo: (() -> Unit)? = null)
    val msg = MutableStateFlow<Msg?>(null)
    /** Compatibilità: impostare un testo semplice. */
    var message: String?
        get() = msg.value?.text
        set(v) { msg.value = v?.let { Msg(it) } }

    val obiettivo = repo.obiettivoFlow
    val backupInfo = repo.backupInfo
    fun setObiettivo(n: Int) { repo.obiettivo = n.coerceIn(0, 999) }

    val usato = repo.usato
    private val usatoWork = MutableStateFlow<Set<String>>(emptySet())
    /** id dei giochi con una ricerca dell'usato in corso */
    val usatoRunning: StateFlow<Set<String>> = usatoWork
    fun searchUsato(id: String) {
        Updater.usatoSoon(ctx, id)
        usatoWork.value = usatoWork.value + id
        viewModelScope.launch {
            wm.getWorkInfosForUniqueWorkFlow("usato-$id").first { l -> l.isNotEmpty() && l.all { w -> w.state.isFinished } }
            usatoWork.value = usatoWork.value - id
        }
        message = "Cerco offerte su CEX, Subito, Vinted e Amazon…"
    }

    // ---------- aggiornamento dell'app ----------
    private val selfUpdate = (app as BacklogApp).selfUpdate
    val update = selfUpdate.state
    fun checkUpdate() = viewModelScope.launch { selfUpdate.check(force = true) }
    fun downloadUpdate() = viewModelScope.launch { selfUpdate.download(); selfUpdate.install() }
    fun installUpdate() { selfUpdate.install() }

    init {
        viewModelScope.launch { selfUpdate.check() }
        viewModelScope.launch { repo.loadUscite() }
        viewModelScope.launch { repo.loadUsato() }
        viewModelScope.launch { repo.catalog() } // carica i cataloghi in anticipo: la ricerca sarà istantanea
    }

    fun newId(): String = "g" + UUID.randomUUID().toString().replace("-", "").take(12)

    fun save(g: Game, isNew: Boolean) = viewModelScope.launch {
        val needs = g.copertinaUrl == null || g.hltb == null || g.daCompletare
        repo.save(g.copy(daCompletare = needs, aggiunto = if (g.aggiunto == 0L) System.currentTimeMillis() else g.aggiunto))
        if (needs) Updater.enrichSoon(ctx, listOf(g.id))
        message = if (isNew) "Aggiunto: ${g.titolo}" else "Modifiche salvate"
    }

    fun setStato(id: String, stato: String) = viewModelScope.launch {
        repo.update(id) { g ->
            val today = LocalDate.now().toString()
            g.copy(
                stato = stato,
                inizio = if (stato == "in-corso" && g.inizio.isEmpty()) today else g.inizio,
                fine = if (stato == "giocato" && g.fine.isEmpty()) today else g.fine,
            )
        }
    }

    fun delete(id: String) = deleteMany(setOf(id))

    /** Elimina i giochi indicati, con "Annulla" per rimetterli. */
    fun deleteMany(ids: Set<String>) = viewModelScope.launch {
        val gone = repo.allGames().filter { it.id in ids }
        gone.forEach { repo.delete(it.id) }
        msg.value = Msg(if (gone.size == 1) "Eliminato: ${gone[0].titolo}" else "Eliminati ${gone.size} giochi") {
            viewModelScope.launch { repo.importAll(gone, replace = false) }
        }
    }

    /** Modifica di gruppo, con "Annulla". */
    fun updateMany(ids: Set<String>, label: String, f: (Game) -> Game) = viewModelScope.launch {
        val before = repo.allGames().filter { it.id in ids }
        before.forEach { g -> repo.update(g.id, f) }
        msg.value = Msg("$label: ${before.size} giochi") { viewModelScope.launch { repo.importAll(before, replace = false) } }
    }

    fun setCoverFromUri(id: String, uri: android.net.Uri, onDone: (String) -> Unit) = viewModelScope.launch {
        try {
            val url = it.backlog.app.data.LocalCovers.save(ctx, uri, id)
            repo.update(id) { g -> g.copy(copertinaUrl = url, copertinaEsito = "foto tua") }
            onDone(url)
        } catch (e: Exception) { message = "Non riesco a leggere l'immagine" }
    }

    fun chooseBackupFolder(uri: android.net.Uri?) {
        try {
            it.backlog.app.data.AutoBackup.setFolder(ctx, repo, uri)
            if (uri != null) backupNow() else message = "Backup automatico disattivato"
        } catch (e: Exception) { message = "Non posso usare questa cartella: scegline un'altra" }
    }

    fun backupNow() = viewModelScope.launch {
        message = try { "Backup salvato: " + it.backlog.app.data.AutoBackup.run(ctx, repo) } catch (e: Exception) { "Backup non riuscito: scegli di nuovo la cartella" }
    }

    // ---------- libreria Steam ----------
    data class SteamPreview(val tutti: SteamLibrary.Companion.Plan, val giocati: SteamLibrary.Companion.Plan, val totale: Int)
    val steamBusy = MutableStateFlow(false)
    val steamPreview = MutableStateFlow<SteamPreview?>(null)
    val steamError = MutableStateFlow<String?>(null)
    val steamKey get() = repo.steamKey
    val steamProfile get() = repo.steamProfile

    fun steamCheck(key: String, profile: String) = viewModelScope.launch {
        repo.steamKey = key; repo.steamProfile = profile
        steamBusy.value = true; steamError.value = null; steamPreview.value = null
        try {
            val lib = SteamLibrary(net)
            val owned = withContext(Dispatchers.IO) { lib.owned(key.trim(), lib.resolve(key.trim(), profile)) }
            val existing = repo.allGames()
            val now = System.currentTimeMillis()
            steamPreview.value = SteamPreview(
                SteamLibrary.plan(existing, owned, onlyPlayed = false, newId = ::newId, now = now),
                SteamLibrary.plan(existing, owned, onlyPlayed = true, newId = ::newId, now = now),
                owned.size,
            )
        } catch (e: SteamLibrary.SteamProblem) {
            steamError.value = e.message
        } catch (e: Exception) {
            steamError.value = "Steam non raggiungibile: controlla la connessione"
        } finally { steamBusy.value = false }
    }

    fun steamImport(onlyPlayed: Boolean) = viewModelScope.launch {
        val pv = steamPreview.value ?: return@launch
        val plan = if (onlyPlayed) pv.giocati else pv.tutti
        repo.importAll(plan.nuovi + plan.aggiornati, replace = false)
        steamPreview.value = null
        if (plan.nuovi.isNotEmpty()) Updater.enrichSoon(ctx) // completa i giochi "da completare" (elenco troppo lungo da passare)
        message = "Da Steam: ${plan.nuovi.size} giochi aggiunti, ${plan.aggiornati.size} aggiornati (ore e codice Steam)"
    }

    fun refreshCover(id: String) { Updater.enrichSoon(ctx, listOf(id), forceCover = true); message = "Cerco la copertina…" }
    fun refreshHltb(id: String) { Updater.enrichSoon(ctx, listOf(id), forceHltb = true); message = "Cerco su HowLongToBeat…" }
    fun updateNow() { Updater.runNow(ctx); message = "Aggiornamento avviato" }

    suspend fun searchLocal(q: String, plat: String?): List<CatalogHit> = withContext(Dispatchers.Default) { repo.catalog().search(q, plat) }

    /** Ricerca online su Nintendo e Steam insieme. -> (risultati, fonti non raggiungibili) */
    suspend fun searchOnline(q: String): Pair<List<CatalogHit>, List<String>> = withContext(Dispatchers.IO) {
        val a = async { runCatching { nintendo.search(q) } }
        val b = async { runCatching { steam.search(q) } }
        val ra = a.await(); val rb = b.await()
        val fails = buildList { if (ra.isFailure) add("Nintendo"); if (rb.isFailure) add("Steam") }
        (ra.getOrDefault(emptyList()) + rb.getOrDefault(emptyList())) to fails
    }

    fun addFromRelease(u: Uscita, wishlist: Boolean) = viewModelScope.launch {
        val k = titleKey(u.titolo)
        val existing = games.value.orEmpty().firstOrNull { titleKey(it.titolo) == k }
        if (existing != null) {
            if (wishlist && !existing.wl) repo.update(existing.id) { it.copy(wl = true, wlAggiunto = LocalDate.now().toString()) }
            message = if (wishlist) "In wishlist: ${existing.titolo}" else "È già nel backlog"
            return@launch
        }
        val plat = u.piattaforme.firstOrNull { it == "Switch 2" } ?: u.piattaforme.firstOrNull() ?: "PC"
        val g = Game(
            id = newId(), titolo = u.titolo, piattaforma = plat, altrePiattaforme = u.piattaforme - plat,
            anno = u.inizio.take(4).toIntOrNull(), copertinaUrl = u.img.ifEmpty { null },
            wl = wishlist, wlAggiunto = if (wishlist) LocalDate.now().toString() else null,
            aggiunto = System.currentTimeMillis(), daCompletare = true,
        )
        repo.save(g)
        Updater.enrichSoon(ctx, listOf(g.id))
        message = if (wishlist) "Aggiunto alla wishlist: ${u.titolo}" else "Aggiunto: ${u.titolo}"
    }

    fun bought(id: String) = viewModelScope.launch {
        repo.update(id) { it.copy(wl = false, wlComprato = LocalDate.now().toString(), formato = it.formato.ifEmpty { it.wlFormato }) }
        message = "Segnato come comprato"
    }

    fun hideUpgrade(id: String) = viewModelScope.launch {
        val m = (ctx as BacklogApp).mercato
        m.update { it.copy(upgradeNascosti = it.upgradeNascosti + id) }
        msg.value = Msg("Non te lo mostro più") { viewModelScope.launch { m.update { it.copy(upgradeNascosti = it.upgradeNascosti - id) } } }
    }

    /** Titoli del catalogo che possono corrispondere a una scritta letta in una foto: anche con qualche lettera sbagliata. */
    fun perFoto(cat: Catalog, plat: String): (String) -> List<CatalogHit> {
        val family = if (plat.startsWith("Switch")) setOf("Switch", "Switch 2") else setOf("PC", "Steam Deck")
        val seen = HashMap<String, List<CatalogHit>>()
        fun find(s: String, n: Int) = seen.getOrPut("$n|$s") { cat.search(s, plat, n).filter { it.piattaforma in family } }
        // il titolo intero, poi le parole più lunghe una alla volta: se una è letta male si trova con l'altra
        return { q -> (find(q, 8) + fold(q).split(" ").filter { it.length >= 4 }.sortedByDescending { it.length }.take(2).flatMap { find(it, 40) }).distinctBy { it.titolo + it.piattaforma } }
    }

    /** Aggiunge i giochi riconosciuti in una foto, saltando quelli che ci sono già. */
    fun addMany(hits: List<CatalogHit>, plat: String, formato: String) = viewModelScope.launch {
        val have = repo.allGames().associateBy { titleKey(it.titolo) }
        val now = System.currentTimeMillis()
        val new = hits.distinctBy { titleKey(it.titolo) }.filter { titleKey(it.titolo) !in have }.mapIndexed { i, h ->
            Game(newId(), h.titolo, piattaforma = plat, formato = formato, genere = h.genere, anno = h.anno, sviluppatore = h.editore, copertinaUrl = h.img.ifEmpty { null }, steamId = h.steamId, aggiunto = now - i, daCompletare = true)
        }
        // quelli che erano in wishlist adesso ci sono: si segnano come comprati
        val bought = hits.mapNotNull { have[titleKey(it.titolo)] }.filter { it.wl }
        repo.importAll(new + bought.map { it.copy(wl = false, wlComprato = LocalDate.now().toString(), formato = formato) }, replace = false)
        if (new.isNotEmpty()) Updater.enrichSoon(ctx)
        msg.value = Msg(if (new.size + bought.size == 1) "Aggiunto 1 gioco" else "Aggiunti ${new.size + bought.size} giochi") { viewModelScope.launch { new.forEach { repo.delete(it.id) }; repo.importAll(bought, replace = false) } }
    }

    fun importBackup(uri: Uri, replace: Boolean) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            val r = withContext(Dispatchers.Default) { parseBackup(text) }
            if (r.giochi.isEmpty()) { message = "Nel file non ci sono giochi"; return@launch }
            repo.importAll(r.giochi, replace)
            if (r.guide.isNotEmpty()) (ctx as BacklogApp).guide.importAll(r.guide)
            if (r.obiettivo > 0) repo.obiettivo = r.obiettivo
            Updater.enrichSoon(ctx)
            message = "Importati ${r.giochi.size} giochi" + (if (r.scartati > 0) " (${r.scartati} righe non valide)" else "") +
                ". Copertine e durate mancanti arrivano in background."
        } catch (e: Exception) {
            message = "File non valido: scegli il backup .json del backlog"
        }
    }

    fun exportBackupTo(uri: Uri) = viewModelScope.launch {
        try {
            val text = exportBackup(repo.allGames(), repo.obiettivo, OffsetDateTime.now().toString(), (ctx as BacklogApp).guide.all())
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            message = "Backup salvato"
        } catch (e: Exception) { message = "Salvataggio non riuscito" }
    }
}
