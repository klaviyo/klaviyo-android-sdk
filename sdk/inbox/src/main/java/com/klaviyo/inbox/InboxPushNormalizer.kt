package com.klaviyo.inbox

import com.google.firebase.messaging.RemoteMessage
import com.klaviyo.core.Constants
import com.klaviyo.core.Registry
import com.klaviyo.core.utils.JSONUtil.optNonBlankString
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.ActionButton
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.TapDestination
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.actionButtons
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.body
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.imageUrl
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoNotification
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.tapDestination
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.title
import java.net.URL
import org.json.JSONException
import org.json.JSONObject

/**
 * Maps a delivered Klaviyo push to an [InboxMessageEntity], reading fields through the same
 * accessors the system notification uses, so the inbox shows the same buttons and destinations.
 */
internal object InboxPushNormalizer {
    private const val IMAGE_TYPE_KEY = "image_type"
    private const val BADGE_KEY = "notification_count"
    private const val EXPIRES_AT_KEY = "expires_at"
    private const val MILLIS_PER_SECOND = 1000L

    private val THUMBNAIL_SCHEMES = setOf("http", "https")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp")
    private val IMAGE_MIME_TYPES = IMAGE_EXTENSIONS.map { "image/${if (it == "jpg") "jpeg" else it}" }
        .toSet()

    private const val TRANSMISSION_ID_KEY = "tm"
    private const val COMPANY_ID_KEY = "c"
    private const val PUSH_TOKEN_KEY = "pt"
    private const val TIMESTAMP_KEY = "timestamp"
    private const val SEND_TO_INBOX_KEY = "send_to_inbox"
    private val SEND_TO_INBOX_OPT_IN_VALUES = setOf("true", "1")

    /**
     * @return True only when the payload has a `send_to_inbox` of `true` or `1`, ignoring case and
     *  surrounding whitespace. Absent, `false`, `0` or unreadable values do not opt in to the inbox.
     */
    val RemoteMessage.sendsToInbox: Boolean
        get() = data[SEND_TO_INBOX_KEY]?.trim()?.lowercase() in SEND_TO_INBOX_OPT_IN_VALUES

    /**
     * A push is stored once it has all of:
     *  - `_k`, and a title or a body. Either counts as present when the key is there, even as an
     *    empty string, so only a push with neither key is dropped (`isKlaviyoNotification`).
     *  - `_k.tm`, as the message ID, and `_k.c`, as the company ID, each non-blank
     *  - `_k.timestamp` as a valid RFC 3339 time, to sort by
     *
     * Nothing else stops capture. A piece that cannot be read keeps its default: no value, an
     * empty list or map, and a button that cannot be read is skipped.
     *
     * @return The entity, or null when the push fails one of those checks
     */
    fun RemoteMessage.toInboxMessageEntity(receivedAt: Long): InboxMessageEntity? {
        if (!isKlaviyoNotification) return null

        val tracking = parseTracking(data[Constants.TRACKING_PARAMETER])
        val transmissionId = tracking?.optNonBlankString(TRANSMISSION_ID_KEY) ?: return null
        val companyId = tracking.optNonBlankString(COMPANY_ID_KEY) ?: return null
        val sentAt = Registry.clock.parseRfc3339(tracking.optNonBlankString(TIMESTAMP_KEY))
        if (sentAt == null) {
            Registry.log.warning(
                "Skipping inbox capture of push $transmissionId: missing or invalid timestamp"
            )
            return null
        }

        val mediaType = data[IMAGE_TYPE_KEY]?.takeIf { it.isNotBlank() }
        val media = imageUrl?.let { InboxRecordMedia(it.toString(), mediaType) }
        val content = InboxPushContentRecord(
            title = title,
            body = body,
            media = media,
            actions = actionButtons.orEmpty().map { it.toRecordAction() },
            customData = parseCustomData(data[Constants.KEY_VALUE_PAIRS]),
            badge = data[BADGE_KEY]?.trim()?.toIntOrNull(),
            receivedAt = receivedAt
        )

        return InboxMessageEntity(
            id = transmissionId,
            companyId = companyId,
            type = InboxMessageEntity.TYPE_PUSH,
            delivery = InboxMessageEntity.DELIVERY_CAPTURED,
            title = title,
            body = body,
            defaultDestination = tapDestination.toRecordDestination(),
            thumbnailUrl = imageUrl?.takeIf { it.isThumbnail(mediaType) }?.toString(),
            sentAt = sentAt,
            attributionJson = tracking.toString(),
            expiresAt = parseExpiresAt(data[EXPIRES_AT_KEY]),
            contentJson = InboxContentCodec.encode(content)
        )
    }

    /**
     * Reads the push's `expires_at` as an RFC 3339 timestamp, or as a whole number of epoch seconds,
     * which is how Klaviyo's push service writes it.
     *
     * @return Epoch milliseconds, or null when the value is absent, not positive, not one of those
     *  forms, or too large to convert
     */
    private fun parseExpiresAt(value: String?): Long? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val seconds = trimmed.toLongOrNull() ?: return Registry.clock.parseRfc3339(trimmed)
        return if (seconds > 0 && seconds <= Long.MAX_VALUE / MILLIS_PER_SECOND) {
            seconds * MILLIS_PER_SECOND
        } else {
            null
        }
    }

    /**
     * Reads the raw `key_value_pairs` rather than the system notification's parser, which turns a
     * boolean into `true` or `false` and would change what notifications hand to host apps.
     *
     * @return The pairs as text by the rule in [toStringMap], or an empty map when absent or
     *  malformed
     */
    private fun parseCustomData(json: String?): Map<String, String> = try {
        json?.let { JSONObject(it).toStringMap() }.orEmpty()
    } catch (_: JSONException) {
        // The exception message quotes the input, which is custom data, so it stays out of the log
        Registry.log.warning("Unable to parse Klaviyo push key-value pairs")
        emptyMap()
    }

    /**
     * An image the host can download for a list row: an http or https URL whose [mediaType] is an
     * image, or absent. A type is an image when it is an extension or a MIME type of jpg, jpeg,
     * png, gif or webp, in any case. The full media stays in the push content either way.
     */
    private fun URL.isThumbnail(mediaType: String?): Boolean {
        if (protocol.lowercase() !in THUMBNAIL_SCHEMES) return false
        val type = mediaType?.trim()?.lowercase() ?: return true
        return type in IMAGE_EXTENSIONS || type in IMAGE_MIME_TYPES
    }

    /**
     * @return The `_k` object with the device push token removed, or null when absent or malformed
     */
    private fun parseTracking(trackingJson: String?): JSONObject? = try {
        trackingJson?.let { JSONObject(it) }?.apply { remove(PUSH_TOKEN_KEY) }
    } catch (e: JSONException) {
        Registry.log.warning("Unable to parse Klaviyo push tracking data: ${e.message}")
        null
    }

    private fun TapDestination.toRecordDestination() = when (this) {
        is TapDestination.DeepLink -> InboxRecordDestination(
            Constants.ACTION_TYPE_DEEP_LINK,
            uri.toString()
        )
        is TapDestination.OpenUrl -> InboxRecordDestination(Constants.ACTION_TYPE_OPEN_URL, url)
        TapDestination.OpenApp -> InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null)
    }

    private fun ActionButton.toRecordAction() = InboxRecordAction(
        id = id,
        label = label,
        destination = when (this) {
            is ActionButton.DeepLink -> InboxRecordDestination(Constants.ACTION_TYPE_DEEP_LINK, url)
            is ActionButton.OpenUrl -> InboxRecordDestination(Constants.ACTION_TYPE_OPEN_URL, url)
            is ActionButton.OpenApp -> InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null)
        }
    )
}
