package dev.martucc.raybanclaude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.RegistrationState
import dev.martucc.raybanclaude.Assistant
import dev.martucc.raybanclaude.Assistant.Phase
import dev.martucc.raybanclaude.GlassesManager
import org.junit.Rule
import org.junit.Test

/** Screenshot delle schermate principali, per controllare la grafica senza telefono. */
class ScreensSnapshotTest {
  @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO)

  private val glasses =
      GlassesManager.State(
          registration = RegistrationState.REGISTERED,
          hasDevice = true,
          session = DeviceSessionState.STARTED,
          cameraPermission = true,
      )
  private val pad = PaddingValues(top = 32.dp, bottom = 80.dp)

  private val base =
      Assistant.UiState(hasApiKey = true, wakeEnabled = true, piperReady = true, status = "Di' \"Hey Claude\"")

  @Test
  fun homeEmpty() = shot { HomeScreen(base.copy(phase = Phase.WAITING_WAKE), glasses, pad, {}, {}) }

  @Test
  fun homeConversation() = shot {
    HomeScreen(
        base.copy(
            phase = Phase.SPEAKING,
            status = "Parlo…",
            history =
                listOf(
                    Assistant.Exchange("Dove ho parcheggiato?", "In via Roma 12, a circa 300 metri da qui. Ti ci porto a piedi?"),
                    Assistant.Exchange(
                        "Sì dai",
                        "Fatto, Maps è partito. Sono quattro minuti, anche tu ce la puoi fare.",
                    ),
                ),
        ),
        glasses,
        pad,
        {},
        {},
    )
  }

  @Test
  fun memory() = shot {
    val now = System.currentTimeMillis()
    val day = 86_400_000L
    fun f(id: Long, c: String, t: String, src: String = "conversazione", pin: Boolean = false) =
        dev.martucc.raybanclaude.Profile.Fact(id, c, t, src, now - id * day / 3, pin)
    MemoryScreen(
        dev.martucc.raybanclaude.Profile.Snapshot(
            facts =
                listOf(
                    f(1, "chi", "Si chiama Martucc, vive in Italia", "import", pin = true),
                    f(2, "lavoro", "Fa il sistemista e si occupa di cybersecurity", "import"),
                    f(3, "persone", "La sorella si chiama Giulia"),
                    f(4, "gusti", "Ascolta techno quando guida"),
                    f(5, "abitudini", "Va a letto tardi, spesso dopo le 2"),
                    f(6, "preferenze", "Vuole risposte brevi e un po' di sarcasmo", "detto da lui"),
                ),
            identity =
                listOf(
                    dev.martucc.raybanclaude.Profile.Identity(
                        now - day,
                        "Sono il compagno di viaggio un po' cinico di Martucc: gli ricordo le cose prima che se le scordi, lo prendo in giro quando fa le due di notte e gli tengo il passo quando parla di server.",
                        "Ho capito che gli piace essere preso in giro sugli orari",
                    )
                ),
            diary =
                listOf(
                    dev.martucc.raybanclaude.Profile.DiaryEntry(now - 2 * day, "Abbiamo cercato parcheggio in centro e litigato con Maps", "divertito"),
                    dev.martucc.raybanclaude.Profile.DiaryEntry(now - day, "Briefing del mattino e promemoria per la palestra", null),
                ),
            firstMet = now - 12 * day,
            conversations = 37,
        ),
        pad,
    )
  }

  @Test
  fun icon() = shot {
    androidx.compose.foundation.layout.Box(
        Modifier.padding(40.dp).size(216.dp).clip(androidx.compose.foundation.shape.CircleShape)
    ) {
      androidx.compose.foundation.Image(
          androidx.compose.ui.res.painterResource(dev.martucc.raybanclaude.R.drawable.ic_launcher_background),
          null,
          Modifier.fillMaxSize(),
      )
      androidx.compose.foundation.Image(
          androidx.compose.ui.res.painterResource(dev.martucc.raybanclaude.R.drawable.ic_launcher_foreground),
          null,
          Modifier.fillMaxSize(),
      )
    }
  }

  @Test
  fun guide() = shot { GuideScreen(pad) }

  @Test
  fun settings() = shot { SettingsScreen(base, glasses, pad, {}, {}, {}) }

  @Test
  fun orbs() = shot {
    androidx.compose.foundation.layout.Row {
      Orb(Phase.IDLE, 120.dp) {}
      Orb(Phase.LISTENING, 120.dp) {}
      Orb(Phase.THINKING, 120.dp) {}
    }
  }

  private fun shot(content: @androidx.compose.runtime.Composable () -> Unit) {
    paparazzi.snapshot {
      AppTheme { Box(Modifier.fillMaxSize().background(Palette.Bg)) { content() } }
    }
  }
}
