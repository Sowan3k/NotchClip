package app.notchclip.core

/** History auto-delete: 0 means never, otherwise 1 day to 3 months. */
object Retention {
    const val MIN_DAYS = 1
    const val MAX_DAYS = 90
    const val DEFAULT_DAYS = 30

    fun clamp(days: Int) = days.coerceIn(MIN_DAYS, MAX_DAYS)

    /** "1 day", "5 days", "2 weeks", "1 month", "3 months". */
    fun label(days: Int): String = when {
        days <= 0 -> "Never"
        days == 1 -> "1 day"
        days % 30 == 0 -> (days / 30).let { if (it == 1) "1 month" else "$it months" }
        days % 7 == 0 -> (days / 7).let { if (it == 1) "1 week" else "$it weeks" }
        else -> "$days days"
    }
}
