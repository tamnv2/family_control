package familycontrol.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Next local civil-time reminder, strictly after now. One occurrence per day.
 * DST gaps shift forward and overlaps use the earlier offset. */
object DailySchedule {
    fun next(now: Instant, zone: ZoneId, hour: Int, minute: Int): Instant {
        val time = LocalTime.of(hour, minute)
        val date = now.atZone(zone).toLocalDate()
        val today = date.atTime(time).atZone(zone).toInstant()
        return if (today > now) today else date.plusDays(1).atTime(time).atZone(zone).toInstant()
    }
    fun deliverable(dueMillis: Long, nowMillis: Long): Boolean =
        dueMillis > 0 && nowMillis >= dueMillis && nowMillis - dueMillis <= 30 * 60 * 1000L
}
