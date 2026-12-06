package io.github.openschedule.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.openschedule.core.database.entity.CampusItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CampusItemDao {

    @Query(
        """
        SELECT * FROM campus_items
        ORDER BY is_completed ASC,
                 CASE WHEN due_at_millis IS NULL THEN 1 ELSE 0 END ASC,
                 due_at_millis ASC,
                 created_at_millis DESC
        """
    )
    fun observeAll(): Flow<List<CampusItemEntity>>

    @Query(
        """
        SELECT * FROM campus_items
        ORDER BY is_completed ASC,
                 CASE WHEN due_at_millis IS NULL THEN 1 ELSE 0 END ASC,
                 due_at_millis ASC,
                 created_at_millis DESC
        """
    )
    suspend fun getAllOnce(): List<CampusItemEntity>

    @Query(
        """
        SELECT * FROM campus_items
        WHERE is_completed = 0 AND due_at_millis IS NOT NULL AND remind_before_minutes > 0
        ORDER BY due_at_millis ASC
        """
    )
    suspend fun getActiveRemindableOnce(): List<CampusItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CampusItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<CampusItemEntity>)

    @Update
    suspend fun update(entity: CampusItemEntity)

    @Query("UPDATE campus_items SET is_completed = :completed, completed_at_millis = :completedAt WHERE id = :id")
    suspend fun setCompleted(id: Long, completed: Boolean, completedAt: Long?)

    @Query("DELETE FROM campus_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM campus_items WHERE is_completed = 1")
    suspend fun deleteAllCompleted()
}
