package org.sidephone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A button at the bottom of a setup screen, and the key that presses it. */
data class SetupAction(val label: String, val key: SideKey, val main: Boolean = false, val onClick: () -> Unit) {
  internal val badge: String
    get() = when (key) {
      SideKey.STAR -> "*"
      SideKey.POUND -> "#"
      else -> "${key.digit}"
    }
}

/**
 * One step of setup: a title, a short text and one or two buttons.
 *
 * [onKey] is asked first, so a screen where digits are typed can take them. Star goes back when nothing else uses it.
 *
 * A screen where digits are typed gives [onErase], and [typed] once there is something to erase. Star then erases, and
 * only the Erase button shows it. With nothing typed star goes back, and only Back shows it. The Erase key never goes
 * back, so holding it down cannot leave the screen.
 */
@Composable
fun SetupScreen(
  title: String,
  text: String,
  actions: List<SetupAction>,
  onBack: (() -> Unit)? = null,
  error: String? = null,
  busy: String? = null,
  onErase: (() -> Unit)? = null,
  typed: Boolean = false,
  onKey: (SideKey) -> Boolean = { false },
  content: @Composable ColumnScope.() -> Unit = {}
) {
  val erasing = onErase != null && typed
  val buttons = if (erasing) listOf(SetupAction("Erase", SideKey.STAR, onClick = onErase!!)) + actions else actions
  require(buttons.size <= 3) { "Bottom bars have at most three buttons" }
  val c = LocalSideColors.current
  OnKey { key ->
    when {
      busy != null -> true
      onKey(key) -> true
      onErase != null && key == SideKey.ERASE -> { if (typed) onErase(); true }
      buttons.any { it.key == key } -> { buttons.first { it.key == key }.onClick(); true }
      key == SideKey.STAR && onBack != null -> { onBack(); true }
      else -> false
    }
  }
  Screen {
    Header(title, onBack.takeIf { busy == null }, backKey = !erasing)
    Column(
      Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp, 12.dp),
      verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
      // An error takes the place of the help text, so it is always in view.
      if (error != null && busy == null) {
        Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, style = SideType.setup, color = c.danger)
      } else {
        Text(text, style = SideType.setup, color = c.textMuted)
      }
      content()
    }
    if (busy != null) {
      Box(Modifier.fillMaxWidth().height(88.dp).semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
        Text(busy, style = SideType.button, color = c.textMuted)
      }
    } else if (buttons.isNotEmpty()) {
      BottomBar {
        buttons.forEach { PillButton(it.label, it.onClick, Modifier.weight(it.label.length.coerceAtLeast(8).toFloat()), key = it.badge, main = it.main) }
      }
    }
  }
}

/** The first screen. */
/** The very first screen. The main button, and so Enter, skips: a forgotten passphrase cannot be recovered. */
@Composable
fun PassphraseChoiceScreen(onAdd: () -> Unit, onSkip: () -> Unit) = SetupScreen(
  "Add a passphrase?",
  "Parsley can lock your chats with a passphrase, in case the phone is lost or stolen. Until you type it, no new messages arrive.\n\nYou can add one later in Settings.",
  listOf(SetupAction("Add one", SideKey.K1, onClick = onAdd), SetupAction("Skip", SideKey.POUND, main = true, onClick = onSkip))
)

@Composable
fun WelcomeSetupScreen(onBringChats: () -> Unit, onStartFresh: () -> Unit, onTestKeys: () -> Unit, showBringChats: Boolean = true) {
  OnKey {
    when {
      it == SideKey.K1 && showBringChats -> { onBringChats(); true }
      it == SideKey.K2 -> { onStartFresh(); true }
      it == SideKey.K3 -> { onTestKeys(); true }
      else -> false
    }
  }
  val c = LocalSideColors.current
  Screen {
    Header("Welcome")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
      if (showBringChats) {
        Text("To keep your chats, first open Signal and go to Settings, Backups, On-device backups. Make a backup and copy the recovery key.", style = SideType.setup, color = c.textMuted)
      }
      Text("Signal will be signed out on this phone when you finish here.", style = SideType.setup, color = c.textMuted)
    }
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      PillButton(if (showBringChats) "Start fresh" else "Continue", onStartFresh, Modifier.weight(1f), key = "2", main = !showBringChats)
      PillButton("Test keys", onTestKeys, Modifier.weight(1f), key = "3")
    }
    if (showBringChats) BottomBar { PillButton("Bring my chats", onBringChats, Modifier.weight(1f), key = "1", main = true) }
  }
}

/** A card with one or two lines, such as the backup that was found. */
@Composable
fun InfoCard(title: String, detail: String) {
  val c = LocalSideColors.current
  Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.card).padding(22.dp, 18.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    Text(title, style = SideType.row, color = c.text)
    Text(detail, style = SideType.preview, color = c.textMuted)
  }
}

/** Shows a number typed on the keypad. The size drops for long numbers but stays well above the smallest allowed. */
@Composable
fun NumberCard(shown: String, placeholder: String) {
  val c = LocalSideColors.current
  val size = when { shown.length <= 17 -> 38; shown.length <= 24 -> 31; else -> 28 }
  Box(
    Modifier.fillMaxWidth().heightIn(min = 92.dp).clip(RoundedCornerShape(28.dp)).background(c.card).padding(20.dp, 14.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(
      shown.ifEmpty { placeholder },
      style = SideType.row.copy(fontSize = size.sp, lineHeight = (size + 8).sp, fontFeatureSettings = "tnum"),
      color = if (shown.isEmpty()) c.textMuted else c.text,
      textAlign = TextAlign.Center
    )
  }
}

/** Boxes for a code of known length. */
@Composable
fun CodeBoxes(code: String, length: Int = 6) {
  val c = LocalSideColors.current
  Row(
    Modifier.fillMaxWidth().clearAndSetSemantics {
      contentDescription = "Code, ${code.length} of $length digits entered"
      liveRegion = LiveRegionMode.Polite
    },
    horizontalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    repeat(length) { i ->
      val shape = RoundedCornerShape(22.dp)
      Box(
        Modifier.weight(1f).height(92.dp).clip(shape).background(c.card).then(if (i == code.length) Modifier.border(3.dp, c.outline, shape) else Modifier),
        contentAlignment = Alignment.Center
      ) {
        Text(code.getOrNull(i)?.toString().orEmpty(), style = SideType.row.copy(fontSize = 44.sp, lineHeight = 52.sp), color = c.text)
      }
    }
  }
}

/** Dots for a PIN. The digits are never drawn. */
@Composable
fun PinDots(count: Int) {
  val c = LocalSideColors.current
  Row(
    Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(28.dp)).background(c.card).clearAndSetSemantics {
      contentDescription = "PIN, $count entered"
      liveRegion = LiveRegionMode.Polite
    },
    horizontalArrangement = Arrangement.spacedBy(if (count > 10) 8.dp else 22.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (count == 0) Text("Type your PIN", style = SideType.row, color = c.textMuted)
    repeat(count.coerceAtMost(20)) { Box(Modifier.size(if (count > 10) 14.dp else 24.dp).clip(CircleShape).background(c.text)) }
  }
}

/** For letters: a PIN with letters, or a recovery key typed by hand. The keyboard app gets every key. */
@Composable
fun SetupTextScreen(
  title: String,
  text: String,
  value: String,
  onValue: (String) -> Unit,
  done: String,
  canFinish: Boolean,
  onDone: () -> Unit,
  onClose: () -> Unit,
  hidden: Boolean = false,
  error: String? = null
) {
  val c = LocalSideColors.current
  val focus = remember { FocusRequester() }
  // Starts with the cursor at the end, and follows changes made to the text outside this field.
  var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
  LaunchedEffect(value) { if (field.text != value) field = TextFieldValue(value, TextRange(value.length)) }
  LaunchedEffect(Unit) { focus.requestFocus() }
  OnKey(textInput = true) { if (it == SideKey.SELECT && canFinish) onDone(); it == SideKey.SELECT }
  Screen {
    Header(title) {
      Box(Modifier.size(68.dp).semantics { contentDescription = "Close" }.tap(onClick = onClose), contentAlignment = Alignment.Center) {
        Box(Modifier.size(66.dp, 52.dp).clip(CircleShape).background(c.card), contentAlignment = Alignment.Center) { SideIconImage(SideIcon.Close, c.text, size = 34.dp) }
      }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
      BasicTextField(
        field, { if (enterTyped(field.text, it)) { if (canFinish) onDone() } else { field = it; if (it.text != value) onValue(it.text) } },
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.card).padding(20.dp, 18.dp).focusRequester(focus).semantics { contentDescription = title },
        textStyle = SideType.writing.copy(color = c.text),
        cursorBrush = SolidColor(c.outline),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
      )
      Text(error ?: text, style = SideType.setup, color = if (error != null) c.danger else c.textMuted)
    }
    BottomBar { PillButton(done, { if (canFinish) onDone() }, Modifier.weight(1f), main = canFinish) }
  }
}

/** Import progress. [fraction] is null until the size is known. */
@Composable
fun ImportScreen(fraction: Float?, onStop: (() -> Unit)?) {
  val c = LocalSideColors.current
  var asking by remember { mutableStateOf(false) }
  if (asking && onStop != null) {
    ConfirmScreen("Stop?", "Your chats will not be here until you bring them again. Your backup stays on the phone.", "Stop", onStop) { asking = false }
    return
  }
  OnKey { if (it == SideKey.STAR && onStop != null) { asking = true; true } else false }
  Screen {
    Header("Bringing your chats")
    Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
      if (fraction == null) {
        Text("Opening your backup", style = SideType.title, color = c.text)
      } else {
        val shown = fraction.coerceIn(0f, 1f)
        Text("${(shown * 100).toInt()}%", style = SideType.timer, color = c.text)
        Box(Modifier.fillMaxWidth().height(18.dp).clip(CircleShape).background(c.key)) {
          Box(Modifier.fillMaxWidth(shown).fillMaxSize().clip(CircleShape).background(c.outline))
        }
      }
      Text("You can let the screen turn off. Your backup stays on the phone.", style = SideType.setup, color = c.textMuted, textAlign = TextAlign.Center)
    }
    if (onStop != null) BottomBar { PillButton("Stop", { asking = true }, Modifier.weight(1f), key = "*") }
  }
}
