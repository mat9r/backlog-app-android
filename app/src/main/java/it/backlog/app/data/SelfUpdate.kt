package it.backlog.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import it.backlog.app.BuildConfig
import it.backlog.core.AppUpdate
import it.backlog.core.BROWSER_UA
import it.backlog.core.Net
import it.backlog.core.NetError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/** Aggiornamento dell'app dalla pagina Releases di GitHub: controllo, download e apertura dell'installazione. */
class SelfUpdate(private val ctx: Context) {
    sealed interface State {
        data object Idle : State
        data object UpToDate : State
        data class Available(val r: AppUpdate.Release) : State
        data class Downloading(val r: AppUpdate.Release, val pct: Int) : State
        data class Ready(val r: AppUpdate.Release, val file: File) : State
        data class Error(val msg: String) : State
    }

    private val net = Net()
    private val prefs = ctx.getSharedPreferences("backlog", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val dir get() = File(ctx.cacheDir, "update").apply { mkdirs() }

    /** Controlla se c'è una versione nuova (al massimo ogni 6 ore, a meno di [force]). -> la versione nuova o null */
    suspend fun check(force: Boolean = false): AppUpdate.Release? = withContext(Dispatchers.IO) {
        val last = prefs.getLong("updCheck", 0)
        if (!force && System.currentTimeMillis() - last < 6 * 3600_000L && _state.value !is State.Error) {
            return@withContext (_state.value as? State.Available)?.r
        }
        try {
            val r = AppUpdate.latest(net)
            prefs.edit().putLong("updCheck", System.currentTimeMillis()).apply()
            if (r != null && r.versionCode > BuildConfig.VERSION_CODE) {
                val f = apk(r)
                _state.value = if (f.exists() && (r.size == 0L || f.length() == r.size)) State.Ready(r, f) else State.Available(r)
                r
            } else { _state.value = State.UpToDate; dir.listFiles()?.forEach { it.delete() }; null }
        } catch (e: Exception) {
            if (force) _state.value = State.Error(
                if (e is NetError && e.code == 404) "Le versioni non sono visibili: il repository GitHub deve essere pubblico"
                else "Controllo non riuscito: verifica la connessione",
            )
            null
        }
    }

    private fun apk(r: AppUpdate.Release) = File(dir, "IlMioBacklog-${r.versionCode}.apk")

    suspend fun download() = withContext(Dispatchers.IO) {
        val r = when (val s = _state.value) { is State.Available -> s.r; is State.Error -> return@withContext; else -> return@withContext }
        val f = apk(r); val tmp = File(dir, f.name + ".part")
        try {
            _state.value = State.Downloading(r, 0)
            net.client.newCall(Request.Builder().url(r.apkUrl).header("User-Agent", BROWSER_UA).build()).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("vuoto")
                val total = body.contentLength().takeIf { it > 0 } ?: r.size
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var lastPct = -1
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else 0
                            if (pct != lastPct) { lastPct = pct; _state.value = State.Downloading(r, pct) }
                        }
                    }
                }
            }
            tmp.renameTo(f)
            _state.value = State.Ready(r, f)
        } catch (e: Exception) {
            tmp.delete()
            _state.value = State.Error("Download non riuscito: riprova")
        }
    }

    /** Apre l'installazione di Android. Se manca il permesso "Installa app sconosciute", apre prima quella impostazione. */
    fun install(): Boolean {
        val s = _state.value as? State.Ready ?: return false
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", s.file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }
}
