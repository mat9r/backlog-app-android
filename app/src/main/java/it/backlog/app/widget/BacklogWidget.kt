package it.backlog.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import it.backlog.app.BacklogApp
import it.backlog.app.MainActivity
import it.backlog.core.Game
import it.backlog.core.Stato
import it.backlog.core.titleKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Widget della schermata Home: giochi in corso e prossime uscite della wishlist. */
class BacklogWidget : GlanceAppWidget() {

    data class Line(val title: String, val detail: String)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = (context.applicationContext as BacklogApp).repo
        val games = repo.allGames()
        val usc = repo.loadUscite().uscite
        val inCorso = games.filter { it.stato == Stato.IN_CORSO.key }.sortedByDescending { it.inizio }.take(4).map { g ->
            Line(g.titolo, progress(g))
        }
        val today = LocalDate.now()
        val wl = games.filter { it.wl }.associateBy { titleKey(it.titolo) }
        val prossime = usc.asSequence().filter { it.precisione == "g" && it.inizio >= today.toString() }
            .mapNotNull { u -> wl[titleKey(u.titolo)]?.let { u to it } }
            .take(3).map { (u, g) ->
                val d = LocalDate.parse(u.inizio)
                Line(g.titolo, if (d == today) "esce oggi" else d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)))
            }.toList()
        provideContent { Content(inCorso, prossime) }
    }

    private fun progress(g: Game): String {
        val st = g.stimaOre; val ore = g.ore
        return when {
            ore != null && st != null && st > 0 -> "${Math.round(ore)} / ${Math.round(st)} h · ${(ore / st * 100).toInt().coerceAtMost(100)}%"
            ore != null -> "${Math.round(ore)} h giocate"
            else -> g.piattaforma
        }
    }

    @Composable
    private fun Content(inCorso: List<Line>, prossime: List<Line>) {
        val bg = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF1B1E29))
        val ink = ColorProvider(day = Color(0xFF161A25), night = Color(0xFFE9EBF3))
        val muted = ColorProvider(day = Color(0xFF5B6377), night = Color(0xFF9BA2B6))
        val accent = ColorProvider(day = Color(0xFF3A4CD6), night = Color(0xFF8191FF))
        Column(
            GlanceModifier.fillMaxSize().background(bg).cornerRadius(16.dp).padding(12.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Text("In corso", style = TextStyle(color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            if (inCorso.isEmpty()) Text("Nessun gioco in corso", style = TextStyle(color = muted, fontSize = 13.sp))
            inCorso.forEach { l -> LineRow(l, ink, muted) }
            if (prossime.isNotEmpty()) {
                Spacer(GlanceModifier.height(8.dp))
                Text("Escono a breve (wishlist)", style = TextStyle(color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold))
                prossime.forEach { l -> LineRow(l, ink, muted) }
            }
        }
    }

    @Composable
    private fun LineRow(l: Line, ink: androidx.glance.unit.ColorProvider, muted: androidx.glance.unit.ColorProvider) {
        Row(GlanceModifier.fillMaxWidth().padding(top = 3.dp)) {
            Text(l.title, maxLines = 1, style = TextStyle(color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.defaultWeight())
            Text("  " + l.detail, maxLines = 1, style = TextStyle(color = muted, fontSize = 12.sp))
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var pending: Job? = null

        /** Aggiorna i widget poco dopo una modifica (più modifiche ravvicinate = un solo aggiornamento). */
        fun poke(ctx: Context) {
            val app = ctx.applicationContext
            pending?.cancel()
            pending = scope.launch {
                delay(1500)
                runCatching { BacklogWidget().updateAll(app) }
            }
        }
    }
}

class BacklogWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BacklogWidget()
}
