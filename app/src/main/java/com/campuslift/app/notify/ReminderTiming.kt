package com.campuslift.app.notify

import com.campuslift.app.data.ScheduleTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.ceil

/** When ride reminders go out. Pure time maths, so it is unit-tested without Android. */
object ReminderTiming {
    /** Minutes before departure when a reminder is sent. */
    val LEAD_MINUTES = listOf(30L, 10L)

    /** A booking's departure in campus time. [serviceDate] is the actual date the ride leaves. */
    fun departure(serviceDate: String, departureTime: String): ZonedDateTime =
        LocalDate.parse(serviceDate).atTime(LocalTime.parse(departureTime)).atZone(ScheduleTime.CAMPUS_ZONE)

    /** Lead time (minutes) to how long from [now] until that reminder. Reminders already due are left out. */
    fun delays(serviceDate: String, departureTime: String, now: Instant): Map<Long, Duration> {
        val leaves = departure(serviceDate, departureTime).toInstant()
        return LEAD_MINUTES.associateWith { Duration.between(now, leaves.minusSeconds(it * 60)) }
            .filterValues { !it.isNegative && !it.isZero }
    }

    /** Whole minutes until departure, rounded up; 0 or less once the ride has left. */
    fun minutesUntil(serviceDate: String, departureTime: String, now: Instant): Long {
        val seconds = Duration.between(now, departure(serviceDate, departureTime).toInstant()).seconds
        return if (seconds <= 0) 0 else ceil(seconds / 60.0).toLong()
    }
}
