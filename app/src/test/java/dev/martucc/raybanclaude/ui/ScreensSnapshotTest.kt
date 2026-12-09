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

  @org.junit.Before
  fun setUp() {
    // Strings resolved outside Compose (dates, categories) need a context; screenshots are in English.
    dev.martucc.raybanclaude.Lang.init(paparazzi.context)
  }

  private val glasses =
      GlassesManager.State(
          registration = RegistrationState.REGISTERED,
          hasDevice = true,
          session = DeviceSessionState.STARTED,
          cameraPermission = true,
      )
  private val pad = PaddingValues(top = 32.dp, bottom = 80.dp)

  private val base =
      Assistant.UiState(hasApiKey = true, ready = true, wakeEnabled = true, piperReady = true, status = "Say \"Hey Claude\"")

  @Test
  fun homeEmpty() = shot { HomeScreen(base.copy(phase = Phase.WAITING_WAKE), glasses, pad, {}, {}) }

  @Test
  fun homeConversation() = shot {
    HomeScreen(
        base.copy(
            phase = Phase.SPEAKING,
            status = "Speaking…",
            history =
                listOf(
                    Assistant.Exchange("Where did I park?", "On Baker Street, about 300 meters from here. Want me to walk you there?"),
                    Assistant.Exchange(
                        "Sure",
                        "Done, Maps is on. Four minutes, even you can make it.",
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
                    f(1, "chi", "His name is Alex, he lives in Bologna", "import", pin = true),
                    f(2, "lavoro", "Works as a sysadmin, into cybersecurity", "import"),
                    f(3, "persone", "His sister is called Julia"),
                    f(4, "gusti", "Listens to techno while driving"),
                    f(5, "abitudini", "Goes to bed late, often after 2 am"),
                    f(6, "preferenze", "Wants short answers with a bit of sarcasm", "detto da lui"),
                ),
            identity =
                listOf(
                    dev.martucc.raybanclaude.Profile.Identity(
                        now - day,
                        "I'm Alex's slightly cynical sidekick: I remind him of things before he forgets, tease him when he's up at 2 am and keep up when he talks about servers.",
                        "I realized he likes being teased about his hours",
                    )
                ),
            diary =
                listOf(
                    dev.martucc.raybanclaude.Profile.DiaryEntry(now - 2 * day, "We hunted for parking downtown and argued with Maps", "amused"),
                    dev.martucc.raybanclaude.Profile.DiaryEntry(now - day, "Morning briefing and a gym reminder", null),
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
