package org.thoughtcrime.securesms.sidephone

import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import org.sidephone.ui.KeyRouter
import org.sidephone.ui.KeypadAccess
import org.sidephone.ui.LocalKeyRouter
import org.sidephone.ui.PassphraseChoiceScreen
import org.sidephone.ui.SideTheme

/** Shows our first screen in place of Molly's: whether to lock the message database with a passphrase. */
object PassphraseChoice {
  @JvmStatic
  fun show(activity: ComponentActivity, keys: KeyRouter, onAdd: Runnable, onSkip: Runnable) {
    activity.window.navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) activity.window.isNavigationBarContrastEnforced = false
    activity.setContent {
      KeypadAccess(keys, activity.window)
      SideTheme { CompositionLocalProvider(LocalKeyRouter provides keys) { PassphraseChoiceScreen(onAdd::run, onSkip::run) } }
    }
  }
}
