package com.leaguex.app.domain

/** The match's periods, by the names the `matches.period` column uses. */
enum class Period(val key: String) {
    NOT_STARTED("not_started"),
    FIRST_HALF("first_half"),
    HALF_TIME("half_time"),
    SECOND_HALF("second_half"),
    EXTRA_FIRST("extra_first"),
    EXTRA_BREAK("extra_break"),
    EXTRA_SECOND("extra_second"),
    PENALTIES("penalties"),
    FULL_TIME("full_time");

    /** The minute this period's normal time ends at, for added time ("20+1'"): 0 when it's not a playing period. */
    fun endMinute(halfMinutes: Int): Int = when (this) {
        FIRST_HALF -> halfMinutes
        SECOND_HALF -> 2 * halfMinutes
        EXTRA_FIRST -> 2 * halfMinutes + extraHalf(halfMinutes)
        EXTRA_SECOND -> 2 * halfMinutes + 2 * extraHalf(halfMinutes)
        else -> 0
    }

    val playing: Boolean get() = this == FIRST_HALF || this == SECOND_HALF || this == EXTRA_FIRST || this == EXTRA_SECOND

    companion object {
        fun of(key: String): Period = entries.firstOrNull { it.key == key } ?: NOT_STARTED

        /** Extra time is two halves of a quarter of a half each, rounded: 5 minutes for futsal's 20, 15 for 45... */
        fun extraHalf(halfMinutes: Int): Int = maxOf(1, (halfMinutes + 2) / 3)
    }
}

/**
 * The match clock the organizer runs: the period, the seconds banked so far in the match, and when it was last started
 * (null while it's paused). It's kept on the phone, so it keeps going without internet.
 */
data class ClockState(
    val period: Period = Period.NOT_STARTED,
    val elapsedSeconds: Int = 0,
    val runningSince: Long? = null,
) {
    val running: Boolean get() = runningSince != null

    /** The match seconds on the clock at [now] (milliseconds). */
    fun elapsedAt(now: Long): Int = elapsedSeconds + (runningSince?.let { ((now - it) / 1000).toInt().coerceAtLeast(0) } ?: 0)

    /** Kick-off, or the start of the next half after a break, with the clock where that half begins. */
    fun start(now: Long, halfMinutes: Int): ClockState = when (period) {
        Period.NOT_STARTED -> ClockState(Period.FIRST_HALF, 0, now)
        Period.HALF_TIME -> ClockState(Period.SECOND_HALF, halfMinutes * 60, now)
        Period.EXTRA_BREAK -> ClockState(Period.EXTRA_SECOND, (2 * halfMinutes + Period.extraHalf(halfMinutes)) * 60, now)
        else -> resume(now)
    }

    fun pause(now: Long): ClockState = if (running) copy(elapsedSeconds = elapsedAt(now), runningSince = null) else this

    fun resume(now: Long): ClockState = if (running || !period.playing) this else copy(runningSince = now)

    /** Ends the half: the first half goes to half time, the second to full time (or extra time when [toExtraTime]). */
    fun endPeriod(now: Long, halfMinutes: Int, toExtraTime: Boolean = false): ClockState {
        val stopped = pause(now)
        return when (period) {
            Period.FIRST_HALF -> stopped.copy(period = Period.HALF_TIME)
            Period.SECOND_HALF ->
                if (toExtraTime) ClockState(Period.EXTRA_FIRST, 2 * halfMinutes * 60, now)
                else stopped.copy(period = Period.FULL_TIME)
            Period.EXTRA_FIRST -> stopped.copy(period = Period.EXTRA_BREAK)
            Period.EXTRA_SECOND -> stopped.copy(period = Period.FULL_TIME)
            else -> stopped
        }
    }
}
