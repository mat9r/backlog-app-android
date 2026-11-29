package it.backlog.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import it.backlog.app.BuildConfig
import it.backlog.core.EsitoFonte
import java.time.LocalDate

@Composable
fun SettingsScreen(
    nGames: Int, esiti: List<EsitoFonte>, updating: Boolean,
    onImport: (Uri, Boolean) -> Unit, onExport: (Uri) -> Unit, onUpdate: () -> Unit,
    backup: it.backlog.app.data.Repo.BackupInfo, onBackupFolder: (Uri?) -> Unit, onBackupNow: () -> Unit,
    contentPadding: PaddingValues,
) {
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) onBackupFolder(uri) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { if (nGames == 0) onImport(uri, true) else pending = uri } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) onExport(uri) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aggiornamento online", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("L'app si aggiorna da sola una volta a settimana, quando c'è connessione: uscite dal sito Nintendo e da Steam, catalogo Nintendo (solo con Wi-Fi), copertine e durate mancanti. Tutto dal telefono, senza server e senza costi.",
                    fontSize = 13.5.sp)
                Button(onUpdate, enabled = !updating, modifier = Modifier.fillMaxWidth()) { Text(if (updating) "Aggiornamento in corso…" else "Aggiorna ora") }
                if (updating) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (esiti.isEmpty()) Text("Nessun aggiornamento ancora fatto.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                esiti.sortedBy { it.fonte }.forEach { e ->
                    Row {
                        Text(if (e.ok) "✓ " else "⚠ ", color = if (e.ok) LocalPalette.current.done.fg else LocalPalette.current.danger, fontWeight = FontWeight.Bold)
                        Column {
                            Text(e.fonte, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("${e.nota} · ${e.quando}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Importa il file .json scaricato dalla versione web (\"Scarica backup completo\") o da questa app. Le copertine caricate nella versione web non si possono portare: l'app le cerca di nuovo online.",
                    fontSize = 13.5.sp)
                OutlinedButton({ pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, Modifier.fillMaxWidth()) { Text("Importa backup") }
                OutlinedButton({ save.launch("backlog-${LocalDate.now()}.json") }, Modifier.fillMaxWidth(), enabled = nGames > 0) { Text("Salva backup ($nGames giochi)") }
            }
        }
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup automatico", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Una volta a settimana l'app salva una copia dei giochi in una cartella che scegli tu (tiene le ultime 8). Scegli una cartella sincronizzata, per esempio di Google Drive o di un'altra app cloud, così hai una copia anche se perdi il telefono.",
                    fontSize = 13.5.sp)
                if (backup.folder == null) OutlinedButton({ folder.launch(null) }, Modifier.fillMaxWidth()) { Text("Scegli la cartella") }
                else {
                    val name = Uri.decode(Uri.parse(backup.folder).lastPathSegment.orEmpty()).substringAfterLast(':').ifEmpty { "cartella scelta" }
                    Text("Cartella: $name", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(backup.last?.let { "Ultimo backup: " + it.take(16).replace('T', ' ') } ?: "Nessun backup ancora", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onBackupNow) { Text("Salva ora") }
                        OutlinedButton({ folder.launch(null) }) { Text("Cambia") }
                        TextButton({ onBackupFolder(null) }) { Text("Disattiva") }
                    }
                }
                Text("Le copertine scattate o prese dalla galleria restano solo su questo telefono: il backup salva tutto il resto.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("Il mio Backlog ${BuildConfig.VERSION_NAME} · le nuove versioni sono nella pagina Releases del repository GitHub.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    pending?.let { uri ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Importa backup") },
            text = { Text("Hai già $nGames giochi. Vuoi sostituirli con quelli del file, oppure aggiungere quelli del file (stessi giochi aggiornati)?") },
            confirmButton = { TextButton({ onImport(uri, true); pending = null }) { Text("Sostituisci") } },
            dismissButton = { TextButton({ onImport(uri, false); pending = null }) { Text("Aggiungi") } },
        )
    }
}
