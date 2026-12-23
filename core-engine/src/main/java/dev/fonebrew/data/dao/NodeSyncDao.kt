package dev.fonebrew.data.dao

import androidx.room.Dao
import androidx.room.Query
import dev.fonebrew.data.entity.MessageNodeEntity

/** Reads the message table in pages, so a long history is never held at once. Reading only. */
@Dao
interface NodeSyncDao {
    @Query("SELECT id FROM message_nodes")
    suspend fun ids(): List<String>

    /** Oldest first, after the message made at [createdAt] with [id]. */
    @Query("SELECT * FROM message_nodes WHERE createdAt > :createdAt OR (createdAt = :createdAt AND id > :id) ORDER BY createdAt, id LIMIT :limit")
    suspend fun after(createdAt: Long, id: String, limit: Int): List<MessageNodeEntity>
}
