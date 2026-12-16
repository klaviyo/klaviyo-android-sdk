package com.klaviyo.inbox

import androidx.annotation.RestrictTo
import java.util.Collections
import java.util.Objects

/**
 * Which messages are returned by [InboxQuery.readFilter]
 */
enum class InboxReadFilter {
    /** Read and unread messages */
    ALL,

    /** Unread messages */
    UNREAD,

    /** Read messages */
    READ
}

/**
 * Which messages are returned by [InboxQuery.archiveFilter]
 */
enum class InboxArchiveFilter {
    /** Messages that are not archived */
    ACTIVE,

    /** Archived messages */
    ARCHIVED,

    /** Archived and not archived messages */
    ALL
}

/**
 * Which page of the inbox to fetch. Pages run newest first, by send time or by the time this device
 * received the push when the send time is unknown.
 *
 * The filters narrow the messages the pages are made of. By default a page holds every message that
 * is not archived, read or unread, of every type.
 *
 * An app that displays only some message types should pass [types], for example
 * `setOf(InboxMessageType.PUSH)`. The default includes [InboxMessageType.UNKNOWN], which holds
 * messages of a type this version of the SDK has no case for.
 *
 * @param pageSize Messages per page, clamped to [MIN_PAGE_SIZE]..[MAX_PAGE_SIZE]
 * @property cursor [InboxPage.nextCursor] from the previous page, or null for the first page. A
 *  cursor only continues the query it came from, so a query with a cursor must carry the same
 *  filters as the one that returned it.
 * @property readFilter Whether read messages, unread messages or both are returned
 * @property archiveFilter Whether archived messages, messages that are not archived or both are
 *  returned
 * @property types Which message types are returned, or null for every type, including
 *  [InboxMessageType.UNKNOWN]. An empty set returns nothing. A cursor only continues the query it
 *  came from, so it also needs the same types.
 */
class InboxQuery @JvmOverloads constructor(
    pageSize: Int = DEFAULT_PAGE_SIZE,
    val cursor: InboxCursor? = null,
    val readFilter: InboxReadFilter = InboxReadFilter.ALL,
    val archiveFilter: InboxArchiveFilter = InboxArchiveFilter.ACTIVE,
    types: Set<InboxMessageType>? = null
) {
    val pageSize: Int = pageSize.coerceIn(MIN_PAGE_SIZE, MAX_PAGE_SIZE)

    val types: Set<InboxMessageType>? = types?.unmodifiableCopy()

    override fun equals(other: Any?): Boolean = other is InboxQuery &&
        pageSize == other.pageSize &&
        cursor == other.cursor &&
        readFilter == other.readFilter &&
        archiveFilter == other.archiveFilter &&
        types == other.types

    override fun hashCode(): Int = Objects.hash(pageSize, cursor, readFilter, archiveFilter, types)

    override fun toString(): String = "InboxQuery(pageSize=$pageSize, cursor=$cursor, " +
        "readFilter=$readFilter, archiveFilter=$archiveFilter, types=$types)"

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val MIN_PAGE_SIZE = 1
        const val MAX_PAGE_SIZE = 100
    }
}

/**
 * Which messages a bulk state change applies to, by read state, archived state and type. Build one
 * with [where], or use [ALL_MESSAGES] for every message, read or unread, archived or not, of every
 * type.
 *
 * Unlike [InboxQuery], which leaves archived messages out unless it asks for them, a filter has no
 * default: the host always says which messages it means.
 *
 * @property readFilter Whether read messages, unread messages or both are matched
 * @property archiveFilter Whether archived messages, messages that are not archived or both are
 *  matched
 * @property types Which message types are matched, or null for every type, including
 *  [InboxMessageType.UNKNOWN]. An empty set matches nothing.
 */
class InboxFilter private constructor(
    val readFilter: InboxReadFilter,
    val archiveFilter: InboxArchiveFilter,
    types: Set<InboxMessageType>?
) {
    val types: Set<InboxMessageType>? = types?.unmodifiableCopy()

    override fun equals(other: Any?): Boolean = other is InboxFilter &&
        readFilter == other.readFilter &&
        archiveFilter == other.archiveFilter &&
        types == other.types

    override fun hashCode(): Int = Objects.hash(readFilter, archiveFilter, types)

    override fun toString(): String =
        "InboxFilter(readFilter=$readFilter, archiveFilter=$archiveFilter, types=$types)"

    companion object {
        /**
         * Every message: read and unread, archived and not archived
         */
        @JvmField
        val ALL_MESSAGES = InboxFilter(InboxReadFilter.ALL, InboxArchiveFilter.ALL, null)

        /**
         * The messages that match both [read] and [archive], of every type
         */
        @JvmStatic
        fun where(read: InboxReadFilter, archive: InboxArchiveFilter): InboxFilter =
            InboxFilter(read, archive, null)

        /**
         * The messages that match [read], [archive] and one of [types]. A null [types] matches
         * every type, including [InboxMessageType.UNKNOWN], and an empty set matches nothing.
         */
        @JvmStatic
        fun where(
            read: InboxReadFilter,
            archive: InboxArchiveFilter,
            types: Set<InboxMessageType>?
        ): InboxFilter = InboxFilter(read, archive, types)
    }
}

/**
 * @property nextCursor Pass in [InboxQuery.cursor] for the next page. Null on the last page.
 */
class InboxPage
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    val messages: List<InboxMessage>,
    val nextCursor: InboxCursor?
) {
    override fun equals(other: Any?): Boolean =
        other is InboxPage && messages == other.messages && nextCursor == other.nextCursor

    override fun hashCode(): Int = Objects.hash(messages, nextCursor)

    override fun toString(): String = "InboxPage(messages=$messages, nextCursor=$nextCursor)"
}

/**
 * An opaque position in the inbox.
 *
 * @property token Save this value unchanged to reconstruct a cursor returned by
 *  [InboxPage.nextCursor]. [MobileInbox.fetchPage] validates the token when passed back.
 */
class InboxCursor(val token: String) {
    override fun equals(other: Any?): Boolean = other is InboxCursor && token == other.token

    override fun hashCode(): Int = token.hashCode()

    override fun toString(): String = "InboxCursor($token)"
}

/**
 * A copy that neither the caller's later changes to the original nor a Java caller of the getter
 * can alter, since a query's scope must stay what it was built with
 */
private fun Set<InboxMessageType>.unmodifiableCopy(): Set<InboxMessageType> =
    Collections.unmodifiableSet(LinkedHashSet(this))
