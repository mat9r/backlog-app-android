package it.backlog.app.work

import it.backlog.core.Conviene
import it.backlog.core.Editorial
import it.backlog.core.UsatoResult
import it.backlog.core.UsatoSearch
import it.backlog.core.Uscita
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import it.backlog.app.BacklogApp
import it.backlog.app.MainActivity
import it.backlog.app.data.Repo
import it.backlog.core.CoverFinder
import it.backlog.core.EsitoFonte
import it.backlog.core.HowLongToBeat
import it.backlog.core.Net
import it.backlog.core.NetError
import it.backlog.core.NintendoEu
import it.backlog.core.Releases
import it.backlog.core.Steam
import it.backlog.core.UsciteData
import it.backlog.core.titleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Il lavoro "online" dell'app: tutto parte dal telefono verso le fonti pubbliche, senza server e senza costi. */
class Updater(private val ctx: Context, private val repo: Repo) {
    private val net = Net()
    private val nintendo = NintendoEu(net)
    private val steam = Steam(net)
    private val hltb = HowLongToBeat(net)

    private fun now() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
    private fun ok(f: String, nota: String) = repo.setEsito(EsitoFonte(f, true, nota, now()))
    private fun ko(f: String, e: Throwable) = repo.setEsito(EsitoFonte(f, false, why(e), now()))
    private fun why(e: Throwable) = when {
        e is NetError && e.code == 0 -> "sito non raggiungibile: controlla la connessione"
        e is NetError && (e.code == 403 || e.code == 429) -> "il sito ha rifiutato le richieste (riprova più tardi)"
        e is NetError -> "risposta inattesa (HTTP ${e.code})"
        else -> "il sito ha cambiato formato: serve un aggiornamento dell'app"
    }

    /** Copertine, durate e dati mancanti dei giochi indicati (o di tutti quelli da completare). */
    suspend fun enrich(ids: List<String>?, forceCover: Boolean = false, forceHltb: Boolean = false): String = withContext(Dispatchers.IO) {
        val all = repo.allGames()
        // Senza elenco: i giochi appena aggiunti o importati, più quelli la cui copertina non si era potuta scaricare.
        val todo = if (ids != null) all.filter { it.id in ids }
        else all.filter { it.daCompletare || (it.copertinaUrl == null && it.copertinaEsito != NOT_FOUND) }
        if (todo.isEmpty()) return@withContext "niente da completare"
        val finder = CoverFinder(net, repo.catalog(), nintendo, steam)
        var cov = 0; var dur = 0; var hltbDown: Throwable? = null; var covDown = 0
        for (g in todo) {
            // 1) copertina
            if (g.copertinaUrl == null || forceCover) {
                when (val r = runCatching { finder.find(g) }.getOrElse { CoverFinder.Outcome.Failed("errore") }) {
                    is CoverFinder.Outcome.Found -> { repo.update(g.id) { it.copy(copertinaUrl = r.url, copertinaEsito = r.fonte) }; cov++ }
                    is CoverFinder.Outcome.NotInCatalog -> repo.update(g.id) { it.copy(copertinaEsito = NOT_FOUND) }
                    is CoverFinder.Outcome.Failed -> { covDown++; repo.update(g.id) { it.copy(copertinaEsito = r.why) } }
                }
            }
            // 2) dati da Steam per i giochi PC
            val sid = g.steamId ?: if (g.piattaforma == "PC" || g.piattaforma == "Steam Deck") repo.catalog().exact(g.titolo, "PC")?.steamId else null
            if (sid != null && (g.anno == null || g.sviluppatore.isEmpty() || g.genere.isEmpty())) {
                runCatching { steam.details(sid) }.getOrNull()?.let { d ->
                    repo.update(g.id) {
                        it.copy(
                            steamId = it.steamId ?: sid,
                            anno = it.anno ?: d.anno,
                            sviluppatore = it.sviluppatore.ifEmpty { d.sviluppatore.orEmpty() },
                            genere = it.genere.ifEmpty { d.genere.orEmpty() },
                        )
                    }
                }
            }
            // 3) durata e voto da HowLongToBeat
            if (((g.hltb == null && (g.daCompletare || ids != null)) || forceHltb) && g.piattaforma != "Altro" && hltbDown == null) {
                try {
                    val r = hltb.find(g.titolo)
                    if (r != null) {
                        repo.update(g.id) { it.copy(hltb = r.hltb, stima = it.stima ?: r.hltb.storia?.let { s -> Math.round(s).toDouble() }) }
                        dur++
                    }
                    delay(800)
                } catch (e: Exception) { hltbDown = e }
            }
            repo.update(g.id) { it.copy(daCompletare = false) }
        }
        hltbDown?.let { ko("HowLongToBeat", it) } ?: ok("HowLongToBeat", "$dur durate aggiunte")
        if (covDown > 0 && cov == 0) repo.setEsito(EsitoFonte("Copertine", false, "$covDown copertine non scaricabili: controlla la connessione", now()))
        else ok("Copertine", "$cov copertine trovate")
        "$cov copertine, $dur durate"
    }

    /** Aggiornamento completo: catalogo Nintendo, uscite, poi copertine e durate mancanti, infine notifiche wishlist. */
    suspend fun weekly(): String = withContext(Dispatchers.IO) {
        val today = LocalDate.now()
        val msgs = ArrayList<String>()

        // catalogo Nintendo (pesante: solo con rete non a consumo, cioè di solito il Wi-Fi)
        if (!isMetered()) {
            try {
                val docs = nintendo.all("Nintendo Switch 2") + nintendo.all("Nintendo Switch")
                if (docs.size >= 3000) {
                    val n = repo.saveNintendoCatalog(docs)
                    ok("Catalogo Nintendo", "$n giochi")
                } else repo.setEsito(EsitoFonte("Catalogo Nintendo", false, "risposta troppo scarsa (${docs.size} giochi): tenuto il catalogo precedente", now()))
            } catch (e: Exception) { ko("Catalogo Nintendo", e) }
        } else repo.setEsito(EsitoFonte("Catalogo Nintendo", true, "rimandato: si aggiorna quando sei sul Wi-Fi", now()))

        // uscite
        val old = repo.loadUscite()
        val fresh = ArrayList<Uscita>()
        val refreshed = HashSet<String>()
        try {
            val r = Releases.fromNintendo(nintendo.releases(), today)
            if (r.size >= 50) { fresh += r; refreshed += "Nintendo"; ok("Uscite Nintendo", "${r.size} giochi") }
            else repo.setEsito(EsitoFonte("Uscite Nintendo", false, "risposta troppo scarsa: tenute le uscite precedenti", now()))
        } catch (e: Exception) { ko("Uscite Nintendo", e) }
        try {
            val r = Releases.fromSteam(steam.upcoming())
            if (r.size >= 30) { fresh += r; refreshed += "Steam"; ok("Uscite Steam", "${r.size} giochi") }
            else repo.setEsito(EsitoFonte("Uscite Steam", false, "risposta troppo scarsa: tenute le uscite precedenti", now()))
        } catch (e: Exception) { ko("Uscite Steam", e) }
        // calendari dei siti di notizie (come nella versione web): meno affidabili, quindi solo se la pagina dà abbastanza righe
        for ((url, plat, fonte) in listOf(
            Triple(Editorial.NINTENDO_LIFE, "Switch 2", "Nintendo Life"),
            Triple(Editorial.LEVVVEL, "PC", "Levvvel"),
        )) {
            try {
                val r = Editorial.parse(net.get(url), plat, fonte, today)
                if (r.size >= 40) { fresh += r; refreshed += fonte; ok("Uscite $fonte", "${r.size} giochi") }
                else repo.setEsito(EsitoFonte("Uscite $fonte", false, "pagina cambiata (${r.size} righe lette): tenute le uscite precedenti", now()))
            } catch (e: Exception) { ko("Uscite $fonte", e) }
        }
        if (refreshed.isNotEmpty()) {
            val merged = Releases.merge(old.uscite, fresh, refreshed, today)
            repo.saveUscite(UsciteData(today.toString(), merged))
            msgs += "${merged.size} uscite"
        }

        msgs += enrich(null)
        notifyWishlist(today)
        usatoWishlist()
        mercato(completo = true)
        msgs.joinToString(", ")
    }

    /** Offerte usato di un gioco (Switch / Switch 2). */
    suspend fun usato(id: String): UsatoResult? = withContext(Dispatchers.IO) {
        val g = repo.game(id) ?: return@withContext null
        val r = UsatoSearch(net).search(g, java.time.OffsetDateTime.now().toString())
        repo.saveUsato(id, r)
        val bad = r.siti.filterValues { v -> v == "bloccato" || v == "non disponibile" }.keys
        if (bad.size == r.siti.size) repo.setEsito(EsitoFonte("Offerte usato", false, "nessun sito ha risposto", now()))
        else ok("Offerte usato", if (bad.isEmpty()) "tutti i siti ok" else "non disponibili: " + bad.joinToString(", "))
        r
    }

    /** Controllo settimanale della wishlist Switch (formato fisico o indifferente) e avviso se un'offerta è sotto il tuo prezzo. */
    private suspend fun usatoWishlist() {
        val wl = repo.allGames().filter { g -> g.wl && g.wlFormato != "Digitale" && g.tuttePiattaforme.any { it == "Switch" || it == "Switch 2" } }.take(25)
        if (wl.isEmpty()) return
        val done = repo.notificati.toMutableSet()
        val lines = ArrayList<String>()
        for (g in wl) {
            val r = runCatching { usato(g.id) }.getOrNull() ?: continue
            val best = r.migliore ?: r.nuovo?.prezzo
            if (r.sottoSoglia && best != null) {
                val tag = "usato:" + g.id + "@" + best
                if (done.add(tag)) {
                    val o = r.offerte.firstOrNull()
                    lines += "${g.titolo}: " + (if (o != null) "${UsatoSearch.fmt(o.totale)} su ${o.sito}" else "nuovo a ${UsatoSearch.fmt(r.nuovo!!.prezzo)}") +
                        " (il tuo massimo è ${UsatoSearch.fmt(g.wlPrezzo!!)})"
                }
            }
            delay(1500)
        }
        if (lines.isEmpty()) return
        repo.notificati = done
        notify(ctx, if (lines.size == 1) "Offerta sotto il tuo prezzo" else "${lines.size} offerte sotto il tuo prezzo", lines.joinToString("\n"))
    }

    /** Prezzi, upgrade e Game Pass (ogni giorno); con [completo] anche il valore dei giochi fisici (una volta a settimana). */
    suspend fun mercato(completo: Boolean) = withContext(Dispatchers.IO) {
        val m = (ctx.applicationContext as BacklogApp).mercato
        val games = repo.allGames()
        val done = repo.notificati.toMutableSet()
        val offers = ArrayList<String>(); val news = ArrayList<String>()

        m.prezzi(games.filter { it.wl })
        for (g in games) {
            val max = g.wlPrezzo ?: continue
            if (!g.wl || g.wlFormato == "Fisico") continue
            val p = m.data.value.prezzi[g.id]?.takeIf { it.inVendita } ?: continue
            val now = p.prezzo ?: continue
            if (now > max || !done.add("eshop:${g.id}@$now")) continue
            offers += "${g.titolo}: ${UsatoSearch.fmt(now)} sull'eShop" + (if (p.percento > 0) " (-${p.percento}%" + (p.fineSconto?.let { d -> " fino al ${Conviene.giornoIt(d)}" } ?: "") + ")" else "") + ", il tuo massimo è ${UsatoSearch.fmt(max)}"
        }

        for ((g, u) in m.upgrade(games)) {
            if (!done.add("upgrade:${g.id}:${u.nsuid}")) continue
            val pr = u.prezzo
            news += "${g.titolo}: versione migliorata per Switch 2, " + if (pr == null) "prezzo da annunciare" else if (pr == 0.0) "aggiornamento gratuito" else UsatoSearch.fmt(pr)
        }

        if (repo.gamePass.value) {
            val known = m.load().gamePass.titoli.isNotEmpty()
            m.gamePass()
            for (g in games) {
                val s = m.suGamePass(g) ?: continue
                // al primo controllo si parla solo di quelli che stanno per uscire, non di tutto il catalogo
                val fresh = done.add("gamepass:${g.id}")
                if (s.staPerUscire) { if (done.add("gamepass-via:${g.id}@${LocalDate.now().toString().take(7)}")) news += "${g.titolo} sta per uscire da PC Game Pass: giocalo adesso o mettilo da parte" }
                else if (fresh && known && g.wl) news += "${g.titolo} è su PC Game Pass: puoi non comprarlo"
            }
        }

        if (completo) for ((g, v) in m.valori(games)) {
            if (done.add("valore:${g.id}@${LocalDate.now().toString().take(7)}")) news += "${g.titolo}: l'usato è sceso a circa ${UsatoSearch.fmt(v.stima)} (-${v.calo()}%)"
        }
        repo.notificati = done
        if (offers.isNotEmpty()) notify(ctx, if (offers.size == 1) "Sotto il tuo prezzo sull'eShop" else "${offers.size} giochi sotto il tuo prezzo sull'eShop", offers.joinToString("\n"))
        if (news.isNotEmpty()) notify(ctx, if (news.size == 1) "Novità su un tuo gioco" else "Novità su ${news.size} tuoi giochi", news.joinToString("\n"))
    }

    private fun isMetered(): Boolean =
        (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    /** Avvisa quando un gioco in wishlist esce nei prossimi 7 giorni (una volta sola per gioco e data). */
    private suspend fun notifyWishlist(today: LocalDate) {
        val usc = repo.loadUscite().uscite
        val wl = repo.allGames().filter { it.wl }
        if (wl.isEmpty()) return
        val keys = wl.associateBy { titleKey(it.titolo) }
        val done = repo.notificati.toMutableSet()
        val lines = ArrayList<String>()
        for (u in usc) {
            if (u.precisione != "g") continue
            val g = keys[titleKey(u.titolo)] ?: continue
            val d = runCatching { LocalDate.parse(u.inizio) }.getOrNull() ?: continue
            if (d.isBefore(today) || d.isAfter(today.plusDays(7))) continue
            val tag = g.id + "@" + u.inizio
            if (!done.add(tag)) continue
            lines += "${g.titolo}: esce il ${d.format(DateTimeFormatter.ofPattern("dd/MM"))} (${u.piattaforme.joinToString("/")})"
        }
        if (lines.isEmpty()) return
        repo.notificati = done
        notify(ctx, if (lines.size == 1) "Un gioco della wishlist esce a breve" else "${lines.size} giochi della wishlist escono a breve", lines.joinToString("\n"))
    }

    companion object {
        const val NOT_FOUND = "non trovata nei cataloghi"
        const val WEEKLY = "aggiornamento-settimanale"
        const val NOW = "aggiornamento-ora"
        const val ENRICH = "completa-giochi"
        private const val CHANNEL = "wishlist"

        private val netOk = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(7, TimeUnit.DAYS, 1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WEEKLY, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        const val BACKUP = "backup-automatico"

        /** Backup settimanale nella cartella scelta: non serve la rete. */
        fun scheduleBackup(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<BackupWorker>(7, TimeUnit.DAYS).setInitialDelay(10, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(BACKUP, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Una volta al giorno: se su GitHub c'è una versione nuova dell'app, lo dice con una notifica. */
        fun scheduleVersionCheck(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<VersionWorker>(1, TimeUnit.DAYS).setConstraints(netOk).setInitialDelay(2, TimeUnit.HOURS).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("controllo-versione", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Una volta al giorno: prezzi della wishlist, upgrade per Switch 2 e Game Pass. */
        fun scheduleMercato(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MercatoWorker>(1, TimeUnit.DAYS).setConstraints(netOk).setInitialDelay(3, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("mercato", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun runNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(netOk).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, req)
        }

        fun enrichSoon(ctx: Context, ids: List<String>? = null, forceCover: Boolean = false, forceHltb: Boolean = false) {
            val req = OneTimeWorkRequestBuilder<EnrichWorker>()
                .setConstraints(netOk)
                .setInputData(workDataOf("ids" to ids?.toTypedArray(), "cover" to forceCover, "hltb" to forceHltb))
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(ENRICH, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        fun usatoSoon(ctx: Context, id: String) {
            val req = OneTimeWorkRequestBuilder<UsatoWorker>().setConstraints(netOk).setInputData(workDataOf("id" to id)).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("usato-$id", ExistingWorkPolicy.REPLACE, req)
        }

        fun notify(ctx: Context, title: String, text: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Wishlist e uscite", NotificationManager.IMPORTANCE_DEFAULT))
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(it.backlog.app.R.drawable.ic_launcher_fg)
                .setContentTitle(title)
                .setContentText(text.lineSequence().first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(ctx).notify(title.hashCode(), n)
        }
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        return try {
            Updater(app, app.repo).weekly(); Result.success()
        } catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}

class MercatoWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        return try { Updater(app, app.repo).mercato(completo = false); Result.success() } catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}

class UsatoWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        val id = inputData.getString("id") ?: return Result.failure()
        return try { Updater(app, app.repo).usato(id); Result.success() } catch (e: Exception) { Result.failure() }
    }
}

class EnrichWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        val ids = inputData.getStringArray("ids")?.toList()
        return try {
            Updater(app, app.repo).enrich(ids, inputData.getBoolean("cover", false), inputData.getBoolean("hltb", false))
            Result.success()
        } catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}


class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        if (app.repo.backupFolder == null) return Result.success()
        return try {
            it.backlog.app.data.AutoBackup.run(app, app.repo); Result.success()
        } catch (e: SecurityException) {
            // la cartella non è più accessibile (eliminata o permesso revocato)
            Updater.notify(app, "Backup automatico non riuscito", "La cartella scelta non è più accessibile: sceglila di nuovo in Impostazioni.")
            Result.failure()
        } catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}

class VersionWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        val r = app.selfUpdate.check(force = true) ?: return Result.success()
        val prefs = app.getSharedPreferences("backlog", Context.MODE_PRIVATE)
        if (prefs.getInt("updNotified", 0) < r.versionCode) {
            prefs.edit().putInt("updNotified", r.versionCode).apply()
            Updater.notify(app, "Nuova versione dell'app: ${r.name}", "Apri Il mio Backlog e tocca \"Aggiorna\".")
        }
        return Result.success()
    }
}
