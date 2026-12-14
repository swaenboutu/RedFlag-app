package app.redflag.data

import java.time.LocalTime

/** Minutes in a day: the minutes of a [BlockingHours] go from 0 (midnight) to this, excluded. */
const val MINUTES_PER_DAY = 24 * 60

fun LocalTime.minuteOfDay(): Int = hour * 60 + minute

/**
 * The hours during which an app is interrupted, from [startMinute] to [endMinute] (minutes since midnight). The range can go past
 * midnight (22:00 to 07:00). "All day" is no range at all: a null [BlockingHours].
 */
data class BlockingHours(val startMinute: Int, val endMinute: Int) {
    val overnight: Boolean get() = endMinute < startMinute
}

/**
 * What an app's own choice says: null = all day. A [BlockingSchedule] with the same start and end is the user's explicit
 * "All day" for this app (which wins over the default hours of the settings).
 */
fun BlockingSchedule.hours(): BlockingHours? = if (startMinute == endMinute) null else BlockingHours(startMinute, endMinute)

/**
 * The hours that apply to an app: its own choice when it has one ([own], even "All day"), otherwise the default hours of the
 * settings ([default], null = all day, the initial value).
 */
fun effectiveHours(own: BlockingSchedule?, default: BlockingHours?): BlockingHours? = if (own != null) own.hours() else default

/**
 * True if the app must be interrupted at [minuteOfDay]. No hours = all day. The start is included and the end excluded: 09:00 to
 * 18:00 interrupts at 09:00 and at 17:59, not at 18:00. A range whose end comes before its start goes past midnight.
 */
fun BlockingHours?.isBlockingAt(minuteOfDay: Int): Boolean {
    if (this == null || startMinute == endMinute) return true
    return if (startMinute < endMinute) {
        minuteOfDay in startMinute until endMinute
    } else {
        minuteOfDay >= startMinute || minuteOfDay < endMinute
    }
}

fun BlockingHours?.isBlockingAt(time: LocalTime): Boolean = isBlockingAt(time.minuteOfDay())
