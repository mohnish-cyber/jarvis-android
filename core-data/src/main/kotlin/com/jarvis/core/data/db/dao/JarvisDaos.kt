package com.jarvis.core.data.db.dao

import androidx.room.*
import com.jarvis.core.data.db.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation_messages WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    fun observeMessages(sessionId: String): Flow<List<ConversationMessageEntity>>

    @Query("SELECT * FROM conversation_messages ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int): List<ConversationMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ConversationMessageEntity): Long

    @Query("DELETE FROM conversation_messages WHERE sessionId = :sessionId")
    suspend fun clearSession(sessionId: String)

    @Query("DELETE FROM conversation_messages WHERE isPrivate = 1")
    suspend fun purgePrivateMessages()

    @Query("DELETE FROM conversation_messages")
    suspend fun deleteAll()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY importance DESC, updatedAtMs DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories ORDER BY importance DESC, updatedAtMs DESC")
    suspend fun getAll(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE category = :category ORDER BY updatedAtMs DESC")
    suspend fun getByCategory(category: String): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity): Long

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM memories WHERE expiresAtMs IS NOT NULL AND expiresAtMs <= :nowMs")
    suspend fun purgeExpired(nowMs: Long)

    @Query("DELETE FROM memories")
    suspend fun deleteAll()
}

@Dao
interface KnowledgeGraphDao {
    @Query("SELECT * FROM knowledge_entities ORDER BY updatedAtMs DESC")
    fun observeEntities(): Flow<List<KnowledgeEntityRow>>

    @Query("SELECT * FROM knowledge_relations ORDER BY updatedAtMs DESC")
    fun observeRelations(): Flow<List<KnowledgeRelationRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntity(entity: KnowledgeEntityRow): Long

    @Query("SELECT * FROM knowledge_entities WHERE name = :name AND entityType = :entityType LIMIT 1")
    suspend fun findEntity(name: String, entityType: String): KnowledgeEntityRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRelation(relation: KnowledgeRelationRow): Long

    @Query("DELETE FROM knowledge_entities")
    suspend fun deleteAllEntities()
}

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM workflows ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows ORDER BY updatedAtMs DESC")
    suspend fun getAll(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WorkflowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workflow: WorkflowEntity)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM workflow_revisions WHERE workflowId = :workflowId ORDER BY revision DESC")
    fun observeRevisions(workflowId: String): Flow<List<WorkflowRevisionEntity>>

    @Query("SELECT * FROM workflow_revisions WHERE workflowId = :workflowId ORDER BY revision DESC")
    suspend fun getRevisions(workflowId: String): List<WorkflowRevisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRevision(revision: WorkflowRevisionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCheckpoint(checkpoint: ExecutionCheckpointEntity)

    @Query("SELECT * FROM execution_checkpoints WHERE runId = :runId LIMIT 1")
    suspend fun getCheckpoint(runId: String): ExecutionCheckpointEntity?

    @Query("DELETE FROM execution_checkpoints WHERE runId = :runId")
    suspend fun deleteCheckpoint(runId: String)
}

@Dao
interface ProviderConfigDao {
    @Query("SELECT * FROM provider_configs ORDER BY providerType ASC")
    fun observeAll(): Flow<List<ProviderConfigEntity>>

    @Query("SELECT * FROM provider_configs")
    suspend fun getAll(): List<ProviderConfigEntity>

    @Query("SELECT * FROM provider_configs WHERE providerType = :type LIMIT 1")
    suspend fun getByType(type: String): ProviderConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: ProviderConfigEntity)
}

@Dao
interface ProductivityDao {
    @Query("SELECT * FROM productivity_tasks ORDER BY isCompleted ASC, priority DESC, dueAtMs ASC")
    fun observeTasks(): Flow<List<ProductivityTaskEntity>>

    @Query("SELECT * FROM productivity_tasks WHERE isCompleted = 0 ORDER BY priority DESC, dueAtMs ASC")
    suspend fun getPendingTasks(): List<ProductivityTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: ProductivityTaskEntity): Long

    @Query("DELETE FROM productivity_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("SELECT * FROM goals ORDER BY updatedAtMs DESC")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goals ORDER BY updatedAtMs DESC")
    suspend fun getAllGoals(): List<GoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: GoalEntity): Long

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Query("SELECT * FROM diary_entries ORDER BY dateKey DESC")
    fun observeDiary(): Flow<List<DiaryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDiary(entry: DiaryEntity): Long
}

@Dao
interface RemoteDeviceDao {
    @Query("SELECT * FROM paired_remote_devices ORDER BY pairedAtMs DESC")
    fun observeAll(): Flow<List<PairedRemoteDeviceEntity>>

    @Query("SELECT * FROM paired_remote_devices WHERE tokenHash = :tokenHash AND isRevoked = 0 LIMIT 1")
    suspend fun findActiveByTokenHash(tokenHash: String): PairedRemoteDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: PairedRemoteDeviceEntity)

    @Query("UPDATE paired_remote_devices SET isRevoked = 1 WHERE id = :id")
    suspend fun revoke(id: String)

    @Query("UPDATE paired_remote_devices SET isRevoked = 1")
    suspend fun revokeAll()

    @Query("UPDATE paired_remote_devices SET lastSeenMs = :nowMs, lastIp = :ip WHERE id = :id")
    suspend fun updateLastSeen(id: String, nowMs: Long, ip: String)
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 250): Flow<List<ActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ActivityLogEntity): Long

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()
}
