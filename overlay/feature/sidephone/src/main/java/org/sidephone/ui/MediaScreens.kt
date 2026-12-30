package org.sidephone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The Sidephone has only a rear camera, so there is no switch control here. Do not add one. */
@Composable
fun CameraScreen(preview: @Composable (Modifier) -> Unit, ready: Boolean, message: String?, onShutter: () -> Unit, onCancel: () -> Unit) {
  OnKey {
    when (it) {
      SideKey.STAR -> { onCancel(); true }
      SideKey.K5, SideKey.SELECT -> { if (ready) onShutter(); true }
      else -> false
    }
  }
  Box(Modifier.fillMaxSize().background(Color.Black)) {
    preview(Modifier.fillMaxSize())
    if (message != null) Text(message, Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(28.dp)).background(OverlayCard).padding(20.dp), style = SideType.setup, color = Color.White)
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).height(128.dp).padding(horizontal = 16.dp)) {
      PillButton("Cancel", onCancel, Modifier.align(Alignment.CenterStart), key = "*", icon = SideIcon.Close, showLabel = false, overPhoto = true)
      Box(
        Modifier.align(Alignment.Center).size(100.dp).clip(CircleShape).background(OverlayCard).border(6.dp, Color.White, CircleShape)
          .semantics { contentDescription = "Take photo, key 5" }.tap { if (ready) onShutter() },
        contentAlignment = Alignment.Center
      ) { KeyBadge("5", onAccent = true) }
    }
  }
}

/** Check a photo before sending. [canRetake] is false for one chosen from the gallery. */
@Composable
fun ReviewScreen(photo: Any, canRetake: Boolean, onRetake: () -> Unit, onCaption: () -> Unit, onSend: () -> Unit) {
  OnKey {
    when (it) {
      SideKey.STAR -> { onRetake(); true }
      SideKey.POUND -> { onCaption(); true }
      SideKey.K5, SideKey.SELECT -> { onSend(); true }
      else -> false
    }
  }
  Box(Modifier.fillMaxSize().background(Color.Black)) {
    LocalPhoto.current.Render(photo, Modifier.fillMaxSize().semantics { contentDescription = "Your photo" })
    Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing)) {
      Row(Modifier.padding(horizontal = 12.dp)) { PillButton("Add a caption", onCaption, Modifier.weight(1f), key = "#", overPhoto = true) }
      BottomBar {
        PillButton(if (canRetake) "Retake" else "Cancel", onRetake, Modifier.weight(1f), key = "*", overPhoto = true)
        PillButton("Send", onSend, Modifier.weight(1f), key = "5", icon = SideIcon.Up, main = true)
      }
    }
  }
}

@Composable
fun PhotoScreen(photo: Any, onBack: () -> Unit) {
  OnKey { if (it == SideKey.STAR) { onBack(); true } else false }
  Box(Modifier.fillMaxSize().background(Color.Black)) {
    LocalPhoto.current.Render(photo, Modifier.fillMaxSize().semantics { contentDescription = "Photo" })
    PillButton("Back", onBack, Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), key = "*", icon = SideIcon.Back, showLabel = false, overPhoto = true)
  }
}

/** [levels] are the latest loudness readings from 0 to 1. [stopped] means recording was interrupted but kept. */
@Composable
fun VoiceScreen(name: String, avatarId: Any, seconds: Int, levels: List<Float>, stopped: Boolean, onDiscard: () -> Unit, onSend: () -> Unit) {
  val c = LocalSideColors.current
  OnKey {
    when (it) {
      SideKey.STAR -> { onDiscard(); true }
      SideKey.K5 -> { onSend(); true }
      else -> false
    }
  }
  Screen {
    Header("Voice note", avatar = avatarId to name)
    Column(
      Modifier.weight(1f).fillMaxWidth().padding(12.dp, 4.dp).clip(RoundedCornerShape(28.dp)).background(c.card),
      verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Text(if (stopped) "Stopped. Your recording is kept." else "Recording", style = SideType.setup, color = c.textMuted)
      Text("${seconds / 60}:${"%02d".format(seconds % 60)}", style = SideType.timer, color = c.text)
      Row(Modifier.height(130.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val bars = 22
        (List((bars - levels.size).coerceAtLeast(0)) { 0f } + levels.takeLast(bars)).forEach {
          Box(Modifier.size(10.dp, (14 + 116 * it.coerceIn(0f, 1f)).dp).clip(CircleShape).background(c.outline))
        }
      }
    }
    BottomBar {
      PillButton("Discard", onDiscard, Modifier.weight(1f), key = "*")
      PillButton("Send", onSend, Modifier.weight(1f), key = "5", icon = SideIcon.Up, main = true)
    }
  }
}
