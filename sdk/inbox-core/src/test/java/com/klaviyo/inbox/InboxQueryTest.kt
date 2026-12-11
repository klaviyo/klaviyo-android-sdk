package com.klaviyo.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class InboxQueryTest {

    @Test
    fun `a query defaults to the first page of the default size`() {
        val query = InboxQuery()

        assertEquals(InboxQuery.DEFAULT_PAGE_SIZE, query.pageSize)
        assertEquals(null, query.cursor)
    }

    @Test
    fun `a query defaults to every message that is not archived`() {
        val query = InboxQuery()

        assertEquals(InboxReadFilter.ALL, query.readFilter)
        assertEquals(InboxArchiveFilter.ACTIVE, query.archiveFilter)
    }

    @Test
    fun `a query defaults to every type`() {
        assertEquals(null, InboxQuery().types)
    }

    @Test
    fun `queries with different types are not equal`() {
        val push = InboxQuery(types = setOf(InboxMessageType.PUSH))

        assertNotEquals(InboxQuery(), push)
        assertNotEquals(push, InboxQuery(types = setOf(InboxMessageType.UNKNOWN)))
        assertNotEquals(InboxQuery(), InboxQuery(types = emptySet()))
        assertEquals(push, InboxQuery(types = setOf(InboxMessageType.PUSH)))
        assertEquals(push.hashCode(), InboxQuery(types = setOf(InboxMessageType.PUSH)).hashCode())
    }

    @Test
    fun `a query keeps the types it was built with when the caller's set changes`() {
        val types = mutableSetOf(InboxMessageType.PUSH)
        val query = InboxQuery(types = types)

        types += InboxMessageType.UNKNOWN

        assertEquals(setOf(InboxMessageType.PUSH), query.types)
    }

    @Test
    fun `queries with different filters are not equal`() {
        assertNotEquals(InboxQuery(), InboxQuery(readFilter = InboxReadFilter.UNREAD))
        assertNotEquals(InboxQuery(), InboxQuery(archiveFilter = InboxArchiveFilter.ALL))
        assertEquals(
            InboxQuery(readFilter = InboxReadFilter.READ).hashCode(),
            InboxQuery(readFilter = InboxReadFilter.READ).hashCode()
        )
    }

    @Test
    fun `page size is clamped to the supported range`() {
        assertEquals(InboxQuery.MIN_PAGE_SIZE, InboxQuery(pageSize = 0).pageSize)
        assertEquals(InboxQuery.MIN_PAGE_SIZE, InboxQuery(pageSize = -5).pageSize)
        assertEquals(InboxQuery.MAX_PAGE_SIZE, InboxQuery(pageSize = 10_000).pageSize)
        assertEquals(37, InboxQuery(pageSize = 37).pageSize)
    }

    @Test
    fun `queries are equal when page size and cursor match`() {
        val cursor = InboxCursor("token")

        assertEquals(InboxQuery(10, cursor), InboxQuery(10, InboxCursor("token")))
        assertEquals(InboxQuery(10, cursor).hashCode(), InboxQuery(10, cursor).hashCode())
        assertNotEquals(InboxQuery(10, cursor), InboxQuery(11, cursor))
        assertNotEquals(InboxQuery(10, cursor), InboxQuery(10, null))
    }
}
