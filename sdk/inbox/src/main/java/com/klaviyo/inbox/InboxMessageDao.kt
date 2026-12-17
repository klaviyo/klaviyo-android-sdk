package com.klaviyo.inbox

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.klaviyo.core.Registry
import kotlinx.coroutines.CancellationException

@Dao
internal abstract class InboxMessageDao {

    /**
     * @return The new row ID, or [IGNORED_ROW_ID] when a message with the same ID is already stored
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(message: InboxMessageEntity): Long

    /**
     * Removes the company's messages beyond the newest [limit], by send time
     */
    @Query(
        """
        DELETE FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId AND id NOT IN (
            SELECT id FROM ${InboxMessageEntity.TABLE_NAME}
            WHERE companyId = :companyId
            ORDER BY sentAt DESC, id DESC
            LIMIT :limit
        )
        """
    )
    abstract suspend fun trim(companyId: String, limit: Int): Int

    /**
     * Stores the message unless its ID is already present, then removes every message that has
     * expired at [now] and trims the company to [limit]. Removing the expired ones first means they
     * never count against the limit, so a push that arrives already expired cannot push out a live
     * message.
     *
     * The insert commits on its own, before the removal and the trim, so a failure of either
     * cannot lose the capture: SQLite rolls back a whole transaction for some failures, such as a
     * full disk. The failure is logged. When the removal fails the trim is skipped, because expired
     * messages would still count against [limit] and could push out a live one. The queries leave
     * out expired messages anyway, and the next capture removes and trims again.
     *
     * @return True when the message was stored, false when it was a duplicate
     */
    open suspend fun insertAndTrim(message: InboxMessageEntity, limit: Int, now: Long): Boolean {
        val inserted = insert(message) != IGNORED_ROW_ID
        if (inserted &&
            bestEffort("remove expired messages") { deleteExpired(now) }
        ) {
            bestEffort("trim the inbox") { trim(message.companyId, limit) }
        }
        return inserted
    }

    /**
     * @return True when [block] completed, false when it failed and the failure was logged
     */
    private suspend fun bestEffort(action: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Registry.log.warning("Mobile Inbox could not $action", e)
        false
    }

    @Query("SELECT * FROM ${InboxMessageEntity.TABLE_NAME} WHERE id = :id")
    abstract suspend fun get(id: String): InboxMessageEntity?

    /**
     * The company's transmission IDs, newest first by send time
     */
    @Query(
        """
        SELECT id FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId
        ORDER BY sentAt DESC, id DESC
        """
    )
    abstract suspend fun idsByCompanyId(companyId: String): List<String>

    /**
     * One page of the company's messages, newest first by send time. A null [afterSentAt]
     * starts at the newest message. A null [isRead] or [isArchived] matches either state. The type
     * arguments are described on [TYPE_PREDICATE]. A message that has expired at [now] is left out.
     *
     * Pages by keyset on (sentAt, id), the order the index and retention use, so a
     * message captured or removed between pages never shifts the page boundary.
     */
    @Query(
        """
        SELECT * FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId
            AND (
                :afterSentAt IS NULL OR sentAt < :afterSentAt
                OR (sentAt = :afterSentAt AND id < :afterId)
            )
            AND (:isRead IS NULL OR isRead = :isRead)
            AND (:isArchived IS NULL OR isArchived = :isArchived)
            AND ($TYPE_PREDICATE)
            AND ($UNEXPIRED_PREDICATE)
        ORDER BY sentAt DESC, id DESC
        LIMIT :limit
        """
    )
    abstract suspend fun pageNewestFirst(
        companyId: String,
        afterSentAt: Long?,
        afterId: String?,
        isRead: Boolean?,
        isArchived: Boolean?,
        types: List<String>,
        includeUnknown: Boolean,
        now: Long,
        limit: Int
    ): List<InboxMessageEntity>

    /**
     * Sets the company's messages with the given [ids] to [isRead], stamping
     * [updatedAt] on the ones that change. A message already at [isRead] is not matched, so it
     * keeps its timestamp. Keep [ids] within [MAX_IDS_PER_STATEMENT].
     *
     * @return How many messages changed
     */
    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isRead = :isRead, updatedAt = :updatedAt
        WHERE companyId = :companyId AND isRead != :isRead
            AND id IN (:ids)
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    protected abstract suspend fun setReadForIds(
        companyId: String,
        isRead: Boolean,
        ids: List<String>,
        updatedAt: Long,
        now: Long
    ): Int

    /**
     * Sets the company's messages with the given [ids] to [isArchived], stamping
     * [updatedAt] on the ones that change. A message already at [isArchived] is not matched, so it
     * keeps its timestamp. Keep [ids] within [MAX_IDS_PER_STATEMENT].
     *
     * @return How many messages changed
     */
    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isArchived = :isArchived, updatedAt = :updatedAt
        WHERE companyId = :companyId AND isArchived != :isArchived
            AND id IN (:ids)
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    protected abstract suspend fun setArchivedForIds(
        companyId: String,
        isArchived: Boolean,
        ids: List<String>,
        updatedAt: Long,
        now: Long
    ): Int

    /**
     * The company's messages of the given types that are neither read nor archived and have not
     * expired at [now]. The type arguments are described on [TYPE_PREDICATE].
     */
    @Query(
        """
        SELECT COUNT(*) FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId AND isRead = 0 AND isArchived = 0
            AND ($TYPE_PREDICATE)
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    abstract suspend fun countUnread(
        companyId: String,
        types: List<String>,
        includeUnknown: Boolean,
        now: Long
    ): Int

    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isRead = :isRead, updatedAt = :updatedAt
        WHERE companyId = :companyId AND id = :id AND isRead != :isRead
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    protected abstract suspend fun setRead(
        companyId: String,
        id: String,
        isRead: Boolean,
        updatedAt: Long,
        now: Long
    ): Int

    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isArchived = :isArchived, updatedAt = :updatedAt
        WHERE companyId = :companyId AND id = :id
            AND isArchived != :isArchived
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    protected abstract suspend fun setArchived(
        companyId: String,
        id: String,
        isArchived: Boolean,
        updatedAt: Long,
        now: Long
    ): Int

    /**
     * Sets the company's messages that match [matchRead] and [matchArchived] to [isRead], stamping
     * [updatedAt] on the ones that change. A null [matchRead] or [matchArchived] matches either
     * state. A message already at [isRead] is not matched, so it keeps its timestamp. The type
     * arguments are described on [TYPE_PREDICATE]. A message that has expired at [now] is left alone.
     *
     * @return How many messages changed
     */
    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isRead = :isRead, updatedAt = :updatedAt
        WHERE companyId = :companyId AND isRead != :isRead
            AND (:matchRead IS NULL OR isRead = :matchRead)
            AND (:matchArchived IS NULL OR isArchived = :matchArchived)
            AND ($TYPE_PREDICATE)
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    abstract suspend fun setReadWhere(
        companyId: String,
        isRead: Boolean,
        matchRead: Boolean?,
        matchArchived: Boolean?,
        types: List<String>,
        includeUnknown: Boolean,
        updatedAt: Long,
        now: Long
    ): Int

    /**
     * Sets the company's messages that match [matchRead] and [matchArchived] to [isArchived],
     * stamping [updatedAt] on the ones that change. A null [matchRead] or [matchArchived] matches
     * either state. A message already at [isArchived] is not matched, so it keeps its timestamp.
     * The type arguments are described on [TYPE_PREDICATE]. A message that has expired at [now] is
     * left alone.
     *
     * @return How many messages changed
     */
    @Query(
        """
        UPDATE ${InboxMessageEntity.TABLE_NAME}
        SET isArchived = :isArchived, updatedAt = :updatedAt
        WHERE companyId = :companyId AND isArchived != :isArchived
            AND (:matchRead IS NULL OR isRead = :matchRead)
            AND (:matchArchived IS NULL OR isArchived = :matchArchived)
            AND ($TYPE_PREDICATE)
            AND ($UNEXPIRED_PREDICATE)
        """
    )
    abstract suspend fun setArchivedWhere(
        companyId: String,
        isArchived: Boolean,
        matchRead: Boolean?,
        matchArchived: Boolean?,
        types: List<String>,
        includeUnknown: Boolean,
        updatedAt: Long,
        now: Long
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId AND id = :id AND ($UNEXPIRED_PREDICATE)
        """
    )
    protected abstract suspend fun count(companyId: String, id: String, now: Long): Int

    /**
     * Applies [change] to the company's message, stamping
     * [InboxMessageEntity.updatedAt] only when the change alters it, so a repeat of the same
     * change leaves the row and its timestamp alone.
     *
     * A message that has expired at [now] counts as absent.
     *
     * @return Whether the change altered the message, left it as it was, or the company has no
     *  such message
     */
    @Transaction
    open suspend fun updateState(
        companyId: String,
        id: String,
        change: InboxStateChange,
        updatedAt: Long,
        now: Long
    ): InboxStateUpdate {
        val altered = when (change) {
            InboxStateChange.MARK_READ -> setRead(companyId, id, true, updatedAt, now)
            InboxStateChange.MARK_UNREAD -> setRead(companyId, id, false, updatedAt, now)
            InboxStateChange.ARCHIVE -> setArchived(companyId, id, true, updatedAt, now)
            InboxStateChange.UNARCHIVE -> setArchived(companyId, id, false, updatedAt, now)
        }
        return when {
            altered > 0 -> InboxStateUpdate.ALTERED
            count(companyId, id, now) > 0 -> InboxStateUpdate.UNCHANGED
            else -> InboxStateUpdate.NOT_FOUND
        }
    }

    /**
     * Applies [change] to every company message that matches [matchRead] and [matchArchived], as
     * [updateState] does for one, in a single statement.
     *
     * @return How many messages the change altered
     */
    open suspend fun updateStateWhere(
        companyId: String,
        change: InboxStateChange,
        matchRead: Boolean?,
        matchArchived: Boolean?,
        scope: InboxTypeScope,
        updatedAt: Long,
        now: Long
    ): Int = with(scope) {
        when (change) {
            InboxStateChange.MARK_READ ->
                setReadWhere(
                    companyId,
                    true,
                    matchRead,
                    matchArchived,
                    named,
                    includeUnknown,
                    updatedAt,
                    now
                )
            InboxStateChange.MARK_UNREAD ->
                setReadWhere(
                    companyId,
                    false,
                    matchRead,
                    matchArchived,
                    named,
                    includeUnknown,
                    updatedAt,
                    now
                )
            InboxStateChange.ARCHIVE ->
                setArchivedWhere(
                    companyId,
                    true,
                    matchRead,
                    matchArchived,
                    named,
                    includeUnknown,
                    updatedAt,
                    now
                )
            InboxStateChange.UNARCHIVE ->
                setArchivedWhere(
                    companyId,
                    false,
                    matchRead,
                    matchArchived,
                    named,
                    includeUnknown,
                    updatedAt,
                    now
                )
        }
    }

    /**
     * Applies [change] to the company's messages with the given [ids], as
     * [updateState] does for one. Duplicates count once. The IDs go to SQLite in chunks, since it
     * limits the variables in one statement, and the chunks share one transaction so the call
     * changes everything or nothing.
     *
     * @return How many messages the change altered
     */
    @Transaction
    open suspend fun updateStateForIds(
        companyId: String,
        change: InboxStateChange,
        ids: List<String>,
        updatedAt: Long,
        now: Long
    ): Int = ids.distinct().chunked(MAX_IDS_PER_STATEMENT).sumOf { ids ->
        when (change) {
            InboxStateChange.MARK_READ -> setReadForIds(companyId, true, ids, updatedAt, now)
            InboxStateChange.MARK_UNREAD -> setReadForIds(companyId, false, ids, updatedAt, now)
            InboxStateChange.ARCHIVE -> setArchivedForIds(companyId, true, ids, updatedAt, now)
            InboxStateChange.UNARCHIVE -> setArchivedForIds(companyId, false, ids, updatedAt, now)
        }
    }

    /**
     * Removes every message that has expired at [now], whatever its company or type. A message
     * expires when its `expiresAt` is set and at or before [now]. A null `expiresAt` never expires.
     *
     * No index covers `expiresAt`: retention keeps each company to its newest 100 messages, so the
     * table is small enough that the scan costs less than maintaining an index on every write.
     *
     * @return How many messages were removed
     */
    @Query(
        """
        DELETE FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE expiresAt IS NOT NULL AND expiresAt <= :now
        """
    )
    abstract suspend fun deleteExpired(now: Long): Int

    @Query("DELETE FROM ${InboxMessageEntity.TABLE_NAME} WHERE companyId = :companyId")
    abstract suspend fun deleteByCompanyId(companyId: String): Int

    /**
     * Removes the company's messages of the given types that have not expired at [now]. The type
     * arguments are described on [TYPE_PREDICATE]. A message that has expired is left for the purge,
     * so it is not part of the count.
     *
     * @return How many messages were removed
     */
    @Query(
        """
        DELETE FROM ${InboxMessageEntity.TABLE_NAME}
        WHERE companyId = :companyId AND ($TYPE_PREDICATE) AND ($UNEXPIRED_PREDICATE)
        """
    )
    abstract suspend fun deleteByCompanyIdAndTypes(
        companyId: String,
        types: List<String>,
        includeUnknown: Boolean,
        now: Long
    ): Int

    @Query("DELETE FROM ${InboxMessageEntity.TABLE_NAME}")
    abstract suspend fun deleteAll(): Int

    companion object {
        const val IGNORED_ROW_ID = -1L

        /**
         * Matches a row that has not expired at `:now`. A null `expiresAt` never expires.
         */
        const val UNEXPIRED_PREDICATE = """expiresAt IS NULL OR expiresAt > :now"""

        /**
         * The type strings the SDK has a case for, as SQL, for the rows that `includeUnknown`
         * matches by exclusion. Keep it equal to [InboxTypeScope.KNOWN_TYPES].
         */
        const val KNOWN_TYPES_SQL = "'${InboxMessageEntity.TYPE_PUSH}'"

        /**
         * Matches a row of the types a call asks for: its `type` is one of `types`, or
         * `includeUnknown` is set and its `type` is not one the SDK knows. A scope that names every
         * known type and sets `includeUnknown` matches every row. SQLite accepts an empty list in
         * `IN ()`, which matches nothing, so an empty scope matches no row.
         */
        const val TYPE_PREDICATE = """
            type IN (:types)
            OR (:includeUnknown = 1 AND type NOT IN ($KNOWN_TYPES_SQL))
        """

        /**
         * IDs per statement. SQLite allows 999 variables on older Android versions, and each
         * statement also binds the company, the target state and the timestamp.
         */
        const val MAX_IDS_PER_STATEMENT = 900
    }
}

internal enum class InboxStateUpdate {
    ALTERED,
    UNCHANGED,
    NOT_FOUND
}
