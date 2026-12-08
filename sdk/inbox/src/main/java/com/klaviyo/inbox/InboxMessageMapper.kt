package com.klaviyo.inbox

/**
 * Maps a stored row to the public model, so Room entities never leave the module
 */
internal fun InboxMessageEntity.toInboxMessage(): InboxMessage {
    val content = InboxPushContentCodec.decode(contentJson)
    return InboxMessage(
        id = id,
        title = title,
        body = body,
        defaultDestination = defaultDestination.toInboxDestination(),
        mediaUrl = mediaUrl,
        mediaType = mediaType,
        customData = content.customData,
        actions = content.actions.map {
            InboxAction(it.id, it.label, it.destination.toInboxDestination())
        },
        sentAt = sentAt,
        receivedAt = receivedAt,
        collapseId = content.collapseId,
        badge = content.badge,
        isRead = isRead,
        isArchived = isArchived,
        source = InboxMessageSource.CAPTURED,
        attributionJson = attributionJson
    )
}

private fun InboxRecordDestination.toInboxDestination() =
    InboxDestination(InboxDestinationType.fromRawValue(type), url)
