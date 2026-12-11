package com.klaviyo.inbox

import com.klaviyo.core.Registry
import org.json.JSONException
import org.json.JSONObject

/**
 * Maps a stored row to the public model, so Room entities never leave the module
 */
internal fun InboxMessageEntity.toInboxMessage() = InboxMessage(
    id = transmissionId,
    content = InboxContent.Push(
        PushContent(
            title = title,
            body = body,
            media = mediaUrl?.let { InboxMedia(it, mediaType) },
            actions = actions.map {
                InboxAction(it.id, it.label, it.destination.toInboxDestination())
            },
            customData = customData,
            badge = badge,
            receivedAt = receivedAt
        )
    ),
    title = title,
    body = body,
    thumbnailUrl = mediaUrl,
    defaultDestination = defaultDestination.toInboxDestination(),
    sentAt = sentAt,
    delivery = InboxMessageDelivery.CAPTURED,
    state = InboxMessageState(isRead = isRead, isArchived = isArchived, updatedAt = updatedAt),
    attribution = attributionJson.toAttributionMap(),
    expiresAt = expiresAt,
    attributionJson = attributionJson
)

private fun InboxRecordDestination.toInboxDestination() =
    InboxDestination(InboxDestinationType.fromRawValue(type), url)

/**
 * Every entry of the stored `_k` object with its value as text: a boolean is "1" or "0", a
 * number is its text, a nested value is compact JSON, and a null is dropped.
 */
private fun String?.toAttributionMap(): Map<String, String> {
    if (this == null) return emptyMap()
    return try {
        val json = JSONObject(this)
        buildMap {
            json.keys().forEach { key ->
                when (val value = json.get(key)) {
                    JSONObject.NULL -> Unit
                    is Boolean -> put(key, if (value) "1" else "0")
                    else -> put(key, value.toString())
                }
            }
        }
    } catch (e: JSONException) {
        Registry.log.warning("Stored inbox attribution is not valid JSON", e)
        emptyMap()
    }
}
