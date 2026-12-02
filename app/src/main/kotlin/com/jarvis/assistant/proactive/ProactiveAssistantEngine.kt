package com.jarvis.assistant.proactive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.jarvis.assistant.system.HardwareInspector
import com.jarvis.core.data.repository.ProductivityRepository
import com.jarvis.core.data.repository.WorkflowRepository
import com.jarvis.core.domain.model.CalendarSummary
import com.jarvis.core.domain.model.DailyBriefing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Opt-in proactive personal assistant generating daily briefings from
 * authorized Android Calendar APIs, Room tasks, goals, device telemetry, and saved workflows.
 */
class ProactiveAssistantEngine(
    private val context: Context,
    private val productivityRepo: ProductivityRepository,
    private val workflowRepo: WorkflowRepository
) {
    suspend fun readUpcomingCalendarEvents(hoursAhead: Int = 24): List<CalendarSummary> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return@withContext emptyList()
        }
        val now = System.currentTimeMillis()
        val end = now + hoursAhead * 3600_000L
        val events = mutableListOf<CalendarSummary>()
        runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(now.toString())
                .appendPath(end.toString())
                .build()
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.EVENT_LOCATION
            )
            context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { cursor ->
                while (cursor.moveToNext() && events.size < 12) {
                    events.add(
                        CalendarSummary(
                            title = cursor.getString(0).orEmpty().ifBlank { "Untitled Event" },
                            startMs = cursor.getLong(1),
                            endMs = cursor.getLong(2),
                            location = cursor.getString(3).orEmpty()
                        )
                    )
                }
            }
        }
        events
    }

    suspend fun generateDailyBriefing(): DailyBriefing {
        val hw = HardwareInspector.inspect(context)
        val events = readUpcomingCalendarEvents(24)
        val tasks = productivityRepo.getPendingTasks()
        val goals = productivityRepo.getAllGoals()
        val workflows = workflowRepo.getAll()

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when {
            hour < 12 -> "Good morning. Here is your JARVIS daily briefing."
            hour < 17 -> "Good afternoon. Here is your current operational briefing."
            else -> "Good evening. Here is your end-of-day summary."
        }

        val batteryNote = buildString {
            append("Battery at ${hw.batteryPercent}% (${if (hw.isCharging) "charging" else "on battery"}). ")
            if (hw.batteryPercent <= 20 && !hw.isCharging) append("Low battery alert — consider connecting power. ")
            append("Free RAM: ${hw.availableRamMb} MB.")
        }

        val suggestions = buildList {
            workflows.take(3).forEach { add("Run saved workflow: ${it.name}") }
            if (workflows.isEmpty()) add("Teach JARVIS your morning routine using Watch Mode")
        }

        val notes = buildString {
            append("${tasks.size} pending task(s), ${events.size} upcoming calendar event(s), and ${goals.size} active goal(s).")
        }

        return DailyBriefing(
            generatedAtMs = System.currentTimeMillis(),
            greeting = greeting,
            batterySummary = batteryNote,
            upcomingEvents = events,
            pendingTasks = tasks.take(8),
            activeGoals = goals.take(5),
            suggestedWorkflows = suggestions,
            notes = notes
        )
    }
}
