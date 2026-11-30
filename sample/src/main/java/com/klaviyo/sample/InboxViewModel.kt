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
 * - `fetchPage` walked page by page with a cursor, and `fetchUnreadCount`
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
     * @property pages Every page loaded for the current filters, newest first
     * @property pageSize Messages per page, kept small so a few pushes span several pages
     * @property notice The outcome of the latest state change or click, or null
     * @property error Why the latest read failed, or null
     */
    data class State(
        val unreadCount: Int? = null,
        val pages: List<List<InboxMessage>> = emptyList(),
        val readFilter: InboxReadFilter = InboxReadFilter.ALL,
        val archiveFilter: InboxArchiveFilter = InboxArchiveFilter.ACTIVE,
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

    fun setPageSize(size: Int) {
        val clamped = size.coerceIn(InboxQuery.MIN_PAGE_SIZE, InboxQuery.MAX_PAGE_SIZE)
        if (clamped == _state.value.pageSize) return
        _state.update { it.copy(pageSize = clamped) }
        reload()
    }

    /**
     * Reads the unread count and every page again. Also called when the app returns to the
     * foreground, since pushes are captured while it is in the background.
     */
    fun reload(refreshing: Boolean = false) {
        val request = ++latestRead
        if (refreshing) _state.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val current = _state.value
            val result = try {
                val count = Klaviyo.mobileInbox.fetchUnreadCount()
                val pages = fetchAllPages(current)
                Result.success(count to pages)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (request != latestRead) return@launch
            _state.update { state ->
                result.fold(
                    onSuccess = { (count, pages) ->
                        state.copy(
                            unreadCount = count,
                            pages = pages,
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
     * Walks `nextCursor` until the last page. Every page is fetched with the same filters, since a
     * cursor only continues the query it came from.
     */
    private suspend fun fetchAllPages(state: State): List<List<InboxMessage>> {
        val pages = mutableListOf<List<InboxMessage>>()
        var cursor: InboxCursor? = null
        do {
            check(pages.size < MAX_PAGES) { "The cursor did not end within $MAX_PAGES pages" }
            val query = InboxQuery(
                pageSize = state.pageSize,
                cursor = cursor,
                readFilter = state.readFilter,
                archiveFilter = state.archiveFilter
            )
            val page = Klaviyo.mobileInbox.fetchPage(query)
            pages.add(page.messages)
            cursor = page.nextCursor
        } while (cursor != null)
        return pages
    }

    /** Applies [change] to one message. Read and archived are independent */
    fun updateState(message: InboxMessage, change: InboxStateChange) = run {
        val exists = Klaviyo.mobileInbox.updateMessageState(message.id, change)
        if (exists) null else "That message is no longer stored"
    }

    /** Archives every message that is not archived yet, read or unread */
    fun archiveAll() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.ARCHIVE,
            InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE)
        )
        "Archived $count message(s)"
    }

    /** Marks every unread message that is not archived as read */
    fun markAllRead() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.MARK_READ,
            InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE)
        )
        "Marked $count message(s) read"
    }

    /** Brings back every archived message. Needs a filter that includes archived messages */
    fun unarchiveAll() = run {
        val count = Klaviyo.mobileInbox.updateMessageState(
            InboxStateChange.UNARCHIVE,
            InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ARCHIVED)
        )
        "Restored $count message(s)"
    }

    /** Removes the current company's messages from this device, without resetting the profile */
    fun clearAll() = run {
        "Removed ${Klaviyo.mobileInbox.clearAll()} message(s)"
    }

    /**
     * The user opened [message]: record the click, then mark it read. A click never changes message
     * state, and the SDK never opens the destination, so these are two separate calls and
     * navigation stays with the app.
     */
    fun open(message: InboxMessage) {
        Klaviyo.mobileInbox.trackMessageClick(message)
        if (!message.isRead) updateState(message, InboxStateChange.MARK_READ)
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
        private const val MAX_PAGES = 100
    }
}
