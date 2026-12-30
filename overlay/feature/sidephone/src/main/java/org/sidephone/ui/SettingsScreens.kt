package org.sidephone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.view.KeyEvent

/** The key map, including 7 and 9 which have no label in a conversation. */
@Composable
fun KeyMapScreen(onBack: () -> Unit) {
  val c = LocalSideColors.current
  OnKey { if (it == SideKey.STAR) { onBack(); true } else false }
  Screen {
    Header("Keys", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      listOf(
        "Chats" to listOf("1" to "Open that chat, 1 to 4", "7" to "Previous chats", "9" to "Next chats", "0" to "Find", "#" to "Menu"),
        "Conversation" to listOf("5" to "Write", "0" to "Attach", "7" to "Older message", "9" to "Newer message", "#" to "More", "*" to "Back")
      ).forEach { (title, keys) ->
        Text(title, Modifier.padding(horizontal = 24.dp), style = SideType.title, color = c.text)
        BoxedList {
          keys.forEachIndexed { i, (k, what) ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
              KeyBadge(k)
              Text(what, style = SideType.preview, color = c.text)
            }
          }
        }
      }
    }
  }
}

/** Shows what each key sends. Leave with Back on screen, because every other key is being tested. */
@Composable
fun KeypadTestScreen(onBack: () -> Unit) {
  val c = LocalSideColors.current
  val router = LocalKeyRouter.current
  val seen = remember { mutableStateListOf<String>() }
  DisposableEffect(router) {
    router.rawListener = { e ->
      if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
        val job = SideKey.from(e.keyCode)?.name ?: "not used"
        seen.add(0, "${KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_")} (${e.keyCode}, scan ${e.scanCode}) = $job")
        if (seen.size > 40) seen.removeAt(seen.lastIndex)
      }
    }
    onDispose { router.rawListener = null }
  }
  Screen {
    Header("Keypad test", onBack, backKey = false)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Press each key once. Tap Back when done.", style = SideType.setup, color = c.textMuted)
      seen.forEach { Text(it, style = SideType.preview, color = c.text) }
    }
  }
}
