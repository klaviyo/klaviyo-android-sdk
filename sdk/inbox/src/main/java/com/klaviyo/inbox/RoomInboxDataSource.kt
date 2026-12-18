package com.klaviyo.inbox

import android.content.Context
import androidx.room.Room
import com.klaviyo.core.Registry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/**
 * [LocalInboxDataSource] backed by an app-private Room database, opened on first use
 *
 * Reads never create the database: until a push has been captured they behave as an empty store.
 *
 * Expired messages are deleted when the database is first opened, when a push is captured, and
 * before a page, a message read or changed by ID, an unread count or a bulk state change. Every read and change other than a reset
 * also leaves out a message that expires between those deletes, so an expired message is never
 * returned, counted or changed. A message expires when its `expiresAt` is at or before the current
 * time. A reset removes the profile's messages whether or not they have expired. A purge that
 * fails is logged and the call goes on, since the queries leave out expired messages anyway.
 *
 * @param contextProvider Supplies the context used to locate the database file. Called on first
 *  use, so a context that doesn't exist yet doesn't fail construction.
 * @param databaseName The database file name inside the app's private database directory
 * @param now The current time in epoch milliseconds, which decides what has expired
 */
internal class RoomInboxDataSource(
    contextProvider: () -> Context,
    private val databaseName: String = InboxDatabase.FILE_NAME,
    private val now: () -> Long = { Registry.clock.currentTimeMillis() }
) : LocalInboxDataSource {

    constructor(
        context: Context,
        databaseName: String = InboxDatabase.FILE_NAME,
        now: () -> Long = { Registry.clock.currentTimeMillis() }
    ) : this({ context }, databaseName, now)

    private val changeSignal = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override val changes: Flow<Unit> = changeSignal.asSharedFlow()

    private val appContext by lazy { contextProvider().applicationContext }

    private val databaseDelegate = lazy { buildDatabase() }

    private fun buildDatabase() =
        Room.databaseBuilder(appContext, InboxDatabase::class.java, databaseName)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    /**
     * The first call builds the database, which loads the generated Room classes by reflection, so
     * it runs on the background dispatcher. Later calls skip the hop.
     */
    private suspend fun dao(): InboxMessageDao = if (databaseDelegate.isInitialized()) {
        databaseDelegate.value.messageDao()
    } else {
        withContext(Registry.dispatcher) { databaseDelegate.value.messageDao() }.also {
            purgeExpired(it)
        }
    }

    /**
     * Deletes the messages that have expired, and emits [changes] when it removed any
     */
    private suspend fun purgeExpired(dao: InboxMessageDao) {
        try {
            if (dao.deleteExpired(now()) > 0) changeSignal.tryEmit(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Registry.log.warning("Mobile Inbox could not remove expired messages", e)
        }
    }

    /**
     * Whether a read could find anything, without opening the database to find out. Checks the
     * file system, so it runs on the background dispatcher.
     */
    private suspend fun storeExists(): Boolean = databaseDelegate.isInitialized() ||
        withContext(Registry.dispatcher) { appContext.getDatabasePath(databaseName).exists() }

    override suspend fun insert(message: InboxMessageEntity, retentionLimit: Int): InboxInsertResult =
        if (dao().insertAndTrim(message, retentionLimit, now())) {
            changeSignal.tryEmit(Unit)
            InboxInsertResult.INSERTED
        } else {
            InboxInsertResult.DUPLICATE
        }

    override suspend fun fetchPage(companyId: String, query: InboxRecordQuery): InboxRecordPage {
        if (!storeExists()) return InboxRecordPage(emptyList(), hasMore = false)

        val dao = dao().also { purgeExpired(it) }

        // One extra row tells whether another page follows
        val rows = dao.pageNewestFirst(
            companyId,
            query.after?.sentAt,
            query.after?.id,
            query.isRead,
            query.isArchived,
            query.types.named,
            query.types.includeUnknown,
            now(),
            limit = query.pageSize + 1
        )
        return InboxRecordPage(rows.take(query.pageSize), hasMore = rows.size > query.pageSize)
    }

    override suspend fun fetchMessage(companyId: String, messageId: String): InboxMessageEntity? =
        if (storeExists()) {
            dao().also { purgeExpired(it) }
                .get(messageId)
                ?.takeIf { it.companyId == companyId && !it.hasExpiredAt(now()) }
        } else {
            null
        }

    override suspend fun countUnread(companyId: String, types: InboxTypeScope): Int =
        if (storeExists()) {
            val dao = dao().also { purgeExpired(it) }
            dao.countUnread(
                companyId,
                types.named,
                types.includeUnknown,
                now()
            )
        } else {
            0
        }

    override suspend fun updateState(
        companyId: String,
        messageId: String,
        change: InboxStateChange,
        updatedAt: Long
    ): Boolean {
        if (!storeExists()) return false
        val dao = dao().also { purgeExpired(it) }
        return when (dao.updateState(companyId, messageId, change, updatedAt, now())) {
            InboxStateUpdate.ALTERED -> true.also { changeSignal.tryEmit(Unit) }
            InboxStateUpdate.UNCHANGED -> true
            InboxStateUpdate.NOT_FOUND -> false
        }
    }

    override suspend fun updateStateWhere(
        companyId: String,
        change: InboxStateChange,
        isRead: Boolean?,
        isArchived: Boolean?,
        types: InboxTypeScope,
        updatedAt: Long
    ): Int {
        if (!storeExists()) return 0
        val dao = dao().also { purgeExpired(it) }
        return dao.updateStateWhere(companyId, change, isRead, isArchived, types, updatedAt, now())
            .also { if (it > 0) changeSignal.tryEmit(Unit) }
    }

    override suspend fun updateStateForIds(
        companyId: String,
        change: InboxStateChange,
        messageIds: List<String>,
        updatedAt: Long
    ): Int {
        if (messageIds.isEmpty() || !storeExists()) return 0
        return dao().also { purgeExpired(it) }
            .updateStateForIds(companyId, change, messageIds, updatedAt, now())
            .also { if (it > 0) changeSignal.tryEmit(Unit) }
    }

    override suspend fun clearByCompanyId(companyId: String): Int {
        val removed = dao().deleteByCompanyId(companyId)
        if (removed > 0) changeSignal.tryEmit(Unit)
        return removed
    }

    override suspend fun clearByCompanyIdAndTypes(companyId: String, types: InboxTypeScope): Int {
        val removed = dao().deleteByCompanyIdAndTypes(
            companyId,
            types.named,
            types.includeUnknown,
            now()
        )
        if (removed > 0) changeSignal.tryEmit(Unit)
        return removed
    }

    override suspend fun clearAll() {
        if (dao().deleteAll() > 0) changeSignal.tryEmit(Unit)
    }

    /**
     * Closes the database if it was opened. The data source is not usable afterwards.
     */
    fun close() {
        if (databaseDelegate.isInitialized()) databaseDelegate.value.close()
    }
}
