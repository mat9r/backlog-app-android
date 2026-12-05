package it.backlog.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import it.backlog.app.BacklogApp
import it.backlog.app.R
import it.backlog.app.data.OfflineStore
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.NetError
import kotlinx.coroutines.delay
import java.io.File

/**
 * Scarica una wiki intera (o le sole pagine su un gioco) per leggerla offline.
 * Solo con Wi-Fi, una pagina alla volta con una pausa (per non sovraccaricare il sito), riprende da dove era rimasta.
 */
class WikiDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as BacklogApp
        val store = app.offline
        val api = inputData.getString("api") ?: return Result.failure()
        val mode = inputData.getString("mode") ?: "tutta"
        val query = inputData.getString("query").orEmpty()
        val withImages = inputData.getBoolean("img", false)
        val net = Net()
        val wiki = MediaWiki(net, api)
        val siteName = runCatching { wiki.site().name }.getOrElse { return Result.retry() }
        fun state(total: Int, done: Int, running: Boolean, finished: Boolean = false, error: String? = null) =
            store.setDownload(api, OfflineStore.Download(api, siteName, mode, total, done, running, withImages, error, finished))

        runCatching { setForeground(info(siteName, 0, 0)) }

        // elenco dei titoli (salvato su file, così una ripresa non lo rifà)
        val list = File(store.wikiDir(api), "titoli-$mode.txt")
        val titles: List<String> = if (list.exists()) list.readLines().filter { it.isNotBlank() } else {
            val out = LinkedHashSet<String>()
            try {
                if (mode == "gioco") {
                    var off: Int? = 0
                    while (off != null && out.size < 5000 && !isStopped) { val (t, n) = wiki.searchTitles(query, off); out += t; off = n; delay(500) }
                } else {
                    var cont: String? = null
                    do { val (t, n) = wiki.allPages(cont); out += t; cont = n; delay(500) } while (cont != null && !isStopped && out.size < 100_000)
                }
            } catch (e: Exception) { state(0, 0, false, error = "Elenco delle pagine non disponibile"); return Result.retry() }
            list.writeText(out.joinToString("\n"))
            out.toList()
        }
        var done = titles.count { store.has(api, it) }
        state(titles.size, done, true)
        for (t in titles) {
            if (isStopped) { state(titles.size, done, false); return Result.success() }
            if (store.has(api, t)) continue
            var tries = 0
            while (tries < 3) {
                try {
                    val p = wiki.page(t)
                    store.save(api, p, t, withImages, net.client)
                    break
                } catch (e: NetError) {
                    tries++
                    if (e.code == 429 || e.code == 503) delay(30_000L * tries)      // il sito chiede di rallentare
                    else if (e.code == 0) { state(titles.size, done, false, error = "Connessione persa: riprende da sola"); return Result.retry() }
                    else break                                                    // pagina non leggibile: si salta
                } catch (e: Exception) { break }
            }
            done++
            if (done % 5 == 0) {
                state(titles.size, done, true)
                runCatching { setForeground(info(siteName, done, titles.size)) }
            }
            delay(if (withImages) 1200 else 700)
        }
        state(titles.size, done, false, finished = true)
        return Result.success()
    }

    private fun info(site: String, done: Int, total: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Download delle wiki", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Scarico $site per l'uso offline")
            .setContentText(if (total > 0) "$done di $total pagine" else "Preparo l'elenco delle pagine…")
            .setProgress(total, done, total == 0)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Ferma", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIF_ID, n)
    }

    companion object {
        private const val CHANNEL = "download-wiki"
        private const val NOTIF_ID = 4242
        fun name(api: String) = "wiki-dl-" + api.hashCode()

        fun start(ctx: Context, api: String, mode: String, query: String, withImages: Boolean) {
            val req = OneTimeWorkRequestBuilder<WikiDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
                .setInputData(workDataOf("api" to api, "mode" to mode, "query" to query, "img" to withImages))
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(name(api), ExistingWorkPolicy.REPLACE, req)
        }

        fun stop(ctx: Context, api: String) = WorkManager.getInstance(ctx).cancelUniqueWork(name(api))
    }
}
