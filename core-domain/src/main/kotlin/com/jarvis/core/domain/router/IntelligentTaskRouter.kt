package com.jarvis.core.domain.router

import com.jarvis.core.domain.model.AgentRole
import com.jarvis.core.domain.model.RouteDecision
import com.jarvis.core.domain.model.RouteTarget
import com.jarvis.core.domain.security.SensitiveContentDetector

data class RoutingPolicy(
    val localOnlyMode: Boolean = true,
    val hasLocalLlmReady: Boolean = false,
    val hasOnlineProviderReady: Boolean = false,
    val allowCloudFallback: Boolean = false,
    val preferOnlineForComplexReasoning: Boolean = false
)

/**
 * Lightweight deterministic router that prevents unnecessary LLM calls,
 * preserves privacy for sensitive inputs, and enforces user cloud-consent rules.
 */
object IntelligentTaskRouter {

    fun route(input: String, policy: RoutingPolicy): RouteDecision {
        val text = input.trim()
        val lower = text.lowercase()
        val sensitive = SensitiveContentDetector.containsSensitiveData(text)

        // 1. Learn-by-Watching & Workflow triggers
        if (lower.contains("watch me") || lower.contains("start watching") || lower.contains("mujhe dekho")) {
            return RouteDecision(
                target = RouteTarget.WORKFLOW_ENGINE,
                agentRole = AgentRole.WORKFLOW_EXECUTION,
                reason = "User requested Watch Mode demonstration recording",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = "start_watch_mode"
            )
        }
        if (lower.contains("stop watching") || lower.contains("watching band")) {
            return RouteDecision(
                target = RouteTarget.WORKFLOW_ENGINE,
                agentRole = AgentRole.WORKFLOW_EXECUTION,
                reason = "User requested stopping Watch Mode",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = "stop_watch_mode"
            )
        }
        val repeatRegex = Regex("""(?:repeat|do)\s+(?:this|last task|it)\s+(\d+)\s+times""", RegexOption.IGNORE_CASE)
        repeatRegex.find(text)?.let { m ->
            return RouteDecision(
                target = RouteTarget.WORKFLOW_ENGINE,
                agentRole = AgentRole.WORKFLOW_EXECUTION,
                reason = "User requested repeated workflow execution",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = "run_workflow",
                extractedArgs = mapOf("workflow_query" to "last", "iterations" to m.groupValues[1])
            )
        }
        if (lower.contains("do what i just showed you") || lower.contains("repeat the last task")) {
            return RouteDecision(
                target = RouteTarget.WORKFLOW_ENGINE,
                agentRole = AgentRole.WORKFLOW_EXECUTION,
                reason = "Replay most recent learned workflow",
                requiresNetwork = false,
                matchedToolName = "run_workflow",
                extractedArgs = mapOf("workflow_query" to "last", "iterations" to "1")
            )
        }
        val runWorkflowRegex = Regex("""(?:run|execute|start)\s+(?:my\s+)?(.+?)(?:\s+workflow|\s+routine)?$""", RegexOption.IGNORE_CASE)
        if (lower.contains("workflow") || lower.contains("morning routine") || lower.startsWith("run my ")) {
            val name = runWorkflowRegex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { text }
            return RouteDecision(
                target = RouteTarget.WORKFLOW_ENGINE,
                agentRole = AgentRole.WORKFLOW_EXECUTION,
                reason = "Matched saved workflow execution command",
                requiresNetwork = false,
                matchedToolName = "run_workflow",
                extractedArgs = mapOf("workflow_query" to name, "iterations" to "1")
            )
        }

        // 2. Screen Understanding commands (EN / HI / MR)
        if (listOf(
                "what is on my screen", "what's on my screen", "explain this error",
                "find the ", "summarize this page", "read my screen",
                "screen par kya hai", "स्क्रीन पर क्या है", "स्क्रीनवर काय आहे"
            ).any { lower.contains(it) }
        ) {
            return RouteDecision(
                target = RouteTarget.SCREEN_VISION,
                agentRole = AgentRole.SCREEN_UNDERSTANDING,
                reason = "Screen inspection routed to Accessibility + OCR pipeline",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = "analyze_screen",
                extractedArgs = mapOf("question" to text)
            )
        }

        // 3. Memory commands (EN / HI / MR / Hinglish)
        if (lower.startsWith("remember ") || lower.contains("jarvis, remember") ||
            lower.contains("yaad rakh") || lower.contains("याद रख") ||
            lower.contains("लक्षात ठेव") || lower.contains("lakshat thev")
        ) {
            val extracted = com.jarvis.core.domain.memory.MemoryExtractor.extract(text)
            return RouteDecision(
                target = RouteTarget.MEMORY_ENGINE,
                agentRole = AgentRole.MEMORY,
                reason = "Direct persistent memory save",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = "save_memory",
                extractedArgs = mapOf(
                    "content" to extracted.content,
                    "title" to extracted.title,
                    "category" to extracted.category.name
                )
            )
        }
        if (lower.contains("what do you remember") || lower.contains("what was i working on") ||
            lower.contains("recall ") || lower.contains("mere baare mein kya yaad") ||
            lower.contains("माझ्याबद्दल काय लक्षात")
        ) {
            return RouteDecision(
                target = RouteTarget.MEMORY_ENGINE,
                agentRole = AgentRole.MEMORY,
                reason = "Direct persistent memory lookup",
                requiresNetwork = false,
                matchedToolName = "recall_memory",
                extractedArgs = mapOf("query" to text)
            )
        }
        if (lower.startsWith("forget ") || lower.contains("forget that") || lower.contains("bhool ja") || lower.contains("विसर")) {
            val payload = text.replace(Regex("""(?i)^(jarvis[,\s]*)?(forget\s+(that|about)?\s*|विसर\s*)"""), "").trim()
            return RouteDecision(
                target = RouteTarget.MEMORY_ENGINE,
                agentRole = AgentRole.MEMORY,
                reason = "Memory deletion requires confirmation",
                requiresNetwork = false,
                matchedToolName = "forget_memory",
                extractedArgs = mapOf("query" to payload.ifBlank { "last" })
            )
        }

        // 4. Deterministic Android Device Controls
        detectDeterministicDeviceCommand(text, lower)?.let { (toolName, args) ->
            return RouteDecision(
                target = RouteTarget.DETERMINISTIC_TOOL,
                agentRole = AgentRole.DEVICE_CONTROL,
                reason = "Handled deterministically by local Android device tool without LLM overhead",
                requiresNetwork = false,
                containsSensitiveContent = sensitive,
                matchedToolName = toolName,
                extractedArgs = args
            )
        }

        // 5. Proactive Productivity Commands
        if (lower.contains("morning briefing") || lower.contains("daily briefing") || lower.contains("what should i do today")) {
            return RouteDecision(
                target = RouteTarget.DETERMINISTIC_TOOL,
                agentRole = AgentRole.PLANNING,
                reason = "Proactive local daily briefing",
                requiresNetwork = false,
                matchedToolName = "daily_briefing"
            )
        }
        val remindRegex = Regex("""remind me (?:to |about )?(.+?)(?:\s+at\s+(.+))?$""", RegexOption.IGNORE_CASE)
        remindRegex.find(text)?.let { m ->
            return RouteDecision(
                target = RouteTarget.DETERMINISTIC_TOOL,
                agentRole = AgentRole.PLANNING,
                reason = "Deterministic local reminder creation",
                requiresNetwork = false,
                matchedToolName = "create_reminder",
                extractedArgs = mapOf(
                    "title" to m.groupValues[1].trim(),
                    "time_text" to m.groupValues.getOrElse(2) { "" }.trim()
                )
            )
        }

        // 6. Internet Research (only if not local-only & not sensitive)
        val researchPrefixes = listOf("search for ", "search the web", "research ", "latest news", "weather in ", "look up ", "compare ")
        if (researchPrefixes.any { lower.contains(it) } && !sensitive && !policy.localOnlyMode) {
            return RouteDecision(
                target = RouteTarget.WEB_RESEARCH,
                agentRole = AgentRole.RESEARCH,
                reason = "Current information query routed to lawful internet research module",
                requiresNetwork = true,
                matchedToolName = "web_research",
                extractedArgs = mapOf("query" to text)
            )
        }

        // 7. Sensitive information MUST stay local by default
        if (sensitive || policy.localOnlyMode) {
            return RouteDecision(
                target = RouteTarget.LOCAL_LLM,
                agentRole = AgentRole.CONVERSATION,
                reason = if (sensitive) {
                    "Sensitive information detected — locked to local on-device processing"
                } else {
                    "Local-only privacy mode enabled"
                },
                requiresNetwork = false,
                containsSensitiveContent = sensitive
            )
        }

        // 8. Complex reasoning vs basic conversation
        val isComplex = text.length > 140 || listOf("analyze", "architecture", "compare", "debug", "explain in detail", "write code", "step by step", "plan a").any { lower.contains(it) }
        if (isComplex && policy.preferOnlineForComplexReasoning && policy.hasOnlineProviderReady) {
            return RouteDecision(
                target = RouteTarget.ONLINE_LLM,
                agentRole = AgentRole.PLANNING,
                reason = "Complex reasoning routed to user-configured online AI provider",
                requiresNetwork = true
            )
        }

        if (policy.hasLocalLlmReady) {
            return RouteDecision(
                target = RouteTarget.LOCAL_LLM,
                agentRole = AgentRole.CONVERSATION,
                reason = "Basic conversation routed to local on-device small language model",
                requiresNetwork = false
            )
        }

        // Never auto-switch from local to cloud without explicit user permission
        if (policy.allowCloudFallback && policy.hasOnlineProviderReady) {
            return RouteDecision(
                target = RouteTarget.ONLINE_LLM,
                agentRole = AgentRole.CONVERSATION,
                reason = "No local model loaded; using user-authorized cloud fallback",
                requiresNetwork = true
            )
        }

        return RouteDecision(
            target = RouteTarget.LOCAL_LLM,
            agentRole = AgentRole.CONVERSATION,
            reason = "Staying local (cloud fallback not authorized); offline assistant response",
            requiresNetwork = false
        )
    }

    private fun detectDeterministicDeviceCommand(raw: String, lower: String): Pair<String, Map<String, String>>? {
        // Flashlight
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("फ्लॅशलाइट")) {
            val state = if (lower.contains("off") || lower.contains("band") || lower.contains("बंद")) "off" else "on"
            return "toggle_flashlight" to mapOf("state" to state)
        }
        // Battery / Storage / Device Info
        if (lower.contains("battery") || lower.contains("charge level") || lower.contains("बॅटरी") || lower.contains("बैटरी")) {
            return "read_device_status" to mapOf("metric" to "battery")
        }
        if (lower.contains("storage") || lower.contains("free space")) {
            return "read_device_status" to mapOf("metric" to "storage")
        }
        if (lower.contains("device info") || lower.contains("ram usage") || lower.contains("system status")) {
            return "read_device_status" to mapOf("metric" to "all")
        }
        // Volume
        if (lower.contains("volume")) {
            val num = Regex("""\b(\d{1,3})\b""").find(lower)?.groupValues?.get(1)
            val value = when {
                num != null -> num
                lower.contains("mute") || lower.contains("silent") -> "mute"
                lower.contains("down") || lower.contains("lower") || lower.contains("decrease") || lower.contains("kam") -> "down"
                else -> "up"
            }
            return "adjust_volume" to mapOf("value" to value)
        }
        // Media controls
        if (lower in setOf("pause music", "pause media", "stop music", "play music", "resume music", "next song", "next track", "previous song", "previous track")) {
            val cmd = when {
                lower.contains("pause") || lower.contains("stop") -> "pause"
                lower.contains("next") -> "next"
                lower.contains("previous") -> "previous"
                else -> "play"
            }
            return "media_control" to mapOf("command" to cmd)
        }
        // Navigation
        if (lower in setOf("go back", "navigate back", "back")) {
            return "navigate_device" to mapOf("action" to "back")
        }
        if (lower in setOf("go home", "home screen", "navigate home")) {
            return "navigate_device" to mapOf("action" to "home")
        }
        if (lower.contains("recent apps") || lower == "recents") {
            return "navigate_device" to mapOf("action" to "recents")
        }
        // Scroll
        if (lower.startsWith("scroll down")) return "scroll_screen" to mapOf("direction" to "down")
        if (lower.startsWith("scroll up")) return "scroll_screen" to mapOf("direction" to "up")
        // Notifications
        if (lower.contains("read notifications") || lower.contains("my notifications")) {
            return "read_notifications" to emptyMap()
        }
        // Timer
        Regex("""set (?:a )?timer for (\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: 60
            val unit = m.groupValues[2].lowercase()
            val sec = when {
                unit.startsWith("h") -> n * 3600
                unit.startsWith("m") -> n * 60
                else -> n
            }
            return "set_timer" to mapOf("seconds" to sec.toString(), "label" to "JARVIS Timer")
        }
        // Alarm
        Regex("""set (?:an )?alarm (?:for |at )?(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: 7
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            val ampm = m.groupValues[3].lowercase()
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            return "set_alarm" to mapOf("hour" to hour.coerceIn(0, 23).toString(), "minute" to minute.coerceIn(0, 59).toString(), "label" to "JARVIS Alarm")
        }
        // Maps
        Regex("""(?:navigate to|directions to|open maps for|show me on map)\s+(.+)""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            return "open_maps" to mapOf("destination" to m.groupValues[1].trim())
        }
        // Open settings
        if (lower.startsWith("open ") && lower.contains("settings")) {
            val section = when {
                lower.contains("wifi") || lower.contains("wi-fi") -> "wifi"
                lower.contains("bluetooth") -> "bluetooth"
                lower.contains("display") -> "display"
                lower.contains("accessibility") -> "accessibility"
                else -> "main"
            }
            return "open_settings" to mapOf("section" to section)
        }
        // Open website
        Regex("""(?:open website|open url|browse to|visit)\s+(\S+)""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            return "open_website" to mapOf("url" to m.groupValues[1].trim())
        }
        // Draft message
        Regex("""(?:draft|send) (?:a )?(?:message|sms|text) to ([^:]+?)(?: saying |: )(.+)""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            return "draft_message" to mapOf("recipient" to m.groupValues[1].trim(), "body" to m.groupValues[2].trim())
        }
        // Open app (EN / HI / MR)
        Regex("""^(?:jarvis[,\s]*)?(?:open|launch|start|kholo|उघडा)\s+(.+)""", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val target = m.groupValues[1].trim()
            if (target.isNotBlank() && !target.contains("workflow") && !target.contains("routine")) {
                return "open_app" to mapOf("app_query" to target)
            }
        }
        return null
    }
}
