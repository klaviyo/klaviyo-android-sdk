package com.klaviyo.inbox

import androidx.annotation.RestrictTo
import com.klaviyo.core.Constants
import java.util.Objects

/**
 * What a tap on a message or one of its buttons does. The host performs the navigation, the SDK
 * never opens a destination on its own.
 */
class InboxDestinationType private constructor(val rawValue: String) {
    override fun equals(other: Any?): Boolean =
        other is InboxDestinationType && rawValue == other.rawValue

    override fun hashCode(): Int = rawValue.hashCode()

    override fun toString(): String = rawValue

    companion object {
        /** Open the app with no further navigation */
        @JvmField
        val OPEN_APP = InboxDestinationType(Constants.ACTION_TYPE_OPEN_APP)

        /** Route [InboxDestination.url] through the app's deep link handling */
        @JvmField
        val DEEP_LINK = InboxDestinationType(Constants.ACTION_TYPE_DEEP_LINK)

        /** Open [InboxDestination.url], one of the http, https, mailto, sms, smsto or tel schemes */
        @JvmField
        val OPEN_URL = InboxDestinationType(Constants.ACTION_TYPE_OPEN_URL)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @JvmStatic
        fun fromRawValue(rawValue: String) = InboxDestinationType(rawValue)
    }
}

/**
 * How the message reached this device. A raw-value type so a later release can add a value
 * without breaking a host's exhaustive `when`.
 */
class InboxMessageDelivery private constructor(val rawValue: String) {
    override fun equals(other: Any?): Boolean =
        other is InboxMessageDelivery && rawValue == other.rawValue

    override fun hashCode(): Int = rawValue.hashCode()

    override fun toString(): String = rawValue

    companion object {
        /** Captured on this device from a delivered push */
        @JvmField
        val CAPTURED = InboxMessageDelivery("captured")

        @JvmField
        val SERVER = InboxMessageDelivery("server")

        @JvmField
        val EXTERNAL = InboxMessageDelivery("external")

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        @JvmStatic
        fun fromRawValue(rawValue: String) = InboxMessageDelivery(rawValue)
    }
}

/**
 * @property url Null for [InboxDestinationType.OPEN_APP]
 */
class InboxDestination
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val type: InboxDestinationType,
    val url: String?
) {
    override fun equals(other: Any?): Boolean =
        other is InboxDestination && type == other.type && url == other.url

    override fun hashCode(): Int = Objects.hash(type, url)

    override fun toString(): String = "InboxDestination(type=$type, url=$url)"
}

/**
 * A button on a message
 *
 * @property id Identifies the selected button for metrics
 */
class InboxAction
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val id: String,
    val label: String,
    val destination: InboxDestination
) {
    override fun equals(other: Any?): Boolean = other is InboxAction &&
        id == other.id && label == other.label && destination == other.destination

    override fun hashCode(): Int = Objects.hash(id, label, destination)

    override fun toString(): String = "InboxAction(id=$id, label=$label, destination=$destination)"
}

/**
 * A message in the inbox: an envelope the list row draws from, plus typed [content] for the detail
 * view. A regular class rather than a data class so a later release can add a property without
 * breaking code compiled against an earlier version.
 *
 * @property id Opaque message ID, the push's transmission ID. Stable for the life of the message.
 * @property content The type-specific part of the message
 * @property title Title for a list row. May be a preview of the full title in [content].
 * @property body Body for a list row. May be a preview of the full body in [content].
 * @property thumbnailUrl An image the host can show in a list row. Null when the message has no
 *  image. The host downloads and caches it, only the URL is stored.
 * @property defaultDestination What tapping the message does
 * @property sentAt Server send time in epoch milliseconds, from the push's `_k.timestamp`. Always
 *  present: a push without a valid timestamp is not added to the inbox.
 * @property delivery How the message reached this device
 * @property state Whether the message has been read or archived
 * @property attribution Every entry of the push's `_k` tracking object except the device push
 *  token, with each value as text
 * @property expiresAt When the message expires, in epoch milliseconds. Null when it never
 *  expires. Not part of the public API.
 * @property attributionJson The push's full `_k` tracking object with the device push token
 *  removed, which click events draw their attribution fields from. Not part of the public API.
 */
class InboxMessage
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val id: String,
    val content: InboxContent,
    val title: String?,
    val body: String?,
    val thumbnailUrl: String?,
    val defaultDestination: InboxDestination,
    val sentAt: Long,
    val delivery: InboxMessageDelivery,
    val state: InboxMessageState,
    val attribution: Map<String, String>,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    val expiresAt: Long? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    val attributionJson: String? = null
) {
    /** The kind of message, derived from [content] */
    val type: InboxMessageType
        get() = content.type

    override fun equals(other: Any?): Boolean = other is InboxMessage &&
        id == other.id &&
        content == other.content &&
        title == other.title &&
        body == other.body &&
        thumbnailUrl == other.thumbnailUrl &&
        defaultDestination == other.defaultDestination &&
        sentAt == other.sentAt &&
        delivery == other.delivery &&
        state == other.state &&
        attribution == other.attribution &&
        expiresAt == other.expiresAt &&
        attributionJson == other.attributionJson

    override fun hashCode(): Int = Objects.hash(
        id, content, title, body, thumbnailUrl, defaultDestination, sentAt, delivery, state,
        attribution, expiresAt, attributionJson
    )

    override fun toString(): String = "InboxMessage(id=$id, type=$type, content=$content, " +
        "title=$title, body=$body, thumbnailUrl=$thumbnailUrl, " +
        "defaultDestination=$defaultDestination, sentAt=$sentAt, delivery=$delivery, " +
        "state=$state, attribution=$attribution, expiresAt=$expiresAt)"
}

/**
 * Whether the host has read or archived a message
 *
 * @property updatedAt When [isRead] or [isArchived] last changed, in epoch milliseconds. Null
 *  until one changes. Not part of the public API.
 */
class InboxMessageState
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val isRead: Boolean,
    val isArchived: Boolean,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    val updatedAt: Long? = null
) {
    override fun equals(other: Any?): Boolean = other is InboxMessageState &&
        isRead == other.isRead && isArchived == other.isArchived && updatedAt == other.updatedAt

    override fun hashCode(): Int = Objects.hash(isRead, isArchived, updatedAt)

    override fun toString(): String =
        "InboxMessageState(isRead=$isRead, isArchived=$isArchived, updatedAt=$updatedAt)"
}
