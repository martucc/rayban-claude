package dev.martucc.raybanclaude.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.martucc.raybanclaude.Assistant.Phase
import kotlin.math.PI
import kotlin.math.sin

/**
 * La "presenza" di Claude: una sfera luminosa che respira a riposo, emette onde quando ascolta,
 * ruota quando pensa e vibra quando parla. Si tocca per parlare/fermare.
 */
@Composable
fun Orb(phase: Phase, size: Dp = 200.dp, onClick: () -> Unit) {
  val t = rememberInfiniteTransition(label = "orb")
  val time by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "time")
  val fast by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "fast")

  val active = phase == Phase.LISTENING || phase == Phase.THINKING || phase == Phase.SPEAKING
  val glow by animateFloatAsState(if (active) 1f else 0.55f, tween(500), label = "glow")
  val core by
      animateColorAsState(
          when (phase) {
            Phase.LISTENING -> Palette.Clay
            Phase.THINKING -> Palette.Amber
            Phase.SPEAKING -> Color(0xFFE88D6B)
            Phase.WAITING_WAKE -> Color(0xFFB8664A)
            Phase.IDLE -> Color(0xFF8E4A35)
          },
          tween(500),
          label = "core",
      )

  Canvas(
      Modifier.size(size)
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
  ) {
    val c = center
    val r = this.size.minDimension / 2f
    val breathe = 1f + 0.03f * sin(time * 2 * PI.toFloat())

    // Alone esterno.
    drawCircle(
        Brush.radialGradient(
            listOf(core.copy(alpha = 0.38f * glow), core.copy(alpha = 0.10f * glow), Color.Transparent),
            center = c,
            radius = r,
        ),
        radius = r,
        center = c,
    )

    // Onde di ascolto.
    if (phase == Phase.LISTENING || phase == Phase.WAITING_WAKE) {
      val count = if (phase == Phase.LISTENING) 3 else 1
      repeat(count) { i ->
        val p = (fast + i / count.toFloat()) % 1f
        val rr = r * (0.42f + 0.5f * p)
        drawCircle(
            core.copy(alpha = (1f - p) * (if (phase == Phase.LISTENING) 0.55f else 0.22f)),
            radius = rr,
            center = c,
            style = Stroke(width = 2.dp.toPx()),
        )
      }
    }

    // Sfera.
    val sphereR = r * 0.40f * breathe * (if (phase == Phase.SPEAKING) 1f + 0.05f * sin(fast * 6 * PI.toFloat()) else 1f)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFFFE3D2), core, core.copy(alpha = 0.85f), Color(0xFF3A1A10)),
            center = Offset(c.x - sphereR * 0.35f, c.y - sphereR * 0.4f),
            radius = sphereR * 1.6f,
        ),
        radius = sphereR,
        center = c,
    )

    // Anello di pensiero che gira.
    if (phase == Phase.THINKING) {
      rotate(fast * 360f, c) {
        drawArc(
            Brush.sweepGradient(listOf(Color.Transparent, Palette.Amber, Color.Transparent), c),
            startAngle = 0f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(c.x - sphereR * 1.28f, c.y - sphereR * 1.28f),
            size = androidx.compose.ui.geometry.Size(sphereR * 2.56f, sphereR * 2.56f),
            style = Stroke(width = 3.dp.toPx()),
        )
      }
    }

    // Riflesso.
    drawCircle(
        Color.White.copy(alpha = 0.16f),
        radius = sphereR * 0.32f,
        center = Offset(c.x - sphereR * 0.38f, c.y - sphereR * 0.42f),
    )
  }
}
