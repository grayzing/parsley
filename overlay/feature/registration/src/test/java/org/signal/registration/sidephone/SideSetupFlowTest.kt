package org.signal.registration.sidephone

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.signal.core.models.AccountEntropyPool
import org.signal.core.models.MasterKey
import org.signal.core.ui.compose.theme.SignalTheme
import org.signal.core.util.logging.Log
import org.signal.libsignal.net.RequestResult
import org.signal.registration.RegistrationDependencies
import org.signal.registration.RegistrationNavHost
import org.signal.registration.RegistrationPermissions
import org.signal.registration.RegistrationRepository
import org.signal.registration.RegistrationViewModel
import org.signal.registration.RestoreDecision
import org.signal.registration.fakes.FakeNetworkController
import org.signal.registration.fakes.FakeStorageController
import org.signal.registration.NetworkController.MasterKeyResponse
import org.signal.network.api.RegistrationApiV2.RegisterAccountError
import org.signal.network.api.RegistrationApiV2.SvrCredentials
import org.signal.registration.NetworkController.RestoreMasterKeyError
import org.signal.registration.screens.util.MockMultiplePermissionsState
import java.time.Duration

/** Goes through setup with the keypad only, using Molly's real setup logic and a pretend Signal server. */
@OptIn(ExperimentalPermissionsApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [31], qualifiers = "w480dp-h640dp-mdpi")
class SideSetupFlowTest {
  @get:Rule val rule = createComposeRule()
  @get:Rule val coreUi = org.signal.core.ui.CoreUiDependenciesRule(ApplicationProvider.getApplicationContext())

  private val network = FakeNetworkController()
  private val storage = FakeStorageController()
  private val app: Application get() = ApplicationProvider.getApplicationContext()
  private var complete = false
  private val code = FakeNetworkController.DEFAULT_VERIFICATION_CODE

  @Before fun setup() {
    Log.initialize(org.signal.registration.fakes.SystemOutLogger())
    Shadows.shadowOf(app).grantPermissions(*RegistrationPermissions.getRequiredPermissions(app).toTypedArray())
    RegistrationDependencies.provide(
      RegistrationDependencies(
        networkController = network,
        storageController = storage,
        isLinkAndSyncAvailable = false,
        isPhoneNumberlessRegistrationAvailable = false,
        isGooglePlayBillingAvailable = false,
        webAuthnRelyingPartyId = "login.signal.org",
        sensitiveLogger = null,
        debugLogCallback = null,
        networkEnableCallback = {},
        proxyConfigCallback = null,
        contactSupportController = null
      )
    )
  }

  private fun launch() {
    val vm = RegistrationViewModel(RegistrationRepository(app, network, storage, isLinkAndSyncAvailable = false, signalLoginPurchaseApi = org.signal.core.util.billing.OneTimePurchaseApi.Empty), SavedStateHandle())
    val folder = Uri.parse("content://test/backups")
    rule.setContent {
      val owner = remember {
        object : ActivityResultRegistryOwner {
          override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
              dispatchResult(requestCode, folder)
            }
          }
        }
      }
      SignalTheme {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
          RegistrationNavHost(registrationViewModel = vm, permissionsState = MockMultiplePermissionsState(allPermissionsGranted = true, permissions = emptyList()), onRegistrationComplete = { complete = true })
        }
      }
    }
  }

  private fun waitFor(what: String, done: () -> Boolean) {
    val end = System.currentTimeMillis() + 8_000
    while (true) {
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
      rule.waitForIdle()
      if (done()) return
      if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $what")
      Thread.sleep(10)
    }
  }

  private fun see(text: String) = waitFor("'$text'") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

  private fun press(keys: String) {
    keys.forEach { ch ->
      val key = when (ch) { '*' -> KeyEvent.KEYCODE_STAR; '#' -> KeyEvent.KEYCODE_POUND; else -> KeyEvent.KEYCODE_0 + (ch - '0') }
      rule.runOnUiThread {
        SetupKeys.router.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, key))
        SetupKeys.router.dispatch(KeyEvent(KeyEvent.ACTION_UP, key))
      }
      rule.waitForIdle()
    }
  }

  private fun number() {
    see("Your number")
    press("*".repeat(3).takeIf { rule.onAllNodesWithText("+1").fetchSemanticsNodes().isNotEmpty() }?.take(1).orEmpty())
    press("15550123456#")
    see("Is this right?")
    press("#")
  }

  private fun newPin() {
    see("Make a PIN"); press("9182#")
    see("Enter it again"); press("9182#")
  }

  private fun toBackup() {
    see("Welcome"); press("1")
    see("Where are your chats now?"); press("1")
    number()
    see("Find your backup"); press("#")
    see("Your backup"); press("#")
    see("Nothing pasted yet")
  }

  private fun copy(text: String) = app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))

  @Test fun `start fresh`() {
    launch()
    see("Welcome"); press("2")
    number()
    see("Enter the code"); press(code)
    newPin()
    waitFor("setup to finish") { complete }
    assertEquals("+15550123456", storage.committedData?.accountData?.e164)
    assertEquals("9182", storage.committedData?.pin)
  }

  @Test fun `bring chats from a backup on the phone`() {
    val key = AccountEntropyPool.generate()
    launch()
    toBackup()
    press("5"); see("Nothing to paste")
    copy(key.value); press("5")
    see("Key entered"); press("#")
    newPin()
    waitFor("setup to finish") { complete }
    assertEquals(key.value, storage.committedData?.accountEntropyPool)
    assertEquals(RestoreDecision.COMPLETED, storage.restoreDecision)
    assertEquals(key.deriveMasterKey().deriveRegistrationRecoveryPassword(), network.lastRegisterAccountRequest?.recoveryPassword)
  }

  @Test fun `a key that does not open the backup never reaches Signal`() {
    storage.onVerifyLocalBackupKey = { _, _ -> false }
    launch()
    toBackup()
    copy(AccountEntropyPool.generate().value); press("5")
    see("Key entered"); press("#")
    see("That key does not open this backup")
    assertNull(network.lastRegisterAccountRequest)
  }

  @Test fun `a backup from another number asks, checks by text, then brings the chats`() {
    val key = AccountEntropyPool.generate()
    network.onRegisterAccount = { r ->
      if (r.recoveryPassword != null) RequestResult.NonSuccess(RegisterAccountError.RegistrationRecoveryPasswordIncorrect("no"))
      else RequestResult.Success(network.registerAccountResponse(r.e164))
    }
    launch()
    toBackup()
    copy(key.value); press("5"); see("Key entered"); press("#")
    see("Different number"); press("#")
    see("Enter the code"); press(code)
    see("Find your backup"); press("#")
    see("Your backup"); press("#")
    newPin()
    waitFor("setup to finish") { complete }
    assertEquals(key.value, storage.committedData?.accountEntropyPool)
    assertEquals(RestoreDecision.COMPLETED, storage.restoreDecision)
  }

  @Test fun `a wrong PIN can be corrected`() {
    network.onRegisterAccount = { r -> RequestResult.Success(network.registerAccountResponse(r.e164, storageCapable = true)) }
    network.onGetSvrCredentials = { RequestResult.Success(SvrCredentials(username = "u", password = "p")) }
    network.onRestoreMasterKeyFromSvr = { r ->
      if (r.pin == "9182") RequestResult.Success(MasterKeyResponse(MasterKey(ByteArray(32) { it.toByte() }))) else RequestResult.NonSuccess(RestoreMasterKeyError.WrongPin(triesRemaining = 3))
    }
    launch()
    see("Welcome"); press("2")
    number()
    see("Enter the code"); press(code)
    see("Your Signal PIN"); press("1111#")
    see("3 tries left"); press("9182#")
    waitFor("setup to finish") { complete }
    assertNotNull(storage.committedData)
    assertTrue(network.lastRestoreMasterKeyRequest?.pin == "9182")
  }
}
