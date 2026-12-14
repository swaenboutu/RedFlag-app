package app.redflag.data

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingHoursTest {
    private fun minute(time: String) = LocalTime.parse(time).minuteOfDay()

    private fun hours(start: String, end: String) = BlockingHours(minute(start), minute(end))

    private fun own(start: String, end: String) = BlockingSchedule("app", minute(start), minute(end))

    private fun BlockingHours?.at(time: String) = isBlockingAt(LocalTime.parse(time))

    @Test
    fun `without hours the app is interrupted all day`() {
        val none: BlockingHours? = null
        listOf("00:00", "08:30", "12:00", "23:59").forEach { assertTrue(it, none.at(it)) }
    }

    @Test
    fun `a range within the day interrupts from its start to just before its end`() {
        val work = hours("09:00", "18:00")
        assertFalse(work.at("08:59"))
        assertTrue(work.at("09:00"))
        assertTrue(work.at("13:30"))
        assertTrue(work.at("17:59"))
        assertFalse(work.at("18:00"))
        assertFalse(work.at("23:00"))
    }

    @Test
    fun `a range past midnight interrupts in the evening and in the morning`() {
        val night = hours("22:00", "07:00")
        assertTrue(night.overnight)
        assertFalse(night.at("21:59"))
        assertTrue(night.at("22:00"))
        assertTrue(night.at("23:59"))
        assertTrue(night.at("00:00"))
        assertTrue(night.at("06:59"))
        assertFalse(night.at("07:00"))
        assertFalse(night.at("12:00"))
    }

    @Test
    fun `an app without its own choice follows the default hours`() {
        assertNull("all day by default", effectiveHours(own = null, default = null))
        assertEquals(hours("21:00", "06:00"), effectiveHours(own = null, default = hours("21:00", "06:00")))
    }

    @Test
    fun `an app's own hours win over the default ones`() {
        assertEquals(hours("09:00", "18:00"), effectiveHours(own("09:00", "18:00"), default = hours("21:00", "06:00")))
        assertEquals(hours("09:00", "18:00"), effectiveHours(own("09:00", "18:00"), default = null))
    }

    @Test
    fun `an app set to all day stays all day whatever the default`() {
        val allDay = own("00:00", "00:00")
        assertNull(allDay.hours())
        assertNull(effectiveHours(allDay, default = hours("21:00", "06:00")))
        assertTrue(effectiveHours(allDay, default = hours("21:00", "06:00")).at("12:00"))
    }
}
