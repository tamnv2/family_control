package familycontrol.core

/** On-device advisory limit only. Zero disables a rule. */
object UsageLimit {
    fun valid(minutes: Int): Boolean = minutes in 0..1440
    fun reached(foregroundMillis: Long, minutes: Int): Boolean =
        minutes in 1..1440 && foregroundMillis >= minutes.toLong() * 60_000L
}
