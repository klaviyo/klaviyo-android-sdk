package com.klaviyo.inbox

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A delivered push, normalized and stored as one row of the inbox table.
 *
 * Every field the inbox queries, sorts or constrains on is a column. What only one kind of message
 * has is one JSON column, [contentJson], read according to [type].
 *
 * The push's `tm` is the primary key, so a repeat delivery of the same push is a conflict
 * rather than a second row, and a server copy of the message maps onto the same row.
 *
 * @property id The push's `tm`, the transmission ID
 * @property companyId The company that sent the push, from `_k.c`
 * @property type The kind of message as it was sent. A value this version of the SDK has no case
 *  for is kept as it is.
 * @property delivery How the message reached this device
 * @property thumbnailUrl An image for a list row, when the message has one
 * @property sentAt Server send time from `_k.timestamp`, in epoch milliseconds. Always present:
 *  a push without a valid timestamp is not captured. It is the sort key.
 * @property attributionJson The full `_k` tracking object with the device push token removed
 * @property expiresAt When the message expires, in epoch milliseconds, from the push's
 *  `expires_at`, which is an RFC 3339 timestamp or a whole number of epoch seconds. Null when the
 *  push has no valid value, which means it never expires.
 * @property updatedAt When the host last changed [isRead] or [isArchived], in epoch milliseconds.
 *  Null until the host changes one, so a captured message leaves it null and null means never
 *  changed. One value covers both states, so a later sync cannot tell which of the two changed
 *  last.
 * @property contentJson The type-specific content as JSON text, read by [InboxContentCodec]
 */
@Entity(
    tableName = InboxMessageEntity.TABLE_NAME,
    indices = [Index(value = ["companyId", "sentAt", "id"])]
)
internal data class InboxMessageEntity(
    @PrimaryKey val id: String,
    val companyId: String,
    val type: String,
    val delivery: String,
    val title: String?,
    val body: String?,
    @Embedded(prefix = "defaultDestination_") val defaultDestination: InboxRecordDestination,
    val thumbnailUrl: String?,
    val sentAt: Long,
    val attributionJson: String?,
    val isRead: Boolean = false,
    val isArchived: Boolean = false,
    val expiresAt: Long? = null,
    val updatedAt: Long? = null,
    val contentJson: String
) {
    /**
     * Whether the message has expired at [now], in epoch milliseconds. The boundary is inclusive,
     * and a message with no [expiresAt] never expires.
     */
    fun hasExpiredAt(now: Long): Boolean = expiresAt?.let { it <= now } ?: false

    companion object {
        const val TABLE_NAME = "inbox_message"

        /** The [type] of a message captured from a push */
        const val TYPE_PUSH = "push"

        /** The [delivery] of a message captured on this device from a push */
        const val DELIVERY_CAPTURED = "captured"
    }
}

/**
 * What a tap does
 *
 * @property type One of the `ACTION_TYPE_*` values in [com.klaviyo.core.Constants]
 * @property url Set for deep links and external URLs, null for open-app
 */
internal data class InboxRecordDestination(val type: String, val url: String?)

internal data class InboxRecordAction(
    val id: String,
    val label: String,
    val destination: InboxRecordDestination
)

/**
 * The media of a push as stored
 *
 * @property type The media type as the push sent it, such as `png` or `image/png`
 */
internal data class InboxRecordMedia(val url: String, val type: String?)
