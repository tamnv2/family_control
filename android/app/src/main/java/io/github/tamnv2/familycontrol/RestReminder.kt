package io.github.tamnv2.familycontrol

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/** User-scheduled, cancellable, inexact local reminder. No persistent service. */
class RestReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Nhắc nghỉ ngơi", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_family).setContentTitle("Đến giờ nghỉ ngơi")
            .setContentText("Family Control · Đã đến thời điểm nghỉ đã đặt.")
            .setContentIntent(open).setAutoCancel(true).build()
        try { manager.notify(81, n) } catch (_: SecurityException) { }
    }
    companion object {
        private const val ACTION = "io.github.tamnv2.familycontrol.REST_REMINDER"
        private const val CHANNEL = "rest_reminders"
        private fun pending(context: Context) = PendingIntent.getBroadcast(context, 81,
            Intent(context, RestReminder::class.java).setAction(ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun schedule(context: Context, minutes: Int): Boolean {
            if (minutes !in 1..120) return false
            return try {
                context.getSystemService(AlarmManager::class.java).set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + minutes * 60000L, pending(context))
                true
            } catch (_: Exception) { false }
        }
        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(pending(context))
            context.getSystemService(NotificationManager::class.java).cancel(81)
        }
    }
}
