package com.klaviyo.sample

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.inbox.InboxAction
import com.klaviyo.inbox.InboxArchiveFilter
import com.klaviyo.inbox.InboxCursor
import com.klaviyo.inbox.InboxException
import com.klaviyo.inbox.InboxFilter
import com.klaviyo.inbox.InboxMessage
import com.klaviyo.inbox.InboxMessageType
import com.klaviyo.inbox.InboxQuery
import com.klaviyo.inbox.InboxReadFilter
import com.klaviyo.inbox.InboxStateChange
import com.klaviyo.inbox.mobileInbox
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * SETUP NOTE: Drives the Mobile Inbox validation screen. This is a developer tool for checking the
 * SDK's Inbox API, not a customer inbox UI: it never opens a message's destination.
 *
 * Shows the whole Mobile Inbox read and write surface in one place:
 * - `fetchPage`, one page at a time with a cursor, and `fetchUnreadCount`
 * - `updateMessageState` for one message, and for every message that matches an [InboxFilter]
 * - `changes`, collected before the first fetch so a change in between is not missed
 * - `trackMessageClick`, kept separate from message state
 *
 * Every call is a `suspend` function that is safe from the main thread, and a store failure
 * throws [InboxException].
 */
class InboxViewModel : ViewModel() {

    /**
     * @property unreadCount Unread, unarchived messages, which is what an inbox badge shows
     * @property pages The pages loaded so far for the current filters, newest first
     * @property nextCursor Where the next page starts, or null on the last page
     * @property types Which message types every read and bulk call below is scoped to, or null for every
     *  type. An app that shows only some types passes them everywhere, like this.
     * @property pageSize Messages per page, kept small so a few pushes span several pages
     * @property notice The outcome of the latest state change or click, or null
     * @property error Why the latest read failed, or null
     */
    data class State(
        val unreadCount: Int? = null,
        val pages: List<List<InboxMessage>> = emptyList(),
        val nextCursor: InboxCursor? = null,
        val readFilter: InboxReadFilter = InboxReadFilter.ALL,
        val archiveFilter: InboxArchiveFilter = InboxArchiveFilter.ACTIVE,
        val types: Set<InboxMessageType>? = null,
        val pageSize: Int = DEFAULT_PAGE_SIZE,
        val changeSignals: Int = 0,
        val notice: String? = null,
        val error: String? = null,
        val isRefreshing: Boolean = false
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Reads started, so a read that finishes after a newer one began is ignored */
    private var latestRead = 0

    init {
        // Collect first, then fetch: nothing is replayed, so a change between the two would be missed.
        // The signal carries no data and bursts may collapse into one emission, so just read again.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            Klaviyo.mobileInbox.changes.collect {
                _state.update { it.copy(changeSignals = it.changeSignals + 1) }
                reload()
            }
        }
        reload()
    }

    fun setReadFilter(filter: InboxReadFilter) {
        if (filter == _state.value.readFilter) return
        _state.update { it.copy(readFilter = filter) }
        reload()
    }

    fun setArchiveFilter(filter: InboxArchiveFilter) {
        if (filter == _state.value.archiveFilter) return
        _state.update { it.copy(archiveFilter = filter) }
        reload()
    }

    /**
     * A cursor only continues the query it came from, so changing the types starts over from the first
     * page, which [reload] does. The pages and count loaded for the previous types are cleared, so a
     * failed read never leaves them on screen under the new selection.
     */
    fun setTypes(types: Set<InboxMessageType>?) {
        if (types == _state.value.types) return
        _state.update { it.copy(types = types, pages = emptyList(), unreadCount = null) }
        reload()
    }

    fun setPageSize(size: Int) {
        val clamped = size.coerceIn(InboxQuery.MIN_PAGE_SIZE, InboxQuery.MAX_PAGE_SIZE)
        if (clamped == _state.value.pageSize) return
        _state.update { it.copy(pageSize = clamped) }
        reload()
    }

    /**
     * Reads the unread count and the first page again. Also called when the app returns to the
     * foreground, since pushes are captured while it is in the background.
     *
     * The cursor goes first: it belongs to the filters that issued it, so [loadMore] must not use it
     * while this read is deciding what the current filters' first page is.
     */
    fun reload(refreshing: Boolean = false) {
        val request = ++latestRead
        _state.update { it.copy(nextCursor = null, isRefreshing = refreshing || it.isRefreshing) }
        viewModelScope.launch {
            val current = _state.value
            val result = try {
                val count = Klaviyo.mobileInbox.fetchUnreadCount(current.types)
                Result.success(count to fetchPage(current, cursor = null))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (request != latestRead) return@launch
            _state.update { state ->
                result.fold(
                    onSuccess = { (count, page) ->
                        state.copy(
                            unreadCount = count,
                            pages = listOf(page.messages),
                            nextCursor = page.nextCursor,
                            error = null,
                            isRefreshing = false
                        )
                    },
                    onFailure = { state.copy(error = describe(it), isRefreshing = false) }
                )
            }
        }
    }

    /**
     * Reads the page after the ones loaded, from the cursor the last page returned. Like any read, it
     * supersedes a read still in flight.
     */
    fun loadMore() {
        val current = _state.value
        val cursor = current.nextCursor ?: return
        val request = ++latestRead
        viewModelScope.launch {
            val result = try {
                Result.success(fetchPage(current, cursor))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (request != latestRead) return@launch
            _state.update { state ->
                result.fold(
                    onSuccess = { page ->
                        state.copy(
                            pages = state.pages + listOf(page.messages),
                            nextCursor = page.nextCursor,
                            error = null
                        )
                    },
                    onFailure = { state.copy(error = describe(it)) }
                )
            }
        }
    }

    /**
     * One page with the current filters. A cursor only continues the query it came from, so the same
     * filters and page size go with it.
     */
    private suspend fun fetchPage(state: State, cursor: InboxCursor?) = Klaviyo.mobileInbox.fetchPage(
        InboxQuery(
            pageSize = state.pageSize,
            cursor = cursor,
            readFilter = state.readFilter,
            archiveFilter = state.archiveFilter,
            types = state.types
        )
    )

    /** Applies [change] to one message. Read and archived are independent */
    fun updateState(message: InboxMessage, change: InboxStateChange) = run {
        val exists = Klaviyo.mobileInbox.updateMessageState(message.id, change)
        if (exists) null else "That message is no longer stored"
    }

    /** Archives every message that is not archived yet, read or unread */
    fun archiveAll() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.ARCHIVE,
            InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE, _state.value.types)
        )
        "Archived $count message(s)"
    }

    /** Marks every unread message that is not archived as read */
    fun markAllRead() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.MARK_READ,
            InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE, _state.value.types)
        )
        "Marked $count message(s) read"
    }

    /** Brings back every archived message. Needs a filter that includes archived messages */
    fun unarchiveAll() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.UNARCHIVE,
            InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ARCHIVED, _state.value.types)
        )
        "Restored $count message(s)"
    }

    /** Removes the current types' messages from this device, without resetting the profile */
    fun clearAll() = run {
        val clearedMessageCount = Klaviyo.mobileInbox.clearAll(_state.value.types)
        "Removed $clearedMessageCount message(s)"
    }

    /**
     * The user opened [message]: record the click, then mark it read. A click never changes message
     * state, and the SDK never opens the destination, so these are two separate calls and
     * navigation stays with the app.
     */
    fun open(message: InboxMessage) {
        Klaviyo.mobileInbox.trackMessageClick(message)
        if (!message.state.isRead) updateState(message, InboxStateChange.MARK_READ)
    }

    /** The user tapped one of [message]'s buttons */
    fun trackActionClick(message: InboxMessage, action: InboxAction) {
        Klaviyo.mobileInbox.trackMessageClick(message, action)
        _state.update { it.copy(notice = "Click tracked for \"${action.label}\"") }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    /** Runs a state change, shows its outcome, then reads again */
    private fun run(block: suspend () -> String?) {
        viewModelScope.launch {
            val notice = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Failed: ${describe(e)}"
            }
            _state.update { it.copy(notice = notice) }
            reload()
        }
    }

    private fun describe(error: Throwable): String = when (error) {
        is InboxException -> "${error::class.java.simpleName}: ${error.message}"
        else -> error.message ?: error::class.java.simpleName
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
    }
}
