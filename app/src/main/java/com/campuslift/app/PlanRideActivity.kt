package com.campuslift.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.campuslift.app.data.Location
import com.campuslift.app.data.RideListItem
import com.campuslift.app.data.ScheduleTime
import com.campuslift.app.data.ServiceShift
import com.campuslift.app.databinding.ActivityPlanRideBinding
import com.campuslift.app.notify.RideReminders
import com.campuslift.app.routing.RouteResult
import com.campuslift.app.ui.CampusMap
import com.campuslift.app.ui.HomeState
import com.campuslift.app.ui.MainViewModel
import com.campuslift.app.ui.MapStop
import com.campuslift.app.ui.RideAdapter
import com.campuslift.app.ui.applySystemBars
import com.campuslift.app.ui.dayText
import com.campuslift.app.ui.departureText
import com.campuslift.app.ui.slotLabel
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * "Available times": the departures in the chosen window, the selected ride's details,
 * an interactive map of the trip and Confirm ride. Confirming opens Your Ride.
 */
class PlanRideActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPlanRideBinding
    private val model: MainViewModel by viewModels()
    private val rides = RideAdapter { select(it) }
    /** Internal so UI tests can check the map without waiting for tiles. */
    internal lateinit var routeMap: CampusMap
    private lateinit var pickup: Location
    private lateinit var destination: Location
    private var slot = -1
    private var selectedId: Int? = null
    private var drawnRoute: RouteResult.Success? = null
    private var firstResume = true
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { bookSelected() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val from = intent.location(PICKUP)
        val to = intent.location(DESTINATION)
        val date = intent.getStringExtra(EXTRA_DATE)
        slot = intent.getIntExtra(EXTRA_SLOT, -1)
        if (from == null || to == null || date == null || slot < 0) { finish(); return }
        pickup = from
        destination = to
        CampusMap.init(this)   // before inflating the MapLibre map
        binding = ActivityPlanRideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(binding.root)
        binding.toolbar.setTitle(R.string.plan_screen_title)
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(R.string.back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.summary.text = getString(R.string.plan_summary, pickup.name, destination.name, dayText(date), slotLabel(slot))
        routeMap = CampusMap(binding.map, this, savedInstanceState)
        routeMap.show(emptyList(), stops())   // pins straight away; the driving route follows
        binding.rides.layoutManager = LinearLayoutManager(this)
        binding.rides.adapter = rides
        binding.confirmRide.setOnClickListener {
            // Android 13+: ask once, here, so the "Ride confirmed" notification can be shown.
            // The booking goes ahead whatever the student answers.
            if (RideReminders.shouldAskPermission(this)) {
                RideReminders.markPermissionAsked(this)
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else bookSelected()
        }
        selectedId = savedInstanceState?.getInt(KEY_SELECTED, -1)?.takeIf { it >= 0 }
        if (savedInstanceState == null) {
            model.setDate(date)
            model.search(pickup, destination)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect(::render) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!firstResume) model.refresh()   // seats may have changed while away
        firstResume = false
    }

    private fun render(state: HomeState) {
        val results = results(state)
        if (results.none { it.rideId == selectedId }) selectedId = results.firstOrNull()?.rideId
        val selected = selectedRide(state)
        binding.progress.visibility = if (state.searching || state.booking || state.routing) View.VISIBLE else View.GONE
        rides.submit(results, state.booking, selected)
        val empty = !state.searching && !state.loading && results.isEmpty()
        binding.status.visibility = if (empty) View.VISIBLE else View.GONE
        binding.status.setText(R.string.plan_no_times)
        binding.rideInfo.text = selected?.let {
            val car = it.plate?.let { plate -> getString(R.string.vehicle_with_plate, it.carModel, plate) } ?: it.carModel
            getString(R.string.ride_info_text, departureText(it.serviceDate, it.departureTime), it.pickup,
                destination.name, it.driverName, car, it.seatsLeft)
        } ?: getString(R.string.ride_info_empty)
        val route = state.route
        binding.routeInfo.text = when {
            state.routing -> getString(R.string.route_loading)
            route is RouteResult.Success -> getString(R.string.route_summary, pickup.name, destination.name,
                route.route.distanceMeters / 1000, ceil(route.route.durationSeconds / 60).toInt())
            route is RouteResult.Failure -> getString(R.string.plan_route_unavailable)
            else -> ""
        }
        if (route is RouteResult.Success && route != drawnRoute) {
            drawnRoute = route
            routeMap.show(route.route.points, stops())
        }
        binding.confirmRide.isEnabled = selected != null && !state.booking && !state.searching
        state.message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); model.messageShown() }
        // Booked: show the ride confirmation, and leave Available times out of the back stack.
        state.openBookingId?.let {
            model.bookingOpened()
            startActivity(RideDetailsActivity.intent(this, it))
            finish()
        }
    }

    /** Bookable departures inside the chosen window. */
    private fun results(state: HomeState): List<RideListItem> {
        if (!state.searched) return emptyList()
        val now = ScheduleTime.now()
        return state.rides.filter {
            it.seatsLeft > 0 && ServiceShift.slotOf(it.departureTime) == slot && !now.hasDeparted(it.serviceDate, it.departureTime)
        }
    }

    private fun bookSelected() { selectedRide(model.state.value)?.let(model::book) }

    private fun selectedRide(state: HomeState) = results(state).firstOrNull { it.rideId == selectedId }

    private fun select(ride: RideListItem) {
        selectedId = ride.rideId
        render(model.state.value)
    }

    private fun stops() = listOfNotNull(
        pickup.latitude?.let { lat -> pickup.longitude?.let { lon -> MapStop(0, pickup.name, lat, lon) } },
        destination.latitude?.let { lat -> destination.longitude?.let { lon -> MapStop(1, destination.name, lat, lon, isDestination = true) } },
    )

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedId?.let { outState.putInt(KEY_SELECTED, it) }
    }

    companion object {
        private const val PICKUP = "pickup"
        private const val DESTINATION = "destination"
        private const val EXTRA_DATE = "date"
        private const val EXTRA_SLOT = "slot"
        private const val KEY_SELECTED = "selectedRide"

        fun intent(context: Context, pickup: Location, destination: Location, date: String, slot: Int): Intent =
            Intent(context, PlanRideActivity::class.java)
                .putLocation(PICKUP, pickup)
                .putLocation(DESTINATION, destination)
                .putExtra(EXTRA_DATE, date)
                .putExtra(EXTRA_SLOT, slot)

        private fun Intent.putLocation(key: String, location: Location): Intent = this
            .putExtra("${key}Id", location.locationId)
            .putExtra("${key}Name", location.name)
            .putExtra("${key}Lat", location.latitude ?: Double.NaN)
            .putExtra("${key}Lon", location.longitude ?: Double.NaN)

        private fun Intent.location(key: String): Location? {
            val name = getStringExtra("${key}Name") ?: return null
            val lat = getDoubleExtra("${key}Lat", Double.NaN)
            val lon = getDoubleExtra("${key}Lon", Double.NaN)
            return Location(getIntExtra("${key}Id", 0), name,
                lat.takeIf { it.isFinite() }, lon.takeIf { it.isFinite() })
        }
    }
}
