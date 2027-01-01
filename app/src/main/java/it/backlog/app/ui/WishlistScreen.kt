package it.backlog.app.ui

import it.backlog.core.Conviene
import it.backlog.app.BacklogApp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.Game
import it.backlog.core.UsatoResult
import it.backlog.core.UsatoSearch
import it.backlog.core.UsciteData
import it.backlog.core.titleKey
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun WishlistScreen(games: List<Game>?, uscite: UsciteData?, usato: Map<String, UsatoResult>, onOpen: (String) -> Unit, onBought: (String) -> Unit, onMarket: () -> Unit, onPlan: () -> Unit, contentPadding: PaddingValues) {
    val uri = LocalUriHandler.current
    val today = LocalDate.now()
    val app = LocalContext.current.applicationContext as BacklogApp
    val market by app.mercato.data.collectAsState()
    val pass by app.repo.gamePass.collectAsState()
    LaunchedEffect(Unit) { app.mercato.load() }
    // i prezzi di oggi, se il controllo giornaliero non è ancora passato
    LaunchedEffect(games?.count { it.wl }) {
        val l = games.orEmpty().filter { it.wl && app.mercato.suSwitch(it) }
        if (l.isNotEmpty() && app.mercato.load().let { m -> l.any { g -> (m.prezzi[g.id]?.aggiornato ?: m.cercati[g.id]?.substringAfterLast('@')) != today.toString() } }) app.mercato.prezzi(l)
    }
    val rel = uscite?.uscite.orEmpty().filter { it.precisione != "tba" && it.inizio.isNotEmpty() }.associateBy { titleKey(it.titolo) }
    val wl = games.orEmpty().filter { it.wl }
        .map { it to rel[titleKey(it.titolo)] }
        .sortedWith(compareBy({ it.second?.inizio ?: "9999" }, { it.first.titolo.lowercase() }))
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize(),
    ) {
        item {
            val tot = wl.sumOf { it.first.wlPrezzo ?: 0.0 }
            Text(
                if (wl.isEmpty()) "La wishlist è vuota: aggiungi giochi dalle Uscite o attiva \"In wishlist\" nella scheda di un gioco."
                else "${wl.size} giochi" + (if (tot > 0) " · budget massimo ${String.format(Locale.ITALY, "%.0f", tot)} €" else "") +
                    " · ti avviso quando uno esce nei prossimi 7 giorni",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "occasioni") { GoRow("Occasioni", listOfNotNull("upgrade per Switch 2", if (pass) "Game Pass" else null, "valore dei giochi fisici").joinToString(", ").replaceFirstChar(Char::uppercase), onMarket) }
        if (wl.isNotEmpty()) item(key = "piano") { GoRow("Cosa comprare adesso", "E cosa può aspettare, guardando il backlog che hai", onPlan) }
        items(wl, key = { it.first.id }) { (g, u) ->
            SectionCard(Modifier.animateItem().tap { onOpen(g.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.width(60.dp).shared("wl-${g.id}"), small = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(g.titolo, fontWeight = FontWeight.Bold)
                        val d = u?.let { runCatching { LocalDate.parse(it.inizio) }.getOrNull() }
                        val when_ = if (u == null || d == null) null else when {
                            u.precisione == "g" && !d.isAfter(today) -> "Già uscito"
                            u.precisione == "g" -> "Esce il " + d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN))
                            else -> "Uscita: " + u.etichetta.ifEmpty { d.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALIAN)) }
                        }
                        Text(listOfNotNull(g.piattaforma, g.wlFormato.ifEmpty { null }, when_).joinToString(" · "), fontSize = 12.5.sp,
                            color = if (d != null && d.isAfter(today) && d.isBefore(today.plusDays(8))) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        g.wlNegozio.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        val onPass = if (pass) remember(g.titolo, g.stato, market.gamePass) { app.mercato.suGamePass(g) } else null
                        if (onPass != null) Text(if (onPass.staPerUscire) "Su PC Game Pass, sta per uscire" else "Non comprarlo: è su PC Game Pass", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        market.prezzi[g.id]?.takeIf { it.prezzo != null }?.let { p ->
                            val good = g.wlPrezzo?.let { max -> p.prezzo!! <= max } == true
                            Text("eShop " + UsatoSearch.fmt(p.prezzo!!) + (if (p.percento > 0) "  -${p.percento}%" else "") + (p.fineSconto?.let { d -> " fino al ${Conviene.giornoIt(d)}" } ?: "") + if (good) " · sotto il tuo prezzo!" else "",
                                fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (good || p.percento > 0) LocalPalette.current.done.fg else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        usato[g.id]?.let { r ->
                            val best = r.migliore
                            if (best != null || r.nuovo != null) Text(
                                listOfNotNull(best?.let { b -> "usato da " + UsatoSearch.fmt(b) }, r.nuovo?.let { n -> "nuovo " + UsatoSearch.fmt(n.prezzo) }).joinToString(" · ") +
                                    if (r.sottoSoglia) " · sotto il tuo prezzo!" else "",
                                fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                                color = if (r.sottoSoglia) LocalPalette.current.done.fg else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
                        g.wlPrezzo?.let { Text("max ${String.format(Locale.ITALY, "%.2f", it)} €", fontWeight = FontWeight.Bold) }
                        if (g.wlLink.startsWith("http")) TextButton({ uri.openUri(g.wlLink) }) { Text("Apri") }
                        OutlinedButton({ onBought(g.id) }) { Text("Comprato") }
                    }
                }
            }
        }
    }
}
