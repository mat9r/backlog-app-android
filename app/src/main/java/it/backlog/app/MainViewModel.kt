package it.backlog.app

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

    val message = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch { repo.loadUscite() }
        viewModelScope.launch { repo.catalog() } // carica i cataloghi in anticipo: la ricerca sarà istantanea
    }

    fun newId(): String = "g" + UUID.randomUUID().toString().replace("-", "").take(12)

    fun save(g: Game, isNew: Boolean) = viewModelScope.launch {
        val needs = g.copertinaUrl == null || g.hltb == null || g.daCompletare
        repo.save(g.copy(daCompletare = needs, aggiunto = if (g.aggiunto == 0L) System.currentTimeMillis() else g.aggiunto))
        if (needs) Updater.enrichSoon(ctx, listOf(g.id))
        message.value = if (isNew) "Aggiunto: ${g.titolo}" else "Modifiche salvate"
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

    fun delete(id: String) = viewModelScope.launch { repo.delete(id); message.value = "Gioco eliminato" }

    fun refreshCover(id: String) { Updater.enrichSoon(ctx, listOf(id), forceCover = true); message.value = "Cerco la copertina…" }
    fun refreshHltb(id: String) { Updater.enrichSoon(ctx, listOf(id), forceHltb = true); message.value = "Cerco su HowLongToBeat…" }
    fun updateNow() { Updater.runNow(ctx); message.value = "Aggiornamento avviato" }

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
            message.value = if (wishlist) "In wishlist: ${existing.titolo}" else "È già nel backlog"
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
        message.value = if (wishlist) "Aggiunto alla wishlist: ${u.titolo}" else "Aggiunto: ${u.titolo}"
    }

    fun bought(id: String) = viewModelScope.launch {
        repo.update(id) { it.copy(wl = false, wlComprato = LocalDate.now().toString(), formato = it.formato.ifEmpty { it.wlFormato }) }
        message.value = "Segnato come comprato"
    }

    fun importBackup(uri: Uri, replace: Boolean) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            val r = withContext(Dispatchers.Default) { parseBackup(text) }
            if (r.giochi.isEmpty()) { message.value = "Nel file non ci sono giochi"; return@launch }
            repo.importAll(r.giochi, replace)
            if (r.obiettivo > 0) repo.obiettivo = r.obiettivo
            Updater.enrichSoon(ctx)
            message.value = "Importati ${r.giochi.size} giochi" + (if (r.scartati > 0) " (${r.scartati} righe non valide)" else "") +
                ". Copertine e durate mancanti arrivano in background."
        } catch (e: Exception) {
            message.value = "File non valido: scegli il backup .json del backlog"
        }
    }

    fun exportBackupTo(uri: Uri) = viewModelScope.launch {
        try {
            val text = exportBackup(repo.allGames(), repo.obiettivo, OffsetDateTime.now().toString())
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            message.value = "Backup salvato"
        } catch (e: Exception) { message.value = "Salvataggio non riuscito" }
    }
}
