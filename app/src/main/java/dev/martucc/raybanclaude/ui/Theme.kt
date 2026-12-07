package dev.martucc.raybanclaude.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette: nero caldo, superfici grafite, accento "argilla" e un ambra per i dettagli. */
object Palette {
  val Bg = Color(0xFF0E0D0C)
  val Surface = Color(0xFF181614)
  val SurfaceHigh = Color(0xFF221F1C)
  val Stroke = Color(0x1FFFFFFF)
  val Clay = Color(0xFFD97757)
  val ClayDeep = Color(0xFF9C4A30)
  val Amber = Color(0xFFF0B37E)
  val Text = Color(0xFFF3EEE8)
  val TextDim = Color(0xFFA39C94)
  val TextFaint = Color(0xFF6E6862)
  val Good = Color(0xFF7BC88F)
  val Warn = Color(0xFFE6B15C)
  val Bad = Color(0xFFE07A6A)
}

private val Sans = FontFamily.SansSerif

private val AppTypography =
    Typography(
        displaySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Light, fontSize = 34.sp, letterSpacing = (-0.5).sp),
        headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 24.sp, letterSpacing = (-0.2).sp),
        titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 20.sp),
        titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 16.sp, letterSpacing = 0.1.sp),
        titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.1.sp),
        bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.2.sp),
        labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp),
        labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.2.sp),
    )

@Composable
fun AppTheme(content: @Composable () -> Unit) {
  MaterialTheme(
      colorScheme =
          darkColorScheme(
              primary = Palette.Clay,
              onPrimary = Color.White,
              secondary = Palette.Amber,
              background = Palette.Bg,
              onBackground = Palette.Text,
              surface = Palette.Surface,
              onSurface = Palette.Text,
              surfaceVariant = Palette.SurfaceHigh,
              onSurfaceVariant = Palette.TextDim,
              surfaceContainer = Palette.Surface,
              surfaceContainerHigh = Palette.SurfaceHigh,
              surfaceContainerHighest = Palette.SurfaceHigh,
              outline = Palette.Stroke,
              outlineVariant = Palette.Stroke,
              error = Palette.Bad,
          ),
      typography = AppTypography,
  ) {
    // Testo chiaro di default anche fuori dalle Surface (altrimenti Compose usa il nero).
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides Palette.Text,
        content = content,
    )
  }
}

/** Pannello con bordo sottile e leggera sfumatura: la "card" dell'app. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
  val shape = RoundedCornerShape(22.dp)
  Column(
      modifier
          .fillMaxWidth()
          .clip(shape)
          .background(
              Brush.verticalGradient(
                  if (highlight) listOf(Color(0xFF2A1E18), Palette.Surface)
                  else listOf(Palette.SurfaceHigh, Palette.Surface)
              )
          )
          .border(BorderStroke(1.dp, if (highlight) Palette.Clay.copy(alpha = 0.35f) else Palette.Stroke), shape)
          .padding(padding),
      content = content,
  )
}

/** Etichetta di sezione in maiuscoletto. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
  androidx.compose.material3.Text(
      text.uppercase(),
      modifier = modifier.padding(start = 4.dp, bottom = 8.dp, top = 4.dp),
      style = MaterialTheme.typography.labelSmall,
      color = Palette.TextFaint,
  )
}
