package com.klaviyo.inbox

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One message of the inbox table: an envelope of columns the store queries, sorts or constrains,
 * plus the content that depends on the message [type], stored as JSON in [contentJson]. A new
 * content type adds JSON, not columns, so it needs no schema change.
 *
 * The message ID is the primary key, so a repeat delivery of the same message is a conflict
 * rather than a second row. For a captured push it is the push's `tm`.
 *
 * @property id The message ID
 * @property companyId The company that sent the message, from a push's `_k.c`
 * @property type What kind of content the message carries, one of the `TYPE_*` values. Stored as
 *  the raw string so a value this SDK version doesn't know still reads back.
 * @property delivery How the message reached the store, one of the `DELIVERY_*` values
 * @property contentJson The type-specific content. For [TYPE_PUSH] see [InboxPushContentCodec].
 * @property receivedAt When this device captured the message, in epoch milliseconds
 * @property sentAt Server send time in epoch milliseconds, from a push's `_k.timestamp`. Always
 *  present: a push without a valid timestamp is not captured. It is the sort key.
 * @property attributionJson The full `_k` tracking object with the device push token removed
 * @property expiresAt When the server expires the message, in epoch milliseconds. Null when the
 *  message has no known expiry, such as one captured from a push.
 * @property updatedAt When the host last changed [isRead] or [isArchived], in epoch milliseconds.
 *  Null until the host changes one, so a captured message leaves it null and null means never
 *  changed. One value covers both states, so a later sync cannot tell which of the two changed
 *  last.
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
    val mediaUrl: String?,
    val mediaType: String?,
    val sentAt: Long,
    val receivedAt: Long,
    val attributionJson: String?,
    val isRead: Boolean = false,
    val isArchived: Boolean = false,
    val expiresAt: Long? = null,
    val updatedAt: Long? = null,
    val contentJson: String
) {
    companion object {
        const val TABLE_NAME = "inbox_message"

        const val TYPE_PUSH = "push"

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
