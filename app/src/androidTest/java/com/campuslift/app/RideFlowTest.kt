package com.campuslift.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
import android.widget.Spinner
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.campuslift.app.data.AppDatabase
import com.campuslift.app.data.DemoStudent
import com.campuslift.app.data.RideState
import com.campuslift.app.data.ScheduleTime
import com.campuslift.app.data.ServiceShift
import com.campuslift.app.routing.Place
import com.campuslift.app.ui.MainViewModel
import com.campuslift.app.ui.departureText
import com.campuslift.app.ui.slotLabel
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val SUB = "Student Union Building (SUB)"

/** A searched destination, as if picked from the search bar (no network needed in the test). */
private val TIM_HORTONS = Place("Tim Hortons", "Tim Hortons, Fredericton, NB, Canada", 45.939511, -66.661042)

/**
 * Drives the real screens: Home (pickup, searched destination, date, time) → Available times
 * (select, ride info, map, Confirm ride) → Your Ride → cancel → My Rides.
 */
@RunWith(AndroidJUnit4::class)
class RideFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val db = AppDatabase.getInstance(context)

    /** Android 13+: allow notifications up front, so Confirm ride doesn't stop at the permission prompt. */
    @org.junit.Before fun allowNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Test fun planMyRideConfirmSeeYourRideCancelAndFindItInHistory() = runBlocking {
        db.syncSeed(context)
        db.dao().clearAllBookings()
        val tomorrow = ScheduleTime.now().tomorrow
        val planMonitor = instrumentation.addMonitor(PlanRideActivity::class.java.name, null, false)
        val detailsMonitor = instrumentation.addMonitor(RideDetailsActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { home ->
                await(home) { it.findViewById<Spinner>(R.id.pickup).count > 1 }
                // Plan my ride with nothing chosen must not open anything or book anything.
                home.onActivity { it.findViewById<View>(R.id.findRide).performClick() }
                assertNull(planMonitor.waitForActivityWithTimeout(500))

                home.onActivity { chooseTrip(it, tomorrow) }
                chooseTimeAndPlan(home)
            }
            val plan = planMonitor.waitForActivityWithTimeout(15000) as PlanRideActivity?
            assertNotNull("Available times should open after Plan my ride", plan)
            plan!!
            waitUntil("available times") {
                (plan.findViewById<RecyclerView>(R.id.rides).adapter?.itemCount ?: 0) > 0 &&
                    plan.findViewById<View>(R.id.confirmRide).isEnabled
            }
            instrumentation.runOnMainSync {
                val info = plan.findViewById<TextView>(R.id.rideInfo).text.toString()
                // Times follow the phone's 12/24-hour setting, so compare with the app's own formatting.
                assertTrue(info, info.startsWith(context.departureText(tomorrow, "18:00")))
                assertTrue(info, info.contains("To: Tim Hortons"))
                // The map shows the pickup and the searched destination.
                assertEquals(listOf(SUB, "Tim Hortons"), plan.routeMap.stops.map { it.name })
                assertEquals(listOf(false, true), plan.routeMap.stops.map { it.isDestination })
                plan.findViewById<View>(R.id.confirmRide).performClick()
            }

            val details = detailsMonitor.waitForActivityWithTimeout(15000)
            assertNotNull("Your Ride should open after Confirm ride", details)
            waitUntil("Available times closes") { plan.isFinishing || plan.isDestroyed }
            val booking = db.dao().activeBookings(DemoStudent.ID, ScheduleTime.now()).single()
            assertEquals(tomorrow, booking.serviceDate)
            assertEquals("Tim Hortons", booking.destination)
            assertEquals(TIM_HORTONS.latitude, booking.dropoffLatitude!!, 0.0)
            waitUntil("ride details") { details.findViewById<View>(R.id.rideCard).visibility == View.VISIBLE }
            instrumentation.runOnMainSync {
                assertEquals("Ride confirmed", details.findViewById<TextView>(R.id.status).text.toString())
                assertEquals(context.departureText(tomorrow, "18:00"), details.findViewById<TextView>(R.id.departure).text.toString())
                assertEquals(SUB, details.findViewById<TextView>(R.id.activePickup).text.toString())
                assertEquals("Tim Hortons", details.findViewById<TextView>(R.id.activeDestination).text.toString())
                details.findViewById<View>(R.id.cancelRide).performClick()
            }
            // Cancelling asks first; "Keep ride" leaves the booking alone.
            tapText(context.getString(R.string.keep_ride))
            instrumentation.waitForIdleSync()
            assertEquals(1, db.dao().activeBookings(DemoStudent.ID, ScheduleTime.now()).size)
            instrumentation.runOnMainSync { details.findViewById<View>(R.id.cancelRide).performClick() }
            tapText(context.getString(R.string.cancel_confirm_yes))
            waitUntil("cancelled status") {
                details.findViewById<TextView>(R.id.status).text.toString() == "Ride cancelled" &&
                    details.findViewById<View>(R.id.cancelRide).visibility == View.GONE
            }
            // Then a popup confirms the cancellation.
            findText(context.getString(R.string.cancel_done_message,
                context.departureText(tomorrow, "18:00"), SUB, "Tim Hortons"))
            tapText(context.getString(android.R.string.ok))
            instrumentation.runOnMainSync { details.finish() }

            ActivityScenario.launch(MyRidesActivity::class.java).use { history ->
                await(history) { it.findViewById<TabLayout>(R.id.tabs).getTabAt(2)?.text == "Cancelled (1)" }
                history.onActivity {
                    val tabs = it.findViewById<TabLayout>(R.id.tabs)
                    assertEquals("Active (0)", tabs.getTabAt(0)?.text)
                    assertEquals("Completed (0)", tabs.getTabAt(1)?.text)
                    tabs.getTabAt(2)?.select()
                }
                await(history) { it.findViewById<RecyclerView>(R.id.rides).adapter?.itemCount == 1 }
            }
            assertEquals(1, db.dao().bookingsIn(RideState.CANCELLED, DemoStudent.ID, ScheduleTime.now()).size)
        } finally {
            instrumentation.removeMonitor(planMonitor)
            instrumentation.removeMonitor(detailsMonitor)
            db.dao().clearAllBookings()
        }
    }

    @Test fun homeAndAvailableTimesWorkInLandscape() = runBlocking {
        db.syncSeed(context)
        val tomorrow = ScheduleTime.now().tomorrow
        val planMonitor = instrumentation.addMonitor(PlanRideActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { home ->
                home.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                await(home) {
                    it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                        it.findViewById<Spinner>(R.id.pickup).count > 1
                }
                home.onActivity { chooseTrip(it, tomorrow) }
                await(home) { it.findViewById<View>(R.id.timeSlot).isEnabled }
                home.onActivity { ViewModelProvider(it)[MainViewModel::class.java].selectSlot(ServiceShift.slotOf("18:00")!!) }
                await(home) { it.findViewById<View>(R.id.findRide).isEnabled }
                home.onActivity { it.findViewById<View>(R.id.findRide).performClick() }
                val plan = planMonitor.waitForActivityWithTimeout(15000)
                assertNotNull(plan)
                waitUntil("ride cards in landscape") {
                    (plan.findViewById<RecyclerView>(R.id.rides).findViewHolderForAdapterPosition(0)?.itemView?.height ?: 0) > 0
                }
                instrumentation.runOnMainSync { plan.finish() }
            }
        } finally {
            instrumentation.removeMonitor(planMonitor)
        }
    }

    @Test fun homeButtonsOpenMyRidesAndSafetyAndEmergencyButtonsOpenDialerAndMessages() {
        val myRides = instrumentation.addMonitor(MyRidesActivity::class.java.name, null, false)
        val safety = instrumentation.addMonitor(SafetyActivity::class.java.name, null, false)
        // These monitors block the real dialer/Messages from opening, and only count a hit when the
        // intent is exactly "dial pad with 911" or "Messages conversation with 911".
        val dial911 = instrumentation.addMonitor(IntentFilter(Intent.ACTION_DIAL).apply {
            addDataScheme("tel"); addDataSchemeSpecificPart("911", android.os.PatternMatcher.PATTERN_LITERAL)
        }, null, true)
        val text911 = instrumentation.addMonitor(IntentFilter(Intent.ACTION_SENDTO).apply {
            addDataScheme("smsto"); addDataSchemeSpecificPart("911", android.os.PatternMatcher.PATTERN_LITERAL)
        }, null, true)
        // ACTION_CALL would place the call without the student's final tap; it must never be used.
        val autoCall = instrumentation.addMonitor(IntentFilter(Intent.ACTION_CALL), null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { home ->
                home.onActivity { it.findViewById<View>(R.id.myRides).performClick() }
                instrumentation.waitForMonitorWithTimeout(myRides, 10000).also { assertNotNull(it) }?.finish()
                home.onActivity { it.findViewById<View>(R.id.safetyHelp).performClick() }
                val screen = instrumentation.waitForMonitorWithTimeout(safety, 10000)
                assertNotNull("Safety & Help should open", screen)
                instrumentation.runOnMainSync {
                    assertEquals(5, screen.findViewById<android.view.ViewGroup>(R.id.tips).childCount)
                    screen.findViewById<View>(R.id.call911).performClick()
                    screen.findViewById<View>(R.id.text911).performClick()
                }
                instrumentation.waitForIdleSync()
                assertEquals("Call 911 should open the dial pad with 911", 1, dial911.hits)
                assertEquals("Text 911 should open Messages with 911", 1, text911.hits)
                assertEquals("The app must never place a call by itself", 0, autoCall.hits)
                assertFalse(screen.isFinishing)
                instrumentation.runOnMainSync { screen.finish() }
            }
        } finally {
            instrumentation.removeMonitor(myRides)
            instrumentation.removeMonitor(safety)
            instrumentation.removeMonitor(dial911)
            instrumentation.removeMonitor(text911)
            instrumentation.removeMonitor(autoCall)
        }
    }

    @Test fun bookCheckInFromScreenshotsAndFinishDemo() = runBlocking {
        db.syncSeed(context)
        val dao = db.dao()
        dao.clearAllBookings()
        val now = ScheduleTime.now()
        assertEquals(com.campuslift.app.data.BookResult.SUCCESS, dao.bookRide(2, DemoStudent.ID, now.tomorrow, now))
        val id = dao.confirmedBookingId(2, DemoStudent.ID, now.tomorrow)!!
        val image = File(context.cacheDir, "ride-qr-test.png")
        val imagePicker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == Intent.ACTION_GET_CONTENT && intent.type == "image/*") {
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(image)))
                } else null
        }
        instrumentation.addMonitor(imagePicker)
        try {
            ActivityScenario.launch<RideDetailsActivity>(RideDetailsActivity.intent(context, id)).use { details ->
                await(details) { it.findViewById<View>(R.id.showCode).visibility == View.VISIBLE }
                // Student step shows the team's QR picture; driver step shows a generated code.
                for ((status, help) in listOf(R.string.demo_passenger_checked to R.string.demo_student_qr_help,
                        R.string.demo_in_progress to R.string.demo_qr_help)) {
                    details.onActivity { it.findViewById<View>(R.id.showCode).performClick() }
                    findText(context.getString(help))
                    instrumentation.waitForIdleSync()
                    val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                    image.outputStream().use { assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    tapText(context.getString(android.R.string.ok))
                    details.onActivity { it.findViewById<View>(R.id.scanCode).performClick() }
                    tapText(context.getString(R.string.demo_image))
                    await(details) { it.findViewById<TextView>(R.id.status).text == context.getString(status) }
                }
                await(details) { it.findViewById<View>(R.id.demoProgress).visibility == View.VISIBLE }
                val deadline = SystemClock.elapsedRealtime() + 35_000L
                var ended = false
                while (!ended && SystemClock.elapsedRealtime() < deadline) {
                    details.onActivity {
                        val end = it.findViewById<View>(R.id.endRide)
                        if (end.isEnabled) ended = end.performClick()
                    }
                    if (!ended) SystemClock.sleep(250)
                }
                assertTrue("The simulated vehicle should reach the destination", ended)
                await(details) { it.findViewById<TextView>(R.id.status).text == context.getString(R.string.completed_ride) }
            }
            assertTrue(dao.bookingsIn(RideState.COMPLETED, DemoStudent.ID, ScheduleTime.now()).any { it.bookingId == id })
        } finally {
            instrumentation.removeMonitor(imagePicker)
            image.delete()
            dao.clearAllBookings() // This screen test runs in the isolated emulator app.
        }
    }

    /** SUB as pickup, a searched place as destination, and [date] as the shift date. */
    private fun chooseTrip(activity: MainActivity, date: String) {
        val model = ViewModelProvider(activity)[MainViewModel::class.java]
        model.setDate(date)
        val pickup = activity.findViewById<Spinner>(R.id.pickup)
        pickup.setSelection((0 until pickup.count).first { pickup.getItemAtPosition(it) == SUB })
        // What choosing a suggestion in the search bar does.
        model.selectTrip(model.state.value.pickups.first { it.name == SUB }, TIM_HORTONS.toLocation())
    }

    private fun chooseTimeAndPlan(home: ActivityScenario<MainActivity>) {
        await(home) { it.findViewById<View>(R.id.timeSlot).isEnabled }
        home.onActivity { it.findViewById<View>(R.id.timeSlot).performClick() }
        val unavailable = findText(context.getString(R.string.time_slot_unavailable, context.slotLabel(0)))
        assertFalse(unavailable.isEnabled)
        // The 18:00 row is shown and enabled; pick it by position so the test doesn't depend on
        // where the popup is drawn (above or below the button, which changes with the layout).
        assertTrue(findText(context.slotLabel(ServiceShift.slotOf("18:00")!!)).isEnabled)
        home.onActivity { assertTrue(it.timeMenu!!.performItemClick(ServiceShift.slotOf("18:00")!!)) }
        await(home) { it.findViewById<View>(R.id.findRide).isEnabled }
        home.onActivity { it.findViewById<View>(R.id.findRide).performClick() }
    }

    /**
     * Finds [text] in any window on screen. Android 12L can report the activity, not the dialog
     * on top of it, as the "active" window, so searching only rootInActiveWindow missed dialogs.
     */
    private fun findText(text: String): android.view.accessibility.AccessibilityNodeInfo {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val deadline = SystemClock.elapsedRealtime() + 5000
        var roots: List<android.view.accessibility.AccessibilityNodeInfo>
        do {
            roots = listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root }
            for (root in roots) {
                root.findAccessibilityNodeInfosByText(text)?.firstOrNull {
                    it.packageName?.toString() == context.packageName &&
                        it.text?.toString()?.equals(text, ignoreCase = true) == true
                }?.let { return it }
            }
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        val seen = roots.map { "${it.packageName}: ${it.className}" }.distinct()
        error("Could not find $text. Windows on screen: $seen")
    }

    private fun tapText(text: String) {
        val node = findText(text)
        assertTrue(node.performAction(ACTION_CLICK) || node.parent?.performAction(ACTION_CLICK) == true)
    }

    private fun <T : Activity> await(scenario: ActivityScenario<T>, condition: (T) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20000
        do {
            var ready = false
            scenario.onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Timed out waiting for the screen")
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20000
        do {
            var ready = false
            instrumentation.runOnMainSync { ready = condition() }
            if (ready) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Timed out waiting for $what")
    }
}
