package com.jarvis.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AgentRole {
    CONVERSATION,
    PLANNING,
    DEVICE_CONTROL,
    MEMORY,
    RESEARCH,
    SCREEN_UNDERSTANDING,
    WORKFLOW_EXECUTION,
    SAFETY_PERMISSION
}

@Serializable
enum class RouteTarget {
    DETERMINISTIC_TOOL,
    MEMORY_ENGINE,
    WORKFLOW_ENGINE,
    SCREEN_VISION,
    LOCAL_LLM,
    ONLINE_LLM,
    WEB_RESEARCH
}

@Serializable
data class RouteDecision(
    val target: RouteTarget,
    val agentRole: AgentRole,
    val reason: String,
    val requiresNetwork: Boolean,
    val containsSensitiveContent: Boolean = false,
    val matchedToolName: String? = null,
    val extractedArgs: Map<String, String> = emptyMap()
)

@Serializable
data class ToolParameterSpec(
    val name: String,
    val type: String, // "string", "int", "boolean"
    val required: Boolean = true,
    val description: String = "",
    val maxLength: Int = 500
)

@Serializable
data class ToolSchema(
    val name: String,
    val description: String,
    val riskLevel: RiskLevel,
    val requiresConfirmation: Boolean,
    val requiredPermission: String? = null,
    val parameters: List<ToolParameterSpec> = emptyList()
)

@Serializable
data class AgentToolCall(
    val id: String,
    val toolName: String,
    val arguments: Map<String, String> = emptyMap(),
    val riskLevel: RiskLevel = RiskLevel.LOW,
    val requiresConfirmation: Boolean = false,
    val confirmationPrompt: String? = null
)

@Serializable
data class AgentToolResult(
    val callId: String,
    val toolName: String,
    val success: Boolean,
    val output: String,
    val requiresUserAction: Boolean = false,
    val citations: List<Citation> = emptyList()
)

@Serializable
data class ExecutionPlan(
    val planId: String,
    val userIntent: String,
    val summary: String,
    val steps: List<AgentToolCall>,
    val highestRisk: RiskLevel,
    val requiresConfirmation: Boolean,
    val missingPermissions: List<String> = emptyList(),
    val estimatedDurationSec: Int = 5
)

@Serializable
data class ResearchResult(
    val query: String,
    val summary: String,
    val citations: List<Citation>,
    val verifiedFactNote: String,
    val retrievedAtMs: Long = System.currentTimeMillis()
)
