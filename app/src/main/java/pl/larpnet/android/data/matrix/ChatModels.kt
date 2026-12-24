package pl.larpnet.android.data.matrix

/**
 * One row in the chat room list -- [MatrixRepository.rooms]'s output shape, already resolved
 * to display-ready fields so `ChatViewModel`/`ChatScreen` never touch MatrixRustSDK types
 * directly (mirrors how [pl.larpnet.android.data.model.Conversation]/`Account` keep Messages'
 * UI layer decoupled from the raw Mastodon API JSON shape).
 */
data class ChatRoom(
    val id: String,
    val name: String,
    val preview: String?,
    val timestampMillis: Long?,
    /** Unread count, Synapse's own notification count (`RoomInfo.notificationCount`) -- drives
     * the room row's unread styling and the chat entry point's badge. Always 0 for a [muted]
     * room, same as Synapse's own notification count (and so every other client's badge). */
    val unreadCount: Int = 0,
    /** Muted via the shared per-room mute (`POST larpnet_matrix/mute`, a Matrix push rule) --
     * see [MatrixRepository.muteStates]. */
    val muted: Boolean = false,
    /** Epoch millis a timed mute ends, null when permanent or not muted. */
    val mutedUntilMillis: Long? = null,
    /** `mxc://` room avatar, from `Room.avatarUrl()` (falling back to the 1:1 hero's own avatar
     * when the room itself has none) -- resolved to a real image via
     * [MatrixRepository.avatarThumbnail], not just an initials placeholder. */
    val avatarUrl: String? = null,
    /** The other member's mxid for a 1:1 room without its own avatar, null otherwise -- the
     * Friendica profile photo is looked up from this first (see
     * [MatrixRepository.friendicaAvatarUrl]). */
    val peerUserId: String? = null,
    /** The other member's mxid for ANY 1:1 room, regardless of avatar state -- unlike
     * [peerUserId] (which is deliberately null whenever the room already has its own avatar, to
     * keep that field's avatar-source-priority meaning), this is for ranking/identifying DM
     * partners (see [MatrixRepository.suggestedDmNicknames]), not avatar lookup. */
    val dmPeerUserId: String? = null,
    /** An invite not accepted yet (one from another server, or a local one whose auto-join
     * failed): the row shows [inviterName] instead of a preview, and opening it offers
     * Accept / Decline (see [MatrixRepository.pendingInvite]). */
    val isInvite: Boolean = false,
    val inviterName: String? = null,
)

/** A room this account is invited to but hasn't joined: [roomName] is the room's own name from
 * the invite (a DM invite has none, so then the inviter's name), [isLocal] whether the inviter
 * is on this homeserver (those are joined without asking, see `acceptLocalInvites`). */
data class ChatInvite(
    val roomId: String,
    val roomName: String,
    val inviterName: String?,
    val isLocal: Boolean,
)

/** One message in a room's timeline -- [ChatTimelineHandle]'s output shape. */
data class ChatMessage(
    val id: String,
    /** The Matrix event id, null while a local echo is still sending -- what read receipts
     * point at (see [ChatTimelineHandle.sendReadReceipt]). */
    val eventId: String? = null,
    val isOwn: Boolean,
    val body: String,
    val timestampMillis: Long,
    /** Sender mxid and display name, from `EventTimelineItem.sender`/`senderProfile` -- null
     * for [isOwn] messages. Used to attribute and cluster incoming messages by sender in group
     * rooms. */
    val senderId: String? = null,
    val senderDisplayName: String? = null,
    /** `mxc://` sender avatar from the same `senderProfile`, null for [isOwn] messages. */
    val senderAvatarUrl: String? = null,
    /** True for a message whose content the SDK couldn't decrypt (missing/not-yet-restored
     * room key). `ChatThreadScreen` renders this as a distinct inline note instead of a normal
     * bubble; [body] is empty and unused in this case. */
    val isUndecryptable: Boolean = false,
    /** Set for an `m.image` message; [body] is then its caption (usually empty). */
    val image: ChatImage? = null,
    /** The message this one replies to (Matrix `m.in_reply_to`), shown quoted above the text. */
    val replyTo: ChatReplyPreview? = null,
    /** Emoji reactions (`m.reaction`), in the order the SDK reports them. */
    val reactions: List<ChatReaction> = emptyList(),
    /** @mention links in the message's HTML, shown highlighted (see [ChatMentions]). */
    val mentionLinks: List<ChatMentionLink> = emptyList(),
    /** The message mentions you (`m.mentions`, which includes replies to you). */
    val mentionsMe: Boolean = false,
)

/** The quoted message above a reply. [body] is a one-line preview; null [senderName] while the
 * SDK is still fetching the original. */
data class ChatReplyPreview(val eventId: String, val senderName: String?, val body: String)

/**
 * One emoji under a message: how many people used it and whether you did (tapping toggles yours).
 * [others] are the display names of everyone else who used it, in order (long press shows them).
 */
data class ChatReaction(val key: String, val count: Int, val mine: Boolean, val others: List<String> = emptyList())

/** An image message's media, display-ready -- loaded via [MatrixRepository.chatImage]. */
data class ChatImage(
    /** `MediaSource.toJson()`: the FFI object is closed with its timeline item (see
     * [ChatTimelineHandle]), and for an encrypted room it's what carries the decryption key --
     * so it's kept whole, never reduced to its `mxc://` URL. */
    val sourceJson: String,
    val width: Int? = null,
    val height: Int? = null,
)

/** One other member of a room, display-ready -- [MatrixRepository.roomInfo]'s member list. */
data class ChatRoomMember(
    val userId: String,
    val displayName: String,
    val avatarUrl: String?,
)

/** [MatrixRepository.roomInfo]'s output shape -- mirrors the web client's `RoomInfoModal.jsx`
 * (`others`/`isGroup`/`room.name`). */
data class ChatRoomInfo(
    val roomId: String,
    val rawName: String,
    val isGroup: Boolean,
    val members: List<ChatRoomMember>,
    /** The room's own `mxc://` avatar, if one is set (group rooms only, in practice). */
    val avatarUrl: String? = null,
)

/** A decrypted chat push, ready for `PushNotifications.postChatMessage` -- see
 * [MatrixRepository.notificationPreview]. */
data class ChatNotificationContent(
    val roomId: String,
    val eventId: String,
    val senderName: String,
    /** Room name for group rooms, null for a 1:1 DM. */
    val roomName: String?,
    val body: String,
    /** Generic text shown because the event couldn't be decrypted in time -- see
     * [pl.larpnet.android.push.ChatNotificationStore.Line.placeholder]. */
    val placeholder: Boolean = false,
)
