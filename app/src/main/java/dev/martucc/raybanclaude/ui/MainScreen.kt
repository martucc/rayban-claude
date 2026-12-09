package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.martucc.raybanclaude.Assistant

private data class Tab(val label: Int, val icon: ImageVector)

private val TABS =
    listOf(
        Tab(R.string.tab_talk, Icons.Outlined.GraphicEq),
        Tab(R.string.tab_memory, Icons.Outlined.AutoAwesome),
        Tab(R.string.tab_guide, Icons.AutoMirrored.Outlined.MenuBook),
        Tab(R.string.tab_settings, Icons.Outlined.Settings),
    )

@Composable
fun MainScreen(
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  AppTheme {
    val ui by Assistant.ui.collectAsStateWithLifecycle()
    val glasses by Assistant.glasses.state.collectAsStateWithLifecycle()
    val profile by Assistant.profile.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(if (ui.hasApiKey) 0 else 3) }

    Box(
        Modifier.fillMaxSize()
            .background(Palette.Bg)
            .background(
                Brush.radialGradient(
                    listOf(Palette.Clay.copy(alpha = 0.10f), Color.Transparent),
                    radius = 1400f,
                )
            )
    ) {
      Scaffold(
          containerColor = Color.Transparent,
          bottomBar = {
            NavigationBar(containerColor = Palette.Surface.copy(alpha = 0.92f), tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
              TABS.forEachIndexed { i, t ->
                NavigationBarItem(
                    selected = tab == i,
                    onClick = { tab = i },
                    icon = { Icon(t.icon, contentDescription = stringResource(t.label)) },
                    label = { Text(stringResource(t.label)) },
                    colors =
                        NavigationBarItemDefaults.colors(
                            selectedIconColor = Palette.Clay,
                            selectedTextColor = Palette.Text,
                            indicatorColor = Palette.Clay.copy(alpha = 0.16f),
                            unselectedIconColor = Palette.TextFaint,
                            unselectedTextColor = Palette.TextFaint,
                        ),
                )
              }
            }
          },
      ) { padding ->
        AnimatedContent(
            tab,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "tab",
        ) { current ->
          when (current) {
            0 -> HomeScreen(ui, glasses, padding, onOpenSettings = { tab = 3 }, onRegister = onRegister)
            1 -> MemoryScreen(profile, padding)
            2 -> GuideScreen(padding)
            else -> SettingsScreen(ui, glasses, padding, onRegister, onUnregister, onRequestCamera)
          }
        }
      }
    }
  }
}
