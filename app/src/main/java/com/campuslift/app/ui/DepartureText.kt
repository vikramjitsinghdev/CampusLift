package com.campuslift.app.ui

import android.content.Context
import android.text.format.DateFormat
import com.campuslift.app.R
import com.campuslift.app.data.RideState
import com.campuslift.app.data.ScheduleTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Context.locale: Locale get() = resources.configuration.locales[0]

/** A clock time in the phone's own style: "18:00" with 24-hour time on, "6:00 PM" without, "18 h 00" style where the language uses it. */
fun Context.clockText(time: LocalTime): String {
    val skeleton = if (DateFormat.is24HourFormat(this)) "Hm" else "hma"
    return time.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
}

/** Same, for the "HH:mm" text stored in the database. */
fun Context.clockText(time: String): String =
    runCatching { clockText(LocalTime.parse(time)) }.getOrDefault(time)

/** Turns a stored date into "Today", "Tomorrow" or "Wed, Nov 18" using campus time. */
fun Context.dayText(serviceDate: String, today: LocalDate = ScheduleTime.today()): String {
    val date = runCatching { LocalDate.parse(serviceDate) }.getOrNull() ?: return serviceDate
    return when (date) {
        today -> getString(R.string.today)
        today.plusDays(1) -> getString(R.string.tomorrow)
        else -> date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale))
    }
}

/** "Today 17:00", "Tomorrow 17:00" or "Wed, Nov 18 17:00". */
fun Context.departureText(
    serviceDate: String,
    departureTime: String,
    today: LocalDate = ScheduleTime.today()
): String = getString(R.string.departure_day_time, dayText(serviceDate, today), clockText(departureTime))

/** "18:00–18:30" (or "6:00 PM–6:30 PM"), marked "Next day" for the windows after midnight. */
fun Context.slotLabel(slot: Int): String {
    val shift = com.campuslift.app.data.ServiceShift
    val range = "${clockText(shift.start(slot))}–${clockText(shift.start(slot + 1))}"
    return if (com.campuslift.app.data.ServiceShift.start(slot).hour < 2) getString(R.string.next_day_slot, range) else range
}

/** The word shown for a booking's state. */
fun Context.stateText(state: RideState): String = getString(when (state) {
    RideState.ACTIVE -> R.string.state_confirmed
    RideState.COMPLETED -> R.string.state_completed
    RideState.CANCELLED -> R.string.state_cancelled
})
