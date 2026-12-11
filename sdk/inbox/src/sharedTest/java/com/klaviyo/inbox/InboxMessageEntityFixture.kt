package com.klaviyo.inbox

/**
 * A stored inbox row for tests. Compiled into both the unit test and instrumented test source
 * sets, so each test overrides only the fields it asserts on.
 *
 * The push content (full title and body, media, buttons, custom data, badge and receive time) is
 * written into the content blob, so a test sets it with the same parameters it would read it by.
 */
internal fun inboxMessageEntity(
    id: String = "tm-1",
    companyId: String = "company",
    type: String = InboxMessageEntity.TYPE_PUSH,
    delivery: String = InboxMessageEntity.DELIVERY_CAPTURED,
    title: String? = "Title $id",
    body: String? = null,
    defaultDestination: InboxRecordDestination = InboxRecordDestination("open_app", null),
    mediaUrl: String? = null,
    mediaType: String? = null,
    thumbnailUrl: String? = mediaUrl,
    customData: Map<String, String> = emptyMap(),
    actions: List<InboxRecordAction> = emptyList(),
    receivedAt: Long = 1_000L,
    sentAt: Long = receivedAt,
    badge: Int? = null,
    attributionJson: String? = null,
    isRead: Boolean = false,
    isArchived: Boolean = false,
    expiresAt: Long? = null,
    updatedAt: Long? = null,
    contentJson: String = InboxContentCodec.encode(
        InboxPushContentRecord(
            title = title,
            body = body,
            media = mediaUrl?.let { InboxRecordMedia(it, mediaType) },
            actions = actions,
            customData = customData,
            badge = badge,
            receivedAt = receivedAt
        )
    )
) = InboxMessageEntity(
    id = id,
    companyId = companyId,
    type = type,
    delivery = delivery,
    title = title,
    body = body,
    defaultDestination = defaultDestination,
    thumbnailUrl = thumbnailUrl,
    sentAt = sentAt,
    attributionJson = attributionJson,
    isRead = isRead,
    isArchived = isArchived,
    expiresAt = expiresAt,
    updatedAt = updatedAt,
    contentJson = contentJson
)

/**
 * The push content stored in the row, read the way the mapper reads it
 */
internal fun InboxMessageEntity.pushContent() = InboxContentCodec.decodePush(contentJson, sentAt)
