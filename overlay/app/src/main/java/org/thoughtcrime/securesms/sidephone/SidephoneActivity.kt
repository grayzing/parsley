package org.thoughtcrime.securesms.sidephone

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sidephone.ui.AvatarRenderer
import org.sidephone.ui.ChatMessage
import org.sidephone.ui.ChatsScreen
import org.sidephone.ui.ConfirmScreen
import org.sidephone.ui.ConversationScreen
import org.sidephone.ui.FindScreen
import org.sidephone.ui.InitialsAvatar
import org.sidephone.ui.KeyMapScreen
import org.sidephone.ui.KeyRouter
import org.sidephone.ui.KeypadAccess
import org.sidephone.ui.KeypadTestScreen
import org.sidephone.ui.LocalAvatar
import org.sidephone.ui.LocalKeyRouter
import org.sidephone.ui.LocalPhoto
import org.sidephone.ui.MenuItem
import org.sidephone.ui.MenuScreen
import org.sidephone.ui.MessageOptionsScreen
import org.sidephone.ui.PhotoRenderer
import org.sidephone.ui.PhotoScreen
import org.sidephone.ui.ReactScreen
import org.sidephone.ui.ReviewScreen
import org.sidephone.ui.SendStatus
import org.sidephone.ui.SideIcon
import org.sidephone.ui.InfoCard
import org.sidephone.ui.SetupAction
import org.sidephone.ui.SetupScreen
import org.sidephone.ui.SideKey
import org.sidephone.ui.SideTheme
import org.sidephone.ui.VoiceScreen
import org.sidephone.ui.WriteScreen
import org.signal.core.models.recipients.RecipientId
import org.signal.glide.decryptableuri.DecryptableUri
import org.thoughtcrime.securesms.MainActivity
import org.thoughtcrime.securesms.PassphraseRequiredActivity
import org.thoughtcrime.securesms.avatar.AvatarImage
import org.thoughtcrime.securesms.components.settings.app.AppSettingsActivity
import org.thoughtcrime.securesms.conversation.ConversationIntents
import org.thoughtcrime.securesms.groups.ui.creategroup.CreateGroupActivity
import org.thoughtcrime.securesms.recipients.Recipient
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip

/** The main screen of the Sidephone client. Molly's own screens stay available for what this does not cover. */
class SidephoneActivity : PassphraseRequiredActivity() {

  private val vm: SideViewModel by viewModels()
  private val keys = KeyRouter()
  /** False while Molly sends the person to setup or to unlock. The chat data must not be opened before that is done. */
  private var opened = false

  private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    if (ok) vm.go(Route.Camera) else vm.notice = "Allow the camera in the phone's settings to take photos."
  }
  private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    if (ok) vm.startVoice() else vm.notice = "Allow the microphone in the phone's settings to record."
  }
  private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
    if (uri != null) lifecycleScope.launch {
      val bytes = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
      if (bytes == null) vm.notice = "That photo could not be opened." else vm.takePhotoBytes(bytes, camera = false)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?, ready: Boolean) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState, ready)
    // Our background reaches the bottom edge, with no tint from the system or from Molly's theme.
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    opened = true
    setContent {
      KeypadAccess(keys, window)
      SideTheme {
        CompositionLocalProvider(LocalKeyRouter provides keys, LocalAvatar provides MollyAvatar, LocalPhoto provides MollyPhoto) {
          BackHandler { goBack() }
          LaunchedEffect(vm.notice) {
            vm.notice?.let { Toast.makeText(this@SidephoneActivity, it, Toast.LENGTH_LONG).show(); vm.notice = null }
          }
          LaunchedEffect(vm.openFullView) { vm.openFullView?.let { vm.openFullView = null; fullView(it) } }
          key(vm.stack.size, vm.route::class) { Current(vm.route) }
        }
      }
    }
    handle(intent)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (opened) handle(intent)
  }

  override fun onResume() {
    super.onResume()
    if (opened) vm.setResumed(true)
  }

  override fun onPause() {
    if (opened) {
      vm.setResumed(false)
      vm.interruptVoice()
    }
    super.onPause()
  }

  @SuppressLint("RestrictedApi")
  override fun dispatchKeyEvent(event: KeyEvent): Boolean = keys.dispatch(event) || super.dispatchKeyEvent(event)

  private fun goBack() { if (!vm.back()) moveTaskToBack(true) }

  /** Opens the chat from a notification. Extras are ignored when they arrive through the exported launcher alias. */
  private fun handle(intent: Intent) {
    if (!ConversationIntents.isConversationIntent(intent)) return
    val extras = intent.extras
    if (extras != null && intent.component?.className == SidephoneActivity::class.java.name) {
      vm.openChat(ConversationIntents.readArgsFromBundle(extras).threadId)
    }
    intent.action = null
    setIntent(intent)
  }

  private fun fullView(chat: ChatInfo) {
    val extras = ConversationIntents.createBuilderSync(this, chat.recipientId, chat.threadId).build().extras ?: return
    startActivity(Intent(this, MainActivity::class.java).setAction(ConversationIntents.ACTION).putExtras(extras))
  }

  private fun has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

  @Composable
  private fun Current(route: Route) {
    val chat = vm.chat
    when (route) {
      is Route.Chats -> if (route.archived) {
        ChatsScreen("Archived", vm.archived, vm.archivedPage, { vm.archivedPage = it }, { vm.openChat(it.id) }, vm::openFind, { vm.go(Route.Menu) }, onBack = ::goBack, offline = vm.offline)
      } else {
        ChatsScreen("Chats", vm.chats, vm.page, { vm.page = it }, { vm.openChat(it.id) }, vm::openFind, { vm.go(Route.Menu) }, offline = vm.offline)
      }

      Route.Find -> FindScreen(vm.typed, vm::search, vm.found, vm::openPerson, ::goBack)

      Route.Menu -> MenuScreen(
        "Menu",
        listOf(
          MenuItem("New group", SideIcon.Group) { startActivity(CreateGroupActivity.createIntent(this)) },
          MenuItem("Mark all as read", SideIcon.Check) { vm.go(Route.ConfirmMarkRead) },
          MenuItem("Archived chats", SideIcon.Archive) { vm.archivedPage = 0; vm.go(Route.Chats(archived = true)) },
          MenuItem("Settings", SideIcon.Settings) { vm.go(Route.Settings) }
        ),
        ::goBack
      )

      Route.ConfirmMarkRead -> ConfirmScreen("Mark all as read?", "Every chat will be marked as read.", "Mark read", vm::markAllRead, ::goBack)

      Route.Settings -> MenuScreen(
        "Settings",
        listOf(
          MenuItem("Keys", SideIcon.Keypad) { vm.go(Route.Keys) },
          MenuItem("Keypad test", SideIcon.Keypad) { vm.go(Route.KeypadTest) },
          MenuItem("Stay connected", SideIcon.Retry, detail = "Get messages on time") { stayConnected() },
          MenuItem("All settings", SideIcon.Settings) { startActivity(AppSettingsActivity.home(this)) }
        ),
        ::goBack
      )

      is Route.Imported -> SetupScreen(
        "Your chats are here",
        "Photos and voice notes can take longer to appear. Open a few chats and check them. Keep your backup, and keep the Signal app, until you are sure nothing is missing.",
        listOf(SetupAction("Show my chats", SideKey.POUND, main = true, onClick = vm::closeImported)),
        onBack = vm::closeImported
      ) { InfoCard(if (route.chats == 1) "1 chat" else "${route.chats} chats", "%,d messages".format(route.messages)) }

      Route.Keys -> KeyMapScreen(::goBack)
      Route.KeypadTest -> KeypadTestScreen(::goBack)

      Route.Conversation -> if (chat != null) ConversationScreen(
        chat.name, chat.recipientId, vm.messages, vm.selected, { vm.selected = it }, ::goBack,
        onAttach = { vm.go(Route.Attach) }, onWrite = vm::startWriting, onOptions = { vm.go(Route.Options(it)) }, onNearOldest = vm::loadOlder,
        offline = vm.offline, canWrite = chat.canWrite, blockedText = chat.whyNot
      )

      Route.Write -> if (chat != null) WriteScreen(
        chat.name, chat.recipientId,
        context = (vm.replyTo ?: vm.messages?.firstOrNull { !it.isEvent && !it.mine })?.let { it.text.ifEmpty { it.voice ?: "Photo" } },
        isReply = vm.replyTo != null, value = vm.text, onValue = vm::write, onSend = vm::send, onClose = ::goBack, photo = vm.photo
      )

      Route.Attach -> if (chat != null) MenuScreen(
        "Send to ${chat.name}",
        listOf(
          MenuItem("Take a photo", SideIcon.Camera) { if (has(Manifest.permission.CAMERA)) vm.go(Route.Camera) else askCamera.launch(Manifest.permission.CAMERA) },
          MenuItem("Choose a photo", SideIcon.Image) { pickPhoto.launch("image/*") },
          MenuItem("Voice note", SideIcon.Mic) { if (has(Manifest.permission.RECORD_AUDIO)) vm.startVoice() else askMic.launch(Manifest.permission.RECORD_AUDIO) }
        ),
        ::goBack
      )

      Route.Camera -> SideCamera({ vm.takePhotoBytes(it, camera = true) }, ::goBack)
      Route.Review -> vm.photo?.let { ReviewScreen(it, vm.photoFromCamera, ::goBack, vm::startWriting, vm::send) }
      Route.Voice -> if (chat != null) VoiceScreen(chat.name, chat.recipientId, vm.seconds, vm.levels, vm.voiceStopped, ::goBack, vm::sendVoice)
      is Route.Options -> MessageOptionsScreen(route.message, optionsFor(route.message), ::goBack)
      is Route.React -> ReactScreen(route.current, { vm.react(route.message, it) }, ::goBack)
      is Route.Photo -> PhotoScreen(route.model, ::goBack)

      is Route.Delete -> MenuScreen(
        "Delete",
        listOfNotNull(
          MenuItem("Delete for me", SideIcon.Trash, danger = true) { vm.go(Route.ConfirmDelete(route.message, false)) },
          if (route.everyone) MenuItem("Delete for everyone", SideIcon.Trash, danger = true) { vm.go(Route.ConfirmDelete(route.message, true)) } else null
        ),
        ::goBack
      )

      is Route.ConfirmDelete -> ConfirmScreen(
        if (route.everyone) "Delete for everyone?" else "Delete for you?",
        if (route.everyone) "Everyone in the chat will see that a message was deleted." else "This removes the message from this phone. Others keep their copy.",
        "Delete", { vm.delete(route.message, route.everyone) }, ::goBack
      )
    }
  }

  /** At most six, with the most useful first. */
  private fun optionsFor(m: ChatMessage): List<MenuItem> {
    val full = MenuItem("Full view", SideIcon.Image) { vm.returnToConversation(); vm.chat?.let(::fullView) }
    if (m.isEvent) return listOf(full, MenuItem("Delete", SideIcon.Trash, danger = true) { vm.openDelete(m) })
    val canWrite = vm.chat?.canWrite == true
    val first = when {
      m.status == SendStatus.Failed -> MenuItem("Try again", SideIcon.Retry) { vm.retry(m) }
      m.photo != null -> MenuItem("View photo", SideIcon.Image) { vm.go(Route.Photo(m.photo!!)) }
      m.voice == "Voice note" -> MenuItem(if (vm.playing == m.id) "Stop" else "Play", SideIcon.Play) { vm.play(m); vm.returnToConversation() }
      m.voice != null || m.text.startsWith("Photo, not downloaded") -> MenuItem("Download", SideIcon.Down) { vm.download(m) }
      else -> null
    }
    val sent = m.status != SendStatus.Failed && m.status != SendStatus.Sending
    return listOfNotNull(
      first,
      if (canWrite && sent) MenuItem("Reply", SideIcon.Reply) { vm.reply(m) } else null,
      if (canWrite && sent) MenuItem("React", SideIcon.Smile) { vm.openReact(m) } else null,
      if (m.text.isNotEmpty()) MenuItem("Copy", SideIcon.Copy) { copy(m.text) } else null,
      MenuItem("Delete", SideIcon.Trash, danger = true) { vm.openDelete(m) },
      full
    ).take(6)
  }

  private fun copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message", text))
    vm.notice = "Copied"
    vm.returnToConversation()
  }

  @SuppressLint("BatteryLife")
  private fun stayConnected() {
    if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
      vm.notice = "Already on. Messages can arrive while the phone sleeps."
    } else {
      runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
        .onFailure { vm.notice = "This phone has no battery setting for apps." }
    }
  }

  companion object {
    @JvmStatic
    fun clearTop(context: Context): Intent = Intent(context, SidephoneActivity::class.java)
      .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
  }
}

/** Real photos where the contact has one, otherwise initials. */
private val MollyAvatar = AvatarRenderer { id, name, size ->
  val recipientId = id as RecipientId
  val recipient = Recipient.live(recipientId).get()
  if (!recipient.isSelf && recipient.contactPhoto != null) {
    AvatarImage(recipientId, Modifier.size(size).clip(CircleShape), useProfile = false)
  } else {
    InitialsAvatar.Render(id, name, size)
  }
}

private val MollyPhoto = PhotoRenderer { model, modifier ->
  val uri = (model as? SidePhoto)?.uri ?: model as Uri
  AndroidView(
    factory = { android.widget.ImageView(it) },
    modifier = modifier,
    update = { view ->
      if (view.tag != uri) {
        view.tag = uri
        Glide.with(view).load(DecryptableUri(uri)).fitCenter().into(view)
      }
    },
    onRelease = { Glide.with(it.context.applicationContext).clear(it) }
  )
}
