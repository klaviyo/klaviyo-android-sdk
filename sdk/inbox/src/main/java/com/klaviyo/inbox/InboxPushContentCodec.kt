package com.klaviyo.inbox

import com.klaviyo.core.Registry
import com.klaviyo.core.utils.JSONUtil.getStringNullable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The content of a push message, the part of its row that is stored as [InboxMessageEntity.contentJson]
 *
 * @property customData The push's custom key-value pairs
 * @property actions The push's buttons
 * @property collapseId The push's notification tag
 * @property badge The push's app-icon badge count, when the payload sets one
 */
internal data class InboxPushContent(
    val customData: Map<String, String> = emptyMap(),
    val actions: List<InboxRecordAction> = emptyList(),
    val collapseId: String? = null,
    val badge: Int? = null
)

/**
 * Reads and writes [InboxPushContent] as the JSON in [InboxMessageEntity.contentJson]. The JSON
 * layout is part of the stored data, so a change to a key needs a migration.
 *
 * Stored text that no longer parses reads back as empty content, so one bad row cannot fail a
 * query.
 */
internal object InboxPushContentCodec {
    private const val CUSTOM_DATA_KEY = "customData"
    private const val ACTIONS_KEY = "actions"
    private const val COLLAPSE_ID_KEY = "collapseId"
    private const val BADGE_KEY = "badge"

    private const val ID_KEY = "id"
    private const val LABEL_KEY = "label"
    private const val TYPE_KEY = "type"
    private const val URL_KEY = "url"

    fun encode(content: InboxPushContent): String = JSONObject()
        .put(CUSTOM_DATA_KEY, JSONObject(content.customData))
        .put(ACTIONS_KEY, JSONArray().apply { content.actions.forEach { put(it.toJson()) } })
        .put(COLLAPSE_ID_KEY, content.collapseId ?: JSONObject.NULL)
        .put(BADGE_KEY, content.badge ?: JSONObject.NULL)
        .toString()

    fun decode(json: String): InboxPushContent = try {
        val obj = JSONObject(json)
        val customData = obj.optJSONObject(CUSTOM_DATA_KEY)
        val actions = obj.optJSONArray(ACTIONS_KEY)
        InboxPushContent(
            customData = customData?.keys()?.asSequence()
                ?.associateWith { customData.getString(it) }.orEmpty(),
            actions = actions?.let { array ->
                List(array.length()) { array.getJSONObject(it).toAction() }
            }.orEmpty(),
            collapseId = obj.getStringNullable(COLLAPSE_ID_KEY),
            badge = if (obj.isNull(BADGE_KEY)) null else obj.getInt(BADGE_KEY)
        )
    } catch (e: JSONException) {
        Registry.log.warning("Mobile Inbox could not read stored message data", e)
        InboxPushContent()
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
