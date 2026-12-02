package com.jarvis.core.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversation_messages", indices = [Index("sessionId"), Index("timestampMs")])
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val role: String,
    val content: String,
    val providerName: String = "",
    val isOffline: Boolean = true,
    val detectedLanguage: String = "ENGLISH",
    val citationsJson: String = "[]",
    val isPrivate: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "memories", indices = [Index("category"), Index("updatedAtMs")])
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val category: String,
    val tagsJson: String = "[]",
    val importance: Int = 3,
    val isEncrypted: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long? = null
)

@Entity(tableName = "knowledge_entities", indices = [Index(value = ["name", "entityType"], unique = true)])
data class KnowledgeEntityRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val entityType: String,
    val attributesJson: String = "{}",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "knowledge_relations",
    foreignKeys = [
        ForeignKey(
            entity = KnowledgeEntityRow::class,
            parentColumns = ["id"],
            childColumns = ["sourceEntityId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = KnowledgeEntityRow::class,
            parentColumns = ["id"],
            childColumns = ["targetEntityId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sourceEntityId"), Index("targetEntityId")]
)
data class KnowledgeRelationRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceEntityId: Long,
    val relationType: String,
    val targetEntityId: Long,
    val confidence: Float = 1.0f,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "workflows")
data class WorkflowEntity(
    @PrimaryKey val id: String,
    val name: String,
    val triggerPhrase: String,
    val revision: Int,
    val highestRisk: String,
    val scheduleDailyTime: String?,
    val workflowJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "workflow_revisions", indices = [Index("workflowId")])
data class WorkflowRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workflowId: String,
    val revision: Int,
    val changeSummary: String,
    val serializedWorkflowJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "execution_checkpoints")
data class ExecutionCheckpointEntity(
    @PrimaryKey val runId: String,
    val workflowId: String,
    val currentIteration: Int,
    val currentStepIndex: Int,
    val completedStepsCount: Int,
    val lastActionFingerprint: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "provider_configs")
data class ProviderConfigEntity(
    @PrimaryKey val providerType: String,
    val enabled: Boolean = false,
    val baseUrl: String,
    val modelName: String,
    val monthlySpendingLimitUsd: Double = 0.0,
    val estimatedSpentUsd: Double = 0.0,
    val totalRequests: Long = 0,
    val totalTokens: Long = 0,
    val lastError: String? = null
)

@Entity(tableName = "productivity_tasks", indices = [Index("isCompleted"), Index("dueAtMs")])
data class ProductivityTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueAtMs: Long? = null,
    val isCompleted: Boolean = false,
    val category: String = "General",
    val priority: Int = 2,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val targetDescription: String = "",
    val progressPercent: Int = 0,
    val deadlineMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "diary_entries", indices = [Index(value = ["dateKey"], unique = true)])
data class DiaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val summary: String,
    val mood: String = "Focused",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "paired_remote_devices")
data class PairedRemoteDeviceEntity(
    @PrimaryKey val id: String,
    val deviceName: String,
    val tokenHash: String,
    val pairedAtMs: Long,
    val expiresAtMs: Long,
    val lastSeenMs: Long,
    val lastIp: String = "",
    val isRevoked: Boolean = false
)

@Entity(tableName = "activity_logs", indices = [Index("category"), Index("severity"), Index("timestampMs")])
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val severity: String,
    val title: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)
