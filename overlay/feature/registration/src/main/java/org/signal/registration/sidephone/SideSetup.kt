package org.signal.registration.sidephone

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.MultiplePermissionsState
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.delay
import org.sidephone.ui.CodeBoxes
import org.sidephone.ui.ConfirmScreen
import org.sidephone.ui.ImportScreen
import org.sidephone.ui.InfoCard
import org.sidephone.ui.KeyRouter
import org.sidephone.ui.KeypadTestScreen
import org.sidephone.ui.LocalKeyRouter
import org.sidephone.ui.MenuItem
import org.sidephone.ui.MenuScreen
import org.sidephone.ui.NumberCard
import org.sidephone.ui.PinDots
import org.sidephone.ui.SetupAction
import org.sidephone.ui.SetupScreen
import org.sidephone.ui.SetupTextScreen
import org.sidephone.ui.SideKey
import org.sidephone.ui.SideTheme
import org.sidephone.ui.WelcomeSetupScreen
import org.signal.registration.screens.aepentry.AepValidationError
import org.signal.registration.screens.aepentry.EnterAepEvents
import org.signal.registration.screens.aepentry.EnterAepState
import org.signal.registration.screens.aepentry.RegistrationError
import org.signal.registration.screens.localbackuprestore.LocalBackupInfo
import org.signal.registration.screens.localbackuprestore.LocalBackupRestoreEvents
import org.signal.registration.screens.localbackuprestore.LocalBackupRestoreState
import org.signal.registration.screens.localbackuprestore.LocalBackupRestoreState.RestorePhase
import org.signal.registration.screens.phonenumber.PhoneNumberEntryScreenEvents
import org.signal.registration.screens.phonenumber.PhoneNumberEntryState
import org.signal.registration.screens.pincreation.PinCreationScreenEvents
import org.signal.registration.screens.pincreation.PinCreationState
import org.signal.registration.screens.pinentry.PinEntryScreenEvents
import org.signal.registration.screens.pinentry.PinEntryState
import org.signal.registration.screens.restoreselection.ArchiveRestoreOption
import org.signal.registration.screens.restoreselection.ArchiveRestoreSelectionScreenEvents
import org.signal.registration.screens.restoreselection.ArchiveRestoreSelectionState
import org.signal.registration.screens.verificationcode.VerificationCodeScreenEvents
import org.signal.registration.screens.verificationcode.VerificationCodeState
import org.signal.registration.screens.welcome.WelcomeScreenEvents
import org.signal.registration.screens.welcome.WelcomeScreenState
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date

/*
 * Molly's registration steps, drawn for the Sidephone. Each function takes the state and events of the Molly screen it
 * replaces, so the logic behind the steps is unchanged.
 *
 * Codes, PINs and passphrases are kept in `remember` only. They must never reach saved state or logs.
 */

/** Keys pressed during setup. The registration activity sends them here. */
object SetupKeys {
  val router = KeyRouter()
}

@Composable
private fun Setup(content: @Composable () -> Unit) {
  SideTheme { CompositionLocalProvider(LocalKeyRouter provides SetupKeys.router, content = content) }
}

/** Something to tell the person, with one way on. Star, # and Back all close it. */
@Composable
private fun Notice(title: String, text: String, button: String = "OK", onDone: () -> Unit) {
  BackHandler(onBack = onDone)
  SetupScreen(title, text, listOf(SetupAction(button, SideKey.POUND, main = true, onClick = onDone)), onBack = onDone)
}

private const val OFFLINE = "Signal could not be reached. Check the connection and try again."
private const val UNKNOWN = "That did not work. Wait a moment and try again."

private fun tooMany(wait: kotlin.time.Duration?): String {
  val again = if (wait != null && wait.isPositive()) "Try again in ${words(wait)}." else "Try again later."
  return "Too many tries. $again"
}

private fun words(d: kotlin.time.Duration): String {
  fun n(count: Long, unit: String) = if (count == 1L) "1 $unit" else "$count ${unit}s"
  return when {
    d.inWholeSeconds < 60 -> n(d.inWholeSeconds.coerceAtLeast(1), "second")
    d.inWholeMinutes < 60 -> n(d.inWholeMinutes, "minute")
    d.inWholeHours < 48 -> n(d.inWholeHours, "hour")
    else -> n(d.inWholeDays, "day")
  }
}

private fun formatNumber(digits: String): String {
  val formatter = PhoneNumberUtil.getInstance().getAsYouTypeFormatter("ZZ")
  var shown = formatter.inputDigit('+')
  digits.forEach { shown = formatter.inputDigit(it) }
  return shown
}

private fun clipboardText(context: Context): String? {
  val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
  return if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() } else null
}

@Composable
fun SideWelcome(state: WelcomeScreenState, onEvent: (WelcomeScreenEvents) -> Unit) = Setup {
  var testing by rememberSaveable { mutableStateOf(false) }
  if (testing) {
    BackHandler { testing = false }
    KeypadTestScreen { testing = false }
  } else WelcomeSetupScreen(
    onTestKeys = { testing = true },
    onBringChats = { onEvent(WelcomeScreenEvents.DoesNotHaveOldPhone) },
    onStartFresh = { onEvent(WelcomeScreenEvents.Continue) },
    showBringChats = state.showRestoreOrTransfer
  )
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun SidePermissions(permissionsState: MultiplePermissionsState, onProceed: () -> Unit) = Setup {
  SetupScreen(
    title = "Contacts and phone",
    text = "The phone will ask about contacts, so you can see names, and about your phone number, so it can be filled in for you. You can say no to either.",
    actions = listOf(
      SetupAction("Not now", SideKey.K0, onClick = onProceed),
      SetupAction("Continue", SideKey.POUND, main = true) { if (permissionsState.allPermissionsGranted) onProceed() else permissionsState.launchMultiplePermissionRequest() }
    )
  )
}

@Composable
fun SideRestoreSelection(state: ArchiveRestoreSelectionState, onEvent: (ArchiveRestoreSelectionScreenEvents) -> Unit, onBack: () -> Unit) = Setup {
  val choose = { option: ArchiveRestoreOption -> if (!state.isSkipping) onEvent(ArchiveRestoreSelectionScreenEvents.RestoreOptionSelected(option)) }
  if (state.showSkipWarningDialog) {
    BackHandler { onEvent(ArchiveRestoreSelectionScreenEvents.DismissSkipWarning) }
    ConfirmScreen(
      "Start without chats?",
      "Your old chats will not be on this phone. You cannot bring them in later without setting up again.",
      "Start fresh",
      { onEvent(ArchiveRestoreSelectionScreenEvents.ConfirmSkip) },
      { onEvent(ArchiveRestoreSelectionScreenEvents.DismissSkipWarning) }
    )
  } else {
    val order = listOf(ArchiveRestoreOption.LocalBackup, ArchiveRestoreOption.SignalSecureBackup, ArchiveRestoreOption.DeviceTransfer, ArchiveRestoreOption.None)
    MenuScreen(
      "Your chats",
      order.filter { it in state.restoreOptions }.map { option ->
        when (option) {
          ArchiveRestoreOption.LocalBackup -> MenuItem("Backup on this phone") { choose(option) }
          ArchiveRestoreOption.SignalSecureBackup -> MenuItem("Signal's online backup") { choose(option) }
          ArchiveRestoreOption.DeviceTransfer -> MenuItem("Another phone") { choose(option) }
          ArchiveRestoreOption.None -> MenuItem("Start without chats") { choose(option) }
        }
      },
      onBack,
      note = if (state.isSkipping) "One moment" else "Where are your chats now?"
    )
  }
}

@Composable
fun SidePhoneNumber(state: PhoneNumberEntryState, onEvent: (PhoneNumberEntryScreenEvents) -> Unit, onBack: () -> Unit) = Setup {
  val context = LocalContext.current
  // The whole number, starting with the country code. There is no separate country list to scroll through.
  var digits by rememberSaveable { mutableStateOf("") }
  var edited by rememberSaveable { mutableStateOf(false) }
  var incomplete by remember { mutableStateOf(false) }

  LaunchedEffect(state.initialized) {
    if (state.initialized && !edited && state.nationalNumber.isEmpty() && state.preExistingRegistrationData == null) {
      deviceNumber(context)?.let { onEvent(PhoneNumberEntryScreenEvents.FullPhoneNumberEntered(it)) }
    }
  }
  LaunchedEffect(state.countryCode, state.nationalNumber) {
    if (!edited) digits = state.countryCode + state.nationalNumber
  }

  val d = state.dialogs
  when {
    d.confirmNumber -> {
      BackHandler { onEvent(PhoneNumberEntryScreenEvents.PhoneNumberCancelled) }
      SetupScreen(
        "Is this right?",
        if (state.pendingRestoreOption != null) "Your chats come next. If a code is needed, it goes to this number." else "A code will be sent to this number.",
        listOf(
          SetupAction("Change", SideKey.STAR) { onEvent(PhoneNumberEntryScreenEvents.PhoneNumberCancelled) },
          SetupAction("Yes", SideKey.POUND, main = true) { onEvent(PhoneNumberEntryScreenEvents.PhoneNumberConfirmed) }
        )
      ) { NumberCard(formatNumber(state.countryCode + state.nationalNumber), "") }
    }
    d.networkError -> Notice("No connection", OFFLINE) { onEvent(PhoneNumberEntryScreenEvents.NetworkErrorDialogDismissed) }
    d.rateLimitedRetryAfter != null -> Notice("Please wait", tooMany(d.rateLimitedRetryAfter)) { onEvent(PhoneNumberEntryScreenEvents.RateLimitedDialogDismissed) }
    d.unknownError -> Notice("Not sent", UNKNOWN) { onEvent(PhoneNumberEntryScreenEvents.UnknownErrorDialogDismissed) }
    d.unableToSendSms -> Notice("Not sent", "Signal could not text this number. Check the number, or try again later.") { onEvent(PhoneNumberEntryScreenEvents.UnableToSendSmsDialogDismissed) }
    d.couldNotRequestCodeWithSelectedTransport -> Notice("Not sent", "Signal could not send a code that way. Try again later.") { onEvent(PhoneNumberEntryScreenEvents.CouldNotRequestCodeWithSelectedTransportDialogDismissed) }
    d.invalidPhoneNumber -> Notice("Check the number", "Signal does not accept this number. Start with the country code, such as 1 or 44.") { onEvent(PhoneNumberEntryScreenEvents.InvalidPhoneNumberDialogDismissed) }
    d.captchaNotAccepted -> Notice("Not accepted", "Signal did not accept the human check. Try again.") { onEvent(PhoneNumberEntryScreenEvents.CaptchaNotAcceptedDialogDismissed) }
    d.contactSupport -> LaunchedEffect(Unit) { onEvent(PhoneNumberEntryScreenEvents.ContactSupportDialogDismissed) }
    else -> {
      fun change(value: String) { digits = value; edited = true; incomplete = false }
      fun next() {
        if (digits.length < 8) incomplete = true
        else {
          // Matches what was typed even when the number cannot be read as a real one.
          val readable = runCatching { PhoneNumberUtil.getInstance().let { it.isPossibleNumber(it.parse("+$digits", null)) } }.getOrDefault(false)
          if (readable) onEvent(PhoneNumberEntryScreenEvents.FullPhoneNumberEntered("+$digits", autoConfirm = true)) else incomplete = true
        }
      }
      SetupScreen(
        title = "Your number",
        text = "Start with the country code. If the Signal app on this phone uses the same number, it will be signed out.",
        actions = listOf(
          SetupAction("Continue", SideKey.POUND, main = true) { next() }
        ),
        onBack = onBack,
        error = if (incomplete) "That number is not complete. Start with the country code, such as 1 or 44." else null,
        busy = if (state.showSpinner) "Contacting Signal" else null,
        onErase = { change(digits.dropLast(1)) },
        typed = digits.isNotEmpty(),
        onKey = { key ->
          when {
            key.digit != null -> { if (digits.length < 15) change(digits + key.digit); true }
            key == SideKey.SELECT -> { next(); true }
            else -> false
          }
        }
      ) { NumberCard(if (digits.isEmpty()) "" else formatNumber(digits), "+") }
    }
  }
}

@Suppress("DEPRECATION")
private fun deviceNumber(context: Context): String? = try {
  val raw = context.getSystemService(android.telephony.TelephonyManager::class.java)?.line1Number.orEmpty()
  raw.takeIf { it.startsWith("+") && it.length > 7 }
} catch (e: SecurityException) {
  null
}

@Composable
fun SideVerificationCode(state: VerificationCodeState, onEvent: (VerificationCodeScreenEvents) -> Unit, onBack: () -> Unit) = Setup {
  var code by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  var menu by remember { mutableStateOf(false) }

  LaunchedEffect(state.rateLimits) {
    if (state.smsResendCountdown() != null || state.callRequestCountdown() != null) {
      while (true) {
        delay(1000)
        onEvent(VerificationCodeScreenEvents.CountdownTick)
      }
    }
  }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onEvent(VerificationCodeScreenEvents.Foregrounded) }

  LaunchedEffect(state.snackbars) {
    val s = state.snackbars
    val (message, dismissed) = when {
      s.incorrectVerificationCode -> "That code is not right. Check the text message and try again." to VerificationCodeScreenEvents.IncorrectVerificationCodeSnackbarDismissed
      s.networkError -> OFFLINE to VerificationCodeScreenEvents.NetworkErrorSnackbarDismissed
      s.rateLimitedRetryAfter != null -> tooMany(s.rateLimitedRetryAfter) to VerificationCodeScreenEvents.RateLimitedSnackbarDismissed
      s.unknownError -> UNKNOWN to VerificationCodeScreenEvents.UnknownErrorSnackbarDismissed
      s.registrationError -> "Signal could not sign you in. Try again." to VerificationCodeScreenEvents.RegistrationErrorSnackbarDismissed
      else -> return@LaunchedEffect
    }
    error = message
    code = ""
    onEvent(dismissed)
  }

  val d = state.dialogs
  when {
    d.networkError -> Notice("No connection", OFFLINE) { onEvent(VerificationCodeScreenEvents.NetworkErrorDialogDismissed) }
    d.rateLimitedRetryAfter != null -> Notice("Please wait", tooMany(d.rateLimitedRetryAfter)) { onEvent(VerificationCodeScreenEvents.RateLimitedDialogDismissed) }
    d.unknownError -> Notice("Not sent", UNKNOWN) { onEvent(VerificationCodeScreenEvents.UnknownErrorDialogDismissed) }
    d.unableToSendSms -> Notice("Not sent", "Signal could not text this number. Try a phone call instead.") { onEvent(VerificationCodeScreenEvents.UnableToSendSmsDialogDismissed) }
    d.couldNotRequestCodeWithSelectedTransport -> Notice("Not sent", "Signal could not send a code that way. Try the other way.") { onEvent(VerificationCodeScreenEvents.CouldNotRequestCodeWithSelectedTransportDialogDismissed) }
    d.providerRejectedTransport != null -> Notice("Not sent", "The phone company did not accept the request. Try the other way, or try again later.") { onEvent(VerificationCodeScreenEvents.ProviderRejectedDialogDismissed) }
    menu && !state.isSubmittingCode -> {
      BackHandler { menu = false }
      MenuScreen(
        "No code yet?",
        listOf(
          MenuItem("Send it again", detail = waiting(state.smsResendCountdown(), state.canResendSms())) {
            if (state.canResendSms()) { menu = false; error = null; onEvent(VerificationCodeScreenEvents.ResendSms) }
          },
          MenuItem("Call me with it", detail = waiting(state.callRequestCountdown(), state.canRequestCall())) {
            if (state.canRequestCall()) { menu = false; error = null; onEvent(VerificationCodeScreenEvents.CallMe) }
          },
          MenuItem("Wrong number") { onEvent(VerificationCodeScreenEvents.WrongNumber) }
        ),
        { menu = false }
      )
    }
    else -> SetupScreen(
      title = "Enter the code",
      text = "Sent to ${formatNumber(state.e164.removePrefix("+"))}. It moves on by itself after the last digit.",
      actions = listOf(SetupAction("No code yet?", SideKey.POUND) { menu = true }),
      onBack = onBack,
      error = error,
      busy = if (state.isSubmittingCode) "Checking the code" else null,
      onErase = { code = code.dropLast(1) },
      typed = code.isNotEmpty(),
      onKey = { key ->
        when {
          key.digit != null -> {
            if (code.length < 6) {
              error = null
              code += key.digit
              if (code.length == 6) onEvent(VerificationCodeScreenEvents.CodeEntered(code))
            }
            true
          }
          else -> false
        }
      }
    ) { CodeBoxes(code) }
  }
}

private fun waiting(left: kotlin.time.Duration?, ready: Boolean): String? = when {
  left != null -> "Ready in ${words(left)}"
  ready -> null
  else -> "Not available"
}

@Composable
fun SideLocalBackup(state: LocalBackupRestoreState, onEvent: (LocalBackupRestoreEvents) -> Unit) = Setup {
  val context = LocalContext.current
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
    onEvent(if (uri != null) LocalBackupRestoreEvents.BackupFolderSelected(uri) else LocalBackupRestoreEvents.FolderPickerDismissed)
  }
  LaunchedEffect(state.launchFolderPicker) { if (state.launchFolderPicker) picker.launch(null) }

  val cancel = { onEvent(LocalBackupRestoreEvents.Cancel) }
  var picking by remember { mutableStateOf(false) }

  when (state.restorePhase) {
    RestorePhase.SelectFolder -> SetupScreen(
      "Find your backup",
      "Pick the folder where Signal keeps its backups. It is usually called SignalBackups. The folder list is the phone's own, so use the touchscreen there.",
      listOf(SetupAction("Pick the folder", SideKey.POUND, main = true) { onEvent(LocalBackupRestoreEvents.PickBackupFolder) }),
      onBack = cancel
    )
    RestorePhase.Scanning -> SetupScreen("Find your backup", "", emptyList(), busy = "Looking for backups")
    RestorePhase.BackupFound -> {
      val backup = state.backupInfo
      if (picking) {
        BackHandler { picking = false }
        MenuScreen(
          "Other backups",
          state.allBackups.take(5).map { other -> MenuItem(whenText(context, other.date), detail = sizeText(context, other)) { picking = false; onEvent(LocalBackupRestoreEvents.BackupSelected(other)) } } +
            MenuItem("Pick another folder") { picking = false; onEvent(LocalBackupRestoreEvents.ChooseDifferentFolder) },
          { picking = false }
        )
      } else if (backup != null) {
        val old = Duration.between(backup.date, LocalDateTime.now()).toHours() >= 24
        SetupScreen(
          "Your backup",
          if (old) "This backup is more than a day old. Newer messages are not in it. To keep them, make a new backup in Signal first." else "We found this backup on your phone.",
          listOf(
            SetupAction("Other", SideKey.K0) { picking = true },
            SetupAction("Use this", SideKey.POUND, main = true) { onEvent(LocalBackupRestoreEvents.RestoreBackup) }
          ),
          onBack = cancel
        ) { InfoCard(whenText(context, backup.date), sizeText(context, backup)) }
      }
    }
    RestorePhase.NoBackupFound -> SetupScreen(
      "No backup there",
      "That folder has no Signal backup in it. In Signal, go to Settings, Backups, On-device backups to see where it is kept.",
      listOf(SetupAction("Pick another folder", SideKey.POUND, main = true) { onEvent(LocalBackupRestoreEvents.PickBackupFolder) }),
      onBack = cancel
    )
    // A newer-style backup is brought in after signing in, and stopping half way would leave the account without chats.
    RestorePhase.Preparing -> { BackHandler { }; ImportScreen(null, null) }
    RestorePhase.InProgress -> { BackHandler { }; ImportScreen(state.progressFraction, cancel.takeIf { state.backupInfo?.type == LocalBackupInfo.BackupType.V1 }) }
    RestorePhase.IncorrectCredential -> SetupScreen(
      "That key does not fit",
      "It does not open this backup. Your backup is unchanged. Copy the key from Signal again and try once more.",
      listOf(
        SetupAction("Other backup", SideKey.K0) { onEvent(LocalBackupRestoreEvents.PickBackupFolder) },
        SetupAction("Try again", SideKey.POUND, main = true) { onEvent(LocalBackupRestoreEvents.RestoreBackup) }
      ),
      onBack = cancel
    )
    RestorePhase.Error -> SetupScreen(
      "Chats not brought in",
      "Something went wrong part way. Your backup is unchanged and still on the phone. If this keeps happening, the backup may come from a newer Signal than this app can read.",
      listOf(SetupAction("Try again", SideKey.POUND, main = true) { onEvent(LocalBackupRestoreEvents.PickBackupFolder) }),
      onBack = cancel
    )
  }
}

private fun whenText(context: Context, date: LocalDateTime): String {
  val time = Date.from(date.atZone(ZoneId.systemDefault()).toInstant())
  val clock = DateFormat.getTimeFormat(context).format(time)
  val today = LocalDateTime.now().toLocalDate()
  return when (date.toLocalDate()) {
    today -> "Today, $clock"
    today.minusDays(1) -> "Yesterday, $clock"
    else -> "${DateFormat.getMediumDateFormat(context).format(time)}, $clock"
  }
}

private fun sizeText(context: Context, backup: LocalBackupInfo): String =
  backup.sizeBytes?.let { "${Formatter.formatShortFileSize(context, it)}, from Signal" } ?: "From Signal"

/** The older kind of backup, locked with 30 digits. */
@Composable
fun SidePassphrase(onSubmit: (String) -> Unit, onCancel: () -> Unit) = Setup {
  val context = LocalContext.current
  var digits by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  fun next() {
    if (digits.length == 30) { onSubmit(digits); return }
    val pasted = clipboardText(context)?.filter { it.isDigit() }.orEmpty()
    if (pasted.length == 30) { digits = pasted; error = null } else error = "Nothing to paste. Copy the 30 digits first, or type them."
  }
  SetupScreen(
    "Backup passphrase",
    "This backup opens with the 30 digits Signal showed when backups were turned on.",
    listOf(SetupAction(if (digits.length == 30) "Open" else "Paste", SideKey.POUND, main = true) { next() }),
    onBack = onCancel,
    error = error,
    onErase = { digits = digits.dropLast(1) },
    typed = digits.isNotEmpty(),
    onKey = { key ->
      when {
        key.digit != null -> { if (digits.length < 30) { digits += key.digit; error = null }; true }
        else -> false
      }
    }
  ) { NumberCard(digits.chunked(5).joinToString(" "), "${30 - digits.length} digits") }
}

@Composable
fun SideRecoveryKey(state: EnterAepState, onEvent: (EnterAepEvents) -> Unit, onBack: () -> Unit) = Setup {
  val context = LocalContext.current
  var typing by remember { mutableStateOf(false) }
  var pasteError by remember { mutableStateOf<String?>(null) }
  val key = state.recoveryKey
  val keyError = when (key.error) {
    AepValidationError.Invalid -> "That is not a recovery key. It has 64 letters and numbers."
    AepValidationError.Incorrect -> "That key does not open this backup. Copy it from Signal again."
    null -> null
  }

  when {
    state.showDifferentAccountDialog -> {
      BackHandler { onEvent(EnterAepEvents.DismissDifferentAccountDialog) }
      ConfirmScreen(
        "Different number",
        "This key opens the backup, but the backup belongs to another Signal account. You can still bring its chats to this number.",
        "Bring them",
        { onEvent(EnterAepEvents.ConfirmDifferentAccountRestore) },
        { onEvent(EnterAepEvents.DismissDifferentAccountDialog) }
      )
    }
    state.showVerifyWithSmsDialog -> {
      BackHandler { onEvent(EnterAepEvents.DismissVerifyWithSmsDialog) }
      ConfirmScreen(
        "Use a text message?",
        "Signal can check your number with a code by text instead of with the recovery key.",
        "Send a code",
        { onEvent(EnterAepEvents.ConfirmVerifyWithSms) },
        { onEvent(EnterAepEvents.DismissVerifyWithSmsDialog) }
      )
    }
    state.registrationError == RegistrationError.IncorrectRecoveryPassword -> SetupScreen(
      "Signal did not accept it",
      "The key does not match this phone number. Check that you copied the newest key, or use a code by text instead.",
      listOf(
        SetupAction("Use a text", SideKey.K0) { onEvent(EnterAepEvents.TryAnotherWay) },
        SetupAction("Try again", SideKey.POUND, main = true) { onEvent(EnterAepEvents.DismissError) }
      )
    )
    state.registrationError != null -> Notice(
      "Not done yet",
      when (state.registrationError) {
        RegistrationError.NetworkError -> OFFLINE
        RegistrationError.RateLimited -> tooMany(null)
        RegistrationError.NoRemoteBackup -> "Signal has no online backup for this number. Go back and choose the backup on this phone."
        else -> UNKNOWN
      }
    ) { onEvent(EnterAepEvents.DismissError) }
    typing && !state.isRegistering -> {
      BackHandler { typing = false }
      SetupTextScreen(
        "Recovery key", "${key.normalized.length} of 64", key.enteredText, { pasteError = null; onEvent(EnterAepEvents.BackupKeyChanged(it)) },
        "Done", key.isValid, { typing = false }, { typing = false }, error = keyError
      )
    }
    else -> {
      val paste = SetupAction("Paste", SideKey.K5, main = !key.isValid) {
        val text = clipboardText(context)
        if (text == null) pasteError = "Nothing to paste. Copy the recovery key in Signal first." else { pasteError = null; onEvent(EnterAepEvents.BackupKeyChanged(text)) }
      }
      SetupScreen(
        "Recovery key",
        "Paste the key you copied from Signal. It unlocks your backup.",
        listOf(SetupAction("Type it", SideKey.K0) { typing = true }, if (key.isValid) SetupAction("Unlock", SideKey.POUND, main = true) { onEvent(EnterAepEvents.Submit) } else paste),
        onBack = onBack,
        error = pasteError ?: keyError,
        busy = if (state.isRegistering) "Checking the key" else null
      ) {
        when {
          key.isValid -> InfoCard("Key entered", "All 64 letters and numbers are there")
          key.normalized.isNotEmpty() -> InfoCard("Not complete", "${key.normalized.length} of 64 letters and numbers")
          else -> InfoCard("Nothing pasted yet", "Press 5 to paste")
        }
      }
    }
  }
}

/** Shared by entering an existing PIN and making a new one. */
@Composable
private fun PinPad(
  title: String,
  text: String,
  letters: Boolean,
  done: String,
  minimum: Int,
  busy: Boolean,
  error: String?,
  options: List<MenuItem>,
  onToggle: () -> Unit,
  onBack: (() -> Unit)?,
  onPin: (String) -> Unit
) {
  var pin by remember { mutableStateOf("") }
  var menu by remember { mutableStateOf(false) }
  fun submit() { if (pin.length >= minimum) { onPin(pin); pin = "" } }
  when {
    menu -> {
      BackHandler { menu = false }
      MenuScreen("Options", listOf(MenuItem(if (letters) "Use numbers only" else "My PIN has letters") { menu = false; pin = ""; onToggle() }) + options, { menu = false })
    }
    letters && !busy -> {
      BackHandler { menu = true }
      SetupTextScreen(title, text, pin, { pin = it }, done, pin.length >= minimum, ::submit, { menu = true }, hidden = true, error = error)
    }
    else -> SetupScreen(
      title, text,
      listOf(
        if (pin.isEmpty()) SetupAction("Options", SideKey.POUND) { menu = true } else SetupAction(done, SideKey.POUND, main = pin.length >= minimum, onClick = ::submit)
      ),
      onBack = onBack,
      error = error,
      busy = if (busy) "One moment" else null,
      onErase = { pin = pin.dropLast(1) },
      typed = pin.isNotEmpty(),
      onKey = { key ->
        when {
          key.digit != null -> { pin += key.digit; true }
          else -> false
        }
      }
    ) { PinDots(pin.length) }
  }
}

@Composable
fun SidePinEntry(state: PinEntryState, onEvent: (PinEntryScreenEvents) -> Unit) = Setup {
  var skipping by remember { mutableStateOf(false) }
  val lock = state.mode == PinEntryState.Mode.RegistrationLock
  val d = state.dialogs
  when {
    d.networkError -> Notice("No connection", OFFLINE) { onEvent(PinEntryScreenEvents.NetworkErrorDialogDismissed) }
    d.rateLimitedRetryAfter != null -> Notice("Please wait", tooMany(d.rateLimitedRetryAfter)) { onEvent(PinEntryScreenEvents.RateLimitedDialogDismissed) }
    d.unknownError -> Notice("Not checked", UNKNOWN) { onEvent(PinEntryScreenEvents.UnknownErrorDialogDismissed) }
    state.showNoDataToRestoreDialog -> SetupScreen(
      "Nothing saved",
      "Signal has no saved settings for this account. Make a new PIN to go on. Chats you brought in are not affected.",
      listOf(SetupAction("Make a new PIN", SideKey.POUND, main = true) { onEvent(PinEntryScreenEvents.CreateNewPin) })
    )
    state.showContactSupportDialog -> LaunchedEffect(Unit) { onEvent(PinEntryScreenEvents.DismissContactSupport) }
    skipping -> {
      BackHandler { skipping = false }
      ConfirmScreen(
        "Go on without it?",
        "You will make a new PIN. Your profile and some settings will not come back. Chats you brought in are not affected.",
        "New PIN",
        { skipping = false; onEvent(PinEntryScreenEvents.Skip) },
        { skipping = false }
      )
    }
    else -> PinPad(
      title = "Your Signal PIN",
      text = if (lock) "This number is locked with a PIN. Enter it to go on." else "This brings back your contacts, groups and settings.",
      letters = state.isAlphanumericKeyboard,
      done = "Continue",
      minimum = 1,
      busy = state.loading,
      error = when {
        state.enteredVerificationCode -> "That is the code from the text message. Enter the PIN you made in Signal."
        state.triesRemaining != null -> "That PIN is not right. ${if (state.triesRemaining == 1) "1 try" else "${state.triesRemaining} tries"} left."
        else -> null
      },
      options = if (lock) emptyList() else listOf(MenuItem("I forgot my PIN") { skipping = true }),
      onToggle = { onEvent(PinEntryScreenEvents.ToggleKeyboard) },
      onBack = null,
      onPin = { onEvent(PinEntryScreenEvents.PinEntered(it)) }
    )
  }
}

@Composable
fun SidePinCreation(state: PinCreationState, onEvent: (PinCreationScreenEvents) -> Unit) = Setup {
  var optingOut by remember { mutableStateOf(false) }
  BackHandler(enabled = state.isConfirmEnabled) { onEvent(PinCreationScreenEvents.BackToPinEntry) }
  val d = state.dialogs
  when {
    d.serviceError -> Notice("Not saved", UNKNOWN) { onEvent(PinCreationScreenEvents.ServiceErrorDialogDismissed) }
    d.networkError != null -> Notice("No connection", if (d.networkError.retryAfter != null) tooMany(d.networkError.retryAfter) else OFFLINE) { onEvent(PinCreationScreenEvents.NetworkErrorDialogDismissed) }
    optingOut -> {
      BackHandler { optingOut = false }
      ConfirmScreen(
        "Go without a PIN?",
        "Without a PIN, your contacts, groups and settings are lost if you set up again without a backup. You also cannot lock your number.",
        "No PIN",
        { optingOut = false; onEvent(PinCreationScreenEvents.OptOut) },
        { optingOut = false }
      )
    }
    else -> PinPad(
      title = if (state.isConfirmEnabled) "Enter it again" else "Make a PIN",
      text = if (state.isConfirmEnabled) "Type the same PIN once more." else "At least 4 digits. It keeps your contacts, groups and settings safe. You will need it if you change phones.",
      letters = state.isAlphanumericKeyboard,
      done = if (state.isConfirmEnabled) "Save" else "Continue",
      minimum = 4,
      busy = state.loading,
      error = when {
        state.pinMismatch -> "The two PINs were different. Start again."
        state.pinMatchesVerificationCode -> "That is the code from the text message. Choose something else."
        state.pinTooWeak -> "That PIN is easy to guess. Choose another."
        else -> null
      },
      options = listOf(MenuItem("Go without a PIN") { optingOut = true }),
      onToggle = { onEvent(PinCreationScreenEvents.ToggleKeyboard) },
      onBack = if (state.isConfirmEnabled) { { onEvent(PinCreationScreenEvents.BackToPinEntry) } } else null,
      onPin = { onEvent(PinCreationScreenEvents.PinSubmitted(it)) }
    )
  }
}
