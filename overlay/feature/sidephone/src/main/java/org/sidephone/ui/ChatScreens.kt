package org.sidephone.ui

import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class ChatRow(val id: Long, val avatarId: Any, val name: String, val preview: String, val time: String, val unread: Int)

enum class SendStatus(val label: String) { None(""), Sending("Sending"), Sent("Sent"), Delivered("Delivered"), Read("Read"), Failed("Not sent") }

data class ChatMessage(
  val id: Long,
  val mine: Boolean,
  val text: String,
  val time: String,
  val day: String,
  val author: String? = null,
  val status: SendStatus = SendStatus.None,
  val photo: Any? = null,
  val voice: String? = null,
  val quote: String? = null,
  val reactions: String = "",
  /** Joined, left, changed the name and so on. Shown centred without a bubble. */
  val isEvent: Boolean = false
)

private const val ROWS = 4

@Composable
fun ChatsScreen(
  title: String,
  rows: List<ChatRow>?,
  page: Int,
  onPage: (Int) -> Unit,
  onOpen: (ChatRow) -> Unit,
  onFind: () -> Unit,
  onMenu: () -> Unit,
  onBack: (() -> Unit)? = null,
  offline: Boolean = false
) {
  val c = LocalSideColors.current
  BoxWithConstraints(Modifier.fillMaxSize()) {
    // Larger system text or a shorter window shows fewer rows. It never shrinks them.
    val rowHeight = 108.dp * LocalTextScale.current.coerceAtLeast(1f)
    val reserved = 32.dp + 68.dp + 88.dp + (if (offline) 36.dp else 0.dp)
    val perPage = ((maxHeight - reserved) / rowHeight).toInt().coerceIn(1, ROWS)
    val all = rows.orEmpty()
    val lastPage = ((all.size - 1).coerceAtLeast(0)) / perPage
    val current = page.coerceIn(0, lastPage)
    val visible = all.drop(current * perPage).take(perPage)
    var highlight by remember(current) { mutableIntStateOf(-1) }

    fun next() = onPage(if (current == lastPage) 0 else current + 1)

    OnKey { key ->
      val d = key.digit
      when {
        d != null && d in 1..visible.size -> { onOpen(visible[d - 1]); true }
        key == SideKey.K9 -> { next(); true }
        key == SideKey.K7 -> { if (current > 0) onPage(current - 1); true }
        key == SideKey.K0 -> { onFind(); true }
        key == SideKey.POUND -> { onMenu(); true }
        key == SideKey.STAR && onBack != null -> { onBack(); true }
        key == SideKey.DOWN -> { if (highlight < visible.lastIndex) highlight++ else if (current < lastPage) next(); true }
        key == SideKey.UP -> { if (highlight > 0) highlight-- else if (current > 0) onPage(current - 1); true }
        key == SideKey.SELECT && highlight in visible.indices -> { onOpen(visible[highlight]); true }
        else -> false
      }
    }

    Screen {
      Header(title, onBack) {
        if (lastPage > 0) Text("${current + 1} of ${lastPage + 1}", style = SideType.small, color = c.textMuted)
      }
      if (offline) OfflineLine()
      Box(Modifier.weight(1f)) {
        when {
          rows == null -> Unit
          rows.isEmpty() -> Text("No chats yet. Press 0 to find someone.", Modifier.padding(24.dp, 12.dp), style = SideType.setup, color = c.textMuted)
          else -> BoxedList {
            visible.forEachIndexed { i, row ->
              if (i > 0) RowDivider()
              ChatRowView(row, i + 1, i == highlight, Modifier.heightIn(min = rowHeight - 2.dp)) { onOpen(row) }
            }
          }
        }
      }
      BottomBar {
        PillButton("Find", onFind, Modifier.weight(1f), key = "0", icon = SideIcon.Search, alignStart = true)
        if (lastPage > 0) PillButton("Next chats", ::next, key = "9", icon = SideIcon.Down, showLabel = false)
        PillButton("Menu", onMenu, key = "#", icon = SideIcon.Dots, showLabel = false)
      }
    }
  }
}

@Composable
internal fun OfflineLine() = Text(
  "Offline. Messages send later.",
  Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
  style = SideType.small,
  color = LocalSideColors.current.textMuted,
  maxLines = 1,
  overflow = TextOverflow.Ellipsis
)

@Composable
private fun ChatRowView(row: ChatRow, number: Int, highlighted: Boolean, modifier: Modifier, onClick: () -> Unit) {
  val c = LocalSideColors.current
  Row(
    modifier.fillMaxWidth()
      .background(if (highlighted) c.key else c.card)
      .semantics(mergeDescendants = true) {
        contentDescription = buildString {
          append(row.name)
          if (row.unread > 0) append(", ${row.unread} new")
          append(", ${row.preview}, ${row.time}, key $number")
        }
      }
      .tap(onClick = onClick)
      .padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Box(Modifier.size(82.dp, 78.dp)) {
      LocalAvatar.current.Render(row.avatarId, row.name, 78.dp)
      Box(
        Modifier.align(Alignment.BottomEnd).offset(2.dp, 4.dp).clip(RoundedCornerShape(14.dp)).background(if (highlighted) c.key else c.card).padding(3.dp)
      ) { KeyBadge("$number") }
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(row.name, Modifier.weight(1f), style = if (row.unread > 0) SideType.rowStrong else SideType.row, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(row.time, style = SideType.small, color = c.textMuted, maxLines = 1)
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(row.preview, Modifier.weight(1f), style = SideType.preview, color = if (row.unread > 0) c.text else c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (row.unread > 0) {
          Box(Modifier.defaultMinSize(36.dp, 36.dp).clip(CircleShape).background(c.accent).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(if (row.unread > 99) "99+" else "${row.unread}", style = SideType.badge, color = Color.White)
          }
        }
      }
    }
  }
}

/** [messages] are newest first. [selectedId] is kept by the caller so it survives leaving the screen. */
@Composable
fun ConversationScreen(
  name: String,
  avatarId: Any,
  messages: List<ChatMessage>?,
  selectedId: Long?,
  onSelect: (Long) -> Unit,
  onBack: () -> Unit,
  onAttach: () -> Unit,
  onWrite: () -> Unit,
  onOptions: (ChatMessage) -> Unit,
  onNearOldest: () -> Unit,
  offline: Boolean = false,
  canWrite: Boolean = true,
  blockedText: String? = null
) {
  val c = LocalSideColors.current
  val list = messages.orEmpty()
  val state = rememberLazyListState()
  val index = list.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }
  val selected = list.getOrNull(index)
  var followed by remember { mutableStateOf<Long?>(null) }
  var newBelow by remember { mutableStateOf(false) }

  // Follow new messages only when the newest one was selected. Otherwise say so and stay put.
  LaunchedEffect(list.firstOrNull()?.id) {
    val newest = list.firstOrNull() ?: return@LaunchedEffect
    val previous = followed
    followed = newest.id
    if (selectedId == null || selectedId == previous || newest.mine) {
      onSelect(newest.id)
      newBelow = false
    } else if (previous != null) {
      newBelow = true
    }
  }
  LaunchedEffect(index, list.size, list.firstOrNull()?.id) {
    if (list.isNotEmpty() && index == 0) {
      // The list holds on to what it was showing, so a new message would otherwise land out of sight below.
      state.scrollToItem(0)
    } else if (list.isNotEmpty()) {
      val shown = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
      val whole = shown != null && shown.offset >= 0 && shown.offset + shown.size <= state.layoutInfo.viewportEndOffset
      if (!whole) state.scrollToItem(index)
    }
    if (index == 0) newBelow = false
    if (index >= list.size - 10) onNearOldest()
  }

  fun move(by: Int) { list.getOrNull(index + by)?.let { onSelect(it.id) } }

  OnKey { key ->
    when (key) {
      SideKey.STAR -> { onBack(); true }
      SideKey.K5 -> { if (canWrite) onWrite(); true }
      SideKey.K0 -> { if (canWrite) onAttach(); true }
      SideKey.K7, SideKey.UP -> { move(1); true }
      SideKey.K9, SideKey.DOWN -> { move(-1); true }
      SideKey.POUND, SideKey.SELECT -> { selected?.let(onOptions); true }
      else -> false
    }
  }

  Screen {
    Header(name, onBack, avatarId to name)
    if (offline) OfflineLine()
    Box(Modifier.weight(1f).fillMaxWidth()) {
      if (messages != null && list.isEmpty()) {
        Text("No messages yet. Press 5 to write one.", Modifier.padding(24.dp, 12.dp), style = SideType.setup, color = c.textMuted)
      }
      LazyColumn(Modifier.fillMaxSize(), state, reverseLayout = true) {
        itemsIndexed(list, key = { _, m -> m.id }) { i, m ->
          val older = list.getOrNull(i + 1)
          Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            if (older == null || older.day != m.day) {
              Text(m.day, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp), style = SideType.small, color = c.textMuted)
            }
            MessageView(m, i == index, showAuthor = m.author != null && (older?.author != m.author || older?.isEvent == true)) {
              if (i == index) onOptions(m) else onSelect(m.id)
            }
          }
        }
      }
      if (newBelow) {
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).clip(CircleShape).background(c.accent).tap { list.firstOrNull()?.let { onSelect(it.id) } }.padding(22.dp, 10.dp)) {
          Text("New message", style = SideType.badge, color = Color.White)
        }
      }
    }
    if (canWrite) {
      BottomBar {
        PillButton("Attach", onAttach, key = "0", icon = SideIcon.Plus, showLabel = false)
        PillButton("Message", onWrite, Modifier.weight(1f), key = "5", main = true)
        PillButton("More", { selected?.let(onOptions) }, key = "#", icon = SideIcon.Dots, showLabel = false)
      }
    } else {
      Text(blockedText.orEmpty(), Modifier.padding(24.dp, 16.dp), style = SideType.preview, color = c.textMuted)
    }
  }
}

@Composable
internal fun MessageView(m: ChatMessage, isSelected: Boolean, showAuthor: Boolean = false, onClick: () -> Unit) {
  val c = LocalSideColors.current
  if (m.isEvent) {
    Text(
      m.text,
      Modifier.fillMaxWidth().outline(isSelected, c.outline, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 4.dp).tap(onClick = onClick),
      style = SideType.small.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
      color = c.textMuted
    )
    return
  }
  val shape = if (m.mine) RoundedCornerShape(26.dp, 26.dp, 8.dp, 26.dp) else RoundedCornerShape(26.dp, 26.dp, 26.dp, 8.dp)
  val ring = if (m.mine) RoundedCornerShape(32.dp, 32.dp, 14.dp, 32.dp) else RoundedCornerShape(32.dp, 32.dp, 32.dp, 14.dp)
  val fg = if (m.mine) Color.White else c.text
  Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
    if (showAuthor) Text(m.author!!, Modifier.padding(start = 24.dp, top = 4.dp), style = SideType.badge, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Column(
      Modifier
        .outline(isSelected, c.outline, ring)
        .widthIn(max = 420.dp)
        .clip(shape)
        .background(if (m.mine) c.sent else c.card)
        .semantics(mergeDescendants = true) { selected = isSelected; role = Role.Button }
        .tap(onClick = onClick)
    ) {
      if (m.quote != null) {
        Text(
          m.quote,
          Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp).clip(RoundedCornerShape(18.dp)).background(if (m.mine) Color.White.copy(alpha = 0.16f) else c.key).padding(12.dp, 6.dp),
          style = SideType.small, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
      }
      if (m.photo != null) {
        LocalPhoto.current.Render(m.photo, Modifier.size(250.dp).semantics { contentDescription = "Photo" })
      }
      if (m.voice != null) {
        Row(Modifier.padding(18.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
          SideIconImage(SideIcon.Mic, fg, size = 34.dp)
          Text(m.voice, style = SideType.message, color = fg)
        }
      }
      if (m.text.isNotEmpty()) Text(m.text, Modifier.padding(18.dp, 10.dp), style = SideType.message, color = fg)
    }
    if (m.reactions.isNotEmpty()) {
      Text(m.reactions, Modifier.padding(horizontal = 14.dp).clip(CircleShape).background(c.key).padding(12.dp, 3.dp), style = SideType.preview, color = c.text)
    }
    if (isSelected || m.status == SendStatus.Failed) {
      val status = m.status.label
      Text(
        if (status.isEmpty()) m.time else "${m.time}, ${status.lowercase()}",
        Modifier.padding(horizontal = 14.dp),
        style = SideType.small,
        color = if (m.status == SendStatus.Failed) c.danger else c.textMuted
      )
    }
  }
}

@Composable
fun WriteScreen(
  name: String,
  avatarId: Any,
  context: String?,
  isReply: Boolean,
  value: TextFieldValue,
  onValue: (TextFieldValue) -> Unit,
  onSend: () -> Unit,
  onClose: () -> Unit,
  photo: Any? = null
) {
  val c = LocalSideColors.current
  val focus = remember { FocusRequester() }
  val sendable = value.text.isNotBlank() || photo != null
  LaunchedEffect(Unit) { focus.requestFocus() }
  OnKey(textInput = true) { if (it == SideKey.SELECT && sendable) { onSend(); true } else it == SideKey.SELECT }
  Screen {
    Header(name, avatar = avatarId to name) {
      Box(Modifier.size(68.dp).semantics { contentDescription = "Close" }.tap(onClick = onClose), contentAlignment = Alignment.Center) {
        Box(Modifier.size(66.dp, 52.dp).clip(CircleShape).background(c.card), contentAlignment = Alignment.Center) { SideIconImage(SideIcon.Close, c.text, size = 34.dp) }
      }
    }
    BoxWithConstraints(Modifier.weight(1f)) {
      // With an on-screen keyboard open there is only room for the text itself.
      val roomy = maxHeight > 280.dp
      Column(Modifier.fillMaxSize()) {
        if (roomy && photo != null) {
          LocalPhoto.current.Render(photo, Modifier.padding(horizontal = 14.dp).size(120.dp).clip(RoundedCornerShape(20.dp)))
        } else if (roomy && context != null) {
          Column(Modifier.padding(horizontal = 14.dp)) {
            if (isReply) Text("Replying to", Modifier.padding(start = 18.dp), style = SideType.small, color = c.textMuted)
            Text(
              context,
              Modifier.clip(RoundedCornerShape(26.dp, 26.dp, 26.dp, 8.dp)).background(c.card).padding(18.dp, 10.dp),
              style = SideType.message, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
          }
        }
        Row(
          Modifier.weight(1f).fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(28.dp)).background(c.card).padding(start = 20.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.Bottom
        ) {
          BasicTextField(
            value, { if (enterTyped(value.text, it)) { if (sendable) onSend() } else onValue(it) },
            Modifier.weight(1f).fillMaxSize().focusRequester(focus).semantics { contentDescription = "Message" },
            textStyle = SideType.writing.copy(color = c.text),
            cursorBrush = SolidColor(c.outline),
            decorationBox = { inner ->
              if (value.text.isEmpty()) Text(if (photo != null) "Caption" else "Message", style = SideType.writing, color = c.textMuted)
              inner()
            }
          )
          Box(
            Modifier.size(76.dp).clip(CircleShape).background(if (sendable) c.accent else c.key).semantics { contentDescription = "Send" }.tap { if (sendable) onSend() },
            contentAlignment = Alignment.Center
          ) { SideIconImage(SideIcon.Up, if (sendable) Color.White else c.textMuted, size = 42.dp) }
        }
      }
    }
  }
}

@Composable
fun MessageOptionsScreen(message: ChatMessage, items: List<MenuItem>, onBack: () -> Unit) {
  MenuKeys(items, onBack)
  Screen {
    Header("This message", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
      val c = LocalSideColors.current
      val preview = message.text.ifEmpty { message.voice?.let { "Voice note, $it" } ?: if (message.photo != null) "Photo" else "" }
      Text(
        preview,
        Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(26.dp)).background(if (message.mine) c.sent else c.card).padding(18.dp, 10.dp),
        style = SideType.message, color = if (message.mine) Color.White else c.text, maxLines = 2, overflow = TextOverflow.Ellipsis
      )
      MenuList(items)
    }
  }
}

/** Signal's six quick reactions, in key order. */
val QuickReactions = listOf("❤️" to "Love", "👍" to "Yes", "👎" to "No", "😂" to "Funny", "😮" to "Wow", "😢" to "Sad")

@Composable
fun ReactScreen(current: String?, onPick: (String) -> Unit, onBack: () -> Unit) {
  val c = LocalSideColors.current
  OnKey { key ->
    val d = key.digit
    when {
      key == SideKey.STAR -> { onBack(); true }
      d != null && d in 1..6 -> { onPick(QuickReactions[d - 1].first); true }
      else -> false
    }
  }
  Screen {
    Header("React", onBack)
    Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      QuickReactions.chunked(3).forEachIndexed { r, line ->
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          line.forEachIndexed { i, (emoji, label) ->
            Column(
              Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(28.dp)).background(if (emoji == current) c.key else c.card)
                .semantics(mergeDescendants = true) { contentDescription = "$label, key ${r * 3 + i + 1}" }.tap { onPick(emoji) },
              verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
              horizontalAlignment = Alignment.CenterHorizontally
            ) {
              Text(emoji, fontSize = 72.sp, lineHeight = 84.sp)
              KeyBadge("${r * 3 + i + 1}")
            }
          }
        }
      }
    }
  }
}

data class FoundPerson(val key: Any, val avatarId: Any, val name: String, val detail: String, val match: IntRange)

/** Finds where the pressed [keys] match the start of a word in [name]. Each key is given as all it can stand for. */
fun keyMatch(name: String, keys: List<String>): IntRange? {
  if (keys.isEmpty()) return null
  val plain = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFC)
  fun fold(ch: Char) = java.text.Normalizer.normalize(ch.toString(), java.text.Normalizer.Form.NFD).first().lowercaseChar()
  val starts = plain.indices.filter { it == 0 || !plain[it - 1].isLetterOrDigit() }
  for (s in starts) {
    if (s + keys.size > plain.length) continue
    if (keys.indices.all { i -> fold(plain[s + i]) in keys[i] }) return s until s + keys.size
  }
  return null
}

@Composable
fun FindScreen(
  typed: List<String>,
  onTyped: (List<String>) -> Unit,
  results: List<FoundPerson>,
  onOpen: (FoundPerson) -> Unit,
  onBack: () -> Unit
) {
  val c = LocalSideColors.current
  var highlight by rememberSaveable(typed) { mutableIntStateOf(0) }
  val best = results.getOrNull(highlight)
  // Star is Back while nothing is typed and Erase after that. Only the button it works for shows it.
  fun erase() = onTyped(typed.dropLast(1))
  OnKey(letters = { onTyped(typed + it); true }) { key ->
    val d = key.digit
    when {
      d != null -> { if (d >= 2) onTyped(typed + lettersFor(d)); true }
      key == SideKey.STAR -> { if (typed.isEmpty()) onBack() else erase(); true }
      key == SideKey.ERASE -> { if (typed.isNotEmpty()) erase(); true }
      key == SideKey.POUND || key == SideKey.SELECT -> { best?.let(onOpen); true }
      key == SideKey.DOWN -> { if (highlight < results.lastIndex) highlight++; true }
      key == SideKey.UP -> { if (highlight > 0) highlight--; true }
      else -> false
    }
  }
  Screen {
    Header("Find", onBack, backKey = typed.isEmpty())
    Row(
      Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp).fillMaxWidth().height(68.dp).clip(CircleShape).background(c.card).padding(start = 20.dp, end = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
      SideIconImage(SideIcon.Search, c.text, size = 34.dp)
      typed.takeLast(4).forEach { KeyBadge(it.filter(Char::isLetter)) }
      if (typed.isEmpty()) Text("Type a name", style = SideType.preview, color = c.textMuted, maxLines = 1)
      else {
        Spacer(Modifier.weight(1f))
        Row(
          Modifier.height(68.dp).clearAndSetSemantics {
            contentDescription = "Erase, key star"
            role = Role.Button
            onClick { erase(); true }
          }.tap(onClick = ::erase).padding(horizontal = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
        ) {
          SideIconImage(SideIcon.Erase, c.text, size = 34.dp)
          KeyBadge("*")
        }
      }
    }
    Box(Modifier.weight(1f)) {
      if (typed.isNotEmpty() && results.isEmpty()) {
        Text("No one matches. Press * to erase a letter.", Modifier.padding(24.dp, 0.dp), style = SideType.setup, color = c.textMuted)
      } else if (results.isNotEmpty()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
          BoxedList {
            results.forEachIndexed { i, p ->
              if (i > 0) RowDivider()
              Row(
                Modifier.fillMaxWidth().heightIn(min = 96.dp).background(if (i == highlight) c.key else c.card).semantics(mergeDescendants = true) { selected = i == highlight }.tap { onOpen(p) }.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
              ) {
                LocalAvatar.current.Render(p.avatarId, p.name, 68.dp)
                Column {
                  // In light mode the outline colour is too faint on the highlighted row.
                  val matchColor = if (i == highlight && !c.isDark) c.text else c.outline
                  Text(
                    buildAnnotatedString {
                      append(p.name)
                      if (!p.match.isEmpty()) addStyle(SpanStyle(color = matchColor, fontWeight = FontWeight(600)), p.match.first, p.match.last + 1)
                    },
                    style = SideType.message, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis
                  )
                  Text(p.detail, style = SideType.small, color = if (i == highlight) c.text else c.textMuted, maxLines = 1)
                }
              }
            }
          }
        }
      }
    }
    if (best != null) {
      BottomBar { PillButton("Open ${best.name.substringBefore(' ')}", { onOpen(best) }, Modifier.weight(1f), key = "#", main = true) }
    } else {
      Spacer(Modifier.height(12.dp))
    }
  }
}
