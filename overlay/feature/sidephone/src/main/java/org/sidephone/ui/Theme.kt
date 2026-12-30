package org.sidephone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

/** Tokens from docs/design-rules.md section 3. Do not add colours here without changing that file. */
@Immutable
data class SideColors(
  val background: Color,
  val card: Color,
  val key: Color,
  val text: Color,
  val textMuted: Color,
  val divider: Color,
  val accent: Color,
  val sent: Color,
  val outline: Color,
  val danger: Color,
  val isDark: Boolean
)

val DarkSideColors = SideColors(
  background = Color(0xFF1D1D20), card = Color(0xFF2E2E33), key = Color(0xFF45454C),
  text = Color(0xFFEDEDF0), textMuted = Color(0xFFB4B4BD), divider = Color(0xFF3D3D44),
  accent = Color(0xFF2B72D0), sent = Color(0xFF2B66B8), outline = Color(0xFF8DBBF5),
  danger = Color(0xFFFFA39C), isDark = true
)

val LightSideColors = SideColors(
  background = Color(0xFFF1F1F4), card = Color(0xFFFFFFFF), key = Color(0xFFE2E2E8),
  text = Color(0xFF2B2B30), textMuted = Color(0xFF5E5E68), divider = Color(0xFFE4E4EA),
  accent = Color(0xFF2B6CC4), sent = Color(0xFF2B6CC4), outline = Color(0xFF2B6CC4),
  danger = Color(0xFFB3261E), isDark = false
)

/** Controls drawn over the camera or a photo. */
val OverlayCard = Color(0xC71D1D20)

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: Int) = Font(
  R.font.inter,
  weight = FontWeight(weight),
  variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

val Inter = FontFamily(inter(400), inter(500), inter(600))

/** Type roles from docs/design-rules.md section 4. */
object SideType {
  /** Titles, buttons and key badges sit in bars of fixed size, so they grow by [most] at the most. */
  @Composable
  private fun style(size: Int, line: Int, weight: Int, most: Float = 2f): TextStyle {
    val scale = LocalTextScale.current.coerceIn(1f, most)
    return TextStyle(fontFamily = Inter, fontSize = (size * scale).sp, lineHeight = (line * scale).sp, fontWeight = FontWeight(weight))
  }

  val screenTitle @Composable get() = style(38, 46, 600, most = 1.1f)
  val title @Composable get() = style(30, 36, 600, most = 1.1f)
  val writing @Composable get() = style(34, 44, 400)
  val row @Composable get() = style(31, 38, 500)
  val rowStrong @Composable get() = style(31, 38, 600)
  val message @Composable get() = style(30, 38, 400)
  val button @Composable get() = style(28, 34, 500, most = 1f)
  val setup @Composable get() = style(28, 38, 400)
  val preview @Composable get() = style(25, 36, 400)
  val small @Composable get() = style(23, 28, 400)
  val badge @Composable get() = style(23, 28, 600, most = 1.1f)
  val timer @Composable get() = style(104, 112, 500, most = 1f).copy(fontFeatureSettings = "tnum")
}

val LocalSideColors = staticCompositionLocalOf { DarkSideColors }

/** Width of the design in units. One unit is one physical pixel on the Sidephone SP-01. */
const val DESIGN_WIDTH = 480f

/**
 * Applies colours and the design unit. Inside this, `1.dp` is 1/480 of the window width whatever
 * density the phone reports, so sizes match the mockups. The system font scale still applies.
 */
/**
 * The system text size. It is applied in [SideType] and not through the density, because Compose hardly enlarges text
 * above about 20 sp, which is all of ours.
 */
val LocalTextScale = staticCompositionLocalOf { 1f }

@Composable
fun SideTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
  val colors = if (dark) DarkSideColors else LightSideColors
  BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
    val outer = LocalDensity.current
    CompositionLocalProvider(
      LocalSideColors provides colors,
      LocalTextScale provides outer.fontScale,
      LocalDensity provides Density(constraints.maxWidth / DESIGN_WIDTH, 1f),
      content = content
    )
  }
}
