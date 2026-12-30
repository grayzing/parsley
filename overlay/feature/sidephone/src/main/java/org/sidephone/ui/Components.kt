package org.sidephone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Draws a contact photo. The app supplies one that loads real photos. */
fun interface AvatarRenderer {
  @Composable
  fun Render(id: Any, name: String, size: Dp)
}

/** Draws a picture from a message. [model] is whatever the app put in the message. */
fun interface PhotoRenderer {
  @Composable
  fun Render(model: Any, modifier: Modifier)
}

val InitialsAvatar = AvatarRenderer { _, name, size ->
  val palette = listOf(0xFFC7B8EA, 0xFFB8D4D1, 0xFFE9C9A8, 0xFFC9D8B4, 0xFFA9C3D9, 0xFFE8BAC6)
  val initial = name.trim().take(1).uppercase()
  Box(
    Modifier.size(size).clip(CircleShape).background(Color(palette[Math.floorMod(name.hashCode(), palette.size)])),
    contentAlignment = Alignment.Center
  ) {
    Text(initial, style = SideType.rowStrong.copy(fontSize = (size.value * 0.46f).sp), color = Color(0xFF2B2B30), maxLines = 1)
  }
}

val LocalAvatar = staticCompositionLocalOf { InitialsAvatar }
val LocalPhoto = staticCompositionLocalOf { PhotoRenderer { _, m -> Box(m.background(Color(0xFF7E9BAA))) } }

@Composable
internal fun Modifier.tap(label: String? = null, onClick: () -> Unit): Modifier =
  clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = label, role = Role.Button, onClick = onClick)

/** Screen frame. Keeps clear of the status bar, navigation bar and keyboard. */
@Composable
fun Screen(content: @Composable ColumnScope.() -> Unit) {
  Column(
    Modifier.fillMaxSize().background(LocalSideColors.current.background).windowInsetsPadding(WindowInsets.safeDrawing),
    content = content
  )
}

@Composable
fun KeyBadge(key: String, onAccent: Boolean = false) {
  val c = LocalSideColors.current
  Box(
    Modifier
      .defaultMinSize(32.dp, 34.dp)
      .clip(RoundedCornerShape(11.dp))
      .background(if (onAccent) Color.White.copy(alpha = 0.22f) else c.key)
      .padding(horizontal = 6.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(key, style = SideType.badge, color = if (onAccent) Color.White else c.text, maxLines = 1)
  }
}

@Composable
fun Header(
  title: String,
  onBack: (() -> Unit)? = null,
  avatar: Pair<Any, String>? = null,
  backKey: Boolean = true,
  trailing: @Composable RowScope.() -> Unit = {}
) {
  val c = LocalSideColors.current
  Row(
    Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = if (onBack != null || avatar != null) 12.dp else 24.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (onBack != null) {
      Box(
        Modifier.height(68.dp).clearAndSetSemantics {
          contentDescription = if (backKey) "Back, key star" else "Back"
          role = Role.Button
          onClick { onBack(); true }
        }.tap(onClick = onBack),
        contentAlignment = Alignment.Center
      ) {
        Row(
          Modifier.height(52.dp).clip(CircleShape).background(c.card).padding(start = 6.dp, end = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          SideIconImage(SideIcon.Back, c.text, size = 32.dp)
          if (backKey) KeyBadge("*")
        }
      }
    }
    if (avatar != null) LocalAvatar.current.Render(avatar.first, avatar.second, 52.dp)
    Text(
      title,
      Modifier.weight(1f).semantics { heading() },
      style = if (onBack == null && avatar == null) SideType.screenTitle else SideType.title,
      color = c.text,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis
    )
    trailing()
  }
}

/** A pill button. The touch area is the full height of its parent row. */
@Composable
fun PillButton(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  key: String? = null,
  icon: SideIcon? = null,
  showLabel: Boolean = true,
  main: Boolean = false,
  alignStart: Boolean = false,
  overPhoto: Boolean = false
) {
  val c = LocalSideColors.current
  val fg = if (main || overPhoto) Color.White else c.text
  Box(
    modifier
      .height(88.dp)
      .clearAndSetSemantics {
        contentDescription = if (key == null) label else "$label, key ${spokenKey(key)}"
        role = Role.Button
        onClick { onClick(); true }
      }
      .tap(onClick = onClick),
    contentAlignment = Alignment.Center
  ) {
    Row(
      (if (showLabel) Modifier.fillMaxWidth() else Modifier)
        .height(64.dp)
        .clip(CircleShape)
        .background(if (main) c.accent else if (overPhoto) OverlayCard else c.card)
        .padding(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp, if (alignStart) Alignment.Start else Alignment.CenterHorizontally),
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (icon != null) SideIconImage(icon, fg, size = 34.dp)
      if (showLabel) Text(label, style = SideType.button, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
      if (key != null) KeyBadge(key, onAccent = main || overPhoto)
    }
  }
}

internal fun spokenKey(key: String) = when (key) { "*" -> "star"; "#" -> "hash"; else -> key }

@Composable
fun BottomBar(content: @Composable RowScope.() -> Unit) {
  Row(Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun BoxedList(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(
    modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(LocalSideColors.current.card),
    content = content
  )
}

@Composable
fun RowDivider() {
  Box(Modifier.fillMaxWidth().height(2.dp).background(LocalSideColors.current.divider))
}

data class MenuItem(val label: String, val icon: SideIcon? = null, val danger: Boolean = false, val detail: String? = null, val onClick: () -> Unit)

/** A menu of at most six rows, picked with keys 1 to 6. */
@Composable
fun MenuList(items: List<MenuItem>, rowHeight: Dp = 80.dp) {
  require(items.size <= 6) { "Menus have at most six rows" }
  val c = LocalSideColors.current
  BoxedList {
    items.forEachIndexed { i, item ->
      if (i > 0) RowDivider()
      Row(
        Modifier.fillMaxWidth().heightIn(min = rowHeight).clearAndSetSemantics {
          contentDescription = listOfNotNull(item.label, item.detail, "key ${i + 1}").joinToString(", ")
          role = Role.Button
          onClick { item.onClick(); true }
        }.tap(onClick = item.onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        val fg = if (item.danger) c.danger else c.text
        if (item.icon != null) SideIconImage(item.icon, fg)
        Column(Modifier.weight(1f)) {
          Text(item.label, style = SideType.row, color = fg)
          if (item.detail != null) Text(item.detail, style = SideType.small, color = c.textMuted)
        }
        KeyBadge("${i + 1}")
      }
    }
  }
}

/** Handles 1 to 6 for [items] and star for back. */
@Composable
fun MenuKeys(items: List<MenuItem>, onBack: () -> Unit) = OnKey { key ->
  when {
    key == SideKey.STAR -> { onBack(); true }
    key.digit != null && key.digit!! in 1..items.size -> { items[key.digit!! - 1].onClick(); true }
    else -> false
  }
}

@Composable
fun MenuScreen(title: String, items: List<MenuItem>, onBack: () -> Unit, note: String? = null) {
  MenuKeys(items, onBack)
  Screen {
    Header(title, onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 12.dp)) {
      if (note != null) {
        Text(note, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 20.dp), style = SideType.setup, color = LocalSideColors.current.textMuted)
      }
      MenuList(items, if (items.size <= 4) 96.dp else 80.dp)
    }
  }
}

/** Yes or no question. Used for anything that cannot be undone. */
@Composable
fun ConfirmScreen(title: String, text: String, confirm: String, onConfirm: () -> Unit, onBack: () -> Unit) {
  OnKey {
    when (it) {
      SideKey.STAR -> { onBack(); true }
      SideKey.POUND -> { onConfirm(); true }
      // Enter often opened this question, so a second press must not answer it.
      SideKey.SELECT -> true
      else -> false
    }
  }
  Screen {
    Header(title)
    Text(text, Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp, 12.dp), style = SideType.setup, color = LocalSideColors.current.text)
    BottomBar {
      PillButton("Cancel", onBack, Modifier.weight(1f), key = "*")
      PillButton(confirm, onConfirm, Modifier.weight(1f), key = "#", main = true)
    }
  }
}

internal fun Modifier.outline(selected: Boolean, color: Color, shape: RoundedCornerShape): Modifier =
  if (selected) this.border(3.dp, color, shape).padding(6.dp) else this.padding(6.dp)

internal val TextStyle.muted @Composable get() = copy(color = LocalSideColors.current.textMuted)
internal val FullHeight = Modifier.fillMaxHeight()
