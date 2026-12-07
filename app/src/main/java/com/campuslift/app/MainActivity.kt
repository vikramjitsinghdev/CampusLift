package com.campuslift.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.campuslift.app.data.Location
import com.campuslift.app.data.ScheduleTime
import com.campuslift.app.data.ServiceShift
import com.campuslift.app.databinding.ActivityMainBinding
import com.campuslift.app.location.GeoMath
import com.campuslift.app.location.LocationAccess
import com.campuslift.app.location.LocationUnavailableException
import com.campuslift.app.location.StudentLocationSource
import com.campuslift.app.location.distanceText
import com.campuslift.app.notify.RideReminders
import com.campuslift.app.routing.GeoPoint
import com.campuslift.app.routing.Place
import com.campuslift.app.routing.PlaceResult
import com.campuslift.app.routing.PlaceSearch
import com.campuslift.app.ui.CampusMap
import com.campuslift.app.ui.HomeState
import com.campuslift.app.ui.MainViewModel
import com.campuslift.app.ui.MapStop
import com.campuslift.app.ui.PlaceAdapter
import com.campuslift.app.ui.ThemeMode
import com.campuslift.app.ui.applySystemBars
import com.campuslift.app.ui.dayText
import com.campuslift.app.ui.slotLabel
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val DATE_PICKER = "date_picker"

/**
 * Home: plan your schedule. Pickup, destination search, date and time, then "Plan my ride"
 * opens the Available times screen. My Rides and Safety & Help open their own screens.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val model: MainViewModel by viewModels()
    /** The open departure-window list, if any. Internal so UI tests can pick a row by position. */
    internal var timeMenu: ListPopupWindow? = null
    private val locationSource by lazy { StudentLocationSource(this) }
    private var findingLocation = false
    private val placeSearch = PlaceSearch()
    private lateinit var suggestions: PlaceAdapter
    private var searchJob: Job? = null
    /** True while the app itself writes into the search bar, so it doesn't start a new search. */
    private var settingDestinationText = false
    // Location is only asked for when the student taps "Nearest pickup to me".
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) findNearestPickup() else showNearestInfo(getString(R.string.location_denied))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A calendar restored after rotation has lost its listener, so close it.
        (supportFragmentManager.findFragmentByTag(DATE_PICKER) as? MaterialDatePicker<*>)?.dismiss()
        CampusMap.init(this)   // the pickup map dialog uses MapLibre
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(binding.root)
        // Re-create reminders for active bookings (WorkManager keeps them, this also covers older bookings).
        RideReminders.createChannels(this)
        lifecycleScope.launch { runCatching { RideReminders.syncAll(applicationContext) } }

        binding.pickup.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val state = model.state.value
                model.selectTrip(state.pickups.getOrNull(position - 1), state.destination)
            }
        }
        binding.pickupMap.setOnClickListener { showPickupMap() }
        // Phones without OpenGL ES 3.0 can't draw the map; the dropdown and "nearest pickup" still work.
        if (!CampusMap.isSupported(this)) binding.pickupMap.visibility = View.GONE
        binding.nearestPickup.setOnClickListener {
            if (LocationAccess.granted(this)) findNearestPickup() else askLocation.launch(LocationAccess.PERMISSIONS)
        }
        setUpDestinationSearch()
        binding.date.setOnClickListener { pickDate() }
        binding.timeSlot.setOnClickListener { showTimeSlots() }
        binding.findRide.setOnClickListener { planMyRide() }
        binding.myRides.setOnClickListener { startActivity(Intent(this, MyRidesActivity::class.java)) }
        binding.safetyHelp.setOnClickListener { startActivity(Intent(this, SafetyActivity::class.java)) }
        binding.retry.setOnClickListener { model.load() }
        // Shows the theme it switches to: "Dark mode" (moon) on the light theme, "Light mode" (sun) on the dark one.
        val dark = ThemeMode.isDark(this)
        binding.themeToggle.setText(if (dark) R.string.theme_light else R.string.theme_dark)
        binding.themeToggle.setIconResource(if (dark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode)
        binding.themeToggle.setOnClickListener { ThemeMode.toggle(this) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect { render(it) } }
        }
    }

    private fun render(state: HomeState) {
        if (binding.pickup.adapter == null && state.pickups.isNotEmpty()) {
            binding.pickup.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                listOf(getString(R.string.select_pickup)) + state.pickups.map { it.name })
            state.pickupId?.let { id ->
                binding.pickup.setSelection(state.pickups.indexOfFirst { it.locationId == id }.plus(1).coerceAtLeast(0))
            }
        }
        // After the screen is re-created, put the chosen destination back in the search bar.
        state.destination?.let { if (binding.destination.text.isNullOrEmpty()) setDestinationText(it.name) }
        // Same place as the pickup: the same seed location, or a searched place right at the pickup
        // (Head Hall is both a pickup and a destination).
        val pickupPlace = state.pickups.firstOrNull { it.locationId == state.pickupId }
        val sameAsPickup = state.destination != null && isSamePlace(pickupPlace, state.destination)
        val sameText = getString(R.string.destination_same_as_pickup)
        if (sameAsPickup) showDestinationInfo(sameText)
        else if (state.destination != null && binding.destinationInfo.text == sameText)
            // The pickup changed away from the destination: the warning no longer applies.
            showDestinationInfo(getString(R.string.destination_chosen, state.destination.name))
        binding.progress.visibility = if (state.loading || state.searching) View.VISIBLE else View.GONE
        val now = ScheduleTime.now()
        val bookable = state.rides.filter { it.seatsLeft > 0 && !now.hasDeparted(it.serviceDate, it.departureTime) }
        val hasTrip = state.pickupId != null && state.destination != null && !sameAsPickup
        val slotAvailable = state.slot != null && bookable.any { ServiceShift.slotOf(it.departureTime) == state.slot }
        binding.findRide.isEnabled = hasTrip && slotAvailable && !state.searching
        binding.pickupMap.isEnabled = state.pickups.isNotEmpty()
        binding.nearestPickup.isEnabled = state.pickups.isNotEmpty() && !findingLocation
        binding.timeSlot.text = state.slot?.let { getString(R.string.time_slot_dropdown, slotLabel(it)) }
            ?: getString(R.string.choose_time_slot)
        binding.timeSlot.isEnabled = hasTrip && !state.searching
        if (!binding.timeSlot.isEnabled) timeMenu?.dismiss()
        binding.pickup.isEnabled = !state.loading
        binding.retry.visibility = if (state.failed) View.VISIBLE else View.GONE
        binding.date.text = getString(R.string.date_button, dayText(state.date))
        binding.date.isEnabled = !state.loading
        binding.status.setText(when {
            state.loading -> R.string.loading
            state.failed -> R.string.database_error
            state.searching -> R.string.searching
            hasTrip && bookable.isEmpty() -> R.string.no_slot_available
            else -> R.string.ready
        })
        state.message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); model.messageShown() }
    }

    /** Opens Available times for the chosen trip, date and window. */
    private fun planMyRide() {
        val state = model.state.value
        val pickup = state.pickups.firstOrNull { it.locationId == state.pickupId }
        val destination = state.destination
        val slot = state.slot
        if (pickup == null || destination == null || slot == null || destination.locationId == pickup.locationId) {
            Toast.makeText(this, R.string.select_locations, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(PlanRideActivity.intent(this, pickup, destination, state.date, slot))
    }

    // ---- Destination search ----

    private fun setUpDestinationSearch() {
        suggestions = PlaceAdapter(this)
        binding.destination.setAdapter(suggestions)
        binding.destination.doAfterTextChanged { text -> onDestinationTyped(text?.toString().orEmpty()) }
        binding.destination.setOnItemClickListener { _, _, position, _ ->
            suggestions.getItem(position)?.let(::chooseDestination)
        }
        binding.destination.setOnEditorActionListener { _, action, _ ->
            // "Search" on the keyboard picks the first suggestion, if there is one.
            if (action == EditorInfo.IME_ACTION_SEARCH && suggestions.count > 0) {
                suggestions.getItem(0)?.let(::chooseDestination)
                true
            } else false
        }
    }

    private fun onDestinationTyped(text: String) {
        if (settingDestinationText) return
        val query = text.trim()
        val chosen = model.state.value.destination
        if (chosen != null && query == chosen.name) return   // e.g. restored after rotation
        // Typing again means a new search: forget the previous choice.
        if (chosen != null) model.selectTrip(currentPickup(), null)
        searchJob?.cancel()
        if (query.length < PlaceSearch.MIN_CHARS) {
            suggestions.update(emptyList())
            binding.destinationInfo.visibility = View.GONE
            return
        }
        searchJob = lifecycleScope.launch {
            delay(SEARCH_DELAY_MS)   // wait until the student pauses typing
            showDestinationInfo(getString(R.string.destination_searching))
            val local = campusMatches(query)
            val result = placeSearch.suggest(query)
            val remote = (result as? PlaceResult.Success)?.places.orEmpty()
            val places = (local + remote).distinctBy { it.name.lowercase() to (it.latitude * 1000).toInt() }
            suggestions.update(places)
            when {
                places.isNotEmpty() -> {
                    binding.destinationInfo.visibility = View.GONE
                    if (binding.destination.hasFocus()) binding.destination.showDropDown()
                }
                result is PlaceResult.Failure -> showDestinationInfo(getString(R.string.destination_search_error))
                else -> showDestinationInfo(getString(R.string.destination_no_results))
            }
        }
    }

    /** The app's own campus places that match, so common spots work even without a connection. */
    private fun campusMatches(query: String): List<Place> {
        val state = model.state.value
        return (state.destinations + state.pickups).distinctBy { it.locationId }
            .filter { it.name.contains(query, ignoreCase = true) && it.latitude != null && it.longitude != null }
            .map { Place(it.name, getString(R.string.campus_place_label, it.name), it.latitude!!, it.longitude!!, it.locationId) }
    }

    private fun chooseDestination(place: Place) {
        searchJob?.cancel()
        setDestinationText(place.name)
        binding.destination.dismissDropDown()
        binding.destination.clearFocus()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(binding.destination.windowToken, 0)
        val destination = place.toLocation()
        val pickup = currentPickup()
        model.selectTrip(pickup, destination)
        showDestinationInfo(
            if (isSamePlace(pickup, destination)) getString(R.string.destination_same_as_pickup)
            else getString(R.string.destination_chosen, place.label))
    }

    private fun setDestinationText(text: String) {
        settingDestinationText = true
        binding.destination.setText(text, false)   // false: don't open the suggestion list
        binding.destination.setSelection(text.length)
        settingDestinationText = false
    }

    /** The destination is the pickup itself: the same seed location, or a searched place within 150 m of it. */
    private fun isSamePlace(pickup: Location?, destination: Location?): Boolean =
        pickup != null && destination != null &&
            (destination.locationId == pickup.locationId || GeoMath.samePlace(pickup, destination))

    private fun showDestinationInfo(text: String) {
        binding.destinationInfo.text = text
        binding.destinationInfo.visibility = View.VISIBLE
    }

    private fun currentPickup(): Location? {
        val state = model.state.value
        return state.pickups.firstOrNull { it.locationId == state.pickupId }
    }

    // ---- Date and time ----

    private fun showTimeSlots() {
        val now = ScheduleTime.now()
        val enabled = model.state.value.rides.filter { it.seatsLeft > 0 && !now.hasDeparted(it.serviceDate, it.departureTime) }
            .mapNotNull { ServiceShift.slotOf(it.departureTime) }.toSet()
        val labels = (0 until ServiceShift.SLOT_COUNT).map {
            if (it in enabled) slotLabel(it) else getString(R.string.time_slot_unavailable, slotLabel(it))
        }
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            override fun areAllItemsEnabled() = false
            override fun isEnabled(position: Int) = position in enabled
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(getColor(if (position in enabled) R.color.ink else R.color.muted))
                    isEnabled = position in enabled
                }
        }
        timeMenu = ListPopupWindow(this).apply {
            anchorView = binding.timeSlot
            width = binding.timeSlot.width
            isModal = true
            setAdapter(adapter)
            setOnItemClickListener { _, _, position, _ ->
                if (position in enabled) model.selectSlot(position)
                dismiss()
            }
            show()
        }
    }

    /** Opens the calendar. Only today and the next 30 days can be chosen. */
    private fun pickDate() {
        if (supportFragmentManager.findFragmentByTag(DATE_PICKER) != null) return
        fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val today = LocalDate.parse(ServiceShift.currentDate(ScheduleTime.now()))
        val last = today.plusDays(ScheduleTime.BOOKING_DAYS_AHEAD)
        val limits = CalendarConstraints.Builder()
            .setStart(millis(today))
            .setEnd(millis(last))
            .setValidator(CompositeDateValidator.allOf(listOf<CalendarConstraints.DateValidator>(
                DateValidatorPointForward.from(millis(today)),
                DateValidatorPointBackward.before(millis(last)))))
            .build()
        val chosen = runCatching { LocalDate.parse(model.state.value.date) }.getOrDefault(today)
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.pick_date)
            .setSelection(millis(if (chosen.isBefore(today)) today else chosen))
            .setCalendarConstraints(limits)
            .build()
        picker.addOnPositiveButtonClickListener { picked ->
            model.setDate(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate().toString())
        }
        picker.show(supportFragmentManager, DATE_PICKER)
    }

    // ---- Pickup: map and nearest ----

    private fun showPickupMap() {
        if (!CampusMap.isSupported(this)) return
        // TextureView mode renders correctly inside a dialog and a scrolling page.
        val map = MapView(this, MapLibreMapOptions.createFromAttributes(this).textureMode(true)).apply {
            contentDescription = getString(R.string.pickup_map)
        }
        val name = TextView(this).apply {
            setText(R.string.pickup_map_hint)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(map, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (260 * resources.displayMetrics.density).toInt()))
            addView(TextView(context).apply { setText(R.string.map_attribution) })
        }
        var pickupIndex = 0
        val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.pickup_map)
            .setPositiveButton(R.string.use_pickup) { _, _ -> binding.pickup.setSelection(pickupIndex) }
            .setView(content).setNegativeButton(android.R.string.cancel, null).create()
        var here: GeoPoint? = null
        // Tapping a pin selects that pickup; the id is its position in the pickup list.
        val pickupMap = CampusMap(map, owner = null) { stop ->
            pickupIndex = stop.id + 1
            name.text = here?.let {
                getString(R.string.pickup_distance, stop.name,
                    distanceText(GeoMath.distanceMeters(it, GeoPoint(stop.latitude, stop.longitude))))
            } ?: stop.name
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = true
        }
        val stops = model.state.value.pickups.mapIndexedNotNull { i, location ->
            val lat = location.latitude ?: return@mapIndexedNotNull null
            val lon = location.longitude ?: return@mapIndexedNotNull null
            MapStop(i, location.name, lat, lon)
        }
        // If location is already allowed, show the student as a green dot while the map is open.
        val following = if (!LocationAccess.granted(this)) null else lifecycleScope.launch {
            var framed = false
            try {
                locationSource.updates().collect { point ->
                    here = point
                    pickupMap.setStudent(point)
                    val nearest = GeoMath.nearest(point, model.state.value.pickups)?.second ?: Double.MAX_VALUE
                    if (!framed && nearest < GeoMath.WALKABLE_METERS) {
                        framed = true
                        pickupMap.frame(stops.map { GeoPoint(it.latitude, it.longitude) } + point)
                    }
                }
            } catch (_: LocationUnavailableException) { /* the pins still work without it */ }
        }
        dialog.setOnDismissListener { following?.cancel(); pickupMap.stop() }
        dialog.show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = false
        pickupMap.start()
        pickupMap.show(emptyList(), stops)
        // Highlight the pickup already chosen in the dropdown, if any.
        (binding.pickup.selectedItemPosition - 1).takeIf { it >= 0 }?.let(pickupMap::select)
    }

    /** Finds the student's position once and selects the closest pickup. */
    private fun findNearestPickup() {
        if (!LocationAccess.enabled(this)) {
            showNearestInfo(getString(R.string.location_off))
            return
        }
        findingLocation = true
        binding.nearestPickup.isEnabled = false
        showNearestInfo(getString(R.string.location_finding))
        lifecycleScope.launch {
            val here = locationSource.current()
            findingLocation = false
            binding.nearestPickup.isEnabled = model.state.value.pickups.isNotEmpty()
            val pickups = model.state.value.pickups
            val nearest = here?.let { GeoMath.nearest(it, pickups) }
            when {
                nearest == null -> showNearestInfo(getString(R.string.location_timeout))
                nearest.second > GeoMath.WALKABLE_METERS ->
                    showNearestInfo(getString(R.string.location_far, distanceText(nearest.second)))
                else -> {
                    val (place, meters) = nearest
                    binding.pickup.setSelection(pickups.indexOf(place) + 1)
                    showNearestInfo(getString(R.string.nearest_pickup_result, place.name,
                        distanceText(meters), GeoMath.walkingMinutes(meters)))
                }
            }
        }
    }

    private fun showNearestInfo(text: String) {
        binding.nearestInfo.text = text
        binding.nearestInfo.visibility = View.VISIBLE
    }

    override fun onResume() { super.onResume(); model.refresh() }
    override fun onPause() { timeMenu?.dismiss(); super.onPause() }

    companion object {
        private const val SEARCH_DELAY_MS = 350L
    }
}
