package com.klaviyo.inbox

import com.klaviyo.core.Registry
import com.klaviyo.core.utils.JSONUtil.getStringNullable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The content of a push message, as stored in [InboxMessageEntity.contentJson]
 *
 * @property badge The push's app-icon badge count, when the payload sets one
 * @property receivedAt When this device captured the push, in epoch milliseconds
 */
internal data class InboxPushContentRecord(
    val title: String?,
    val body: String?,
    val media: InboxRecordMedia?,
    val actions: List<InboxRecordAction>,
    val customData: Map<String, String>,
    val badge: Int?,
    val receivedAt: Long
)

/**
 * Reads and writes the JSON in [InboxMessageEntity.contentJson]. The JSON layout is part of the
 * stored data, so a change to a key needs a migration.
 *
 * A damaged blob never fails a query or hides a message. Each piece of push content is read on its
 * own: a bad piece falls back to its default (no value, an empty list or map, or the send time for
 * [InboxPushContentRecord.receivedAt]) and the rest is kept. A warning is logged for each.
 */
internal object InboxContentCodec {
    private const val TITLE_KEY = "title"
    private const val BODY_KEY = "body"
    private const val MEDIA_KEY = "media"
    private const val ACTIONS_KEY = "actions"
    private const val CUSTOM_DATA_KEY = "customData"
    private const val BADGE_KEY = "badge"
    private const val RECEIVED_AT_KEY = "receivedAt"

    private const val URL_KEY = "url"
    private const val TYPE_KEY = "type"
    private const val ID_KEY = "id"
    private const val LABEL_KEY = "label"

    fun encode(content: InboxPushContentRecord): String = JSONObject()
        .put(TITLE_KEY, content.title ?: JSONObject.NULL)
        .put(BODY_KEY, content.body ?: JSONObject.NULL)
        .put(
            MEDIA_KEY,
            content.media?.let {
                JSONObject().put(URL_KEY, it.url).put(TYPE_KEY, it.type ?: JSONObject.NULL)
            } ?: JSONObject.NULL
        )
        .put(ACTIONS_KEY, JSONArray().apply { content.actions.forEach { put(it.toJson()) } })
        .put(CUSTOM_DATA_KEY, JSONObject(content.customData))
        .put(BADGE_KEY, content.badge ?: JSONObject.NULL)
        .put(RECEIVED_AT_KEY, content.receivedAt)
        .toString()

    /**
     * @param sentAt Stands in for the receive time when the stored one is missing or unreadable
     * @param fallbackTitle The title when the whole blob cannot be read, so the message keeps the
     *  text its envelope has
     * @param fallbackBody The body when the whole blob cannot be read
     */
    fun decodePush(
        json: String,
        sentAt: Long,
        fallbackTitle: String? = null,
        fallbackBody: String? = null
    ): InboxPushContentRecord {
        val obj = try {
            JSONObject(json)
        } catch (e: JSONException) {
            Registry.log.warning("Mobile Inbox could not read stored push content", e)
            return InboxPushContentRecord(
                title = fallbackTitle,
                body = fallbackBody,
                media = null,
                actions = emptyList(),
                customData = emptyMap(),
                badge = null,
                receivedAt = sentAt
            )
        }
        return InboxPushContentRecord(
            title = obj.piece(TITLE_KEY, null) { getStringNullable(TITLE_KEY) },
            body = obj.piece(BODY_KEY, null) { getStringNullable(BODY_KEY) },
            media = obj.piece(MEDIA_KEY, null) { readMedia() },
            actions = obj.piece(ACTIONS_KEY, emptyList()) { readActions() },
            customData = obj.piece(CUSTOM_DATA_KEY, emptyMap()) { readCustomData() },
            badge = obj.piece(BADGE_KEY, null) { if (isNull(BADGE_KEY)) null else getInt(BADGE_KEY) },
            receivedAt = obj.piece(RECEIVED_AT_KEY, sentAt) { getLong(RECEIVED_AT_KEY) }
        )
    }

    private inline fun <T> JSONObject.piece(key: String, default: T, read: JSONObject.() -> T): T =
        if (!has(key)) {
            default
        } else {
            try {
                read()
            } catch (e: JSONException) {
                Registry.log.warning("Mobile Inbox could not read stored push $key", e)
                default
            }
        }

    private fun JSONObject.readMedia(): InboxRecordMedia? {
        if (isNull(MEDIA_KEY)) return null
        val media = getJSONObject(MEDIA_KEY)
        return InboxRecordMedia(media.getString(URL_KEY), media.getStringNullable(TYPE_KEY))
    }

    /**
     * A button that cannot be read is skipped, the way capture skips one, so one bad button does
     * not remove the rest
     */
    private fun JSONObject.readActions(): List<InboxRecordAction> {
        val array = getJSONArray(ACTIONS_KEY)
        return (0 until array.length()).mapNotNull { index ->
            try {
                array.getJSONObject(index).toAction()
            } catch (e: JSONException) {
                Registry.log.warning("Mobile Inbox skipped an unreadable stored push action", e)
                null
            }
        }
    }

    private fun JSONObject.readCustomData(): Map<String, String> {
        val data = getJSONObject(CUSTOM_DATA_KEY)
        return data.keys().asSequence().associateWith { key ->
            data.get(key) as? String ?: throw JSONException(
                "Custom data value for $key is not text"
            )
        }
    }

    private fun InboxRecordAction.toJson() = JSONObject()
        .put(ID_KEY, id)
        .put(LABEL_KEY, label)
        .put(TYPE_KEY, destination.type)
        .put(URL_KEY, destination.url ?: JSONObject.NULL)

    private fun JSONObject.toAction() = InboxRecordAction(
        id = getString(ID_KEY),
        label = getString(LABEL_KEY),
        destination = InboxRecordDestination(getString(TYPE_KEY), getStringNullable(URL_KEY))
    )
}
