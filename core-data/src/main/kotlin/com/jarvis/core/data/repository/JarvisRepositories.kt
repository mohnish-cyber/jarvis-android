package com.jarvis.core.data.repository

import com.jarvis.core.data.db.JarvisDatabase
import com.jarvis.core.data.db.entity.*
import com.jarvis.core.data.security.SecureCredentialStore
import com.jarvis.core.domain.memory.SemanticMemoryRanker
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.security.SensitiveContentDetector
import com.jarvis.core.domain.workflow.WorkflowCompiler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val repoJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

class ConversationRepository(private val db: JarvisDatabase) {
    fun observeSession(sessionId: String): Flow<List<ConversationMessage>> =
        db.conversationDao().observeMessages(sessionId).map { list -> list.map { it.toDomain() } }

    suspend fun getRecent(limit: Int = 20): List<ConversationMessage> =
        db.conversationDao().getRecentMessages(limit).map { it.toDomain() }.reversed()

    suspend fun appendMessage(message: ConversationMessage): Long {
        if (message.isPrivate) {
            // Private messages are kept only in RAM session or marked transient; never permanently stored if user wants strict privacy
            return -1L
        }
        return db.conversationDao().insert(
            ConversationMessageEntity(
                sessionId = message.sessionId,
                role = message.role,
                content = message.content,
                providerName = message.providerName,
                isOffline = message.isOffline,
                detectedLanguage = message.detectedLanguage.name,
                citationsJson = repoJson.encodeToString(message.citations),
                isPrivate = message.isPrivate,
                timestampMs = message.timestampMs
            )
        )
    }

    suspend fun clearSession(sessionId: String) = db.conversationDao().clearSession(sessionId)
    suspend fun deleteAll() = db.conversationDao().deleteAll()

    private fun ConversationMessageEntity.toDomain() = ConversationMessage(
        id = id,
        sessionId = sessionId,
        role = role,
        content = content,
        providerName = providerName,
        isOffline = isOffline,
        detectedLanguage = runCatching { SupportedLanguage.valueOf(detectedLanguage) }.getOrDefault(SupportedLanguage.ENGLISH),
        citations = runCatching { repoJson.decodeFromString<List<Citation>>(citationsJson) }.getOrDefault(emptyList()),
        isPrivate = isPrivate,
        timestampMs = timestampMs
    )
}

class MemoryRepository(
    private val db: JarvisDatabase,
    private val crypto: SecureCredentialStore
) {
    fun observeAll(): Flow<List<MemoryItem>> =
        db.memoryDao().observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeEntities(): Flow<List<KnowledgeEntity>> =
        db.knowledgeGraphDao().observeEntities().map { rows ->
            rows.map { KnowledgeEntity(it.id, it.name, it.entityType, it.attributesJson, it.updatedAtMs) }
        }

    fun observeRelations(): Flow<List<KnowledgeRelation>> =
        db.knowledgeGraphDao().observeRelations().map { rows ->
            rows.map { KnowledgeRelation(it.id, it.sourceEntityId, it.relationType, it.targetEntityId, it.confidence, it.updatedAtMs) }
        }

    suspend fun saveMemory(item: MemoryItem, encryptContent: Boolean = false): Result<Long> {
        if (SensitiveContentDetector.containsSensitiveData(item.content) ||
            SensitiveContentDetector.containsSensitiveData(item.title)
        ) {
            return Result.failure(SecurityException("Refused to auto-store password, OTP, or payment credential in memory."))
        }
        val storedContent = if (encryptContent) crypto.encryptSensitiveText(item.content) else item.content
        val id = db.memoryDao().upsert(
            MemoryEntity(
                id = item.id,
                title = item.title,
                content = storedContent,
                category = item.category.name,
                tagsJson = repoJson.encodeToString(item.tags),
                importance = item.importance.coerceIn(1, 5),
                isEncrypted = encryptContent,
                createdAtMs = item.createdAtMs,
                updatedAtMs = System.currentTimeMillis(),
                expiresAtMs = item.expiresAtMs
            )
        )
        extractAndIndexKnowledgeGraph(item)
        return Result.success(id)
    }

    suspend fun search(query: MemorySearchQuery): List<MemoryItem> {
        db.memoryDao().purgeExpired(System.currentTimeMillis())
        val all = db.memoryDao().getAll().map { it.toDomain() }
        return SemanticMemoryRanker.search(all, query)
    }

    suspend fun deleteMemory(id: Long) = db.memoryDao().deleteById(id)

    suspend fun deleteMatching(queryText: String): Int {
        val matches = search(MemorySearchQuery(text = queryText, limit = 10))
        matches.forEach { db.memoryDao().deleteById(it.id) }
        return matches.size
    }

    suspend fun exportJson(): String {
        val all = db.memoryDao().getAll().map { it.toDomain() }
        return repoJson.encodeToString(all)
    }

    suspend fun wipeAll() {
        db.memoryDao().deleteAll()
        db.knowledgeGraphDao().deleteAllEntities()
    }

    suspend fun addKnowledgeRelation(sourceName: String, sourceType: String, relation: String, targetName: String, targetType: String) {
        val dao = db.knowledgeGraphDao()
        val srcId = dao.findEntity(sourceName, sourceType)?.id
            ?: dao.upsertEntity(KnowledgeEntityRow(name = sourceName, entityType = sourceType))
        val tgtId = dao.findEntity(targetName, targetType)?.id
            ?: dao.upsertEntity(KnowledgeEntityRow(name = targetName, entityType = targetType))
        dao.insertRelation(KnowledgeRelationRow(sourceEntityId = srcId, relationType = relation, targetEntityId = tgtId))
    }

    private suspend fun extractAndIndexKnowledgeGraph(item: MemoryItem) {
        val relation = when (item.category) {
            MemoryCategory.PROJECT -> "WORKS_ON"
            MemoryCategory.PREFERENCE -> "PREFERS"
            MemoryCategory.PERSON -> "KNOWS"
            MemoryCategory.FREQUENT_APP -> "USES_APP"
            MemoryCategory.GOAL -> "PURSUES"
            else -> "REMEMBERS"
        }
        val entityType = when (item.category) {
            MemoryCategory.PROJECT -> "Project"
            MemoryCategory.PERSON -> "Person"
            MemoryCategory.FREQUENT_APP -> "App"
            MemoryCategory.GOAL -> "Goal"
            else -> "Concept"
        }
        val target = item.title.trim().take(60).ifBlank { item.content.take(40) }
        if (target.isNotBlank()) {
            addKnowledgeRelation("User", "Person", relation, target, entityType)
        }
    }

    private fun MemoryEntity.toDomain(): MemoryItem {
        val plain = if (isEncrypted) crypto.decryptSensitiveText(content) else content
        return MemoryItem(
            id = id,
            title = title,
            content = plain,
            category = runCatching { MemoryCategory.valueOf(category) }.getOrDefault(MemoryCategory.FACT),
            tags = runCatching { repoJson.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList()),
            importance = importance,
            isEncrypted = isEncrypted,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
            expiresAtMs = expiresAtMs
        )
    }
}

class WorkflowRepository(private val db: JarvisDatabase) {
    fun observeAll(): Flow<List<WorkflowDefinition>> =
        db.workflowDao().observeAll().map { rows ->
            rows.mapNotNull { runCatching { WorkflowCompiler.deserialize(it.workflowJson) }.getOrNull() }
        }

    fun observeRevisions(workflowId: String): Flow<List<WorkflowRevision>> =
        db.workflowDao().observeRevisions(workflowId).map { rows ->
            rows.map { WorkflowRevision(it.id, it.workflowId, it.revision, it.changeSummary, it.serializedWorkflowJson, it.createdAtMs) }
        }

    suspend fun getAll(): List<WorkflowDefinition> =
        db.workflowDao().getAll().mapNotNull { runCatching { WorkflowCompiler.deserialize(it.workflowJson) }.getOrNull() }

    suspend fun getById(id: String): WorkflowDefinition? =
        db.workflowDao().getById(id)?.let { runCatching { WorkflowCompiler.deserialize(it.workflowJson) }.getOrNull() }

    suspend fun findByQuery(query: String): WorkflowDefinition? {
        val all = getAll()
        if (all.isEmpty()) return null
        if (query.equals("last", ignoreCase = true)) return all.firstOrNull()
        val q = query.lowercase()
        return all.firstOrNull {
            it.name.lowercase().contains(q) ||
                it.triggerPhrase.lowercase().contains(q) ||
                q.contains(it.name.lowercase())
        }
    }

    suspend fun save(workflow: WorkflowDefinition, changeSummary: String = "Saved workflow") {
        val serialized = WorkflowCompiler.serialize(workflow)
        db.workflowDao().upsert(
            WorkflowEntity(
                id = workflow.id,
                name = workflow.name,
                triggerPhrase = workflow.triggerPhrase,
                revision = workflow.revision,
                highestRisk = workflow.highestRisk.name,
                scheduleDailyTime = workflow.scheduleCronOrDailyTime,
                workflowJson = serialized,
                createdAtMs = workflow.createdAtMs,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        db.workflowDao().insertRevision(
            WorkflowRevisionEntity(
                workflowId = workflow.id,
                revision = workflow.revision,
                changeSummary = changeSummary,
                serializedWorkflowJson = serialized
            )
        )
    }

    suspend fun rollbackToRevision(workflowId: String, targetRevision: Int): WorkflowDefinition? {
        val rev = db.workflowDao().getRevisions(workflowId).firstOrNull { it.revision == targetRevision } ?: return null
        val restored = WorkflowCompiler.deserialize(rev.serializedWorkflowJson)
        val bumped = restored.copy(revision = restored.revision + 1, updatedAtMs = System.currentTimeMillis())
        save(bumped, "Rolled back to revision $targetRevision")
        return bumped
    }

    suspend fun delete(id: String) = db.workflowDao().deleteById(id)

    suspend fun saveCheckpoint(cp: ExecutionCheckpoint) {
        db.workflowDao().saveCheckpoint(
            ExecutionCheckpointEntity(
                runId = cp.runId,
                workflowId = cp.workflowId,
                currentIteration = cp.currentIteration,
                currentStepIndex = cp.currentStepIndex,
                completedStepsCount = cp.completedStepsCount,
                lastActionFingerprint = cp.lastActionFingerprint,
                timestampMs = cp.timestampMs
            )
        )
    }

    suspend fun clearCheckpoint(runId: String) = db.workflowDao().deleteCheckpoint(runId)
}

class ProviderConfigRepository(
    private val db: JarvisDatabase,
    private val crypto: SecureCredentialStore
) {
    private val verifiedProviders = java.util.concurrent.ConcurrentHashMap<ProviderType, Boolean>()
    private val discoveredModelsMap = java.util.concurrent.ConcurrentHashMap<ProviderType, List<String>>()

    fun markConnectionVerified(type: ProviderType, connected: Boolean) {
        verifiedProviders[type] = connected
    }

    fun cacheDiscoveredModels(type: ProviderType, models: List<String>) {
        discoveredModelsMap[type] = models
    }

    private fun computeConnectionState(type: ProviderType, row: ProviderConfigEntity?, hasKey: Boolean): ProviderConnectionState {
        if (type.isLocal) {
            return if (row?.lastError != null) ProviderConnectionState.ERROR else ProviderConnectionState.CONFIGURED_UNTESTED
        }
        val configured = hasKey || type == ProviderType.REMOTE_OLLAMA || type == ProviderType.CUSTOM_ENDPOINT
        if (!configured) return ProviderConnectionState.NOT_CONFIGURED
        if (verifiedProviders[type] == true) return ProviderConnectionState.CONNECTED
        if (!row?.lastError.isNullOrBlank()) return ProviderConnectionState.ERROR
        if ((row?.totalRequests ?: 0L) > 0L && row?.lastError == null) return ProviderConnectionState.CONNECTED
        return ProviderConnectionState.CONFIGURED_UNTESTED
    }

    fun observeAll(): Flow<List<AiProviderConfig>> =
        db.providerConfigDao().observeAll().map { rows ->
            val byType = rows.associateBy { it.providerType }
            ProviderType.entries.map { type ->
                val row = byType[type.name]
                val hasKey = crypto.hasApiKey(type)
                AiProviderConfig(
                    providerType = type,
                    enabled = row?.enabled ?: type.isLocal,
                    baseUrl = row?.baseUrl ?: type.defaultBaseUrl,
                    modelName = row?.modelName ?: type.defaultModel,
                    hasApiKey = hasKey,
                    monthlySpendingLimitUsd = row?.monthlySpendingLimitUsd ?: 0.0,
                    estimatedSpentUsd = row?.estimatedSpentUsd ?: 0.0,
                    totalRequests = row?.totalRequests ?: 0L,
                    totalTokens = row?.totalTokens ?: 0L,
                    lastError = row?.lastError,
                    connectionState = computeConnectionState(type, row, hasKey),
                    discoveredModels = discoveredModelsMap[type].orEmpty()
                )
            }
        }

    suspend fun getConfig(type: ProviderType): AiProviderConfig {
        val row = db.providerConfigDao().getByType(type.name)
        val hasKey = crypto.hasApiKey(type)
        return AiProviderConfig(
            providerType = type,
            enabled = row?.enabled ?: type.isLocal,
            baseUrl = row?.baseUrl ?: type.defaultBaseUrl,
            modelName = row?.modelName ?: type.defaultModel,
            hasApiKey = hasKey,
            monthlySpendingLimitUsd = row?.monthlySpendingLimitUsd ?: 0.0,
            estimatedSpentUsd = row?.estimatedSpentUsd ?: 0.0,
            totalRequests = row?.totalRequests ?: 0L,
            totalTokens = row?.totalTokens ?: 0L,
            lastError = row?.lastError,
            connectionState = computeConnectionState(type, row, hasKey),
            discoveredModels = discoveredModelsMap[type].orEmpty()
        )
    }

    suspend fun saveConfig(config: AiProviderConfig, newApiKey: String? = null) {
        if (newApiKey != null) {
            crypto.saveApiKey(config.providerType, newApiKey)
            // Reset verified flag when key changes until explicitly tested or used successfully
            verifiedProviders.remove(config.providerType)
        }
        db.providerConfigDao().upsert(
            ProviderConfigEntity(
                providerType = config.providerType.name,
                enabled = config.enabled,
                baseUrl = config.baseUrl,
                modelName = config.modelName,
                monthlySpendingLimitUsd = config.monthlySpendingLimitUsd.coerceAtLeast(0.0),
                estimatedSpentUsd = config.estimatedSpentUsd.coerceAtLeast(0.0),
                totalRequests = config.totalRequests,
                totalTokens = config.totalTokens,
                lastError = config.lastError
            )
        )
    }

    suspend fun recordUsage(type: ProviderType, tokens: Long, estimatedCostUsd: Double, error: String? = null) {
        verifiedProviders[type] = (error == null)
        val current = getConfig(type)
        saveConfig(
            current.copy(
                totalRequests = current.totalRequests + 1,
                totalTokens = current.totalTokens + tokens,
                estimatedSpentUsd = current.estimatedSpentUsd + estimatedCostUsd,
                lastError = error
            )
        )
    }

    fun getApiKey(type: ProviderType): String? = crypto.getApiKey(type)
}

class ProductivityRepository(private val db: JarvisDatabase) {
    fun observeTasks(): Flow<List<ProductivityTask>> =
        db.productivityDao().observeTasks().map { list ->
            list.map { ProductivityTask(it.id, it.title, it.notes, it.dueAtMs, it.isCompleted, it.category, it.priority, it.createdAtMs) }
        }

    suspend fun getPendingTasks(): List<ProductivityTask> =
        db.productivityDao().getPendingTasks().map {
            ProductivityTask(it.id, it.title, it.notes, it.dueAtMs, it.isCompleted, it.category, it.priority, it.createdAtMs)
        }

    suspend fun upsertTask(task: ProductivityTask): Long =
        db.productivityDao().upsertTask(
            ProductivityTaskEntity(task.id, task.title, task.notes, task.dueAtMs, task.isCompleted, task.category, task.priority, task.createdAtMs)
        )

    suspend fun deleteTask(id: Long) = db.productivityDao().deleteTask(id)

    fun observeGoals(): Flow<List<GoalItem>> =
        db.productivityDao().observeGoals().map { list ->
            list.map { GoalItem(it.id, it.title, it.targetDescription, it.progressPercent, it.deadlineMs, it.updatedAtMs) }
        }

    suspend fun getAllGoals(): List<GoalItem> =
        db.productivityDao().getAllGoals().map {
            GoalItem(it.id, it.title, it.targetDescription, it.progressPercent, it.deadlineMs, it.updatedAtMs)
        }

    suspend fun upsertGoal(goal: GoalItem): Long =
        db.productivityDao().upsertGoal(
            GoalEntity(goal.id, goal.title, goal.targetDescription, goal.progressPercent.coerceIn(0, 100), goal.deadlineMs, System.currentTimeMillis())
        )

    suspend fun deleteGoal(id: Long) = db.productivityDao().deleteGoal(id)

    fun observeDiary(): Flow<List<DiaryEntry>> =
        db.productivityDao().observeDiary().map { list ->
            list.map { DiaryEntry(it.id, it.dateKey, it.summary, it.mood, it.updatedAtMs) }
        }

    suspend fun upsertDiary(entry: DiaryEntry): Long =
        db.productivityDao().upsertDiary(
            DiaryEntity(entry.id, entry.dateKey, entry.summary, entry.mood, System.currentTimeMillis())
        )
}

class RemoteAccessRepository(private val db: JarvisDatabase) {
    fun observeDevices(): Flow<List<PairedRemoteDevice>> =
        db.remoteDeviceDao().observeAll().map { list ->
            list.map { PairedRemoteDevice(it.id, it.deviceName, it.tokenHash, it.pairedAtMs, it.expiresAtMs, it.lastSeenMs, it.lastIp, it.isRevoked) }
        }

    suspend fun saveDevice(device: PairedRemoteDevice) {
        db.remoteDeviceDao().upsert(
            PairedRemoteDeviceEntity(device.id, device.deviceName, device.tokenHash, device.pairedAtMs, device.expiresAtMs, device.lastSeenMs, device.lastIp, device.isRevoked)
        )
    }

    suspend fun authenticateToken(rawToken: String, clientIp: String): PairedRemoteDevice? {
        val hash = SecureCredentialStore.sha256Hex(rawToken)
        val row = db.remoteDeviceDao().findActiveByTokenHash(hash) ?: return null
        val now = System.currentTimeMillis()
        if (row.expiresAtMs <= now || row.isRevoked) return null
        db.remoteDeviceDao().updateLastSeen(row.id, now, clientIp)
        return PairedRemoteDevice(row.id, row.deviceName, row.tokenHash, row.pairedAtMs, row.expiresAtMs, now, clientIp, false)
    }

    suspend fun revokeDevice(id: String) = db.remoteDeviceDao().revoke(id)
    suspend fun revokeAll() = db.remoteDeviceDao().revokeAll()
}

class ActivityLogRepository(private val db: JarvisDatabase) {
    fun observeRecent(limit: Int = 250): Flow<List<ActivityLogEntry>> =
        db.activityLogDao().observeRecent(limit).map { list ->
            list.map {
                ActivityLogEntry(
                    id = it.id,
                    category = runCatching { LogCategory.valueOf(it.category) }.getOrDefault(LogCategory.SYSTEM),
                    severity = runCatching { LogSeverity.valueOf(it.severity) }.getOrDefault(LogSeverity.INFO),
                    title = it.title,
                    detail = it.detail,
                    timestampMs = it.timestampMs
                )
            }
        }

    suspend fun log(category: LogCategory, severity: LogSeverity, title: String, detail: String) {
        db.activityLogDao().insert(
            ActivityLogEntity(
                category = category.name,
                severity = severity.name,
                title = title,
                detail = detail,
                timestampMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearAll() = db.activityLogDao().clearAll()
}
