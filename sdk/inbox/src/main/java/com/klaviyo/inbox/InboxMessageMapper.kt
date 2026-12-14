package com.klaviyo.inbox

import com.klaviyo.core.Registry
import org.json.JSONException
import org.json.JSONObject

/**
 * Maps a stored row to the public model, so Room entities never leave the module
 */
internal fun InboxMessageEntity.toInboxMessage() = InboxMessage(
    id = id,
    content = toInboxContent(),
    title = title,
    body = body,
    thumbnailUrl = thumbnailUrl,
    defaultDestination = defaultDestination.toInboxDestination(),
    sentAt = sentAt,
    delivery = InboxMessageDelivery.fromRawValue(delivery),
    state = InboxMessageState(isRead = isRead, isArchived = isArchived, updatedAt = updatedAt),
    attribution = attributionJson.toAttributionMap(),
    expiresAt = expiresAt,
    attributionJson = attributionJson
)

/**
 * Reads the stored content according to [InboxMessageEntity.type]. A type this version has no case
 * for keeps its raw type and JSON. A push whose stored content cannot be read keeps the title and
 * body of its envelope and has no actions, custom data, media or badge.
 */
private fun InboxMessageEntity.toInboxContent(): InboxContent = when (type) {
    InboxMessageEntity.TYPE_PUSH -> {
        val push = InboxContentCodec.decodePush(contentJson, sentAt, title, body)
        InboxContent.Push(
            PushContent(
                title = push.title,
                body = push.body,
                media = push.media?.let { InboxMedia(it.url, it.type) },
                actions = push.actions.map {
                    InboxAction(it.id, it.label, it.destination.toInboxDestination())
                },
                customData = push.customData,
                badge = push.badge,
                receivedAt = push.receivedAt
            )
        )
    }
    else -> InboxContent.Unknown(type, contentJson)
}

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
