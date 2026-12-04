package com.campuslift.app.notify

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.campuslift.app.MainActivity
import com.campuslift.app.R
import com.campuslift.app.RideDetailsActivity
import com.campuslift.app.data.AppDatabase
import com.campuslift.app.data.DemoStudent
import com.campuslift.app.data.MyBookingItem
import com.campuslift.app.data.ScheduleTime
import com.campuslift.app.ui.departureText
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Ride reminders (30 and 10 minutes before departure) and the "you're at your pickup" alert.
 *
 * Reminders are WorkManager jobs, so they still arrive if the app is closed or the phone restarts.
 * Each booking has one job per lead time with a fixed name, so scheduling again just replaces it.
 */
object RideReminders {
    const val CHANNEL_REMINDERS = "ride_reminders"
    const val CHANNEL_PICKUP = "pickup_alerts"
    const val CHANNEL_UPDATES = "ride_updates"
    /** Shared preferences: remembers that the notification permission was already asked for once. */
    const val PREFS = "campuslift"
    const val KEY_ASKED_NOTIFICATIONS = "askedNotifications"
    internal const val KEY_BOOKING = "bookingId"
    internal const val KEY_TEST = "test"
    private const val TEST_DELAY_SECONDS = 5L
    private const val ARRIVAL_ID_OFFSET = 100_000
    private const val UPDATE_ID_OFFSET = 200_000

    fun createChannels(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannelsCompat(listOf(
            NotificationChannelCompat.Builder(CHANNEL_REMINDERS, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_reminders))
                .setDescription(context.getString(R.string.channel_reminders_description))
                .build(),
            NotificationChannelCompat.Builder(CHANNEL_PICKUP, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_pickup))
                .setDescription(context.getString(R.string.channel_pickup_description))
                .build(),
            NotificationChannelCompat.Builder(CHANNEL_UPDATES, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_updates))
                .setDescription(context.getString(R.string.channel_updates_description))
                .build(),
        ))
    }

    /** True when the app may show notifications (Android 13+ also needs the runtime permission). */
    fun canNotify(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * True the first time the app should ask for the notification permission (Android 13+ only),
     * so booking and cancellation updates can be shown. After one ask, the student decides in settings.
     */
    fun shouldAskPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canNotify(context) &&
            !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED_NOTIFICATIONS, false)

    fun markPermissionAsked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
    }

    /** "Ride confirmed" notification, sent right after a booking succeeds. */
    fun notifyBooked(context: Context, item: MyBookingItem) {
        val time = context.departureText(item.serviceDate, item.departureTime)
        val car = item.plate?.let { context.getString(R.string.vehicle_with_plate, item.carModel, it) } ?: item.carModel
        postUpdate(context, item, context.getString(R.string.confirmed),
            context.getString(R.string.reminder_text, time, item.pickup, item.destination),
            context.getString(R.string.booked_details, time, item.pickup, item.destination, item.driverName, car))
    }

    /** "Ride cancelled" notification. Also clears any reminder or pickup alert still showing for the ride. */
    fun notifyCancelled(context: Context, item: MyBookingItem) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(item.bookingId)
        manager.cancel(ARRIVAL_ID_OFFSET + item.bookingId)
        val text = context.getString(R.string.cancelled_text,
            context.departureText(item.serviceDate, item.departureTime), item.pickup, item.destination)
        postUpdate(context, item, context.getString(R.string.cancelled_ride), text, text)
    }

    /** "Ride completed" notification, after the live ride or the QR demo ends. Clears reminders and pickup alerts. */
    fun notifyCompleted(context: Context, item: MyBookingItem) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(item.bookingId)
        manager.cancel(ARRIVAL_ID_OFFSET + item.bookingId)
        cancel(context, item.bookingId)
        postUpdate(context, item, context.getString(R.string.completed_ride),
            context.getString(R.string.completed_text, item.destination),
            context.getString(R.string.completed_details,
                context.departureText(item.serviceDate, item.departureTime), item.pickup, item.destination, item.driverName))
    }

    /** One id per booking, so "cancelled" or "completed" replaces "confirmed" instead of stacking. */
    @SuppressLint("MissingPermission")   // checked by canNotify()
    private fun postUpdate(context: Context, item: MyBookingItem, title: String, text: String, details: String) {
        if (!canNotify(context)) return
        createChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_ride)
            .setColor(ContextCompat.getColor(context, R.color.campus_red))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openRide(context, item.bookingId))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(UPDATE_ID_OFFSET + item.bookingId, notification)
    }

    /** Schedules (or re-schedules) this booking's reminders. Safe to call repeatedly. */
    fun schedule(context: Context, item: MyBookingItem, now: Instant = Instant.now()) {
        val work = WorkManager.getInstance(context)
        ReminderTiming.delays(item.serviceDate, item.departureTime, now).forEach { (lead, delay) ->
            work.enqueueUniqueWork(name(item.bookingId, lead), ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(KEY_BOOKING to item.bookingId))
                    .build())
        }
    }

    fun cancel(context: Context, bookingId: Int) {
        val work = WorkManager.getInstance(context)
        (ReminderTiming.LEAD_MINUTES.map { name(bookingId, it) } + testName(bookingId)).forEach(work::cancelUniqueWork)
    }

    /** For demos and marking: a real reminder for this booking in a few seconds. */
    fun sendTest(context: Context, bookingId: Int) {
        WorkManager.getInstance(context).enqueueUniqueWork(testName(bookingId), ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(TEST_DELAY_SECONDS, TimeUnit.SECONDS)
                .setInputData(workDataOf(KEY_BOOKING to bookingId, KEY_TEST to true))
                .build())
    }

    /** Re-creates reminders for every active booking, e.g. ones made before reminders existed. */
    suspend fun syncAll(context: Context) {
        AppDatabase.getInstance(context).dao().activeBookings(DemoStudent.ID, ScheduleTime.now())
            .filter { it.demoStage == 0 && !it.scheduleUnavailable }
            .forEach { schedule(context, it) }
    }

    @SuppressLint("MissingPermission")   // checked by canNotify()
    internal fun postReminder(context: Context, item: MyBookingItem, minutes: Long, test: Boolean) {
        if (!canNotify(context)) return
        createChannels(context)
        val time = context.departureText(item.serviceDate, item.departureTime)
        val title = when {
            minutes <= 0 -> context.getString(R.string.reminder_title_now)
            minutes > 60 -> context.getString(R.string.reminder_title_later, time)   // only test reminders
            else -> context.resources.getQuantityString(R.plurals.reminder_title, minutes.toInt(), minutes.toInt())
        }
        val car = item.plate?.let { context.getString(R.string.vehicle_with_plate, item.carModel, it) } ?: item.carModel
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_ride)
            .setColor(ContextCompat.getColor(context, R.color.campus_red))
            .setContentTitle(title)
            .setContentText(context.getString(R.string.reminder_text, time, item.pickup, item.destination))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(
                R.string.reminder_details, time, item.pickup, item.destination, item.driverName, car)))
            .setSubText(if (test) context.getString(R.string.reminder_demo) else null)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openRide(context, item.bookingId))
            .setAutoCancel(true)
            .build()
        // One id per booking, so the 10-minute reminder replaces the 30-minute one.
        NotificationManagerCompat.from(context).notify(item.bookingId, notification)
    }

    /** The location-based alert: the student has reached their pickup spot. */
    @SuppressLint("MissingPermission")   // checked by canNotify()
    fun notifyArrival(context: Context, item: MyBookingItem) {
        if (!canNotify(context)) return
        createChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_PICKUP)
            .setSmallIcon(R.drawable.ic_stat_ride)
            .setColor(ContextCompat.getColor(context, R.color.student_green))
            .setContentTitle(context.getString(R.string.arrival_title))
            .setContentText(context.getString(R.string.arrival_text, item.pickup,
                context.departureText(item.serviceDate, item.departureTime)))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openRide(context, item.bookingId))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ARRIVAL_ID_OFFSET + item.bookingId, notification)
    }

    /** Opens Your Ride for the booking, with Home underneath so Back behaves normally. */
    private fun openRide(context: Context, bookingId: Int) = TaskStackBuilder.create(context)
        .addNextIntent(Intent(context, MainActivity::class.java))
        .addNextIntent(RideDetailsActivity.intent(context, bookingId))
        .getPendingIntent(bookingId, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)

    private fun name(bookingId: Int, lead: Long) = "ride-reminder-$bookingId-$lead"
    private fun testName(bookingId: Int) = "ride-reminder-$bookingId-test"
}
