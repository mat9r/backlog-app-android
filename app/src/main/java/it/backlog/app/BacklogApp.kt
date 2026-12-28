package it.backlog.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import it.backlog.app.data.GuideRepo
import it.backlog.app.data.OfflineStore
import it.backlog.app.data.Repo
import it.backlog.app.data.SessionManager
import it.backlog.app.data.SelfUpdate
import it.backlog.app.work.Updater
import it.backlog.core.BROWSER_UA
import it.backlog.core.WIKI_UA
import okhttp3.OkHttpClient

class BacklogApp : Application(), ImageLoaderFactory {
    lateinit var repo: Repo
        private set
    lateinit var selfUpdate: SelfUpdate
        private set
    lateinit var guide: GuideRepo
        private set
    lateinit var offline: OfflineStore
        private set
    lateinit var sessions: SessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repo(this)
        selfUpdate = SelfUpdate(this)
        offline = OfflineStore(this)
        guide = GuideRepo(this, repo, offline)
        sessions = SessionManager(this, repo, guide)
        runCatching { Updater.scheduleVersionCheck(this) }
        runCatching { Updater.schedule(this) }
        runCatching { Updater.scheduleBackup(this) }
    }

    /** Copertine: scaricate una volta e tenute in cache sul telefono (fino a 250 MB), così si vedono anche offline. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            OkHttpClient.Builder().addInterceptor { chain ->
                // le immagini delle wiki (Fandom in particolare) rifiutano un finto Chrome: lì l'app si presenta per quello che è
                val host = chain.request().url.host
                val wiki = host.endsWith("nocookie.net") || host.endsWith("fandom.com") || host.contains("wiki")
                chain.proceed(chain.request().newBuilder().header("User-Agent", if (wiki) WIKI_UA else BROWSER_UA).build())
            }.build()
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.2).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("copertine")).maxSizeBytes(250L * 1024 * 1024).build() }
        .respectCacheHeaders(false)
        .crossfade(true)
        .build()
}
