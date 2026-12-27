package org.owntracks.android.data.repos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface MessageQueueDao {
  @Insert suspend fun insert(entity: MessageQueueEntity): Long

  /** Newest first, so the family map shows where the phone is now while older points catch up. */
  @Query("SELECT * FROM MessageQueue ORDER BY sequenceNumber DESC LIMIT 1")
  suspend fun getNewest(): MessageQueueEntity?

  @Query("SELECT * FROM MessageQueue ORDER BY sequenceNumber ASC LIMIT 1")
  suspend fun getOldest(): MessageQueueEntity?

  @Query(
      """
    SELECT id, timestamp, messageJson LIKE '%"_type":"location"%' AS isLocation
    FROM MessageQueue
    ORDER BY sequenceNumber DESC
  """,
  )
  suspend fun getWaitingNewestFirst(): List<WaitingMessage>

  @Query("DELETE FROM MessageQueue WHERE id IN (:ids)") suspend fun deleteByIds(ids: List<Long>)

  @Query("DELETE FROM MessageQueue WHERE id = :id") suspend fun deleteById(id: Long)

  @Query("SELECT COUNT(*) FROM MessageQueue") suspend fun getCount(): Int

  @Query("DELETE FROM MessageQueue") suspend fun clear()

  @Query("SELECT * FROM MessageQueue ORDER BY sequenceNumber ASC")
  suspend fun getAll(): List<MessageQueueEntity>

  @Query("SELECT MAX(sequenceNumber) FROM MessageQueue") suspend fun getMaxSequenceNumber(): Long?

  @Transaction
  @Query("DELETE FROM MessageQueue WHERE isHeadSlot = 0")
  suspend fun clearRegularQueue()
}
