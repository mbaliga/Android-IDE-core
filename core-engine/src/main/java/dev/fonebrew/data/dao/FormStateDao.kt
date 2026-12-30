package dev.fonebrew.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import dev.fonebrew.data.entity.FormStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FormStateDao {

    /** Upsert: resubmitting a rewound form overwrites its prior answers. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: FormStateEntity)

    @Query("SELECT * FROM form_states WHERE msgId = :msgId")
    suspend fun getByMessage(msgId: String): FormStateEntity?

    @Query("SELECT * FROM form_states")
    fun observeAll(): Flow<List<FormStateEntity>>

    /** All of them or none, in one transaction. */
    @Transaction
    suspend fun insertAll(rows: List<FormStateEntity>) = rows.forEach { upsert(it) }
}
