package com.klaviyo.inbox

import android.content.Context
import androidx.room.Room
import com.klaviyo.core.Registry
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
 * Expired messages are deleted when the database is first opened and before a page, an unread count
 * or a bulk state change, and the page and count queries also leave out a message that expires
 * between those deletes. A message expires when its `expiresAt` is at or before the current time.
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

    private val databaseDelegate = lazy { openDatabase() }

    private fun buildDatabase() =
        Room.databaseBuilder(appContext, InboxDatabase::class.java, databaseName)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    /**
     * Opens the database. The schema is version 1 and was edited in place before release, so a file
     * written by an earlier pre-release build has the same version but a different identity, which
     * Room reports as an [IllegalStateException] instead of migrating. That file is deleted and
     * created again, which loses the messages in it. A released build never takes this path.
     */
    private fun openDatabase(): InboxDatabase {
        val database = buildDatabase()
        return try {
            database.openHelper.writableDatabase
            database
        } catch (e: IllegalStateException) {
            Registry.log.warning(
                "Mobile Inbox database does not match this version, recreating it",
                e
            )
            database.close()
            appContext.deleteDatabase(databaseName)
            buildDatabase()
        }
    }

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
        if (dao.deleteExpired(now()) > 0) changeSignal.tryEmit(Unit)
    }

    /**
     * Whether a read could find anything, without opening the database to find out. Checks the
     * file system, so it runs on the background dispatcher.
     */
    private suspend fun storeExists(): Boolean = databaseDelegate.isInitialized() ||
        withContext(Registry.dispatcher) { appContext.getDatabasePath(databaseName).exists() }

    override suspend fun insert(message: InboxMessageEntity, retentionLimit: Int): InboxInsertResult =
        if (dao().insertAndTrim(message, retentionLimit)) {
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
            query.types.matchesAll,
            query.types.named,
            query.types.includeUnknown,
            query.types.known,
            now(),
            limit = query.pageSize + 1
        )
        return InboxRecordPage(rows.take(query.pageSize), hasMore = rows.size > query.pageSize)
    }

    override suspend fun fetchMessage(companyId: String, messageId: String): InboxMessageEntity? =
        if (storeExists()) dao().get(messageId)?.takeIf { it.companyId == companyId } else null

    override suspend fun countUnread(companyId: String, types: InboxTypeScope): Int =
        if (storeExists()) {
            val dao = dao().also { purgeExpired(it) }
            dao.countUnread(
                companyId,
                types.matchesAll,
                types.named,
                types.includeUnknown,
                types.known,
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
        return when (dao().updateState(companyId, messageId, change, updatedAt)) {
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
        return dao.updateStateWhere(companyId, change, isRead, isArchived, types, updatedAt)
            .also { if (it > 0) changeSignal.tryEmit(Unit) }
    }

    override suspend fun updateStateForIds(
        companyId: String,
        change: InboxStateChange,
        messageIds: List<String>,
        updatedAt: Long
    ): Int {
        if (messageIds.isEmpty() || !storeExists()) return 0
        return dao().updateStateForIds(companyId, change, messageIds, updatedAt)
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
            types.matchesAll,
            types.named,
            types.includeUnknown,
            types.known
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
