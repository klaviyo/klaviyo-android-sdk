package com.klaviyo.inbox

import androidx.annotation.RestrictTo
import java.util.Objects

/**
 * The kind of a message. A new kind ships in a major version, because queries cover every kind
 * unless the host narrows them.
 */
enum class InboxMessageType {
    /** A push notification */
    PUSH,

    /** A kind this version of the SDK has no case for */
    UNKNOWN
}

/**
 * The type-specific part of a message
 */
sealed class InboxContent {
    /** The [InboxMessageType] of this content */
    abstract val type: InboxMessageType

    /**
     * A captured push notification
     */
    class Push
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    constructor(val content: PushContent) : InboxContent() {
        override val type: InboxMessageType get() = InboxMessageType.PUSH

        override fun equals(other: Any?): Boolean = other is Push && content == other.content

        override fun hashCode(): Int = content.hashCode()

        override fun toString(): String = "Push(content=$content)"
    }

    /**
     * A message whose type this version of the SDK has no case for. The message stays visible so
     * the host can show the envelope, and the content is kept as sent.
     *
     * @property rawType The type string as stored
     * @property json The content as JSON text, verbatim
     */
    class Unknown
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    constructor(val rawType: String, val json: String) : InboxContent() {
        override val type: InboxMessageType get() = InboxMessageType.UNKNOWN

        override fun equals(other: Any?): Boolean =
            other is Unknown && rawType == other.rawType && json == other.json

        override fun hashCode(): Int = Objects.hash(rawType, json)

        override fun toString(): String = "Unknown(rawType=$rawType, json=$json)"
    }
}

/**
 * The content of a push message
 *
 * @property title The full title
 * @property body The full body
 * @property badge The push's app-icon badge count. The inbox's own unread count is
 *  [MobileInbox.fetchUnreadCount].
 * @property receivedAt When this device captured the push, in epoch milliseconds. Set once and
 *  never changed by a later read or archive.
 */
class PushContent
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val title: String?,
    val body: String?,
    val media: InboxMedia?,
    val actions: List<InboxAction>,
    val customData: Map<String, String>,
    val badge: Int?,
    val receivedAt: Long
) {
    override fun equals(other: Any?): Boolean = other is PushContent &&
        title == other.title &&
        body == other.body &&
        media == other.media &&
        actions == other.actions &&
        customData == other.customData &&
        badge == other.badge &&
        receivedAt == other.receivedAt

    override fun hashCode(): Int =
        Objects.hash(title, body, media, actions, customData, badge, receivedAt)

    override fun toString(): String = "PushContent(title=$title, body=$body, media=$media, " +
        "actions=$actions, customData=$customData, badge=$badge, receivedAt=$receivedAt)"
}

/**
 * An image or other media attached to a message. The host downloads and caches it.
 *
 * @property url Where to download the media
 * @property type The media type as the push sent it, such as `png` or `image/png`. Null when the
 *  push did not say.
 */
class InboxMedia
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(val url: String, val type: String?) {
    override fun equals(other: Any?): Boolean =
        other is InboxMedia && url == other.url && type == other.type

    override fun hashCode(): Int = Objects.hash(url, type)

    override fun toString(): String = "InboxMedia(url=$url, type=$type)"
}
