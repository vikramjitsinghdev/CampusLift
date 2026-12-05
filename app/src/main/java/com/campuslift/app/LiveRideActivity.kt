package com.campuslift.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.campuslift.app.data.AppDatabase
import com.campuslift.app.data.BookingStatus
import com.campuslift.app.data.DemoStudent
import com.campuslift.app.data.Location
import com.campuslift.app.data.MyBookingItem
import com.campuslift.app.databinding.ActivityLiveRideBinding
import com.campuslift.app.location.GeoMath
import com.campuslift.app.location.LocationAccess
import com.campuslift.app.location.LocationUnavailableException
import com.campuslift.app.location.StudentLocationSource
import com.campuslift.app.location.distanceText
import com.campuslift.app.notify.RideReminders
import com.campuslift.app.routing.GeoPoint
import com.campuslift.app.routing.RouteResult
import com.campuslift.app.ui.CampusMap
import com.campuslift.app.ui.MapStop
import com.campuslift.app.ui.applySystemBars
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Live ride, opened by "Start ride" on Your Ride once the student has boarded.
 *
 * Like the ride screen in Uber or URide, it follows the phone's real location (GPS / network)
 * on a map with the pickup, the destination and the route. Nothing is simulated: the status,
 * distance left and arrival time come only from live location fixes.
 *
 * The ride completes when the live location reaches the destination (within
 * [GeoMath.ARRIVED_METERS]) or when Complete ride is tapped. Both show a popup and send a
 * "Ride completed" notification; the popup's button closes this screen and returns to Home.
 */
class LiveRideActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLiveRideBinding
    /** Internal so tests can check what is drawn without waiting for map tiles. */
    internal lateinit var rideMap: CampusMap
    private val db by lazy { AppDatabase.getInstance(this) }
    private val bookingId by lazy { intent.getIntExtra(EXTRA_BOOKING_ID, -1) }
    private val locationSource by lazy { StudentLocationSource(this) }
    private var booking: MyBookingItem? = null
    private var pickupPoint: GeoPoint? = null
    private var destinationPoint: GeoPoint? = null
    /** Average driving speed from the road route (m/s), used for the arrival estimate. */
    private var speedMps = DEFAULT_SPEED_MPS
    /** The latest real location fix. */
    internal var lastFix: GeoPoint? = null; private set
    private var framedOnFix = false
    private var completing = false
    private var completedShown = false
    private var arrived = false
    private var askedLocation = false
    private var dialog: AlertDialog? = null
    /** The "Ride completed" popup, for tests. */
    internal val completionDialog: AlertDialog? get() = dialog
    private val locationOn = MutableStateFlow(false)

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CampusMap.init(this)   // must run before the layout with the MapLibre map is inflated
        binding = ActivityLiveRideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(binding.root)
        // Like a navigation app: the screen stays on while the ride is being tracked.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        rideMap = CampusMap(binding.map, this, savedInstanceState)
        binding.noMap.visibility = if (rideMap.available) View.GONE else View.VISIBLE
        binding.attribution.visibility = if (rideMap.available) View.VISIBLE else View.GONE
        binding.toolbar.setTitle(R.string.live_ride_title)
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(R.string.back)
        binding.toolbar.setNavigationOnClickListener { finish() }   // the ride stays in progress on Your Ride
        binding.completeRide.setOnClickListener { complete(reachedDestination = false) }
        binding.locationAction.setOnClickListener { onLocationAction() }
        binding.recenter.setOnClickListener { recenter() }
        askedLocation = savedInstanceState?.getBoolean(KEY_ASKED_LOCATION) == true
        arrived = savedInstanceState?.getBoolean(KEY_ARRIVED) == true
        RideReminders.createChannels(this)
        lifecycleScope.launch { load() }
        // Live location, only while this screen is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                locationOn.collectLatest { on ->
                    if (!on) return@collectLatest
                    try {
                        // Only fresh fixes: an old cached position must never "arrive" a ride.
                        locationSource.updates(lastKnownMaxAgeMs = FRESH_FIX_MS).collect(::onLocation)
                    } catch (_: LocationUnavailableException) {
                        needLocation(R.string.live_ride_location_off, showAction = false)
                    }
                }
            }
        }
    }

    // Coming back from settings (location turned on or allowed) starts tracking straight away.
    override fun onStart() {
        super.onStart()
        if (booking != null && !completedShown && !locationOn.value) startLocation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKED_LOCATION, askedLocation)
        outState.putBoolean(KEY_ARRIVED, arrived)
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private suspend fun load() {
        try {
            val dao = db.dao()
            var item = dao.getBooking(bookingId, DemoStudent.ID)
            // Opened for a booking that hasn't started yet: start it now.
            if (item != null && item.status == BookingStatus.CONFIRMED && item.demoStage < 2) {
                dao.startRide(bookingId, DemoStudent.ID, System.currentTimeMillis())
                item = dao.getBooking(bookingId, DemoStudent.ID)
            }
            booking = item
            when {
                item == null -> { unavailable(R.string.booking_missing); return }
                item.demoStage == 3 -> { showCompleted(item); return }   // e.g. reopened after rotating
                item.status != BookingStatus.CONFIRMED || item.demoStage != 2 -> {
                    unavailable(R.string.live_ride_unavailable); return
                }
            }
            binding.trip.text = getString(R.string.live_ride_trip, item.pickup, item.destination)
            binding.completeRide.isEnabled = true
            loadRoute(item)
            if (!completedShown) startLocation()
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            unavailable(R.string.operation_error)
        }
    }

    private fun unavailable(message: Int) {
        binding.status.setText(message)
        binding.completeRide.visibility = View.GONE
        binding.rideProgress.visibility = View.GONE
    }

    /** Pins and a straight line first, so the map shows at once, then the road route if it loads. */
    private suspend fun loadRoute(item: MyBookingItem) {
        val dao = db.dao()
        val pickup = dao.getLocation(item.pickupId)
        val destination = dropoffOf(item) ?: dao.getLocation(item.destinationId)
        pickupPoint = pickup?.let(::point)
        destinationPoint = destination?.let(::point)
        val start = pickupPoint
        val end = destinationPoint
        if (pickup == null || destination == null || start == null || end == null) {
            binding.status.setText(R.string.coordinates_missing)
            return
        }
        drawRoute(listOf(start, end), roads = false)
        val result = try {
            RideDetailsActivity.routeFetcher(pickup, destination)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { null }
        if (result is RouteResult.Success && result.route.points.size >= 2 && !completedShown) {
            val route = result.route
            if (route.distanceMeters > 0 && route.durationSeconds > 0) {
                speedMps = route.distanceMeters / route.durationSeconds
            }
            drawRoute(route.points, roads = true)
        }
    }

    private fun drawRoute(points: List<GeoPoint>, roads: Boolean) {
        val item = booking ?: return
        binding.routeNote.visibility = if (roads) View.GONE else View.VISIBLE
        rideMap.setVisible(true)
        rideMap.show(points, listOf(
            MapStop(0, item.pickup, points.first().latitude, points.first().longitude),
            MapStop(1, item.destination, points.last().latitude, points.last().longitude, isDestination = true),
        ))
        lastFix?.let { rideMap.frame(listOf(it, points.last())) }
    }

    // ---- Live location ----

    private fun startLocation() {
        when {
            completedShown -> return
            !LocationAccess.granted(this) ->
                if (!askedLocation) {
                    askedLocation = true
                    askLocation.launch(LocationAccess.PERMISSIONS)
                } else needLocation(R.string.live_ride_location_denied, showAction = true)
            !LocationAccess.enabled(this) -> needLocation(R.string.live_ride_location_off, showAction = true)
            else -> {
                binding.locationAction.visibility = View.GONE
                if (lastFix == null) binding.status.setText(R.string.location_finding)
                locationOn.value = true
            }
        }
    }

    /** Live tracking needs location: say why it is missing and offer a way to fix it. */
    private fun needLocation(message: Int, showAction: Boolean) {
        locationOn.value = false
        binding.status.setText(message)
        binding.locationAction.visibility = if (showAction) View.VISIBLE else View.GONE
    }

    private fun onLocationAction() {
        when {
            !LocationAccess.granted(this) && LocationAccess.PERMISSIONS.any { shouldShowRequestPermissionRationale(it) } ->
                askLocation.launch(LocationAccess.PERMISSIONS)
            !LocationAccess.granted(this) -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)))
            else -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun onLocation(point: GeoPoint) {
        val item = booking ?: return
        if (completedShown || completing) return
        lastFix = point
        rideMap.setStudent(point)
        if (rideMap.available) binding.recenter.visibility = View.VISIBLE   // nothing to re-center without a map
        val destination = destinationPoint ?: return
        if (!framedOnFix) {
            framedOnFix = true
            rideMap.frame(listOf(point, destination))
        }
        val left = GeoMath.distanceMeters(point, destination)
        val total = pickupPoint?.let { GeoMath.distanceMeters(it, destination) } ?: 0.0
        binding.rideProgress.progress =
            if (total > 0) (((total - left) / total).coerceIn(0.0, 1.0) * 100).toInt() else 0
        val minutes = ceil(left / speedMps / 60).toInt().coerceAtLeast(1)
        binding.status.text = getString(R.string.live_ride_status, distanceText(left), item.destination, minutes)
        if (left <= GeoMath.ARRIVED_METERS) complete(reachedDestination = true)
    }

    /** Shows the student's live position and the destination together again after panning. */
    private fun recenter() {
        val fix = lastFix ?: return
        rideMap.frame(listOfNotNull(fix, destinationPoint))
    }

    // ---- Completing the ride ----

    /** Marks the ride completed (stage 2 → 3), sends the notification and shows the popup. */
    private fun complete(reachedDestination: Boolean) {
        val item = booking ?: return
        if (completing || completedShown) return
        completing = true
        binding.completeRide.isEnabled = false
        lifecycleScope.launch {
            try {
                val dao = db.dao()
                dao.advanceDemo(bookingId, DemoStudent.ID, 2, System.currentTimeMillis())
                val done = dao.getBooking(bookingId, DemoStudent.ID) ?: item
                if (done.demoStage == 3) {
                    booking = done
                    arrived = reachedDestination
                    RideReminders.notifyCompleted(applicationContext, done)
                    showCompleted(done)
                } else {
                    failed()
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                failed()
            } finally {
                completing = false
            }
        }
    }

    private fun failed() {
        binding.completeRide.isEnabled = true
        Toast.makeText(this, R.string.operation_error, Toast.LENGTH_LONG).show()
    }

    private fun showCompleted(item: MyBookingItem) {
        completedShown = true
        locationOn.value = false
        binding.locationAction.visibility = View.GONE
        binding.trip.text = getString(R.string.live_ride_trip, item.pickup, item.destination)
        binding.status.setText(R.string.completed_ride)
        binding.rideProgress.progress = 100
        binding.completeRide.isEnabled = false
        dialog?.dismiss()
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.completed_ride)
            .setMessage(getString(if (arrived) R.string.live_ride_arrived_message else R.string.live_ride_completed_message,
                item.destination, item.pickup))
            .setCancelable(false)
            .setPositiveButton(R.string.back_home) { _, _ -> goHome() }
            .show()
    }

    /** Closes this screen and everything above Home (Your Ride, My Rides), then shows Home. */
    private fun goHome() {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /** The place the student searched for, if this booking has one. */
    private fun dropoffOf(item: MyBookingItem): Location? {
        val lat = item.dropoffLatitude ?: return null
        val lon = item.dropoffLongitude ?: return null
        return Location(item.destinationId, item.destination, lat, lon)
    }

    private fun point(location: Location): GeoPoint? {
        val lat = location.latitude ?: return null
        val lon = location.longitude ?: return null
        return GeoPoint(lat, lon)
    }

    companion object {
        private const val EXTRA_BOOKING_ID = "bookingId"
        private const val KEY_ASKED_LOCATION = "askedLocation"
        private const val KEY_ARRIVED = "arrived"
        /** 30 km/h, for the arrival estimate when no road route is available. */
        private const val DEFAULT_SPEED_MPS = 30_000.0 / 3600
        private const val FRESH_FIX_MS = 15_000L

        fun intent(context: Context, bookingId: Int): Intent =
            Intent(context, LiveRideActivity::class.java).putExtra(EXTRA_BOOKING_ID, bookingId)
    }
}
