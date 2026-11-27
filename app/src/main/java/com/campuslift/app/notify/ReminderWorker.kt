package com.campuslift.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.campuslift.app.data.AppDatabase
import com.campuslift.app.data.DemoStudent
import com.campuslift.app.data.RideState
import com.campuslift.app.data.ScheduleTime
import java.time.Instant

/**
 * Runs when a reminder is due. It re-reads the booking first, so a ride that was cancelled,
 * completed or started in the meantime never gets a stale reminder.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val bookingId = inputData.getInt(RideReminders.KEY_BOOKING, -1)
        val test = inputData.getBoolean(RideReminders.KEY_TEST, false)
        if (bookingId < 0) return Result.success()
        val item = AppDatabase.getInstance(applicationContext).dao().getBooking(bookingId, DemoStudent.ID)
            ?: return Result.success()
        if (ScheduleTime.now().stateOf(item) != RideState.ACTIVE || item.scheduleUnavailable || item.demoStage >= 2) {
            return Result.success()
        }
        val minutes = ReminderTiming.minutesUntil(item.serviceDate, item.departureTime, Instant.now())
        if (minutes <= 0 && !test) return Result.success()
        RideReminders.postReminder(applicationContext, item, minutes, test)
        return Result.success()
    }
}
