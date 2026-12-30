package org.sidephone.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws every screen at the Sidephone's size. The pictures are saved in build/screens to be looked at. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], qualifiers = "w480dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private val router = KeyRouter()
  private var dark by mutableStateOf(true)
  private var scale by mutableStateOf(1f)
  private var shown by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)

  private val rows = listOf(
    ChatRow(1, 1, "Maya Torres", "Are you still coming tonight?", "9:12", 2),
    ChatRow(2, 2, "Book club", "Jon: I finished it last night", "8:40", 0),
    ChatRow(3, 3, "Mum", "Voice note, 0:24", "Yesterday", 1),
    ChatRow(4, 4, "Nadia Rahman-Whitfield", "You: See you there", "Mon", 0),
    ChatRow(5, 5, "Jon", "Thanks", "Sun", 0)
  )
  // Newest first, as the app supplies them.
  private val chat = listOf(
    ChatMessage(1, false, "Dinner is at 7 at our place. Bring nothing but yourself.", "9:02", "Today"),
    ChatMessage(2, true, "Perfect, I will be there", "9:05", "Today", status = SendStatus.Read, reactions = "❤️"),
    ChatMessage(3, false, "Are you still coming tonight?", "9:12", "Today")
  ).reversed()

  private val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
    "chats" to { ChatsScreen("Chats", rows, 0, {}, {}, {}, {}) },
    "chats-empty" to { ChatsScreen("Chats", emptyList(), 0, {}, {}, {}, {}) },
    "chats-offline" to { ChatsScreen("Chats", rows, 1, {}, {}, {}, {}, offline = true) },
    "conversation" to { ConversationScreen("Maya Torres", 1, chat, null, {}, {}, {}, {}, {}, {}) },
    "conversation-failed" to { ConversationScreen("Maya Torres", 1, listOf(ChatMessage(4, true, "On my way", "9:20", "Today", status = SendStatus.Failed)) + chat, null, {}, {}, {}, {}, {}, {}, offline = true) },
    "conversation-photo" to { ConversationScreen("Book club", 2, listOf(ChatMessage(1, false, "Look at this", "9:00", "Today", author = "Jon", photo = "x"), ChatMessage(2, false, "", "9:01", "Today", author = "Nadia", voice = "Voice note, 0:24")), 1, {}, {}, {}, {}, {}, {}) },
    "write" to { WriteScreen("Maya Torres", 1, "Are you still coming tonight?", true, TextFieldValue("Yes, leaving at six"), {}, {}, {}) },
    "options" to { MessageOptionsScreen(chat[0], listOf("Reply" to SideIcon.Reply, "React" to SideIcon.Smile, "Copy" to SideIcon.Copy, "Delete" to SideIcon.Trash, "Full view" to SideIcon.Image).map { MenuItem(it.first, it.second, it.first == "Delete") {} }, {}) },
    "react" to { ReactScreen("❤️", {}, {}) },
    "find" to { FindScreen(listOf("6mno", "2abc"), {}, listOf(FoundPerson(1, 1, "Maya Torres", "Chat, 9:12", 0..1), FoundPerson(2, 2, "Nadia Rahman", "Contact", 0..1)), {}, {}) },
    "menu" to { MenuScreen("Settings", listOf(MenuItem("Keys", SideIcon.Keypad) {}, MenuItem("Keypad test", SideIcon.Keypad) {}, MenuItem("Stay connected", SideIcon.Retry, detail = "Get messages on time") {}, MenuItem("All settings", SideIcon.Settings) {}), {}) },
    "confirm" to { ConfirmScreen("Delete for everyone?", "Everyone in the chat will see that a message was deleted.", "Delete", {}, {}) },
    "camera" to { CameraScreen({}, true, null, {}, {}) },
    "review" to { ReviewScreen("x", true, {}, {}, {}) },
    "voice" to { VoiceScreen("Maya Torres", 1, 7, List(22) { (it % 7) / 7f }, false, {}, {}) },
    "keys" to { KeyMapScreen {} },
    "keypad-test" to { KeypadTestScreen {} },
    "setup-passphrase-choice" to { PassphraseChoiceScreen({}, {}) },
    "setup-welcome" to { WelcomeSetupScreen({}, {}, {}) },
    "setup-number" to { SetupScreen("Your number", "Start with the country code. If the Signal app on this phone uses the same number, it will be signed out.", listOf(SetupAction("Continue", SideKey.POUND, true) {}), {}, error = "That number is not complete. Start with the country code, such as 1 or 44.", onErase = {}, typed = true) { NumberCard("+1 555-010-0142", "+") } },
    "setup-number-empty" to { SetupScreen("Your number", "Start with the country code. If the Signal app on this phone uses the same number, it will be signed out.", listOf(SetupAction("Continue", SideKey.POUND, true) {}), {}, onErase = {}) { NumberCard("", "+") } },
    "setup-code" to { SetupScreen("Enter the code", "Sent to +1 555-010-0142. It moves on by itself after the last digit.", listOf(SetupAction("No code yet?", SideKey.POUND) {}), {}, onErase = {}, typed = true) { CodeBoxes("4071") } },
    "setup-backup" to { SetupScreen("Your backup", "This backup is more than a day old. Newer messages are not in it. To keep them, make a new backup in Signal first.", listOf(SetupAction("Other", SideKey.K0) {}, SetupAction("Use this", SideKey.POUND, true) {}), {}) { InfoCard("Yesterday, 8:55", "412 MB, from Signal") } },
    "setup-key" to { SetupScreen("Recovery key", "Paste the key you copied from Signal. It unlocks your backup.", listOf(SetupAction("Type it", SideKey.K0) {}, SetupAction("Paste", SideKey.K5, true) {}), {}) { InfoCard("Nothing pasted yet", "Press 5 to paste") } },
    "setup-passphrase" to { SetupScreen("Backup passphrase", "This backup opens with the 30 digits Signal showed when backups were turned on.", listOf(SetupAction("Paste", SideKey.POUND, true) {}), {}, onErase = {}, typed = true) { NumberCard("12345 67890 12345 67890 12345", "") } },
    "setup-type" to { SetupTextScreen("Recovery key", "12 of 64", "a1b2c3d4e5f6", {}, "Done", false, {}, {}) },
    "setup-import" to { ImportScreen(0.64f, {}) },
    "setup-pin" to { SetupScreen("Your Signal PIN", "This brings back your contacts, groups and settings.", listOf(SetupAction("Continue", SideKey.POUND, true) {}), onErase = {}, typed = true) { PinDots(4) } },
    "setup-done" to { SetupScreen("Your chats are here", "Photos and voice notes can take longer to appear. Open a few chats and check them. Keep your backup, and keep the Signal app, until you are sure nothing is missing.", listOf(SetupAction("Show my chats", SideKey.POUND, true) {}), {}) { InfoCard("38 chats", "12,406 messages") } }
  )

  private fun start() = rule.setContent {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, scale), LocalKeyRouter provides router) {
      SideTheme(dark) { shown?.let { androidx.compose.runtime.key(it.first) { it.second() } } }
    }
  }

  private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)

  private fun draw(folder: String) {
    val dir = File("build/screens/$folder").apply { mkdirs() }
    val problems = mutableListOf<String>()
    for (screen in screens) {
      rule.runOnUiThread { shown = screen }
      rule.waitForIdle()
      val image = rule.onRoot().captureToImage().asAndroidBitmap()
      File(dir, "${screen.first}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
      assertEquals(480, image.width)
      assertEquals(640, image.height)
      for (node in all(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode())) {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: continue
        val out = mutableListOf<TextLayoutResult>()
        action(out)
        out.forEach { r ->
          val size = r.layoutInput.style.fontSize.value
          if (size < 23f && r.layoutInput.text.isNotEmpty()) problems += "${screen.first}: '${r.layoutInput.text}' is $size"
        }
      }
    }
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }

  @Test fun `dark screens`() { start(); draw("dark") }
  @Test fun `light screens`() { dark = false; start(); draw("light") }
  @Test fun `large text`() { scale = 1.3f; start(); draw("large") }

  private fun press(code: Int) {
    rule.runOnUiThread {
      router.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, code))
      router.dispatch(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    rule.waitForIdle()
  }

  @Test fun `chats keys open rows, find and menu`() {
    val got = mutableListOf<String>()
    var page by mutableStateOf(0)
    shown = "k" to { ChatsScreen("Chats", rows, page, { page = it }, { got += it.name }, { got += "find" }, { got += "menu" }) }
    start()
    press(KeyEvent.KEYCODE_2); press(KeyEvent.KEYCODE_0); press(KeyEvent.KEYCODE_POUND)
    press(KeyEvent.KEYCODE_9); press(KeyEvent.KEYCODE_1)
    assertEquals(listOf("Book club", "find", "menu", "Jon"), got)
    press(KeyEvent.KEYCODE_7)
    assertEquals(0, page)
  }

  @Test fun `conversation keys select, write and open options`() {
    val got = mutableListOf<String>()
    var sel by mutableStateOf<Long?>(null)
    shown = "k" to { ConversationScreen("Maya", 1, chat, sel, { sel = it }, { got += "back" }, { got += "attach" }, { got += "write" }, { got += "options ${it.id}" }, {}) }
    start()
    press(KeyEvent.KEYCODE_POUND); press(KeyEvent.KEYCODE_7); press(KeyEvent.KEYCODE_POUND)
    press(KeyEvent.KEYCODE_5); press(KeyEvent.KEYCODE_0); press(KeyEvent.KEYCODE_STAR)
    assertEquals(listOf("options 3", "options 2", "write", "attach", "back"), got)
  }

  @Test fun `stopping an import asks first`() {
    var stopped = 0
    shown = "k" to { ImportScreen(0.5f) { stopped++ } }
    start()
    press(KeyEvent.KEYCODE_STAR)
    assertEquals(0, stopped)
    press(KeyEvent.KEYCODE_STAR)
    assertEquals(0, stopped)
    press(KeyEvent.KEYCODE_STAR); press(KeyEvent.KEYCODE_POUND)
    assertEquals(1, stopped)
  }

  @Test fun `star erases, then goes back, and holding Erase stays`() {
    val router = KeyRouter()
    var text by mutableStateOf("12")
    var left = 0
    rule.setContent {
      SideTheme { CompositionLocalProvider(LocalKeyRouter provides router) {
        SetupScreen("Your number", "", emptyList(), { left++ }, onErase = { text = text.dropLast(1) }, typed = text.isNotEmpty()) {}
      } }
    }
    fun down(code: Int, repeat: Int = 0) {
      rule.runOnUiThread { router.dispatch(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, repeat)) }
      rule.waitForIdle()
    }
    repeat(6) { down(KeyEvent.KEYCODE_DEL, it) }
    assertEquals("" to 0, text to left)
    text = "1"
    rule.waitForIdle()
    rule.onNodeWithContentDescription("Back").assertExists()
    down(KeyEvent.KEYCODE_STAR)
    assertEquals("" to 0, text to left)
    rule.onNodeWithContentDescription("Back, key star").assertExists()
    down(KeyEvent.KEYCODE_STAR)
    assertEquals(1, left)
  }

  @Test fun `a message just sent is in view`() {
    fun m(id: Long) = ChatMessage(id, true, "Message $id", "9:00", "Today")
    var list by mutableStateOf((30L downTo 1L).map(::m))
    var sel by mutableStateOf<Long?>(null)
    shown = "k" to { ConversationScreen("Maya", 1, list, sel, { sel = it }, {}, {}, {}, {}, {}) }
    start()
    for (id in 31L..33L) {
      list = (listOf(m(id)) + list).take(30)
      rule.waitForIdle()
      rule.onNodeWithText("Message $id").assertIsDisplayed()
      assertEquals(id, sel)
    }
  }
}
