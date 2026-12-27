package pl.larpnet.android.data.matrix

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.matrix.rustcomponents.sdk.EmbeddedEventDetails
import org.matrix.rustcomponents.sdk.InReplyToDetails
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.ImageInfo
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.UploadParameters
import org.matrix.rustcomponents.sdk.UploadSource
import org.matrix.rustcomponents.sdk.ReceiptType
import org.matrix.rustcomponents.sdk.Timeline
import org.matrix.rustcomponents.sdk.TimelineDiff
import org.matrix.rustcomponents.sdk.TimelineItem
import org.matrix.rustcomponents.sdk.TimelineItemContent
import org.matrix.rustcomponents.sdk.TimelineListener
import org.matrix.rustcomponents.sdk.MessageFormat
import org.matrix.rustcomponents.sdk.Mentions
import org.matrix.rustcomponents.sdk.RoomMessageEventContentWithoutRelation
import org.matrix.rustcomponents.sdk.messageEventContentFromHtml
import org.matrix.rustcomponents.sdk.messageEventContentFromMarkdown

/**
 * One open room's timeline. Applies `TimelineDiff`s to a running snapshot and republishes the
 * whole snapshot (not just the delta) via [messages] -- simple over clever, since a DM's
 * timeline is never large enough for delta-based list diffing to matter here the way it would
 * for Element X's general-purpose room list. Mirrors larpnet-iOS's `ChatTimelineHandle`.
 *
 * Each incoming `TimelineItem` is converted to a [ChatMessage]? (or discarded, if it's not a
 * plain message) and closed immediately -- see `MatrixRepository`'s doc comment on why raw
 * MatrixRustSDK FFI objects need explicit disposal on this platform, unlike the iOS/Swift
 * equivalent (ARC there frees them automatically). This means the internal snapshot list
 * never holds a live FFI reference, only plain values -- nothing here can leak native memory
 * by outliving a call to [close].
 *
 * [TimelineListener.onUpdate] is called by the SDK from its own worker thread, not necessarily
 * this repository's caller's thread -- [apply] is `@Synchronized` so a callback landing mid-way
 * through a previous one can't corrupt the snapshot list.
 */
class ChatTimelineHandle(
    private val timeline: Timeline,
    /** Friendica-name-first resolution for a sender, same as the room list's `resolvedName` --
     * injected rather than duplicated so this stays in sync with `MatrixRepository`'s own
     * `contactsByLocalpart` lookup (see `MatrixRepository.openTimeline`'s call site). */
    private val resolveDisplayName: (String, String?) -> String,
    /** Our own mxid, to mark which reactions are ours. */
    private val ownUserId: String? = null,
    /** Called after a read receipt went out, so the room's chat notification can be cleared --
     * see [MatrixRepository.onRoomCaughtUp]. */
    private val onReadReceiptSent: () -> Unit = {},
) {
    private var listenerHandle: TaskHandle? = null
    private val items = mutableListOf<ChatMessage?>()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    /** Attaches the listener; with [loadHistory] also waits for [loadInitialHistory]. The thread
     * screen passes false and loads history itself in the background, so a slow page can't keep
     * the conversation behind a spinner (tracker #21). */
    suspend fun start(loadHistory: Boolean = true) {
        listenerHandle = timeline.addListener(
            object : TimelineListener {
                override fun onUpdate(diff: List<TimelineDiff>) {
                    apply(diff)
                }
            },
        )
        if (loadHistory) loadInitialHistory()
    }

    /** [Timeline.addListener] only delivers whatever's already cached locally for this room --
     * for a conversation with no *recent* activity, that can be nothing at all, even once this
     * device's decryption keys are in place (confirmed live: a real conversation with history on
     * other clients showed "No messages yet" here, on an unlock-chat-history-completed device,
     * until backward pagination was requested). The SDK never backfills this on its own; a
     * client has to explicitly call [Timeline.paginateBackwards]. Bounded at 3 rounds (~90
     * events) as a sane first-open depth, stopping early once the server reports the actual
     * start of the room's timeline -- not gated on checking [items] afterward, since
     * [TimelineListener.onUpdate] delivers diffs asynchronously (from the SDK's own worker
     * thread, per this class's own doc comment) and could still be racing this call. */
    suspend fun loadInitialHistory(): Unit = sdk {
        repeat(3) {
            // A page that takes longer than this is given up on (the timeline keeps whatever
            // arrived); one stuck request used to hang the whole screen (tracker #21).
            val hitStart = withTimeoutOrNull(PAGE_TIMEOUT_MILLIS) {
                runCatching { timeline.paginateBackwards(30u) }.getOrDefault(true)
            } ?: true
            if (hitStart) return@sdk
        }
    }

    private companion object {
        const val PAGE_TIMEOUT_MILLIS = 15_000L
    }

    /** Every SDK call here runs on [Dispatchers.IO], never on the caller's (main) thread. The
     * Rust futures wake their continuations synchronously from inside another call's poll; with
     * both on `Dispatchers.Main.immediate` (viewModelScope), a [sendReadReceipt] poll resumed
     * [loadInitialHistory]'s pagination inline on the same thread, which then blocked on a lock
     * the outer poll held: a permanent main-thread deadlock ("Larpnet isn't responding" on
     * leaving a conversation; seen on the emulator 2026-12-27). On IO the resumed coroutine is
     * dispatched to another thread instead and just waits its turn. */
    private suspend inline fun <T> sdk(crossinline block: suspend () -> T): T =
        withContext(Dispatchers.IO) { block() }

    /**
     * Read receipt for [eventId] (the newest message on screen). An explicit event id rather
     * than `Timeline.markAsRead`/`Room.markAsRead`: both decide "newest event" from the SDK's
     * event cache, which the plain v2 sync this app uses never fills, so they silently sent
     * nothing and the unread count never cleared (confirmed on the emulator, 2026-10-13).
     */
    suspend fun sendReadReceipt(eventId: String) {
        sdk { timeline.sendReadReceipt(ReceiptType.READ, eventId) }
        onReadReceiptSent()
    }

    /** [mentions]: @mentions found by [ChatMentions.build] -- sent as HTML links plus
     * `m.mentions`, which is always set (intentional mentions), with [alsoMention] (the author of
     * the message replied to) added, as the web client and Element do. */
    suspend fun send(text: String, mentions: OutgoingMentions? = null) {
        sdk { timeline.send(content(text, mentions, null)) }
    }

    /** A reply to [eventId] (`m.in_reply_to`); other Matrix clients show it quoted too. */
    suspend fun sendReply(text: String, eventId: String, mentions: OutgoingMentions? = null, repliedToSender: String? = null) {
        sdk { timeline.sendReply(content(text, mentions, repliedToSender), eventId).close() }
    }

    private fun content(text: String, mentions: OutgoingMentions?, alsoMention: String?): RoomMessageEventContentWithoutRelation {
        val base = if (mentions != null) messageEventContentFromHtml(text, mentions.html) else messageEventContentFromMarkdown(text)
        val ids = (mentions?.userIds.orEmpty() + listOfNotNull(alsoMention?.takeIf { it != ownUserId })).distinct()
        return try {
            base.withMentions(Mentions(userIds = ids, room = false))
        } finally {
            base.close()
        }
    }

    /** Adds [key] (an emoji) to the message, or takes yours back if you already reacted with it. */
    suspend fun toggleReaction(eventId: String, key: String) {
        sdk { timeline.toggleReaction(EventOrTransactionId.EventId(eventId), key) }
    }

    /** Sends an already-encoded JPEG as `m.image`. The SDK uploads it (encrypted, in an
     * encrypted room) and builds the same content shape the web client sends and renders. */
    suspend fun sendImage(jpeg: ByteArray, width: Int, height: Int) {
        val info = ImageInfo(
            height = height.toULong(), width = width.toULong(), mimetype = "image/jpeg",
            size = jpeg.size.toULong(), thumbnailInfo = null, thumbnailSource = null,
            blurhash = null, isAnimated = false,
        )
        val params = UploadParameters(
            source = UploadSource.Data(jpeg, "IMG_${System.currentTimeMillis() / 1000}.jpg"),
            caption = null, formattedCaption = null, mentions = null, inReplyTo = null,
        )
        try {
            sdk { timeline.sendImage(params, null, info).use { it.join() } }
        } finally {
            info.destroy()
        }
    }

    /** Stops the timeline listener and frees the underlying `Timeline` -- call when the
     * thread screen closes, so this room's diff subscription doesn't keep running (and
     * retaining native memory) after the view that cares about it is gone. */
    fun close() {
        listenerHandle?.cancel()
        listenerHandle?.close()
        timeline.close()
    }

    @Synchronized
    private fun apply(diffs: List<TimelineDiff>) {
        for (diff in diffs) {
            when (diff) {
                is TimelineDiff.Append -> items.addAll(diff.values.map(::toChatMessage))
                is TimelineDiff.Clear -> items.clear()
                is TimelineDiff.PushFront -> items.add(0, toChatMessage(diff.value))
                is TimelineDiff.PushBack -> items.add(toChatMessage(diff.value))
                is TimelineDiff.PopFront -> if (items.isNotEmpty()) items.removeAt(0)
                is TimelineDiff.PopBack -> if (items.isNotEmpty()) items.removeAt(items.size - 1)
                is TimelineDiff.Insert -> items.add(diff.index.toInt(), toChatMessage(diff.value))
                is TimelineDiff.Set -> items[diff.index.toInt()] = toChatMessage(diff.value)
                is TimelineDiff.Remove -> items.removeAt(diff.index.toInt())
                is TimelineDiff.Truncate -> while (items.size > diff.length.toInt()) items.removeAt(items.size - 1)
                is TimelineDiff.Reset -> {
                    items.clear()
                    items.addAll(diff.values.map(::toChatMessage))
                }
            }
        }
        _messages.value = items.filterNotNull()
    }

    /** Converts (and immediately closes, freeing the native object) one `TimelineItem`. */
    private fun toChatMessage(item: TimelineItem): ChatMessage? {
        try {
            val event = item.asEvent() ?: return null
            val msgLike = (event.content as? TimelineItemContent.MsgLike)?.content ?: return null
            var image: ChatImage? = null
            var mentionLinks: List<ChatMentionLink> = emptyList()
            var mentionsMe = false
            val (body, isUndecryptable) = when (val kind = msgLike.kind) {
                is MsgLikeKind.Message -> when (val type = kind.content.msgType) {
                    is MessageType.Image -> {
                        image = ChatImage(
                            sourceJson = type.content.source.toJson(),
                            width = type.content.info?.width?.toInt(),
                            height = type.content.info?.height?.toInt(),
                        )
                        (type.content.caption ?: "") to false
                    }
                    is MessageType.File -> "📎 ${type.content.filename}" to false
                    is MessageType.Video -> "🎬 ${type.content.filename}" to false
                    is MessageType.Text -> {
                        val formatted = type.content.formatted?.takeIf { it.format is MessageFormat.Html }
                        mentionLinks = ChatMentions.links(formatted?.body)
                        val mentioned = kind.content.mentions?.userIds
                        mentionsMe = !event.isOwn && ownUserId != null &&
                            (mentioned?.contains(ownUserId) ?: mentionLinks.any { it.userId == ownUserId })
                        kind.content.body to false
                    }
                    else -> kind.content.body to false
                }
                is MsgLikeKind.UnableToDecrypt -> "" to true
                else -> return null
            }
            val replyTo = msgLike.inReplyTo?.let(::replyPreview)
            val reactions = msgLike.reactions.map { reaction ->
                ChatReaction(
                    key = reaction.key,
                    count = reaction.senders.size,
                    mine = ownUserId != null && reaction.senders.any { it.senderId == ownUserId },
                    others = reaction.senders.map { it.senderId }.distinct()
                        .filter { it != ownUserId }
                        .map { resolveDisplayName(it, null) },
                )
            }
            val readyProfile = event.senderProfile as? ProfileDetails.Ready
            val sdkDisplayName = readyProfile?.displayName?.takeIf { it.isNotBlank() }
            return ChatMessage(
                id = item.uniqueId().id,
                eventId = (event.eventOrTransactionId as? EventOrTransactionId.EventId)?.eventId,
                isOwn = event.isOwn,
                body = body,
                timestampMillis = event.timestamp.toLong(),
                senderId = if (event.isOwn) null else event.sender,
                senderDisplayName = if (event.isOwn) null else resolveDisplayName(event.sender, sdkDisplayName),
                senderAvatarUrl = if (event.isOwn) null else readyProfile?.avatarUrl,
                isUndecryptable = isUndecryptable,
                image = image,
                replyTo = replyTo,
                reactions = reactions,
                mentionLinks = mentionLinks,
                mentionsMe = mentionsMe,
            )
        } finally {
            item.close()
        }
    }

    private fun replyPreview(details: InReplyToDetails): ChatReplyPreview {
        try {
            val eventId = details.eventId()
            val ready = details.event() as? EmbeddedEventDetails.Ready
                ?: return ChatReplyPreview(eventId, null, "…")
            val profileName = (ready.senderProfile as? ProfileDetails.Ready)?.displayName?.takeIf { it.isNotBlank() }
            val message = ((ready.content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content
            val body = when {
                message == null -> ""
                message.msgType is MessageType.Image -> "📷"
                else -> message.body
            }
            return ChatReplyPreview(
                eventId = eventId,
                senderName = resolveDisplayName(ready.sender, profileName),
                body = body.lineSequence().firstOrNull { it.isNotBlank() } ?: body,
            )
        } finally {
            details.close()
        }
    }
}
