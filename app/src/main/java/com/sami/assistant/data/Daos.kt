package com.sami.assistant.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, dueAtMillis ASC, createdAtMillis DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Delete
    suspend fun delete(task: TaskEntity)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Delete
    suspend fun delete(note: NoteEntity)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE approvedByUser = 1")
    suspend fun getApprovedSnapshot(): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity): Long

    @Delete
    suspend fun delete(memory: MemoryEntity)

    @Query("DELETE FROM memories")
    suspend fun clearAll()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM messages ORDER BY createdAtMillis ASC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM messages ORDER BY createdAtMillis DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 12): List<ConversationEntity>

    @Insert
    suspend fun insert(msg: ConversationEntity)

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeRecent(): Flow<List<AgentRunEntity>>

    @Insert
    suspend fun insert(run: AgentRunEntity): Long

    @Update
    suspend fun update(run: AgentRunEntity)
}
