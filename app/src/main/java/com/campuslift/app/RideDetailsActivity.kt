package com.campuslift.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.campuslift.app.data.AppDatabase
import com.campuslift.app.data.DemoStudent
import com.campuslift.app.data.Location
import com.campuslift.app.data.MyBookingItem
import com.campuslift.app.data.RideState
import com.campuslift.app.data.ScheduleTime
import com.campuslift.app.databinding.ActivityRideDetailsBinding
import com.campuslift.app.routing.OpenRouteService
import com.campuslift.app.routing.RouteError
import com.campuslift.app.routing.RoutePreviews
import com.campuslift.app.routing.RouteResult
import com.campuslift.app.ui.applySystemBars
import com.campuslift.app.ui.DemoRide
import com.campuslift.app.ui.departureText
import com.campuslift.app.ui.stateText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.DecodeHintType
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import com.campuslift.app.routing.GeoPoint
import com.campuslift.app.ui.CampusMap
import com.campuslift.app.ui.MapStop
import com.campuslift.app.location.GeoMath
import com.campuslift.app.location.LocationAccess
import com.campuslift.app.location.LocationUnavailableException
import com.campuslift.app.location.StudentLocationSource
import com.campuslift.app.location.distanceText
import com.campuslift.app.notify.RideReminders
import android.Manifest
import android.os.Build
import android.provider.Settings
import kotlin.math.ceil

/**
 * One booked ride on its own screen: when it leaves, who drives, and the route.
 * Opens right after booking, and from any ride on the My Rides screen.
 */
class RideDetailsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRideDetailsBinding
    private val db by lazy { AppDatabase.getInstance(this) }
    private val bookingId by lazy { intent.getIntExtra(EXTRA_BOOKING_ID, -1) }
    private var busy = false
    private var routeLoading = false
    private var routeLoaded = false
    private var routeJob: Job? = null
    private var booking: MyBookingItem? = null
    private var lastShownState: RideState? = null
    private var lastShownToday: String? = null
    private var demoPoints = emptyList<GeoPoint>()
    /** Which supplied route screenshot fits this booking; null when the drop-off was searched. */
    private var previewDestinationId: Int? = null
    /** Interactive route map. Internal so tests can check what is drawn without waiting for tiles. */
    internal lateinit var routeMap: CampusMap
    private val locationSource by lazy { StudentLocationSource(this) }
    /** Whether "Track me to pickup" is on. A single collector started in onCreate follows it. */
    private val trackingOn = MutableStateFlow(false)
    private val trackingWanted: Boolean get() = trackingOn.value
    private var restoreTracking = false
    private var walkJob: Job? = null
    private var walkOrigin: GeoPoint? = null
    private var framedForTracking = false
    private var arrivalAlertedFor: Int? = null
    // Permissions are only asked when the student taps the matching button.
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) startTracking() else showLocationStatus(getString(R.string.location_denied))
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        booking?.let(::show)
    }
    private val camera = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let(::verifyCode)
    }
    private val image = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) lifecycleScope.launch {
            val code = withContext(Dispatchers.IO) { readQr(uri) }
            if (code == null) badCode() else verifyCode(code)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CampusMap.init(this)   // must run before the layout with the MapLibre map is inflated
        binding = ActivityRideDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(binding.root)
        routeMap = CampusMap(binding.map, this, savedInstanceState)
        binding.toolbar.setTitle(R.string.ride_details_title)
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(R.string.back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.backHome.setOnClickListener { open(MainActivity::class.java) }
        binding.myRides.setOnClickListener { open(MyRidesActivity::class.java) }
        binding.retry.setOnClickListener { load() }
        binding.retryRoute.setOnClickListener { booking?.let(::showRoute) }
        binding.cancelRide.setOnClickListener { confirmCancel() }
        binding.showCode.setOnClickListener { showCode() }
        binding.scanCode.setOnClickListener { chooseScanner() }
        binding.endRide.setOnClickListener { advanceDemo(2) }
        binding.startRide.setOnClickListener { startRide() }
        binding.reminderAction.setOnClickListener { onReminderAction() }
        binding.trackMe.setOnClickListener {
            when {
                trackingWanted -> stopTracking()
                LocationAccess.granted(this) -> startTracking()
                else -> askLocation.launch(LocationAccess.PERMISSIONS)
            }
        }
        restoreTracking = savedInstanceState?.getBoolean(KEY_TRACKING) == true && LocationAccess.granted(this)
        arrivalAlertedFor = savedInstanceState?.getInt(KEY_ALERTED, -1)?.takeIf { it >= 0 }
        RideReminders.createChannels(this)
        // Location updates run only while tracking is on AND this screen is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                trackingOn.collectLatest { on ->
                    if (!on) return@collectLatest
                    try {
                        locationSource.updates().collect(::onLocation)
                    } catch (_: LocationUnavailableException) {
                        showLocationStatus(getString(R.string.location_unavailable))
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    refreshStateIfClockChanged()
                    updateTracking()
                    delay(1000L)
                }
            }
        }
    }

    // Reloading on every return keeps the status right (a ride can become completed meanwhile).
    override fun onStart() { super.onStart(); load() }

    /** Goes to a screen that may already be open underneath, instead of stacking a second copy. */
    private fun open(screen: Class<*>) {
        startActivity(Intent(this, screen).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun load() {
        if (busy) return
        setBusy(true)
        binding.retry.visibility = View.GONE
        lifecycleScope.launch {
            try {
                db.syncSeed(applicationContext)
                show(db.dao().getBooking(bookingId, DemoStudent.ID))
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                binding.status.setText(R.string.database_error)
                binding.retry.visibility = View.VISIBLE
            } finally { setBusy(false) }
        }
    }

    private fun refreshStateIfClockChanged() {
        val item = booking ?: return
        val now = ScheduleTime.now()
        if (now.stateOf(item) != lastShownState || now.today != lastShownToday) {
            show(item)
        }
    }

    private fun show(item: MyBookingItem?) {
        booking = item
        binding.rideCard.visibility = if (item == null) View.GONE else View.VISIBLE
        if (item == null) {
            lastShownState = null
            lastShownToday = null
            binding.status.setText(R.string.booking_missing)
            binding.departure.text = ""
            if (trackingWanted) stopTracking()
            return
        }
        val now = ScheduleTime.now()
        val state = now.stateOf(item)
        lastShownState = state
        lastShownToday = now.today
        binding.status.setText(when (state) {
            RideState.ACTIVE -> when {
                item.demoStage == 1 -> R.string.demo_passenger_checked
                item.demoStage == 2 -> R.string.demo_in_progress
                item.scheduleUnavailable -> R.string.ride_schedule_unavailable_status
                else -> R.string.confirmed
            }
            RideState.COMPLETED -> R.string.completed_ride
            RideState.CANCELLED -> R.string.cancelled_ride
        })
        binding.departure.text = departureText(item.serviceDate, item.departureTime)
        binding.activePickup.text = item.pickup
        binding.activeDestination.text = item.destination
        val car = item.plate?.let { getString(R.string.vehicle_with_plate, item.carModel, it) } ?: item.carModel
        val baseDetails = getString(R.string.booking_details, item.driverName, car,
            item.phone, stateText(state))
        binding.details.text = if (state == RideState.ACTIVE && item.scheduleUnavailable) {
            "$baseDetails\n${getString(R.string.ride_schedule_unavailable_note)}"
        } else baseDetails
        binding.journey.visibility = if (state == RideState.CANCELLED || item.scheduleUnavailable) View.GONE else View.VISIBLE
        binding.journey.text = getString(R.string.ride_journey, binding.status.text)
        val canCancel = state == RideState.ACTIVE && item.demoStage < 2
        val canCheckIn = canCancel && !item.scheduleUnavailable
        binding.cancelRide.visibility = if (canCancel) View.VISIBLE else View.GONE
        binding.showCode.visibility = if (canCheckIn) View.VISIBLE else View.GONE
        binding.scanCode.visibility = if (canCheckIn) View.VISIBLE else View.GONE
        // Start ride opens the live ride screen; once started, the same button reopens it.
        binding.startRide.visibility =
            if (state == RideState.ACTIVE && (item.demoStage == 2 || !item.scheduleUnavailable)) View.VISIBLE else View.GONE
        binding.startRide.setText(if (item.demoStage == 2) R.string.open_live_ride else R.string.start_ride)
        binding.showCode.setText(if (item.demoStage == 0) R.string.demo_student_code else R.string.demo_driver_code)
        binding.scanCode.setText(if (item.demoStage == 0) R.string.demo_scan_student else R.string.demo_scan_driver)
        if (!routeLoaded && !routeLoading) showRoute(item)   // ask once until it succeeds or user retries
        // Reminders and "track me to pickup" only make sense before the ride starts.
        val upcoming = state == RideState.ACTIVE && item.demoStage < 2 && !item.scheduleUnavailable
        updateReminders(item, upcoming)
        binding.trackMe.visibility = if (upcoming) View.VISIBLE else View.GONE
        if (!upcoming && trackingWanted) stopTracking()
        if (upcoming && restoreTracking) { restoreTracking = false; startTracking() }
        updateTracking()
    }

    // ---- Ride reminders ----

    private fun updateReminders(item: MyBookingItem, upcoming: Boolean) {
        if (upcoming) RideReminders.schedule(this, item) else RideReminders.cancel(this, item.bookingId)
        val visibility = if (upcoming) View.VISIBLE else View.GONE
        binding.reminderStatus.visibility = visibility
        binding.reminderAction.visibility = visibility
        if (!upcoming) return
        val on = RideReminders.canNotify(this)
        binding.reminderStatus.setText(if (on) R.string.reminders_on else R.string.reminders_off)
        binding.reminderAction.setText(if (on) R.string.send_test_reminder else R.string.turn_on_reminders)
    }

    private fun onReminderAction() {
        val item = booking ?: return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        when {
            RideReminders.canNotify(this) -> {
                RideReminders.sendTest(this, item.bookingId)
                Toast.makeText(this, R.string.test_reminder_sent, Toast.LENGTH_SHORT).show()
            }
            // Android 13+: ask, unless the student already said "don't ask again".
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (!prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false) ||
                    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) -> {
                prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            // Otherwise notifications were turned off in settings: open them for this app.
            else -> startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    // ---- Student location: track me to pickup ----

    private fun startTracking() {
        val item = booking ?: return
        if (!LocationAccess.enabled(this)) {
            showLocationStatus(getString(R.string.location_off))
            return
        }
        binding.trackMe.setText(R.string.stop_tracking)
        showLocationStatus(getString(R.string.location_finding) + "\n" + getString(R.string.tracking_note))
        showMapForTracking(item)
        trackingOn.value = true   // the collector set up in onCreate starts location updates
    }

    private fun stopTracking() {
        trackingOn.value = false
        walkJob?.cancel(); walkJob = null
        walkOrigin = null
        framedForTracking = false
        routeMap.setStudent(null)
        routeMap.setWalk(emptyList())
        binding.trackMe.setText(R.string.track_me)
        binding.locationStatus.visibility = View.GONE
        // Without a live driving route the map was only shown for tracking: go back to the preview.
        if (!routeLoaded) booking?.let { fallback(it) }
    }

    private fun showMapForTracking(item: MyBookingItem) {
        routeMap.setVisible(true)
        binding.attribution.visibility = if (routeMap.available) View.VISIBLE else View.GONE
        if (routeMap.stops.isEmpty() && demoPoints.size == 2) routeMap.show(emptyList(), stopsFor(item, demoPoints))
    }

    private fun onLocation(point: GeoPoint) {
        val item = booking ?: return
        routeMap.setStudent(point)
        val pickup = demoPoints.firstOrNull() ?: return   // pickup coordinates still loading
        if (routeMap.available && binding.map.visibility != View.VISIBLE) showMapForTracking(item)
        val meters = GeoMath.distanceMeters(point, pickup)
        if (!framedForTracking && meters < GeoMath.WALKABLE_METERS) {
            framedForTracking = true
            routeMap.frame(listOf(point, pickup))
        }
        when {
            meters <= GeoMath.ARRIVED_METERS -> {
                showLocationStatus(getString(R.string.arrived_status, item.pickup))
                routeMap.setWalk(emptyList())
                // The location-based alert, sent once per booking.
                if (arrivalAlertedFor != item.bookingId) {
                    arrivalAlertedFor = item.bookingId
                    RideReminders.notifyArrival(this, item)
                }
            }
            meters > GeoMath.WALKABLE_METERS ->
                showLocationStatus(getString(R.string.walk_status_far, distanceText(meters), item.pickup))
            else -> {
                showLocationStatus(getString(R.string.walk_status, distanceText(meters), item.pickup,
                    GeoMath.walkingMinutes(meters)))
                updateWalkingRoute(point, pickup)
            }
        }
    }

    /** Asks for walking directions again only after the student has moved a fair distance. */
    private fun updateWalkingRoute(from: GeoPoint, pickup: GeoPoint) {
        if (walkJob?.isActive == true) return
        val origin = walkOrigin
        if (origin != null && GeoMath.distanceMeters(origin, from) < WALK_REFRESH_METERS) return
        walkOrigin = from
        walkJob = lifecycleScope.launch {
            val result = try { walkFetcher(from, pickup) } catch (e: CancellationException) { throw e
            } catch (_: Exception) { null }
            if (trackingWanted && result is RouteResult.Success) routeMap.setWalk(result.route.points)
        }
    }

    private fun showLocationStatus(text: String) {
        binding.locationStatus.text = text
        binding.locationStatus.visibility = View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_TRACKING, trackingWanted)
        arrivalAlertedFor?.let { outState.putInt(KEY_ALERTED, it) }
    }

    private fun showCode() {
        val stage = booking?.demoStage ?: return
        val qr = ImageView(this).apply {
            contentDescription = getString(R.string.demo_qr_image)
            adjustViewBounds = true
            maxHeight = (260 * resources.displayMetrics.density).toInt()
            // Student step: the team's own QR picture. Driver step: a generated code that expires.
            if (stage == 0) setImageResource(R.drawable.student_qr) else setImageBitmap(generatedCode(stage))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(binding.showCode.text)
            .setMessage(if (stage == 0) R.string.demo_student_qr_help else R.string.demo_qr_help)
            .setView(qr)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** A one-time demo code for this booking and step, valid for two minutes (see [DemoRide.code]). */
    private fun generatedCode(stage: Int): Bitmap {
        val code = QRCodeWriter().encode(DemoRide.code(bookingId, stage, System.currentTimeMillis()), BarcodeFormat.QR_CODE, 384, 384)
        val pixels = IntArray(code.width * code.height) { i ->
            if (code[i % code.width, i / code.width]) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, code.width, code.height, Bitmap.Config.ARGB_8888)
    }

    private fun chooseScanner() {
        MaterialAlertDialogBuilder(this)
            .setTitle(binding.scanCode.text)
            .setItems(arrayOf(getString(R.string.demo_camera), getString(R.string.demo_image))) { _, choice ->
                if (choice == 0) camera.launch(ScanOptions().apply {
                    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    setPrompt(binding.scanCode.text.toString())
                }) else image.launch("image/*")
            }
            .show()
    }

    private fun readQr(uri: Uri): String? = try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        val largest = maxOf(options.outWidth, options.outHeight)
        options.inSampleSize = (largest / 1600).coerceAtLeast(1)
        options.inJustDecodeBounds = false
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        bitmap?.let {
            val pixels = IntArray(it.width * it.height)
            it.getPixels(pixels, 0, it.width, 0, 0, it.width, it.height)
            val source = RGBLuminanceSource(it.width, it.height, pixels)
            decodeQr(source)
        }
    } catch (_: Exception) { null }

    /**
     * Reads a QR code from a photo or screenshot. Tries the usual binarizer, then a global one that
     * copes better with flat screenshots and uneven light, both with TRY_HARDER.
     */
    private fun decodeQr(source: RGBLuminanceSource): String? {
        val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
        for (bitmap in listOf(BinaryBitmap(HybridBinarizer(source)), BinaryBitmap(GlobalHistogramBinarizer(source)))) {
            try { return QRCodeReader().decode(bitmap, hints).text } catch (_: Exception) { }
        }
        return null
    }

    private fun verifyCode(code: String) {
        lifecycleScope.launch {
            try {
                val item = db.dao().getBooking(bookingId, DemoStudent.ID)
                if (item != null && ScheduleTime.now().stateOf(item) == RideState.ACTIVE &&
                    DemoRide.accepts(code, bookingId, item.demoStage, System.currentTimeMillis())) {
                    advanceDemo(item.demoStage)
                } else badCode()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                Toast.makeText(this@RideDetailsActivity, R.string.operation_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun badCode() =
        Toast.makeText(this, R.string.demo_bad_qr, Toast.LENGTH_LONG).show()

    private fun advanceDemo(stage: Int) {
        lifecycleScope.launch {
            try {
                val dao = db.dao()
                if (dao.advanceDemo(bookingId, DemoStudent.ID, stage, System.currentTimeMillis()) > 0) {
                    val updated = dao.getBooking(bookingId, DemoStudent.ID)
                    if (stage == 2 && updated != null) RideReminders.notifyCompleted(applicationContext, updated)
                    show(updated)
                } else if (stage < 2) badCode()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                Toast.makeText(this@RideDetailsActivity, R.string.operation_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Starts the ride (skipping the QR steps) and opens the live ride screen. */
    private fun startRide() {
        val item = booking ?: return
        if (busy) return
        if (item.demoStage == 2) {
            startActivity(LiveRideActivity.intent(this, bookingId))
            return
        }
        setBusy(true)
        lifecycleScope.launch {
            try {
                val dao = db.dao()
                if (dao.startRide(bookingId, DemoStudent.ID, System.currentTimeMillis()) > 0) {
                    if (trackingWanted) stopTracking()
                    show(dao.getBooking(bookingId, DemoStudent.ID))
                    startActivity(LiveRideActivity.intent(this@RideDetailsActivity, bookingId))
                } else {
                    show(dao.getBooking(bookingId, DemoStudent.ID))
                    Toast.makeText(this@RideDetailsActivity, R.string.operation_error, Toast.LENGTH_LONG).show()
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                Toast.makeText(this@RideDetailsActivity, R.string.operation_error, Toast.LENGTH_LONG).show()
            } finally { setBusy(false) }
        }
    }

    /**
     * In progress (stage 2): nothing is simulated here. The ride is tracked with the phone's real
     * location on the Live ride screen; Complete ride is offered here too.
     */
    private fun updateTracking() {
        val visibility = if (booking?.demoStage == 2) View.VISIBLE else View.GONE
        binding.demoTracking.visibility = visibility
        binding.endRide.visibility = visibility
        if (visibility == View.VISIBLE) binding.demoTracking.setText(R.string.ride_in_progress_note)
    }

    /** The place the student searched for, if this booking has one (bookings since version 5). */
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

    private fun stopsFor(item: MyBookingItem, points: List<GeoPoint>) = listOf(
        MapStop(0, item.pickup, points.first().latitude, points.first().longitude),
        MapStop(1, item.destination, points.last().latitude, points.last().longitude, isDestination = true),
    )

    /** Live map when OpenRouteService answers, otherwise the supplied screenshot for this trip. */
    private fun showRoute(item: MyBookingItem) {
        if (routeLoading) return
        routeLoading = true
        if (item.dropoffLatitude == null) previewDestinationId = item.destinationId
        binding.retryRoute.isEnabled = false
        binding.retryRoute.visibility = View.GONE
        binding.routeInfo.setText(R.string.route_loading)
        routeJob?.cancel()
        routeJob = lifecycleScope.launch {
            try {
                val pickup = db.dao().getLocation(item.pickupId)
                val scheduled = db.dao().getLocation(item.destinationId)
                val destination = dropoffOf(item) ?: scheduled
                // The supplied route screenshots only match the app's own campus destinations.
                val scheduledPoint = scheduled?.let(::point)
                val destinationPoint = destination?.let(::point)
                previewDestinationId = when {
                    dropoffOf(item) == null -> item.destinationId
                    scheduledPoint != null && destinationPoint != null &&
                        GeoMath.distanceMeters(scheduledPoint, destinationPoint) < 100 -> item.destinationId
                    else -> null
                }
                demoPoints = listOfNotNull(pickup, destination).mapNotNull { location ->
                    val lat = location.latitude
                    val lon = location.longitude
                    if (lat != null && lon != null) GeoPoint(lat, lon) else null
                }
                val result = if (pickup != null && destination != null) {
                    routeFetcher(pickup, destination)
                } else {
                    RouteResult.Failure(RouteError.MISSING_COORDINATES)
                }
                if (result is RouteResult.Success) {
                    val route = result.route
                    routeLoaded = true
                    binding.retryRoute.visibility = View.GONE
                    binding.routeInfo.text = getString(R.string.route_summary, item.pickup, item.destination,
                        route.distanceMeters / 1000, ceil(route.durationSeconds / 60).toInt())
                    val points = route.points
                    if (routeMap.available) {
                        binding.routePreview.visibility = View.GONE
                        routeMap.setVisible(true)
                        binding.attribution.visibility = View.VISIBLE
                    } else {
                        // No OpenGL ES 3.0 for the map: keep the live distance/time text with the preview picture.
                        showPreviewImage(item)
                    }
                    routeMap.show(points, stopsFor(item, points))   // replaces any earlier line and pins
                    updateTracking()
                } else {
                    val error = (result as? RouteResult.Failure)?.error ?: RouteError.SERVICE
                    fallback(item, error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fallback(item, RouteError.SERVICE)
            } finally {
                routeLoading = false
                binding.retryRoute.isEnabled = true
            }
        }
    }

    /** Shows the supplied route screenshot for this trip, if there is one, and returns it. */
    private fun showPreviewImage(item: MyBookingItem): Int? {
        val image = previewDestinationId?.let { RoutePreviews.image(item.pickupId, it) }
        binding.routePreview.visibility = if (image == null) View.GONE else View.VISIBLE
        image?.let { binding.routePreview.setImageResource(it) }
        return image
    }

    private fun fallback(item: MyBookingItem, error: RouteError? = null) {
        routeMap.setVisible(false)
        binding.attribution.visibility = View.GONE
        val image = showPreviewImage(item)
        val errorText = error?.let {
            getString(when (it) {
                RouteError.MISSING_KEY -> R.string.key_missing
                RouteError.MISSING_COORDINATES -> R.string.coordinates_missing
                RouteError.NETWORK -> R.string.network_error
                RouteError.SERVICE -> R.string.route_error
                RouteError.NO_ROUTE -> R.string.no_route
                RouteError.INVALID_RESPONSE -> R.string.invalid_route
            })
        }
        val fallbackText = getString(if (image == null) R.string.preview_unavailable else R.string.preview_fallback)
        binding.routeInfo.text = if (errorText != null) "$errorText\n$fallbackText" else fallbackText
        val canRetry = error != null && error != RouteError.MISSING_KEY && error != RouteError.MISSING_COORDINATES
        binding.retryRoute.visibility = if (canRetry) View.VISIBLE else View.GONE
        // While tracking, keep the map so the student still sees themselves and the pickup.
        if (trackingWanted) booking?.let(::showMapForTracking)
    }

    /** Asks before cancelling, because a cancelled booking can't be restored. */
    private fun confirmCancel() {
        val item = booking ?: return
        if (busy) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cancel_confirm_title)
            .setMessage(getString(R.string.cancel_confirm_message,
                departureText(item.serviceDate, item.departureTime), item.pickup, item.destination))
            .setNegativeButton(R.string.keep_ride, null)
            .setPositiveButton(R.string.cancel_confirm_yes) { _, _ -> cancel() }
            .show()
    }

    private fun cancel() {
        if (busy) return
        setBusy(true)
        lifecycleScope.launch {
            try {
                val changed = db.dao().cancelBooking(bookingId, DemoStudent.ID, ScheduleTime.now())
                val item = db.dao().getBooking(bookingId, DemoStudent.ID)
                show(item)
                if (changed > 0 && item != null) {
                    RideReminders.notifyCancelled(applicationContext, item)
                    // A clear popup, so the student knows the seat was released.
                    MaterialAlertDialogBuilder(this@RideDetailsActivity)
                        .setTitle(R.string.cancelled_ride)
                        .setMessage(getString(R.string.cancel_done_message,
                            departureText(item.serviceDate, item.departureTime), item.pickup, item.destination))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    Toast.makeText(this@RideDetailsActivity, R.string.cancel_missing, Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                Toast.makeText(this@RideDetailsActivity, R.string.cancel_error, Toast.LENGTH_LONG).show()
            } finally { setBusy(false) }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        binding.progress.visibility = if (value) View.VISIBLE else View.GONE
        binding.cancelRide.isEnabled = !value
        binding.startRide.isEnabled = !value
    }

    companion object {
        private const val EXTRA_BOOKING_ID = "bookingId"
        private const val KEY_TRACKING = "tracking"
        private const val KEY_ALERTED = "arrivalAlerted"
        private const val PREFS = RideReminders.PREFS
        private const val KEY_ASKED_NOTIFICATIONS = RideReminders.KEY_ASKED_NOTIFICATIONS
        /** Re-request walking directions after moving this far. */
        private const val WALK_REFRESH_METERS = 150.0
        internal var routeFetcher: suspend (Location, Location) -> RouteResult = { pickup, destination ->
            OpenRouteService().route(pickup, destination)
        }
        internal var walkFetcher: suspend (GeoPoint, GeoPoint) -> RouteResult = { from, to ->
            OpenRouteService().walk(from, to)
        }
        fun intent(context: Context, bookingId: Int): Intent =
            Intent(context, RideDetailsActivity::class.java).putExtra(EXTRA_BOOKING_ID, bookingId)
    }
}
