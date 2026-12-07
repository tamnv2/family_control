package familycontrol.core

/** Pure local recovery logic. The Android host must supply device-local civil
 * time and SystemClock.elapsedRealtime(), and must never persist a PIN. */
object RecoveryCode {
    fun valid(code: String, hour: Int, minute: Int): Boolean {
        require(hour in 0..23 && minute in 0..59)
        if (code.length != 4 || code.any { it !in '0'..'9' }) return false
        val h = code.substring(0, 2).toInt()
        val m = code.substring(2, 4).toInt()
        if (h !in 0..23 || m !in 0..59) return false
        val delta = kotlin.math.abs(h * 60 + m - (hour * 60 + minute))
        return minOf(delta, 1440 - delta) <= 10
    }
}

enum class RecoveryResult { OPEN, WRONG, COOLDOWN, INCOMPLETE }

class RecoveryAttempts {
    private var failures = 0
    private var until = 0L

    fun remainingMillis(nowElapsed: Long): Long {
        if (until != 0L && nowElapsed >= until) reset()
        return (until - nowElapsed).coerceAtLeast(0L)
    }

    fun submit(code: String, hour: Int, minute: Int, nowElapsed: Long): RecoveryResult {
        if (remainingMillis(nowElapsed) > 0) return RecoveryResult.COOLDOWN
        if (code.length != 4 || code.any { it !in '0'..'9' }) return RecoveryResult.INCOMPLETE
        if (RecoveryCode.valid(code, hour, minute)) {
            reset()
            return RecoveryResult.OPEN
        }
        failures++
        if (failures >= 3) {
            until = nowElapsed + 300_000
            return RecoveryResult.COOLDOWN
        }
        return RecoveryResult.WRONG
    }

    fun reset() { failures = 0; until = 0L }
}

/** In-memory lease only; never restore a lease after process death or reboot. */
class RestrictionLease private constructor(private val deadline: Long) {
    fun active(nowElapsed: Long): Boolean = nowElapsed < deadline

    companion object {
        fun manual(nowElapsed: Long, seconds: Int): RestrictionLease? {
            if (seconds !in 1..7200 || nowElapsed < 0) return null
            val duration = seconds.toLong() * 1000L
            if (nowElapsed > Long.MAX_VALUE - duration) return null
            return RestrictionLease(nowElapsed + duration)
        }
    }
}
