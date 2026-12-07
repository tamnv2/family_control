package io.github.tamnv2.familycontrol

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import familycontrol.core.DailySchedule
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/** Visible daily rest reminder. No continuous service, exact-alarm permission,
 * boot receiver, remote data collection or enforcement outside this app. */
class DailyRestReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        handle(context.applicationContext, intent)
    }

    companion object {
        private const val ACTION = "io.github.tamnv2.familycontrol.DAILY_REST"
        private const val CHANNEL = "daily_rest"
        private const val REQUEST = 82
        private fun prefs(c: Context) = c.getSharedPreferences("daily_rest", Context.MODE_PRIVATE)
        private fun alarm(c: Context) = c.getSystemService(AlarmManager::class.java)
        private fun notifications(c: Context) = c.getSystemService(NotificationManager::class.java)
        private fun pending(c: Context, token: String, due: Long, flags: Int): PendingIntent? =
            PendingIntent.getBroadcast(c, REQUEST, Intent(c, DailyRestReminder::class.java)
                .setAction(ACTION).putExtra("token", token).putExtra("due", due),
                PendingIntent.FLAG_IMMUTABLE or flags)

        @Synchronized fun schedule(c: Context, hour: Int, minute: Int): Boolean {
            if (hour !in 0..23 || minute !in 0..59 || !notifications(c).areNotificationsEnabled()) return false
            return try {
                val due = DailySchedule.next(Instant.now(), ZoneId.systemDefault(), hour, minute).toEpochMilli()
                val token = UUID.randomUUID().toString()
                val p = prefs(c)
                if (!p.edit().putString("token", token).putInt("hour", hour).putInt("minute", minute).putLong("due", due).commit()) return false
                val pi = checkNotNull(pending(c, token, due, PendingIntent.FLAG_UPDATE_CURRENT))
                alarm(c).set(AlarmManager.RTC_WAKEUP, due, pi)
                true
            } catch (_: Exception) {
                cancel(c)
                false
            }
        }

        @Synchronized fun cancel(c: Context) {
            prefs(c).edit().clear().commit()
            pending(c, "", 0, PendingIntent.FLAG_NO_CREATE)?.let { alarm(c).cancel(it); it.cancel() }
            notifications(c).cancel(REQUEST)
        }

        @Synchronized fun description(c: Context): String {
            val p = prefs(c)
            if (!p.contains("token")) return "Chưa đặt lịch nhắc hằng ngày."
            val time = String.format(Locale.ROOT, "%02d:%02d", p.getInt("hour", 20), p.getInt("minute", 30))
            return "Lịch đã lưu: $time hằng ngày. Android có thể trì hoãn; sau khởi động lại cần đặt lại lịch."
        }

        @Synchronized private fun handle(c: Context, intent: Intent) {
            val p = prefs(c)
            val token = intent.getStringExtra("token") ?: return
            val due = intent.getLongExtra("due", 0)
            if (token != p.getString("token", null) || due != p.getLong("due", 0)) return
            val hour = p.getInt("hour", -1)
            val minute = p.getInt("minute", -1)
            if (hour !in 0..23 || minute !in 0..59) { cancel(c); return }
            if (!notifications(c).areNotificationsEnabled()) { cancel(c); return }
            val now = System.currentTimeMillis()
            if (DailySchedule.deliverable(due, now)) {
                val manager = notifications(c)
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Lịch nghỉ hằng ngày", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(c, REQUEST, Intent(c, RestActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val n = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_family)
                    .setContentTitle("Đến giờ nghỉ ngơi").setContentText("Family Control · Lịch nhắc hằng ngày.")
                    .setContentIntent(open).setAutoCancel(true).build()
                try { manager.notify(REQUEST, n) } catch (_: SecurityException) { cancel(c); return }
            }
            // Recompute civil time instead of a fixed 24-hour interval. Never replay missed days.
            schedule(c, hour, minute)
        }
    }
}
