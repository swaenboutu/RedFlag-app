package app.redflag.data

import java.time.LocalTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingHoursTest {
    private fun schedule(start: String, end: String) =
        BlockingSchedule("app", LocalTime.parse(start).minuteOfDay(), LocalTime.parse(end).minuteOfDay())

    private fun BlockingSchedule?.at(time: String) = isBlockingAt(LocalTime.parse(time))

    @Test
    fun `without a schedule the app is interrupted all day`() {
        val none: BlockingSchedule? = null
        listOf("00:00", "08:30", "12:00", "23:59").forEach { assertTrue(it, none.at(it)) }
    }

    @Test
    fun `a range within the day interrupts from its start to just before its end`() {
        val work = schedule("09:00", "18:00")
        assertFalse(work.at("08:59"))
        assertTrue(work.at("09:00"))
        assertTrue(work.at("13:30"))
        assertTrue(work.at("17:59"))
        assertFalse(work.at("18:00"))
        assertFalse(work.at("23:00"))
    }

    @Test
    fun `a range past midnight interrupts in the evening and in the morning`() {
        val night = schedule("22:00", "07:00")
        assertFalse(night.at("21:59"))
        assertTrue(night.at("22:00"))
        assertTrue(night.at("23:59"))
        assertTrue(night.at("00:00"))
        assertTrue(night.at("06:59"))
        assertFalse(night.at("07:00"))
        assertFalse(night.at("12:00"))
    }

    @Test
    fun `the same start and end mean all day`() {
        val same = schedule("08:00", "08:00")
        listOf("00:00", "07:59", "08:00", "20:00").forEach { assertTrue(it, same.at(it)) }
    }
}
