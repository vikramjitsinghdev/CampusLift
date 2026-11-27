package com.campuslift.app.notify

import com.campuslift.app.data.ScheduleTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset

class ReminderTimingTest {
    private fun campus(text: String) = LocalDateTime.parse(text).atZone(ScheduleTime.CAMPUS_ZONE).toInstant()

    @Test fun bothRemindersWhenBookedEarly() {
        val delays = ReminderTiming.delays("2026-11-27", "22:00", campus("2026-11-27T21:00"))
        assertEquals(Duration.ofMinutes(30), delays[30L])
        assertEquals(Duration.ofMinutes(50), delays[10L])
    }

    @Test fun onlyTenMinuteReminderWhenBookedLate() {
        val delays = ReminderTiming.delays("2026-11-27", "22:00", campus("2026-11-27T21:45"))
        assertEquals(setOf(10L), delays.keys)
        assertEquals(Duration.ofMinutes(5), delays[10L])
    }

    @Test fun noRemindersInsideTheLastTenMinutes() {
        assertTrue(ReminderTiming.delays("2026-11-27", "22:00", campus("2026-11-27T21:55")).isEmpty())
    }

    @Test fun overnightRideUsesItsActualDate() {
        // The 00:30 ride on the 28th belongs to the shift that starts on the 27th.
        val delays = ReminderTiming.delays("2026-11-28", "00:30", campus("2026-11-27T23:00"))
        assertEquals(Duration.ofMinutes(60), delays[30L])
    }

    @Test fun phoneTimezoneDoesNotMatter() {
        val sameInstant = LocalDateTime.parse("2026-11-28T01:00").atOffset(ZoneOffset.UTC).toInstant() // 21:00 Halifax
        assertEquals(Duration.ofMinutes(30), ReminderTiming.delays("2026-11-27", "22:00", sameInstant)[30L])
    }

    @Test fun minutesUntilRoundsUpAndStopsAtZero() {
        assertEquals(10L, ReminderTiming.minutesUntil("2026-11-27", "22:00", campus("2026-11-27T21:50:30")))
        assertEquals(0L, ReminderTiming.minutesUntil("2026-11-27", "22:00", campus("2026-11-27T22:05")))
    }
}
