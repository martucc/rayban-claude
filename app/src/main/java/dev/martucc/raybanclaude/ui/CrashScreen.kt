package dev.martucc.raybanclaude.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Schermata "modalita' sicura": si apre al posto dell'app normale se l'ultima volta e'
 * crashata, senza inizializzare niente, cosi' il report si puo' sempre copiare.
 */
@Composable
fun CrashScreen(report: String, onContinue: () -> Unit) {
  val context = LocalContext.current
  var copied by remember { mutableStateOf(false) }
  MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFD97757))) {
    Surface(Modifier.fillMaxSize()) {
      Column(
          Modifier.safeDrawingPadding().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text("L'app e' crashata", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        Text("Premi \"Copia report\" e incollalo in chat a Claude.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
              onClick = {
                context
                    .getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Claude Glasses crash", report))
                copied = true
              }
          ) {
            Text(if (copied) "Copiato ✓" else "Copia report")
          }
          OutlinedButton(onClick = onContinue) { Text("Riprova ad aprire") }
        }
        Text(
            report,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = Color.LightGray,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
      }
    }
  }
}
