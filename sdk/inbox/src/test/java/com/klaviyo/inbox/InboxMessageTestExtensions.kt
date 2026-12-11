package com.klaviyo.inbox

/**
 * The push content of a message captured from a push, which is every message today
 */
internal val InboxMessage.push: PushContent
    get() = (content as InboxContent.Push).content
