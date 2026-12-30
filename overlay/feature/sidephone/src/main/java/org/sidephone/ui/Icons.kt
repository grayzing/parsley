package org.sidephone.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Rounded line icons on a 24 unit grid. */
enum class SideIcon(internal val path: String, internal val stroke: Float = 2f) {
  Back("M15 5l-7 7 7 7"),
  Plus("M12 5v14M5 12h14"),
  Dots("M5 12h.01M12 12h.01M19 12h.01", 3.4f),
  Search("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 0 0 0 -13M15.5 15.5L20 20"),
  Down("M6 9l6 6 6 -6"),
  Up("M12 19V5M6 11l6 -6 6 6"),
  Close("M6 6l12 12M18 6L6 18"),
  Camera("M4 8h3.5l1.5 -2.5h6L16.5 8H20v11H4zM12 10a3.3 3.3 0 1 0 0 6.6a3.3 3.3 0 0 0 0 -6.6"),
  Image("M4 5h16v14H4zM4 16l5 -5 4 4 3 -3 4 4M15.5 9h.01"),
  Mic("M12 4a2.5 2.5 0 0 0 -2.5 2.5v5a2.5 2.5 0 0 0 5 0v-5A2.5 2.5 0 0 0 12 4M6 11.5a6 6 0 0 0 12 0M12 17.5V21"),
  Reply("M10 6l-5 5 5 5M5 11h8a6 6 0 0 1 6 6v1"),
  Smile("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0 -16M8.5 14a4.5 4.5 0 0 0 7 0M9 9.5h.01M15 9.5h.01"),
  Copy("M9 9h10v10H9zM5 15V5h10"),
  Trash("M5 7h14M10 7V4.5h4V7M7 7l1 13h8l1 -13"),
  Erase("M9 6h11v12H9L3.5 12zM12 10l4 4M16 10l-4 4"),
  Check("M5 12.5l4.5 4.5L19 7.5"),
  Group("M9 5a3 3 0 1 0 0 6a3 3 0 0 0 0 -6M3.5 19a5.5 5.5 0 0 1 11 0M16 6a2.5 2.5 0 0 1 0 5M17 14.5a5 5 0 0 1 3.5 4.5"),
  Archive("M4 5h16v4H4zM5.5 9v10h13V9M10 13h4"),
  Settings("M5 7h8M17 7h2M5 17h2M11 17h8M15 5a2 2 0 1 0 0 4a2 2 0 0 0 0 -4M9 15a2 2 0 1 0 0 4a2 2 0 0 0 0 -4"),
  Play("M8 5l11 7 -11 7z"),
  Retry("M19 12a7 7 0 1 1 -2.2 -5.1M19 4v4h-4"),
  Keypad("M6 6h.01M12 6h.01M18 6h.01M6 12h.01M12 12h.01M18 12h.01M6 18h.01M12 18h.01M18 18h.01", 3.4f)
}

@Composable
fun SideIconImage(icon: SideIcon, color: Color, modifier: Modifier = Modifier, size: Dp = 36.dp) {
  val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
  Canvas(modifier.size(size)) {
    scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
      drawPath(path, color, style = Stroke(icon.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
  }
}
