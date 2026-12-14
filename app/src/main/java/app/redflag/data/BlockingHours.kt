package app.redflag.data

import java.time.LocalTime

/** Minutes in a day: the minutes of a [BlockingSchedule] go from 0 (midnight) to this, excluded. */
const val MINUTES_PER_DAY = 24 * 60

fun LocalTime.minuteOfDay(): Int = hour * 60 + minute

/**
 * True if the app must be interrupted at [minuteOfDay]. No schedule = all day (the default). The start is included and the end
 * excluded: 09:00 to 18:00 interrupts at 09:00 and at 17:59, not at 18:00. A range whose end comes before its start goes past
 * midnight (22:00 to 07:00); the same start and end mean all day.
 */
fun BlockingSchedule?.isBlockingAt(minuteOfDay: Int): Boolean {
    if (this == null || startMinute == endMinute) return true
    return if (startMinute < endMinute) {
        minuteOfDay in startMinute until endMinute
    } else {
        minuteOfDay >= startMinute || minuteOfDay < endMinute
    }
}

fun BlockingSchedule?.isBlockingAt(time: LocalTime): Boolean = isBlockingAt(time.minuteOfDay())
