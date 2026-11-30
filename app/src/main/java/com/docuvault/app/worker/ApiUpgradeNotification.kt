package com.docuvault.app.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.docuvault.app.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Manages the persistent status-bar notification for the background Gemini API
 * quota-reset timer so users can see API progress and remaining reset time even
 * when the app is killed.
 */
object ApiUpgradeNotification {

    const val CHANNEL_ID = "docuvault_api_timer"
    const val NOTIFICATION_ID = 4201

    internal fun formatRemainingTime(remainingMs: Long): String {
        val clamped = remainingMs.coerceAtLeast(0L)
        val totalMinutes = clamped / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m"
            else -> "< 1m"
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannel(context: Context): NotificationManager {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "API Quota Reset Timer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows Gemini API progress and remaining time until quota reset."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        return manager
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showWaiting(
        context: Context,
        apiProcessedCount: Int,
        pendingForApiCount: Int,
        nextResetAtMs: Long
    ) {
        if (!hasNotificationPermission(context)) return
        val manager = ensureChannel(context)
        val now = System.currentTimeMillis()
        val remainingText = formatRemainingTime(nextResetAtMs - now)
        val resetClock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nextResetAtMs))

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Waiting for Gemini Limit Reset ($resetClock)")
            .setContentText("API processed: $apiProcessedCount • Pending: $pendingForApiCount • Resets in $remainingText")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "API processed: $apiProcessedCount file(s)\n" +
                        "Remaining for API: $pendingForApiCount file(s)\n" +
                        "Next retry at $resetClock ($remainingText remaining)"
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(nextResetAtMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(openAppPendingIntent(context))
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    fun showRunning(
        context: Context,
        apiProcessedCount: Int,
        remainingCount: Int
    ) {
        if (!hasNotificationPermission(context)) return
        val manager = ensureChannel(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("DocuVault • Upgrading via Gemini API")
            .setContentText("API processed: $apiProcessedCount • Processing $remainingCount remaining file(s)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(false)
            .setContentIntent(openAppPendingIntent(context))
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID)
    }
}
