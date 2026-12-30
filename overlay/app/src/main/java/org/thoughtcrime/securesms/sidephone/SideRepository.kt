package org.thoughtcrime.securesms.sidephone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.annotation.WorkerThread
import androidx.exifinterface.media.ExifInterface
import org.sidephone.ui.ChatMessage
import org.sidephone.ui.ChatRow
import org.sidephone.ui.FoundPerson
import org.sidephone.ui.SendStatus
import org.sidephone.ui.keyMatch
import org.signal.core.models.recipients.RecipientId
import org.signal.core.util.logging.Log
import org.signal.core.util.requireLong
import org.signal.storage.keyvalue.Completed
import org.signal.storage.protos.RestoreDecisionState
import org.thoughtcrime.securesms.attachments.DatabaseAttachment
import org.thoughtcrime.securesms.components.settings.app.chats.folders.ChatFolderRecord
import org.thoughtcrime.securesms.conversation.ConversationMessage.ConversationMessageFactory
import org.thoughtcrime.securesms.conversation.v2.data.MessageDataFetcher
import org.thoughtcrime.securesms.conversationlist.ConversationListDataSource
import org.thoughtcrime.securesms.conversationlist.model.Conversation
import org.thoughtcrime.securesms.conversationlist.model.ConversationFilter
import org.thoughtcrime.securesms.database.DraftTable
import org.thoughtcrime.securesms.database.MessageTable
import org.thoughtcrime.securesms.database.MessageTypes
import org.thoughtcrime.securesms.database.RecipientTable
import org.thoughtcrime.securesms.database.SignalDatabase
import org.thoughtcrime.securesms.database.model.MessageId
import org.thoughtcrime.securesms.database.model.MessageRecord
import org.thoughtcrime.securesms.database.model.MmsMessageRecord
import org.thoughtcrime.securesms.database.model.ThreadWithRecipient
import org.thoughtcrime.securesms.dependencies.AppDependencies
import org.thoughtcrime.securesms.jobs.AttachmentDownloadJob
import org.thoughtcrime.securesms.keyvalue.SignalStore
import org.thoughtcrime.securesms.mms.PartAuthority
import org.thoughtcrime.securesms.mms.QuoteModel
import org.thoughtcrime.securesms.notifications.MarkReadReceiver
import org.thoughtcrime.securesms.recipients.Recipient
import org.thoughtcrime.securesms.recipients.RecipientUtil
import org.thoughtcrime.securesms.sms.MessageSender
import org.thoughtcrime.securesms.util.DateUtils
import org.thoughtcrime.securesms.util.MediaUtil
import org.thoughtcrime.securesms.util.MessageConstraintsUtil
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale

/** What the UI needs to know about the open chat. */
data class ChatInfo(
  val threadId: Long,
  val recipientId: RecipientId,
  val name: String,
  val canWrite: Boolean,
  val whyNot: String?,
  val needsFullView: Boolean
)

data class SidePhoto(val uri: Uri, val width: Int, val height: Int, val size: Long, val mime: String)

/** Reads and changes Molly's data for the Sidephone screens. Everything here may touch disk. */
@WorkerThread
class SideRepository(private val context: Context) {

  private val locale: Locale get() = Locale.getDefault()

  // region Import

  private val prefs get() = context.getSharedPreferences("sidephone", Context.MODE_PRIVATE)

  /** Chats and messages that arrived with a backup, or null once the person has seen the result. */
  fun importToShow(): Pair<Int, Int>? {
    if (prefs.getBoolean(IMPORT_SHOWN, false)) return null
    if (SignalStore.registration.restoreDecisionState != RestoreDecisionState.Completed) return null
    val ids = (chats(false) + chats(true)).map { it.id }
    return ids.size to ids.sumOf { SignalDatabase.messages.getMessageCountForThread(it) }
  }

  fun importShown() = prefs.edit().putBoolean(IMPORT_SHOWN, true).apply()

  // endregion

  // region Chats

  fun chats(archived: Boolean): List<ChatRow> {
    val source = ConversationListDataSource.create(ChatFolderRecord.getAllChatsFolderForBackup(), ConversationFilter.OFF, archived, false)
    val total = source.size()
    if (total == 0) return emptyList()
    return source.load(0, total, total) { false }
      .filter { it.type == Conversation.Type.THREAD }
      .map { row(it.threadRecord) }
  }

  private fun row(t: ThreadWithRecipient) = ChatRow(
    id = t.threadId,
    avatarId = t.recipient.id,
    name = nameOf(t.recipient),
    preview = previewOf(t),
    time = if (t.date > 0) DateUtils.getBriefRelativeTimeSpanString(context, locale, t.date).first else "",
    unread = if (t.isForcedUnread) maxOf(1, t.unreadCount) else t.unreadCount
  )

  private fun nameOf(r: Recipient) = if (r.isSelf) "Note to self" else r.getDisplayName(context)

  private fun previewOf(t: ThreadWithRecipient): String {
    if (!RecipientUtil.isMessageRequestAccepted(t.threadId, t.recipient)) return "Message request"
    if (t.recipient.isBlocked) return "Blocked"
    if (MessageTypes.isDraftMessageType(t.type)) return "Draft: ${t.body}"
    val record = try {
      SignalDatabase.messages.getConversationSnippet(t.threadId)
    } catch (e: Exception) {
      return t.body
    }
    val text = describe(record).ifEmpty { t.body }.replace('\n', ' ')
    return when {
      record.isUpdate -> text
      record.isOutgoing -> "You: $text"
      t.recipient.isGroup -> "${record.fromRecipient.getShortDisplayName(context)}: $text"
      else -> text
    }
  }

  fun markAllRead() {
    MarkReadReceiver.process(SignalDatabase.threads.setAllThreadsRead())
    AppDependencies.messageNotifier.updateNotification(context)
  }

  // endregion

  // region One chat

  fun info(threadId: Long): ChatInfo? {
    val r = SignalDatabase.threads.getRecipientForThreadId(threadId) ?: return null
    val group = if (r.isGroup) SignalDatabase.groups.getGroup(r.id).orElse(null) else null
    val whyNot = when {
      r.isReleaseNotes -> "Only Signal can write here."
      r.isBlocked -> "You blocked this chat."
      r.isGroup && (group == null || !group.isActive) -> "You are no longer in this group."
      group != null && group.isAnnouncementGroup && !group.isAdmin(Recipient.self()) -> "Only admins can write here."
      else -> null
    }
    return ChatInfo(threadId, r.id, nameOf(r), whyNot == null, whyNot, !RecipientUtil.isMessageRequestAccepted(threadId, r))
  }

  /** Newest first. */
  fun messages(threadId: Long, limit: Int): List<ChatMessage> {
    val threadRecipient = SignalDatabase.threads.getRecipientForThreadId(threadId) ?: return emptyList()
    val raw = MessageTable.mmsReaderFor(SignalDatabase.messages.getConversation(threadId, 0, limit.toLong(), filterCollapsed = true)).use { it.toList() }
    val extra = MessageDataFetcher.fetch(raw, threadRecipient)
    return MessageDataFetcher.updateModelsWithData(raw, extra).map { record ->
      val text = ConversationMessageFactory.createWithUnresolvedData(
        context, record, record.getDisplayBody(context), extra.mentionsById[record.id], false, threadRecipient
      ).getDisplayBody(context).toString()
      toMessage(record, text, threadRecipient)
    }
  }

  private fun toMessage(r: MessageRecord, body: String, thread: Recipient): ChatMessage {
    val slides = (r as? MmsMessageRecord)?.slideDeck?.slides.orEmpty()
    val image = slides.firstOrNull { it.hasImage() && !it.hasVideo() && !it.hasSticker() }
    val voice = slides.firstOrNull { it.hasAudio() }
    val hidden = r.isRemoteDelete || r.isViewOnce
    val event = r.isUpdate
    return ChatMessage(
      id = r.id,
      mine = r.isOutgoing && !event,
      text = if (event) body else textOf(r, body),
      time = DateUtils.getOnlyTimeString(context, r.dateSent),
      day = dayOf(r.dateReceived),
      author = if (thread.isGroup && !r.isOutgoing && !event) r.fromRecipient.getShortDisplayName(context) else null,
      status = statusOf(r),
      photo = if (hidden) null else image?.uri,
      voice = if (hidden || voice == null) null else if (voice.uri == null) "Voice note, not downloaded" else "Voice note",
      quote = if (hidden) null else (r as? MmsMessageRecord)?.quote?.let { it.displayText?.toString()?.ifEmpty { null } ?: "Photo or file" },
      reactions = r.reactions.groupBy { it.emoji }.entries.joinToString("  ") { (e, all) -> if (all.size > 1) "$e ${all.size}" else e },
      isEvent = event
    )
  }

  private fun dayOf(time: Long): String = when {
    android.text.format.DateUtils.isToday(time) -> "Today"
    android.text.format.DateUtils.isToday(time + android.text.format.DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateUtils.formatDateWithDayOfWeek(locale, time)
  }

  private fun statusOf(r: MessageRecord): SendStatus = when {
    !r.isOutgoing || r.isUpdate -> SendStatus.None
    r.isFailed -> SendStatus.Failed
    r.isPending -> SendStatus.Sending
    r.hasReadReceipt() -> SendStatus.Read
    r.isDelivered -> SendStatus.Delivered
    else -> SendStatus.Sent
  }

  /** Names content this app cannot show, so nothing is ever silently missing. */
  private fun textOf(r: MessageRecord, body: String): String {
    if (r.isRemoteDelete) return "This message was deleted."
    if (r.isViewOnce) return "View-once media. Open it in full view."
    val mms = r as? MmsMessageRecord ?: return body
    val label = when {
      mms.sharedContacts.isNotEmpty() -> "Contact"
      mms.poll != null -> "Poll. Open it in full view."
      else -> mms.slideDeck.slides.firstNotNullOfOrNull { s ->
        when {
          s.hasSticker() -> "Sticker"
          s.hasVideo() -> "Video"
          s.hasImage() && s.uri == null -> "Photo, not downloaded"
          s.hasDocument() -> "File: ${s.fileName.orElse("document")}"
          else -> null
        }
      }
    }
    return listOfNotNull(label, body.ifBlank { null }).joinToString("\n")
  }

  private fun describe(r: MessageRecord): String {
    val body = r.getDisplayBody(context).toString()
    if (r.isUpdate) return body
    val slides = (r as? MmsMessageRecord)?.slideDeck?.slides.orEmpty()
    return textOf(r, body).ifEmpty {
      when {
        slides.any { it.hasAudio() } -> "Voice note"
        slides.any { it.hasImage() } -> "Photo"
        else -> ""
      }
    }
  }

  fun markRead(threadId: Long) {
    val read = SignalDatabase.threads.setRead(threadId)
    MarkReadReceiver.process(read)
    AppDependencies.messageNotifier.updateNotification(context)
  }

  fun draft(threadId: Long): String =
    SignalDatabase.drafts.getDrafts(threadId).getDraftOfType(DraftTable.Draft.TEXT)?.value.orEmpty()

  fun saveDraft(threadId: Long, text: String) {
    if (text == draft(threadId)) return
    if (text.isBlank()) {
      SignalDatabase.drafts.clearDrafts(threadId)
    } else {
      SignalDatabase.drafts.replaceDrafts(threadId, listOf(DraftTable.Draft(DraftTable.Draft.TEXT, text)))
    }
    SignalDatabase.threads.update(threadId, false)
  }

  // endregion

  // region Actions on a message

  fun quoteFor(messageId: Long): QuoteModel? {
    val r = SignalDatabase.messages.getMessageRecordOrNull(messageId) ?: return null
    val thread = SignalDatabase.threads.getRecipientForThreadId(r.threadId) ?: return null
    val extra = MessageDataFetcher.fetch(r, thread)
    val full = MessageDataFetcher.updateModelsWithData(listOf(r), extra).first()
    return QuoteModel(
      id = full.dateSent,
      author = full.fromRecipient.id,
      text = full.body,
      isOriginalMissing = false,
      attachment = (full as? MmsMessageRecord)?.slideDeck?.asAttachments()?.firstOrNull(),
      mentions = extra.mentionsById[full.id],
      type = QuoteModel.Type.NORMAL,
      bodyRanges = full.messageRanges
    )
  }

  fun myReaction(messageId: Long): String? =
    SignalDatabase.reactions.getReactions(MessageId(messageId)).firstOrNull { it.author == Recipient.self().id }?.emoji

  /** Picking the same reaction again removes it. */
  fun react(messageId: Long, emoji: String) {
    val id = MessageId(messageId)
    val mine = SignalDatabase.reactions.getReactions(id).firstOrNull { it.author == Recipient.self().id }
    if (mine?.emoji == emoji) MessageSender.sendReactionRemoval(context, id, mine) else MessageSender.sendNewReaction(context, id, emoji)
  }

  fun deleteForMe(messageId: Long) { SignalDatabase.messages.deleteMessage(messageId) }

  fun canDeleteForEveryone(messageId: Long): Boolean =
    SignalDatabase.messages.getMessageRecordOrNull(messageId)?.let { MessageConstraintsUtil.isValidRemoteDeleteSend(it, System.currentTimeMillis()) } ?: false

  fun deleteForEveryone(messageId: Long) = MessageSender.sendRemoteDelete(messageId)

  /** Returns false when a safety number changed. That needs the full view, so it is never skipped. */
  fun resend(messageId: Long): Boolean {
    val r = SignalDatabase.messages.getMessageRecordOrNull(messageId) ?: return true
    if (r.isIdentityMismatchFailure) return false
    MessageSender.resend(context, r)
    return true
  }

  fun download(messageId: Long) {
    SignalDatabase.attachments.getAttachmentsForMessage(messageId).forEach { a: DatabaseAttachment ->
      AttachmentDownloadJob.downloadAttachmentIfNeeded(a)
    }
  }

  fun voiceBytes(messageId: Long): ByteArray? {
    val uri = SignalDatabase.attachments.getAttachmentsForMessage(messageId).firstOrNull { MediaUtil.isAudioType(it.contentType) }?.uri ?: return null
    return PartAuthority.getAttachmentStream(context, uri).use { it.readBytes() }
  }

  // endregion

  // region Find

  private data class Person(val id: RecipientId, val name: String, val detail: String)

  @Volatile private var people: List<Person>? = null

  fun refreshPeople() {
    val seen = LinkedHashMap<RecipientId, Person>()
    chats(false).forEach { seen[it.avatarId as RecipientId] = Person(it.avatarId as RecipientId, it.name, if (it.time.isEmpty()) "Chat" else "Chat, ${it.time}") }
    SignalDatabase.recipients.getSignalContacts(RecipientTable.IncludeSelfMode.Exclude).use { c ->
      while (c.moveToNext()) {
        val id = RecipientId.from(c.requireLong(RecipientTable.ID))
        if (id !in seen) seen[id] = Person(id, nameOf(Recipient.resolved(id)), "Contact")
      }
    }
    people = seen.values.toList()
  }

  fun find(typed: List<String>): List<FoundPerson> {
    if (typed.isEmpty()) return emptyList()
    if (people == null) refreshPeople()
    return people.orEmpty().mapNotNull { p -> keyMatch(p.name, typed)?.let { FoundPerson(p.id, p.id, p.name, p.detail, it) } }.take(20)
  }

  fun threadFor(id: RecipientId): Long = SignalDatabase.threads.getOrCreateThreadIdFor(Recipient.resolved(id))

  // endregion

  // region Photos

  /**
   * Turns camera or gallery bytes into a clean JPEG held in Molly's encrypted storage. Re-encoding
   * drops all metadata, including GPS position, and applies the rotation it described.
   */
  fun preparePhoto(bytes: ByteArray): SidePhoto? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_PHOTO_EDGE) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    if (decoded == null) null else {
      val degrees = runCatching { ExifInterface(ByteArrayInputStream(bytes)).rotationDegrees }.getOrDefault(0)
      val scale = minOf(1f, MAX_PHOTO_EDGE / maxOf(decoded.width, decoded.height).toFloat())
      val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postScale(scale, scale); postRotate(degrees.toFloat()) }, true)
      val out = ByteArrayOutputStream().also { upright.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
      val uri = AppDependencies.blobs.forData(ByteArrayInputStream(out), out.size.toLong()).withMimeType(MediaUtil.IMAGE_JPEG).createForSingleSessionOnDisk(context)
      SidePhoto(uri, upright.width, upright.height, out.size.toLong(), MediaUtil.IMAGE_JPEG)
    }
  } catch (e: Exception) {
    Log.w(TAG, "Could not prepare photo", e)
    null
  }

  fun discardPhoto(photo: SidePhoto) = AppDependencies.blobs.delete(context, photo.uri)

  // endregion

  companion object {
    private val TAG = Log.tag(SideRepository::class.java)
    private const val MAX_PHOTO_EDGE = 2048
  }
}

private const val IMPORT_SHOWN = "import_shown"
