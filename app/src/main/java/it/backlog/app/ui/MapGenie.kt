package it.backlog.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.core.Game
import it.backlog.core.NintendoEu
import it.backlog.core.SavedLink
import kotlinx.coroutines.launch

/**
 * Apre Map Genie per un gioco dentro l'app (scheda di Chrome, con il tuo account):
 * un solo link salvato -> lo apre; più link -> fa scegliere; nessuno -> cerca la pagina del gioco.
 */
@Composable
fun rememberMapGenieOpener(): (Game) -> Unit {
    val ctx = LocalContext.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val guide = (ctx.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var choose by remember { mutableStateOf<List<SavedLink>?>(null) }
    choose?.let { links ->
        AlertDialog(
            onDismissRequest = { choose = null },
            title = { Text("Quale mappa apro?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    links.forEach { l ->
                        Column(Modifier.fillMaxWidth().clickable { choose = null; uri.openUri(l.url) }.padding(vertical = 8.dp)) {
                            Text(l.nome, fontWeight = FontWeight.SemiBold)
                            Text(l.url.removePrefix("https://"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton({ choose = null }) { Text("Annulla") } },
        )
    }
    return { g ->
        val d = guide.data(g.id).value
        val links = buildList { d.mapGenie?.let { add(SavedLink("Pagina del gioco", it)) }; addAll(d.mapGenieMappe) }
        when {
            links.size == 1 -> uri.openUri(links[0].url)
            links.size > 1 -> choose = links
            else -> scope.launch {
                val found = guide.findMapGenie(g.titolo)
                if (found != null) { guide.update(g.id) { it.copy(mapGenie = found) }; uri.openUri(found) }
                else uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("site:mapgenie.io ${g.titolo}"))
            }
        }
    }
}
