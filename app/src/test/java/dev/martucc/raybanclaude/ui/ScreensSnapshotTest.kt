package dev.martucc.raybanclaude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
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
