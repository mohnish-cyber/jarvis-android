package com.jarvis.assistant.workflow

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import java.util.concurrent.TimeUnit

/**
 * Battery-aware Android WorkManager worker for scheduled workflows and proactive reminders.
 * Respects Android background execution limits by posting an actionable user notification
 * when a scheduled workflow is due (preventing silent unattended UI automation).
 */
class WorkflowScheduleWorker(
    private val appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val workflowName = inputData.getString(KEY_WORKFLOW_NAME) ?: "Scheduled Workflow"
        val workflowId = inputData.getString(KEY_WORKFLOW_ID).orEmpty()
        val body = inputData.getString(KEY_MESSAGE) ?: "Tap to review & confirm running '$workflowName'."

        val nm = appContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "JARVIS Scheduled Routines", NotificationManager.IMPORTANCE_DEFAULT)
        )

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_WORKFLOW_ID, workflowId)
        }
        val pi = PendingIntent.getActivity(
            appContext,
            workflowId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("JARVIS Routine: $workflowName")
            .setContentText(body)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        nm.notify(workflowId.hashCode().coerceAtLeast(5000), notif)
        return Result.success()
    }

    companion object {
        const val CHANNEL_ID = "jarvis_scheduled_routines"
        const val KEY_WORKFLOW_ID = "workflow_id"
        const val KEY_WORKFLOW_NAME = "workflow_name"
        const val KEY_MESSAGE = "message"
        const val EXTRA_WORKFLOW_ID = "extra_launch_workflow_id"

        fun scheduleDailyWorkflow(
            context: Context,
            workflowId: String,
            workflowName: String,
            batteryAware: Boolean = true
        ) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(batteryAware)
                .build()
            val req = PeriodicWorkRequestBuilder<WorkflowScheduleWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(
                    workDataOf(
                        KEY_WORKFLOW_ID to workflowId,
                        KEY_WORKFLOW_NAME to workflowName,
                        KEY_MESSAGE to "Scheduled daily routine '$workflowName' is ready for your confirmation."
                    )
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "jarvis_wf_$workflowId",
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun scheduleReminder(context: Context, reminderTitle: String, delayMinutes: Long) {
            val req = OneTimeWorkRequestBuilder<WorkflowScheduleWorker>()
                .setInitialDelay(delayMinutes.coerceAtLeast(1), TimeUnit.MINUTES)
                .setInputData(
                    workDataOf(
                        KEY_WORKFLOW_ID to "rem_${System.currentTimeMillis()}",
                        KEY_WORKFLOW_NAME to "Reminder",
                        KEY_MESSAGE to reminderTitle
                    )
                )
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
