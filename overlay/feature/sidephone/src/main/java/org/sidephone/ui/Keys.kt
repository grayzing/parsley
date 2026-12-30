package org.sidephone.ui

import android.view.KeyEvent
import kotlinx.coroutines.delay
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import android.view.WindowManager
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

enum class SideKey {
  K0, K1, K2, K3, K4, K5, K6, K7, K8, K9, STAR, POUND, UP, DOWN, LEFT, RIGHT, SELECT, ERASE;

  /** 0 to 9, or null. */
  val digit: Int? get() = if (ordinal <= 9) ordinal else null

  companion object {
    /**
     * The Compact QWERTY prints 1 to 9 in the same 3 x 3 block as the T9 pad, but each key sends its first letter
     * (seen on a real phone). So the letters on a key count as the digit printed above them. 0 is on Space, * on SYM
     * (sent as left Alt) and # on Shift. The one arrow key is sent as left Ctrl. O and P also count as 0, in case the keyboard app keeps Space for itself.
     */
    fun from(keyCode: Int): SideKey? = when (keyCode) {
      in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> entries[keyCode - KeyEvent.KEYCODE_0]
      in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> entries[keyCode - KeyEvent.KEYCODE_NUMPAD_0]
      KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_R -> K1
      KeyEvent.KEYCODE_T, KeyEvent.KEYCODE_Y -> K2
      KeyEvent.KEYCODE_U, KeyEvent.KEYCODE_I -> K3
      KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_F -> K4
      KeyEvent.KEYCODE_G, KeyEvent.KEYCODE_H -> K5
      KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K -> K6
      KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_V -> K7
      KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_N -> K8
      KeyEvent.KEYCODE_M -> K9
      KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_P -> K0
      KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_NUMPAD_MULTIPLY, KeyEvent.KEYCODE_SYM, KeyEvent.KEYCODE_PICTSYMBOLS, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> STAR
      KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CAPS_LOCK -> POUND
      KeyEvent.KEYCODE_DPAD_UP -> UP
      KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CTRL_LEFT -> DOWN
      KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
      KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> SELECT
      KeyEvent.KEYCODE_DEL -> ERASE
      else -> null
    }
  }
}

/** What a T9 key can stand for in Find: its digit, then its letters. */
fun lettersFor(digit: Int): String = arrayOf("0", "1", "2abc", "3def", "4ghi", "5jkl", "6mno", "7pqrs", "8tuv", "9wxyz")[digit]

private val QWERTY_KEYS = listOf("qw", "1er", "2ty", "3ui", "op", "as", "4df", "5gh", "6jk", "l", "zx", "7cv", "8bn", "9m")

/** The same for a Compact QWERTY key, or null if [keyCode] is not a letter. */
internal fun qwertyLetters(keyCode: Int): String? {
  if (keyCode !in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) return null
  val letter = 'a' + (keyCode - KeyEvent.KEYCODE_A)
  return QWERTY_KEYS.first { letter in it }
}

/**
 * Sends hardware keys to the screen on top. Screens register with [OnKey]. While a text field is
 * open every key except Enter belongs to the keyboard app.
 */
class KeyRouter {
  internal class Entry(val textInput: Boolean, val letters: ((String) -> Boolean)? = null, val handle: (SideKey) -> Boolean)

  private val stack = mutableListOf<Entry>()
  private val consumed = mutableSetOf<Int>()

  /** Receives every raw event first. Used by the keypad test. */
  var rawListener: ((KeyEvent) -> Unit)? = null
    set(value) { field = value; update() }

  enum class Use { Keys, Typing, None }

  /** What the screen on top wants from the keypad. None when a screen that is not ours is showing. */
  var use by mutableStateOf(Use.None)
    private set

  private fun update() {
    val top = stack.lastOrNull()
    use = when {
      rawListener != null -> Use.Keys
      top == null -> Use.None
      top.textInput -> Use.Typing
      else -> Use.Keys
    }
  }

  internal fun add(entry: Entry) { stack += entry; update() }
  internal fun remove(entry: Entry) { stack -= entry; update() }

  fun dispatch(event: KeyEvent): Boolean {
    val raw = rawListener
    if (raw != null && event.keyCode != KeyEvent.KEYCODE_BACK) {
      raw(event)
      return true
    }
    if (event.action == KeyEvent.ACTION_UP) return consumed.remove(event.keyCode)
    if (event.action != KeyEvent.ACTION_DOWN) return false

    val top = stack.lastOrNull() ?: return false
    val typed = qwertyLetters(event.keyCode)
    if (typed != null && top.letters != null && !top.textInput) {
      if (event.repeatCount == 0 && top.letters.invoke(typed)) consumed += event.keyCode
      return true
    }
    val key = SideKey.from(event.keyCode) ?: return false
    if (top.textInput && key != SideKey.SELECT) return false
    // Only movement and erasing repeat while a key is held. A held key must never send twice.
    val repeats = key in REPEATING
    if (event.repeatCount > 0 && !repeats) return event.keyCode in consumed
    // Where a screen has no use of its own for them, Enter does what # does and Backspace does what * does.
    val handled = top.handle(key) || (!top.textInput && event.repeatCount == 0 && when (key) {
      SideKey.SELECT -> top.handle(SideKey.POUND)
      SideKey.ERASE -> top.handle(SideKey.STAR)
      else -> false
    })
    if (handled) consumed += event.keyCode
    return handled
  }

  private companion object {
    val REPEATING = setOf(SideKey.K7, SideKey.K9, SideKey.UP, SideKey.DOWN, SideKey.ERASE)
  }
}

val LocalKeyRouter = staticCompositionLocalOf { KeyRouter() }

@Composable
fun OnKey(textInput: Boolean = false, letters: ((String) -> Boolean)? = null, handle: (SideKey) -> Boolean) {
  val router = LocalKeyRouter.current
  val current by rememberUpdatedState(handle)
  val currentLetters by rememberUpdatedState(letters)
  DisposableEffect(router, textInput) {
    val entry = KeyRouter.Entry(textInput, if (letters != null) { { currentLetters?.invoke(it) == true } } else null) { current(it) }
    router.add(entry)
    onDispose { router.remove(entry) }
  }
}

/**
 * Lets the keypad reach [router] directly. The Sidephone's keyboard app sees every key first and keeps SYM, Shift,
 * Enter and Erase for itself, even when nothing is being written. So it is only let in while a text field is open.
 */
@Composable
fun KeypadAccess(router: KeyRouter, window: Window) {
  LaunchedEffect(router.use, window) {
    val keyboard = WindowCompat.getInsetsController(window, window.decorView)
    val flag = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
    if (router.use == KeyRouter.Use.Keys) {
      if (ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
        keyboard.hide(WindowInsetsCompat.Type.ime())
        delay(50)
      }
      window.addFlags(flag)
    } else {
      window.clearFlags(flag)
      if (router.use == KeyRouter.Use.Typing) {
        // The text field may have asked for the keyboard before the window allowed it.
        delay(200)
        keyboard.show(WindowInsetsCompat.Type.ime())
      }
    }
  }
}

/** True if the only change from [old] is a line break at the cursor. Some keyboard apps send Enter this way. */
internal fun enterTyped(old: String, new: TextFieldValue): Boolean {
  val i = new.selection.start - 1
  return new.text.length == old.length + 1 && i in new.text.indices && new.text[i] == '\n' && new.text.removeRange(i, i + 1) == old
}
