package com.klaviyo.inbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/**
 * Verifies the Mobile Inbox API is callable from Java without Kotlin-only types.
 */
public class MobileInboxJavaApiTest {

    @Test
    public void queryIsBuiltWithOverloadedConstructors() {
        assertEquals(20, new InboxQuery().getPageSize());
        assertEquals(5, new InboxQuery(5).getPageSize());
        InboxCursor cursor = new InboxCursor("token");
        assertEquals("token", cursor.getToken());
        assertEquals(cursor, new InboxQuery(10, cursor).getCursor());

        InboxQuery filtered = new InboxQuery(10, null, InboxReadFilter.UNREAD, InboxArchiveFilter.ARCHIVED);
        assertEquals(InboxReadFilter.UNREAD, filtered.getReadFilter());
        assertEquals(InboxArchiveFilter.ARCHIVED, filtered.getArchiveFilter());
        assertEquals(InboxArchiveFilter.ACTIVE, new InboxQuery().getArchiveFilter());
        assertNull(new InboxQuery().getTypes());

        java.util.Set<InboxMessageType> push = java.util.Collections.singleton(InboxMessageType.PUSH);
        InboxQuery typed = new InboxQuery(
            10, null, InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE, push
        );
        assertEquals(push, typed.getTypes());
    }

    @Test
    public void filterIsBuiltWithFactoryAndConstant() {
        InboxFilter unreadActive = InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE);
        assertEquals(InboxReadFilter.UNREAD, unreadActive.getReadFilter());
        assertEquals(InboxArchiveFilter.ACTIVE, unreadActive.getArchiveFilter());
        assertEquals(unreadActive, InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE));

        assertEquals(InboxReadFilter.ALL, InboxFilter.ALL_MESSAGES.getReadFilter());
        assertEquals(InboxArchiveFilter.ALL, InboxFilter.ALL_MESSAGES.getArchiveFilter());
        assertNull(InboxFilter.ALL_MESSAGES.getTypes());
    }

    @Test
    public void filterIsBuiltWithTypes() {
        java.util.Set<InboxMessageType> push = java.util.Collections.singleton(InboxMessageType.PUSH);
        InboxFilter filter = InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE, push);
        assertEquals(push, filter.getTypes());
        assertNull(InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE).getTypes());
    }

    @Test
    public void callbacksAreLambdaCompatible() {
        InboxPageCallback page = result -> { };
        InboxCountCallback count = result -> { };
        InboxUpdateCallback update = result -> { };
        InboxClearCallback clear = result -> { };
        InboxChangeListener listener = () -> { };

        // Compiles only if the Java entry points accept these types
        Runnable unused = () -> {
            KlaviyoInbox.fetchPage(page);
            KlaviyoInbox.fetchPage(new InboxQuery(), page);
            KlaviyoInbox.fetchUnreadCount(count);
            KlaviyoInbox.fetchUnreadCount(java.util.Collections.singleton(InboxMessageType.PUSH), count);
            KlaviyoInbox.updateMessageState("tm-1", InboxStateChange.MARK_READ, update);
            KlaviyoInbox.updateMessageState(InboxStateChange.MARK_READ, InboxFilter.ALL_MESSAGES, count);
            KlaviyoInbox.updateMessageState(
                InboxStateChange.ARCHIVE,
                java.util.Arrays.asList("tm-1", "tm-2"),
                count
            );
            KlaviyoInbox.clearAll(clear);
            KlaviyoInbox.clearAll(java.util.Collections.singleton(InboxMessageType.PUSH), clear);
            KlaviyoInbox.addChangeListener(listener);
            KlaviyoInbox.removeChangeListener(listener);
        };
    }

    @Test
    public void clickTrackingIsCallableWithOverloads() {
        // Compiles only if the Java entry points expose the defaulted overloads
        Runnable unused = () -> {
            InboxMessage message = null;
            InboxAction action = null;
            KlaviyoInbox.trackMessageClick(message);
            KlaviyoInbox.trackMessageClick(message, action);
            KlaviyoInbox.trackMessageClick(message, action, java.util.Collections.singletonMap("screen", "inbox"));
            KlaviyoInbox.trackMessageClick("tm-1", result -> { });
            KlaviyoInbox.trackMessageClick("tm-1", "action-1", result -> { });
            KlaviyoInbox.trackMessageClick("tm-1", "action-1", java.util.Collections.singletonMap("screen", "inbox"), result -> { });
        };
    }

    @Test
    public void messageIsReadThroughGetters() {
        InboxDestination destination = new InboxDestination(InboxDestinationType.OPEN_APP, null);
        PushContent push = new PushContent(
                "Full title",
                "Full body",
                new InboxMedia("https://cdn.example.com/sale.png", "png"),
                java.util.Collections.emptyList(),
                java.util.Collections.singletonMap("promo", "SALE20"),
                3,
                6_000L
        );
        InboxMessage message = new InboxMessage(
                "tm-1",
                new InboxContent.Push(push),
                "Title",
                "Body",
                "https://cdn.example.com/sale.png",
                destination,
                5_000L,
                InboxMessageDelivery.CAPTURED,
                new InboxMessageState(true, false, null),
                java.util.Collections.singletonMap("tm", "tm-1"),
                null,
                null
        );

        assertEquals("tm-1", message.getId());
        assertEquals(InboxMessageType.PUSH, message.getType());
        assertEquals(InboxMessageDelivery.CAPTURED, message.getDelivery());
        assertTrue(message.getState().isRead());
        assertEquals("tm-1", message.getAttribution().get("tm"));
        assertEquals("https://cdn.example.com/sale.png", message.getThumbnailUrl());

        InboxContent content = message.getContent();
        assertTrue(content instanceof InboxContent.Push);
        PushContent pushContent = ((InboxContent.Push) content).getContent();
        assertEquals("Full title", pushContent.getTitle());
        assertEquals("png", pushContent.getMedia().getType());
        assertEquals("SALE20", pushContent.getCustomData().get("promo"));
        assertEquals(Integer.valueOf(3), pushContent.getBadge());
        assertEquals(6_000L, pushContent.getReceivedAt());

        InboxContent unknown = new InboxContent.Unknown("coupon", "{}");
        assertEquals(InboxMessageType.UNKNOWN, unknown.getType());
        assertEquals("coupon", ((InboxContent.Unknown) unknown).getRawType());
    }

    @Test
    public void typesCannotBeChangedAfterTheQueryOrFilterIsBuilt() {
        Set<InboxMessageType> types = new HashSet<>();
        types.add(InboxMessageType.PUSH);
        InboxQuery query = new InboxQuery(20, null, InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE, types);
        InboxFilter filter = InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ALL, types);

        // Changing the original set does not change either
        types.add(InboxMessageType.UNKNOWN);
        assertEquals(1, query.getTypes().size());
        assertEquals(1, filter.getTypes().size());

        // The returned sets reject changes
        try {
            query.getTypes().clear();
            fail("The query's types must not be modifiable");
        } catch (UnsupportedOperationException expected) {
            assertEquals(1, query.getTypes().size());
        }
        try {
            filter.getTypes().clear();
            fail("The filter's types must not be modifiable");
        } catch (UnsupportedOperationException expected) {
            assertEquals(1, filter.getTypes().size());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void resultsAreInspectableWithoutKotlin() {
        InboxResult<Integer> success = new InboxResult.Success<>(3);
        InboxResult<Integer> failure = new InboxResult.Failure(
                new InboxException.StorageFailure("failed", null)
        );

        assertEquals(3, (int) ((InboxResult.Success<Integer>) success).getValue());
        assertTrue(
                ((InboxResult.Failure) failure).getException() instanceof InboxException.StorageFailure
        );
    }
}
