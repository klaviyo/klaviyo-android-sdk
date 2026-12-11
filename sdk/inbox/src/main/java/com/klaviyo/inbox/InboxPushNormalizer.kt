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
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.keyValuePairs
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.tapDestination
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.title
import org.json.JSONException
import org.json.JSONObject

/**
 * Maps a delivered Klaviyo push to an [InboxMessageEntity], reading fields through the same
 * accessors the system notification uses, so the inbox shows the same buttons and destinations.
 */
internal object InboxPushNormalizer {
    private const val IMAGE_TYPE_KEY = "image_type"
    private const val BADGE_KEY = "notification_count"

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
     * @return The entity, or null when the message isn't a Klaviyo notification or its tracking
     *  data has no `tm` to use as the message ID, no `c` to use as the company ID, or no valid `timestamp`
     *  to sort by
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

        val media = imageUrl?.toString()?.let {
            InboxRecordMedia(it, data[IMAGE_TYPE_KEY]?.takeIf { type -> type.isNotBlank() })
        }
        val content = InboxPushContentRecord(
            title = title,
            body = body,
            media = media,
            actions = actionButtons.orEmpty().map { it.toRecordAction() },
            customData = keyValuePairs.orEmpty(),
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
            thumbnailUrl = media?.url,
            sentAt = sentAt,
            attributionJson = tracking.toString(),
            contentJson = InboxContentCodec.encode(content)
        )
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
