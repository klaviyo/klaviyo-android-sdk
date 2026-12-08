package com.klaviyo.inbox

/**
 * A stored inbox row for tests. Compiled into both the unit test and instrumented test source
 * sets, so each test overrides only the fields it asserts on.
 */
internal fun inboxMessageEntity(
    id: String = "tm-1",
    companyId: String = "company",
    title: String? = "Title $id",
    body: String? = null,
    defaultDestination: InboxRecordDestination = InboxRecordDestination("open_app", null),
    mediaUrl: String? = null,
    mediaType: String? = null,
    customData: Map<String, String> = emptyMap(),
    actions: List<InboxRecordAction> = emptyList(),
    receivedAt: Long = 1_000L,
    sentAt: Long = receivedAt,
    collapseId: String? = null,
    badge: Int? = null,
    attributionJson: String? = null,
    isRead: Boolean = false,
    isArchived: Boolean = false,
    expiresAt: Long? = null,
    updatedAt: Long? = null
) = InboxMessageEntity(
    id = id,
    companyId = companyId,
    type = InboxMessageEntity.TYPE_PUSH,
    delivery = InboxMessageEntity.DELIVERY_CAPTURED,
    title = title,
    body = body,
    defaultDestination = defaultDestination,
    mediaUrl = mediaUrl,
    mediaType = mediaType,
    sentAt = sentAt,
    receivedAt = receivedAt,
    attributionJson = attributionJson,
    isRead = isRead,
    isArchived = isArchived,
    expiresAt = expiresAt,
    updatedAt = updatedAt,
    contentJson = InboxPushContentCodec.encode(
        InboxPushContent(customData, actions, collapseId, badge)
    )
)
