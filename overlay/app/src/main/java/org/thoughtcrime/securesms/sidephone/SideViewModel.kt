package org.thoughtcrime.securesms.sidephone

import android.app.Application
import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.reactivex.rxjava3.disposables.Disposable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sidephone.ui.ChatMessage
import org.sidephone.ui.ChatRow
import org.sidephone.ui.FoundPerson
import org.signal.core.models.recipients.RecipientId
import org.signal.core.util.concurrent.SignalExecutors
import org.signal.core.util.logging.Log
import org.thoughtcrime.securesms.audio.AudioRecorder
import org.thoughtcrime.securesms.components.voice.VoiceNoteDraft
import org.thoughtcrime.securesms.conversation.v2.ConversationRepository
import org.thoughtcrime.securesms.database.DatabaseObserver
import org.thoughtcrime.securesms.dependencies.AppDependencies
import org.thoughtcrime.securesms.mms.AudioSlide
import org.thoughtcrime.securesms.mms.ImageSlide
import org.thoughtcrime.securesms.mms.QuoteModel
import org.thoughtcrime.securesms.mms.SlideDeck
import org.thoughtcrime.securesms.notifications.v2.ConversationId
import org.thoughtcrime.securesms.recipients.Recipient
import org.thoughtcrime.securesms.util.MediaUtil
import org.thoughtcrime.securesms.util.NetworkUtil

sealed interface Route {
  data class Chats(val archived: Boolean = false) : Route
  data object Find : Route
  data object Menu : Route
  data object Settings : Route
  data object Keys : Route
  data object KeypadTest : Route
  data object ConfirmMarkRead : Route
  data object Conversation : Route
  data object Write : Route
  data object Attach : Route
  data object Camera : Route
  data object Review : Route
  data object Voice : Route
  data class Options(val message: ChatMessage) : Route
  data class React(val message: ChatMessage, val current: String?) : Route
  data class Delete(val message: ChatMessage, val everyone: Boolean) : Route
  data class ConfirmDelete(val message: ChatMessage, val everyone: Boolean) : Route
  data class Photo(val model: Any) : Route
  data class Imported(val chats: Int, val messages: Int) : Route
}

class SideViewModel(app: Application) : AndroidViewModel(app) {
  private val repo = SideRepository(app)
  private val sender = ConversationRepository(app, false)

  val stack = mutableStateListOf<Route>(Route.Chats())
  val route: Route get() = stack.last()

  var chats by mutableStateOf<List<ChatRow>?>(null); private set
  var archived by mutableStateOf<List<ChatRow>?>(null); private set
  var page by mutableStateOf(0)
  var archivedPage by mutableStateOf(0)
  var offline by mutableStateOf(false); private set

  var typed by mutableStateOf<List<String>>(emptyList()); private set
  var found by mutableStateOf<List<FoundPerson>>(emptyList()); private set

  var chat by mutableStateOf<ChatInfo?>(null); private set
  var messages by mutableStateOf<List<ChatMessage>?>(null); private set
  var selected by mutableStateOf<Long?>(null)
  private var limit = PAGE

  var text by mutableStateOf(TextFieldValue()); private set
  var replyTo by mutableStateOf<ChatMessage?>(null); private set
  private var quote: QuoteModel? = null
  var photo by mutableStateOf<SidePhoto?>(null); private set
  var photoFromCamera by mutableStateOf(false); private set
  var preparing by mutableStateOf(false); private set
  /** One line shown to the user, or null. */
  var notice by mutableStateOf<String?>(null)
  /** Set when only Molly's own chat screen can handle this, such as a message request. */
  var openFullView by mutableStateOf<ChatInfo?>(null)

  private var resumed = false
  private val listObserver = DatabaseObserver.Observer { reloadChats() }
  private val chatObserver = DatabaseObserver.Observer { viewModelScope.launch { reloadMessages() } }
  /** A message sent from this phone is only announced here, not to [chatObserver]. */
  private val insertObserver = DatabaseObserver.MessageObserver { viewModelScope.launch { reloadMessages() } }
  /** Sent, delivered, read, reactions and edits. It hears about every chat, so others are skipped. */
  private val updateObserver = DatabaseObserver.MessageObserver { id ->
    viewModelScope.launch { if (messageJob?.isActive == true || messages.orEmpty().any { it.id == id.id }) reloadMessages() }
  }
  private var draftJob: Job? = null
  private var listJob: Job? = null
  private var messageJob: Job? = null
  private var reloadAgain = false

  init {
    AppDependencies.databaseObserver.registerConversationListObserver(listObserver)
    reloadChats()
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) { repo.importToShow() }
      if (result != null) go(Route.Imported(result.first, result.second))
    }
  }

  override fun onCleared() {
    AppDependencies.databaseObserver.unregisterObserver(listObserver)
    stopWatchingChat()
    stopPlaying()
    if (recording != null) recorder.discardRecording()
  }

  // region Navigation

  fun go(to: Route) { stack += to }

  /** Returns false when there is nowhere to go back to. */
  fun back(): Boolean {
    if (stack.size <= 1) return false
    when (route) {
      Route.Conversation -> { closeChat(); while (stack.last() != Route.Conversation) stack.removeAt(stack.lastIndex) }
      Route.Write -> { saveDraftNow(); if (photo == null) { replyTo = null; quote = null } }
      Route.Review -> dropPhoto()
      Route.Voice -> discardVoice()
      Route.Find -> { typed = emptyList(); found = emptyList() }
      else -> Unit
    }
    stack.removeAt(stack.lastIndex)
    return true
  }

  private fun toConversation() {
    while (stack.size > 1 && stack.last() != Route.Conversation) stack.removeAt(stack.lastIndex)
  }

  fun closeImported() {
    repo.importShown()
    back()
  }

  fun toChats() {
    if (chat != null) closeChat()
    stack.clear()
    stack += Route.Chats()
  }

  // endregion

  // region Chats and Find

  private fun reloadChats() {
    // Many changes arrive together while messages are being received, so wait for a quiet moment.
    listJob?.cancel()
    listJob = viewModelScope.launch {
      if (chats != null) delay(250)
      val (open, old) = withContext(Dispatchers.IO) { repo.chats(false) to repo.chats(true) }
      chats = open
      archived = old
    }
  }

  fun refreshConnection() { offline = !NetworkUtil.isConnected(getApplication()) }

  fun openFind() {
    typed = emptyList()
    found = emptyList()
    go(Route.Find)
    viewModelScope.launch(Dispatchers.IO) { repo.refreshPeople() }
  }

  fun search(keys: List<String>) {
    typed = keys
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) { repo.find(keys) }
      if (typed == keys) found = result
    }
  }

  fun openPerson(p: FoundPerson) {
    viewModelScope.launch { openChat(withContext(Dispatchers.IO) { repo.threadFor(p.key as RecipientId) }) }
  }

  fun markAllRead() {
    viewModelScope.launch { withContext(Dispatchers.IO) { repo.markAllRead() }; toChats() }
  }

  // endregion

  // region Conversation

  fun openChat(threadId: Long) {
    viewModelScope.launch {
      val info = withContext(Dispatchers.IO) { repo.info(threadId) } ?: return@launch
      if (info.needsFullView) { openFullView = info; return@launch }
      if (chat != null) closeChat()
      val keep = stack.firstOrNull() as? Route.Chats ?: Route.Chats()
      val archivedList = stack.filterIsInstance<Route.Chats>().lastOrNull()?.takeIf { it.archived }
      stack.clear()
      stack += keep
      if (archivedList != null) stack += archivedList
      stack += Route.Conversation
      chat = info
      messages = null
      selected = null
      limit = PAGE
      AppDependencies.databaseObserver.registerConversationObserver(threadId, chatObserver)
      AppDependencies.databaseObserver.registerMessageInsertObserver(threadId, insertObserver)
      AppDependencies.databaseObserver.registerMessageUpdateObserver(updateObserver)
      val draft = withContext(Dispatchers.IO) { repo.draft(threadId) }
      text = TextFieldValue(draft, TextRange(draft.length))
      reloadMessages()
      updateVisible()
    }
  }

  private fun closeChat() {
    saveDraftNow()
    stopPlaying()
    stopWatchingChat()
    AppDependencies.messageNotifier.clearVisibleThread()
    chat = null
    messages = null
    selected = null
    replyTo = null
    quote = null
    dropPhoto()
  }

  private fun stopWatchingChat() {
    AppDependencies.databaseObserver.unregisterObserver(chatObserver)
    AppDependencies.databaseObserver.unregisterObserver(insertObserver)
    AppDependencies.databaseObserver.unregisterObserver(updateObserver)
  }

  /** Call on the main thread. A change that arrives while loading causes one more load, so none is missed. */
  private fun reloadMessages() {
    if (messageJob?.isActive == true) { reloadAgain = true; return }
    messageJob = viewModelScope.launch {
      do {
        reloadAgain = false
        val open = chat ?: return@launch
        val (info, list) = withContext(Dispatchers.IO) { repo.info(open.threadId) to repo.messages(open.threadId, limit) }
        if (chat?.threadId != open.threadId) { reloadAgain = true; continue }
        if (info != null) chat = info
        val first = messages == null
        messages = list
        if (first) selected = firstUnread(open.threadId, list)
        if (resumed) withContext(Dispatchers.IO) { repo.markRead(open.threadId) }
      } while (reloadAgain)
    }
  }

  /** The first unread message, or null for the newest. */
  private fun firstUnread(threadId: Long, list: List<ChatMessage>): Long? {
    val unread = (chats.orEmpty() + archived.orEmpty()).firstOrNull { it.id == threadId }?.unread ?: 0
    return if (unread > 1) list.filter { !it.mine }.getOrNull(unread - 1)?.id else null
  }

  fun loadOlder() {
    val have = messages?.size ?: return
    if (have >= limit) { limit += PAGE; reloadMessages() }
  }

  fun setResumed(value: Boolean) {
    resumed = value
    if (value) refreshConnection() else saveDraftNow()
    updateVisible()
    if (value && chat != null) reloadMessages()
  }

  private fun updateVisible() {
    val open = chat
    if (resumed && open != null) {
      AppDependencies.messageNotifier.setVisibleThread(ConversationId.forConversation(open.threadId))
    } else {
      AppDependencies.messageNotifier.clearVisibleThread()
    }
  }

  // endregion

  // region Writing

  fun write(value: TextFieldValue) {
    val changed = value.text != text.text
    text = value
    if (!changed || photo != null) return
    draftJob?.cancel()
    draftJob = viewModelScope.launch { delay(800); saveDraftNow() }
  }

  private fun saveDraftNow() {
    draftJob?.cancel()
    val open = chat ?: return
    if (photo != null) return
    val body = text.text
    // Not tied to this screen, so a draft survives even if the app is closed at this moment.
    SignalExecutors.BOUNDED.execute { repo.saveDraft(open.threadId, body) }
  }

  fun reply(message: ChatMessage) {
    viewModelScope.launch {
      quote = withContext(Dispatchers.IO) { repo.quoteFor(message.id) }
      replyTo = if (quote == null) null else message
      toConversation()
      go(Route.Write)
    }
  }

  fun startWriting() { replyTo = null; quote = null; go(Route.Write) }

  fun send() {
    val body = text.text.trim()
    val deck = photo?.let { p -> SlideDeck().apply { addSlide(ImageSlide(getApplication(), p.uri, p.mime, p.size, p.width, p.height, false, null, null)) } }
    if (body.isEmpty() && deck == null) return
    draftJob?.cancel()
    text = TextFieldValue()
    // The photo now belongs to the message, so it must not be deleted.
    photo = null
    submit(body, deck, quote)
    quote = null
    replyTo = null
    toConversation()
    if (deck != null) restoreDraft()
  }

  private fun submit(body: String, deck: SlideDeck?, reply: QuoteModel?) {
    val open = chat ?: return
    val recipient = Recipient.live(open.recipientId).get()
    selected = null
    var ignored: Disposable? = null
    ignored = sender.sendMessage(
      threadId = open.threadId, threadRecipient = recipient, metricId = null, body = body, slideDeck = deck, scheduledDate = -1,
      messageToEdit = null, quote = reply, mentions = emptyList(), bodyRanges = null, contacts = emptyList(), linkPreviews = emptyList(),
      preUploadResults = emptyList(), isViewOnce = false
    ).doFinally { ignored = null }.subscribe(
      // A photo or voice note must not erase a text message that is still being written.
      { if (deck == null) repo.saveDraft(open.threadId, "") },
      { Log.w(TAG, "Send failed", it); viewModelScope.launch { notice = "The message could not be sent. Try again." } }
    )
  }

  // endregion

  // region Photos

  fun takePhotoBytes(bytes: ByteArray, camera: Boolean) {
    preparing = true
    viewModelScope.launch {
      val ready = withContext(Dispatchers.IO) { repo.preparePhoto(bytes) }
      preparing = false
      if (ready == null) { notice = "That photo could not be opened."; return@launch }
      saveDraftNow()
      photo = ready
      photoFromCamera = camera
      text = TextFieldValue()
      go(Route.Review)
    }
  }

  private fun dropPhoto() {
    val old = photo ?: return
    photo = null
    SignalExecutors.BOUNDED.execute { repo.discardPhoto(old) }
    restoreDraft()
  }

  private fun restoreDraft() {
    val open = chat ?: return
    viewModelScope.launch {
      val draft = withContext(Dispatchers.IO) { repo.draft(open.threadId) }
      text = TextFieldValue(draft, TextRange(draft.length))
    }
  }

  // endregion

  // region Voice notes

  private val recorder = AudioRecorder(app, null)
  private var recording: Disposable? = null
  private var ticker: Job? = null
  private var finished: VoiceNoteDraft? = null
  private var sendWhenFinished = false
  var seconds by mutableStateOf(0); private set
  var levels by mutableStateOf<List<Float>>(emptyList()); private set
  var voiceStopped by mutableStateOf(false); private set

  fun startVoice() {
    stopPlaying()
    seconds = 0
    levels = emptyList()
    voiceStopped = false
    finished = null
    sendWhenFinished = false
    go(Route.Voice)
    recording = recorder.startRecording().subscribe(
      { note -> viewModelScope.launch { voiceReady(note) } },
      {
        Log.w(TAG, "Recording failed", it)
        viewModelScope.launch { recording = null; ticker?.cancel(); if (route == Route.Voice) back(); notice = "Recording did not start." }
      }
    )
    val start = System.currentTimeMillis()
    ticker = viewModelScope.launch {
      while (isActive) {
        delay(120)
        seconds = ((System.currentTimeMillis() - start) / 1000).toInt()
        levels = (levels + (recorder.maxAmplitude / 12000f)).takeLast(22)
      }
    }
  }

  private fun voiceReady(note: VoiceNoteDraft) {
    ticker?.cancel()
    recording = null
    finished = note
    if (sendWhenFinished) sendVoice() else voiceStopped = true
  }

  /** Called when the app leaves the screen. The recording is kept. */
  fun interruptVoice() { if (recording != null) recorder.stopRecording() }

  fun sendVoice() {
    val note = finished
    if (note == null) { sendWhenFinished = true; recorder.stopRecording(); return }
    finished = null
    val deck = SlideDeck().apply { addSlide(AudioSlide(note.uri, note.size, MediaUtil.AUDIO_AAC, true)) }
    submit("", deck, null)
    toConversation()
  }

  private fun discardVoice() {
    ticker?.cancel()
    if (recording != null) { recording?.dispose(); recording = null; recorder.discardRecording() }
    finished?.let { n -> SignalExecutors.BOUNDED.execute { AppDependencies.blobs.delete(getApplication(), n.uri) } }
    finished = null
  }

  private var player: MediaPlayer? = null
  var playing by mutableStateOf<Long?>(null); private set

  /** Plays from memory, so the decrypted recording is never written to disk. */
  fun play(message: ChatMessage) {
    if (playing == message.id) { stopPlaying(); return }
    stopPlaying()
    viewModelScope.launch {
      val bytes = withContext(Dispatchers.IO) { runCatching { repo.voiceBytes(message.id) }.getOrNull() }
      if (bytes == null) { notice = "This voice note is not downloaded yet."; return@launch }
      try {
        player = MediaPlayer().apply {
          setDataSource(object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
              if (position >= bytes.size) return -1
              val n = minOf(size, bytes.size - position.toInt())
              bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
              return n
            }
            override fun getSize() = bytes.size.toLong()
            override fun close() = Unit
          })
          setOnCompletionListener { stopPlaying() }
          setOnErrorListener { _, _, _ -> stopPlaying(); notice = "This voice note could not be played."; true }
          setOnPreparedListener { it.start() }
          prepareAsync()
        }
        playing = message.id
      } catch (e: Exception) {
        Log.w(TAG, "Playback failed", e)
        stopPlaying()
        notice = "This voice note could not be played."
      }
    }
  }

  fun stopPlaying() { player?.release(); player = null; playing = null }

  // endregion

  // region Message options

  fun openReact(m: ChatMessage) {
    viewModelScope.launch { go(Route.React(m, withContext(Dispatchers.IO) { repo.myReaction(m.id) })) }
  }

  fun react(m: ChatMessage, emoji: String) {
    toConversation()
    SignalExecutors.BOUNDED.execute { repo.react(m.id, emoji) }
  }

  fun openDelete(m: ChatMessage) {
    viewModelScope.launch { go(Route.Delete(m, withContext(Dispatchers.IO) { repo.canDeleteForEveryone(m.id) })) }
  }

  fun delete(m: ChatMessage, everyone: Boolean) {
    toConversation()
    SignalExecutors.BOUNDED.execute { if (everyone) repo.deleteForEveryone(m.id) else repo.deleteForMe(m.id) }
  }

  fun retry(m: ChatMessage) {
    toConversation()
    viewModelScope.launch { if (!withContext(Dispatchers.IO) { repo.resend(m.id) }) openFullView = chat }
  }

  fun download(m: ChatMessage) {
    toConversation()
    SignalExecutors.BOUNDED.execute { repo.download(m.id) }
  }

  fun returnToConversation() = toConversation()

  // endregion

  private companion object {
    val TAG = Log.tag(SideViewModel::class.java)
    const val PAGE = 60
  }
}
