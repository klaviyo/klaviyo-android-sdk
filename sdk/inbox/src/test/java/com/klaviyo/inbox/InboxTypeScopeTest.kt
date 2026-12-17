package com.klaviyo.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTypeScopeTest {

    @Test
    fun `no types means every row`() {
        assertSame(InboxTypeScope.ALL, InboxTypeScope.of(null))
        assertTrue(InboxTypeScope.of(null).matchesAll)
    }

    @Test
    fun `naming every type is the same scope as naming none`() {
        val everyType = InboxTypeScope.of(InboxMessageType.values().toSet())

        assertTrue(everyType.matchesAll)
        assertEquals(InboxTypeScope.ALL.key, everyType.key)
    }

    @Test
    fun `push names the push type and leaves unknown rows out`() {
        val scope = InboxTypeScope.of(setOf(InboxMessageType.PUSH))

        assertFalse(scope.matchesAll)
        assertEquals(listOf(InboxMessageEntity.TYPE_PUSH), scope.named)
        assertFalse(scope.includeUnknown)
    }

    @Test
    fun `unknown names no stored type and matches the rows outside the known list`() {
        val scope = InboxTypeScope.of(setOf(InboxMessageType.UNKNOWN))

        assertFalse(scope.matchesAll)
        assertTrue(scope.named.isEmpty())
        assertTrue(scope.includeUnknown)
    }

    @Test
    fun `the every-type scope names every known type and includes the rest`() {
        assertEquals(InboxTypeScope.KNOWN_TYPES, InboxTypeScope.ALL.named)
        assertTrue(InboxTypeScope.ALL.includeUnknown)
    }

    @Test
    fun `the SQL list of known types is the list of known types`() {
        assertEquals(
            InboxTypeScope.KNOWN_TYPES.joinToString(",") { "'$it'" },
            InboxMessageDao.KNOWN_TYPES_SQL
        )
    }

    @Test
    fun `an empty set matches no row`() {
        val scope = InboxTypeScope.of(emptySet())

        assertFalse(scope.matchesAll)
        assertTrue(scope.named.isEmpty())
        assertFalse(scope.includeUnknown)
    }

    @Test
    fun `the keys of the scopes that match every row and no row are named`() {
        assertEquals("*", InboxTypeScope.of(null).key)
        assertEquals("none", InboxTypeScope.of(emptySet()).key)
    }

    @Test
    fun `the key is the same whatever order the types came in`() {
        assertEquals(
            InboxTypeScope.of(linkedSetOf(InboxMessageType.PUSH, InboxMessageType.UNKNOWN)).key,
            InboxTypeScope.of(linkedSetOf(InboxMessageType.UNKNOWN, InboxMessageType.PUSH)).key
        )
    }

    @Test
    fun `different scopes have different keys`() {
        val keys = listOf(
            null,
            setOf(InboxMessageType.PUSH),
            setOf(InboxMessageType.UNKNOWN),
            emptySet()
        ).map { InboxTypeScope.of(it).key }

        assertEquals(keys.size, keys.toSet().size)
    }
}
