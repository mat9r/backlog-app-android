package it.backlog.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import it.backlog.app.BacklogApp
import it.backlog.app.MainActivity
import it.backlog.app.R
import it.backlog.core.Game
import it.backlog.core.JSON
import it.backlog.core.PlayTime
import it.backlog.core.Sessione
import it.backlog.core.SessioneAttiva
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Sessione di gioco cronometrata: una alla volta, sopravvive alla chiusura dell'app.
 * Mentre è attiva c'è una notifica con il tempo che scorre e i pulsanti Pausa/Riprendi e Fine.
 * Alla fine i minuti si aggiungono alle ore giocate e la sessione finisce nel diario del gioco.
 */
class SessionManager(private val ctx: Context, private val repo: Repo, private val guide: GuideRepo) {
    private val prefs = ctx.getSharedPreferences("sessione", Context.MODE_PRIVATE)
    private val _active = MutableStateFlow(runCatching { JSON.decodeFromString(SessioneAttiva.serializer(), prefs.getString("attiva", "")!!) }.getOrNull())
    val active: StateFlow<SessioneAttiva?> = _active.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun set(a: SessioneAttiva?) {
        _active.value = a
        prefs.edit().apply { if (a == null) remove("attiva") else putString("attiva", JSON.encodeToString(SessioneAttiva.serializer(), a)) }.apply()
        notifyState(a)
    }

    /** Avvia una sessione (chiude quella di un altro gioco, se c'era) e segna il gioco "In corso". */
    fun start(g: Game) {
        val cur = _active.value
        if (cur != null && cur.gameId == g.id) { resume(); return }
        if (cur != null) scope.launch { finish(cur, "") }
        val now = System.currentTimeMillis()
        set(SessioneAttiva(g.id, g.titolo, now, 0, now))
        scope.launch {
            repo.update(g.id) { it.copy(stato = "in-corso", inizio = it.inizio.ifEmpty { LocalDate.now().toString() }) }
        }
    }

    fun pause() { _active.value?.let { set(it.pause(System.currentTimeMillis())) } }
    fun resume() { _active.value?.let { set(it.resume(System.currentTimeMillis())) } }
    fun toggle() { _active.value?.let { if (it.inPausa) resume() else pause() } }
    fun cancel() = set(null)

    /** Chiude la sessione: aggiunge le ore al gioco e la salva nel diario. -> minuti registrati */
    suspend fun stop(note: String = ""): Int {
        val a = _active.value ?: return 0
        set(null)
        return finish(a, note)
    }

    private suspend fun finish(a: SessioneAttiva, note: String): Int {
        val now = System.currentTimeMillis()
        val min = (a.elapsedMs(now) / 60_000.0).roundToInt()
        if (min < 1) return 0
        guide.update(a.gameId) { it.copy(sessioni = it.sessioni + Sessione(a.inizio, now, min, note.trim())) }
        repo.update(a.gameId) { g -> g.copy(ore = (((g.ore ?: 0.0) + min / 60.0) * 10).roundToInt() / 10.0) }
        return min
    }

    // ---------- notifica ----------
    private fun notifyState(a: SessioneAttiva?) {
        val nm = NotificationManagerCompat.from(ctx)
        if (a == null) { nm.cancel(NOTIF_ID); return }
        if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Sessione di gioco", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val now = System.currentTimeMillis()
        fun action(act: String, code: Int) = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, SessionActionReceiver::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(ctx, 7, Intent(ctx, MainActivity::class.java).putExtra("tab", "ingioco"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(a.titolo)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .addAction(0, if (a.inPausa) "Riprendi" else "Pausa", action(ACT_TOGGLE, 1))
            .addAction(0, "Fine", action(ACT_STOP, 2))
        if (a.inPausa) b.setContentText("In pausa · " + PlayTime.clock(a.elapsedMs(now)))
        else b.setContentText("Sessione in corso").setUsesChronometer(true).setWhen(now - a.elapsedMs(now)).setShowWhen(true)
        nm.notify(NOTIF_ID, b.build())
    }

    companion object {
        const val CHANNEL = "sessione"
        const val NOTIF_ID = 5151
        const val ACT_TOGGLE = "it.backlog.app.SESSIONE_PAUSA"
        const val ACT_STOP = "it.backlog.app.SESSIONE_FINE"
    }
}

/** Pulsanti della notifica della sessione. */
class SessionActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BacklogApp
        when (intent.action) {
            SessionManager.ACT_TOGGLE -> app.sessions.toggle()
            SessionManager.ACT_STOP -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try { app.sessions.stop() } finally { pending.finish() }
                }
            }
        }
    }
}
