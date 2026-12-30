package org.sidephone.ui

import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE)
class KeysTest {
  private fun down(code: Int, repeat: Int = 0) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, repeat)
  private fun up(code: Int) = KeyEvent(KeyEvent.ACTION_UP, code)

  @Test fun `names match by key`() {
    assertEquals(0..1, keyMatch("Maya Torres", listOf(6, 2).map(::lettersFor)))
    assertEquals(0..1, keyMatch("Nadia Rahman", listOf(6, 2).map(::lettersFor)))
    assertEquals(5..7, keyMatch("Maya Torres", listOf(8, 6, 7).map(::lettersFor)))
    assertNull(keyMatch("Maya Torres", listOf(9).map(::lettersFor)))
    assertEquals(0..2, keyMatch("Zoé Ñandú", listOf(9, 6, 3).map(::lettersFor)))
  }

  @Test fun `both keypads give the same shortcuts`() {
    assertEquals(SideKey.K5, SideKey.from(KeyEvent.KEYCODE_5))
    assertEquals(SideKey.K5, SideKey.from(KeyEvent.KEYCODE_G))
    assertEquals(SideKey.STAR, SideKey.from(KeyEvent.KEYCODE_STAR))
    assertNull(SideKey.from(KeyEvent.KEYCODE_CALL))
    assertNull(SideKey.from(KeyEvent.KEYCODE_BACK))
  }

  @Test fun `a held key acts once`() {
    val router = KeyRouter()
    var sends = 0
    router.add(KeyRouter.Entry(false) { if (it == SideKey.K5) { sends++; true } else false })
    assertTrue(router.dispatch(down(KeyEvent.KEYCODE_5)))
    repeat(5) { assertTrue(router.dispatch(down(KeyEvent.KEYCODE_5, it + 1))) }
    assertTrue(router.dispatch(up(KeyEvent.KEYCODE_5)))
    assertEquals(1, sends)
  }

  @Test fun `text fields keep their keys`() {
    val router = KeyRouter()
    var got: SideKey? = null
    router.add(KeyRouter.Entry(true) { got = it; true })
    listOf(KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_G).forEach {
      assertFalse(router.dispatch(down(it)))
    }
    assertNull(got)
    assertTrue(router.dispatch(down(KeyEvent.KEYCODE_ENTER)))
    assertEquals(SideKey.SELECT, got)
  }

  @Test fun `only the top screen hears keys`() {
    val router = KeyRouter()
    var below = 0
    router.add(KeyRouter.Entry(false) { below++; true })
    val top = KeyRouter.Entry(false) { false }
    router.add(top)
    assertFalse(router.dispatch(down(KeyEvent.KEYCODE_5)))
    assertEquals(0, below)
    router.remove(top)
    assertTrue(router.dispatch(down(KeyEvent.KEYCODE_5)))
    assertEquals(1, below)
  }

  @Test fun `qwerty finds names by the letters on its own keys`() {
    fun keys(vararg codes: Int) = codes.map { qwertyLetters(it)!! }
    assertEquals(0..2, keyMatch("Maya Torres", keys(KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_T)))
    assertEquals(0..1, keyMatch("Will", keys(KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_U)))
    assertNull(keyMatch("Will", keys(KeyEvent.KEYCODE_M)))
  }

  /** The codes the owner's Compact QWERTY sent on 2026-12-30, in the order of the printed 1 to 9. */
  @Test fun `qwerty number keys`() {
    assertEquals((1..9).toList(), listOf(33, 48, 49, 32, 35, 38, 31, 30, 41).map { SideKey.from(it)!!.digit })
    assertEquals(SideKey.K0, SideKey.from(KeyEvent.KEYCODE_SPACE))
    assertEquals(SideKey.POUND, SideKey.from(KeyEvent.KEYCODE_SHIFT_LEFT))
    assertEquals(SideKey.STAR, SideKey.from(KeyEvent.KEYCODE_SYM))
  }

  @Test fun `enter confirms and backspace goes back, once per press`() {
    val router = KeyRouter()
    val got = mutableListOf<SideKey>()
    router.add(KeyRouter.Entry(false) { if (it == SideKey.STAR || it == SideKey.POUND) { got += it; true } else false })
    router.dispatch(down(KeyEvent.KEYCODE_ENTER))
    router.dispatch(up(KeyEvent.KEYCODE_ENTER))
    router.dispatch(down(KeyEvent.KEYCODE_DEL))
    repeat(4) { router.dispatch(down(KeyEvent.KEYCODE_DEL, it + 1)) }
    assertEquals(listOf(SideKey.POUND, SideKey.STAR), got)
  }

  @Test fun `the keyboard app only gets the keys while writing`() {
    val router = KeyRouter()
    assertEquals(KeyRouter.Use.None, router.use)
    val list = KeyRouter.Entry(false) { true }
    val writing = KeyRouter.Entry(true) { false }
    router.add(list)
    assertEquals(KeyRouter.Use.Keys, router.use)
    router.add(writing)
    assertEquals(KeyRouter.Use.Typing, router.use)
    router.rawListener = {}
    assertEquals(KeyRouter.Use.Keys, router.use)
    router.rawListener = null
    router.remove(writing)
    router.remove(list)
    assertEquals(KeyRouter.Use.None, router.use)
  }

  @Test fun `special keys as the keypad sends them`() {
    val sent = listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_CTRL_LEFT)
    assertEquals(listOf(SideKey.STAR, SideKey.POUND, SideKey.SELECT, SideKey.ERASE, SideKey.DOWN), sent.map { SideKey.from(it) })
  }

  @Test fun `a single line break at the cursor is Enter, pasted text is not`() {
    assertTrue(enterTyped("Hi there", TextFieldValue("Hi there\n", TextRange(9))))
    assertTrue(enterTyped("Hi there", TextFieldValue("Hi\n there", TextRange(3))))
    assertFalse(enterTyped("Hi", TextFieldValue("Hi\nthere", TextRange(8))))
    assertFalse(enterTyped("Hi", TextFieldValue("Hi!", TextRange(3))))
  }
}
