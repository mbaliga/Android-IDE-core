package dev.fonebrew.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import dev.fonebrew.data.entity.GhostBranchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GhostBranchDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(ghost: GhostBranchEntity)

    @Query("SELECT * FROM ghost_branches WHERE branchTipMsgId = :msgId")
    suspend fun getByTip(msgId: String): GhostBranchEntity?

    @Query("SELECT * FROM ghost_branches")
    fun observeAll(): Flow<List<GhostBranchEntity>>

    /** All of them or none, in one transaction. */
    @Transaction
    suspend fun insertAll(rows: List<GhostBranchEntity>) = rows.forEach { upsert(it) }
}
