package app.dazzit.player.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import app.dazzit.player.MainActivity
import app.dazzit.player.R
import app.dazzit.player.widget.WidgetStore

/**
 * Re-opens Dazz It! automatically after an in-app self-update completes
 * (`MY_PACKAGE_REPLACED`), with a high-priority tap-to-open notification fallback
 * for Android 10–15 devices that restrict background activity launches.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { WidgetStore.migrate(context) }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pending = prefs.getBoolean(KEY_PENDING_REOPEN, false)
        val requestedAt = prefs.getLong(KEY_REQUESTED_AT_MS, 0L)
        prefs.edit {
            remove(KEY_PENDING_REOPEN)
            remove(KEY_REQUESTED_AT_MS)
        }
        val withinWindow = pending && (System.currentTimeMillis() - requestedAt) in 0L..REOPEN_WINDOW_MS
        if (!withinWindow) return

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        // Best-effort direct relaunch (succeeds on Android 8–9 and many OEM builds).
        runCatching { context.startActivity(launchIntent) }

        // Always provide a heads-up notification fallback for strict Android 10+ BAL rules.
        showUpdatedNotification(context, launchIntent)
    }

    private fun showUpdatedNotification(context: Context, launchIntent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Quickly reopen Dazz It! after an in-app update completes"
            }
            manager.createNotificationChannel(channel)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Dazz It! updated")
            .setContentText("Tap to open the latest version")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        internal const val PREFS_NAME = "dazzit_in_app_update"
        internal const val KEY_PENDING_REOPEN = "pending_in_app_update_reopen"
        internal const val KEY_REQUESTED_AT_MS = "pending_in_app_update_requested_ms"
        private const val REOPEN_WINDOW_MS = 10 * 60 * 1000L
        private const val CHANNEL_ID = "dazzit_updates"
        private const val NOTIFICATION_ID = 4208
    }
}
