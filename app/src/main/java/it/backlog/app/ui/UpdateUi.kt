package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BuildConfig
import it.backlog.app.data.SelfUpdate.State

/** Riquadro in alto quando c'è una versione nuova dell'app. */
@Composable
fun UpdateBanner(st: State, onDownload: () -> Unit, onInstall: () -> Unit) {
    val (title, action) = when (st) {
        is State.Available -> "È disponibile la versione ${st.r.name}" to ("Aggiorna" to onDownload)
        is State.Downloading -> "Scarico la versione ${st.r.name}… ${st.pct}%" to null
        is State.Ready -> "Versione ${st.r.name} pronta" to ("Installa" to onInstall)
        else -> return
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (action != null) { Spacer(Modifier.width(8.dp)); Button(action.second) { Text(action.first) } }
        }
        if (st is State.Downloading) LinearProgressIndicator(progress = { st.pct / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

/** Sezione "Versione dell'app" nelle Impostazioni. */
@Composable
fun UpdateSection(st: State, onCheck: () -> Unit, onDownload: () -> Unit, onInstall: () -> Unit) {
    SectionCard {
        Column {
            Text("Versione dell'app", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Hai la ${BuildConfig.VERSION_NAME}. L'app controlla da sola ogni giorno se ce n'è una nuova e te lo dice con una notifica.",
                fontSize = 13.5.sp, modifier = Modifier.padding(vertical = 6.dp))
            when (st) {
                is State.UpToDate -> Text("✓ È l'ultima versione", color = LocalPalette.current.done.fg, fontSize = 13.sp)
                is State.Error -> Text("⚠ ${st.msg}", color = LocalPalette.current.danger, fontSize = 13.sp)
                else -> {}
            }
            Row(Modifier.padding(top = 6.dp)) {
                when (st) {
                    is State.Available -> Button(onDownload) { Text("Scarica e installa la ${st.r.name}") }
                    is State.Downloading -> Text("Scarico… ${st.pct}%")
                    is State.Ready -> Button(onInstall) { Text("Installa la ${st.r.name}") }
                    else -> OutlinedButton(onCheck) { Text("Controlla aggiornamenti") }
                }
            }
        }
    }
}
