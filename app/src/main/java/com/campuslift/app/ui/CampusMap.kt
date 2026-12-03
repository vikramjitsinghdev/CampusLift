package com.campuslift.app.ui

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.campuslift.app.BuildConfig
import com.campuslift.app.R
import com.campuslift.app.routing.GeoPoint
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** A pin on the map. [id] is handed back when the student taps it. */
data class MapStop(
    val id: Int,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val isDestination: Boolean = false,
)

/**
 * Interactive MapLibre map drawn from OpenStreetMap vector tiles.
 *
 * The student can pan, pinch-zoom and double-tap. It shows an optional route line,
 * pickup/destination pins (tappable when [onStopTapped] is set) and an optional vehicle dot.
 * The data is kept here, so it is drawn as soon as the map style finishes loading,
 * and tests can read [route], [stops] and [vehicle] without waiting for tiles.
 *
 * Pass a [owner] to follow its lifecycle; otherwise call [start] and [stop] yourself (dialogs).
 */
class CampusMap(
    private val view: MapView,
    owner: LifecycleOwner?,
    savedInstanceState: Bundle? = null,
    private val onStopTapped: ((MapStop) -> Unit)? = null,
) {
    var route: List<GeoPoint> = emptyList(); private set
    var stops: List<MapStop> = emptyList(); private set
    var vehicle: GeoPoint? = null; private set
    /** The student's own position (green dot). */
    var student: GeoPoint? = null; private set
    /** Walking directions to the pickup (dashed green line). */
    var walk: List<GeoPoint> = emptyList(); private set
    private var focus: List<GeoPoint>? = null
    private var selectedId: Int? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var pendingFit = false
    private val density = view.resources.displayMetrics.density

    /**
     * False when the phone's GPU lacks OpenGL ES 3.0, which MapLibre needs (for example the
     * Android 8.0/8.1 emulators). The map then never starts and stays hidden, the screen keeps
     * its text and route preview, and the app does not crash. Route, pins and dots are still
     * recorded in [route], [stops] and [vehicle].
     */
    val available: Boolean = isSupported(view.context)

    /** Shows or hides the map. It always stays hidden when the map is not [available]. */
    fun setVisible(visible: Boolean) {
        view.visibility = if (visible && available) View.VISIBLE else View.GONE
    }

    init {
        if (available) startMap(savedInstanceState, owner) else view.visibility = View.GONE
    }

    private fun startMap(savedInstanceState: Bundle?, owner: LifecycleOwner?) {
        view.onCreate(savedInstanceState)
        keepGesturesInsideMap()
        view.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (pendingFit && right - left > 0) fit()
        }
        view.getMapAsync { loaded ->
            map = loaded
            loaded.uiSettings.isRotateGesturesEnabled = false
            loaded.uiSettings.isTiltGesturesEnabled = false
            loaded.setMinZoomPreference(10.0)
            loaded.setMaxZoomPreference(18.5)
            loaded.moveCamera(CameraUpdateFactory.newLatLngZoom(FREDERICTON, 13.0))
            loaded.addOnMapClickListener { point -> tapped(loaded, point) }
            loaded.setStyle(Style.Builder().fromUri(BuildConfig.MAP_STYLE_URL)) { ready ->
                style = ready
                addLayers(ready)
                draw()
            }
            if (pendingFit) fit()
        }
        owner?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = view.onStart()
            override fun onResume(owner: LifecycleOwner) = view.onResume()
            override fun onPause(owner: LifecycleOwner) = view.onPause()
            override fun onStop(owner: LifecycleOwner) = view.onStop()
            override fun onDestroy(owner: LifecycleOwner) = view.onDestroy()
        })
    }

    /** Draws [points] as a driving route plus [stops], then frames them. */
    fun show(points: List<GeoPoint>, stops: List<MapStop>) {
        route = if (points.size >= 2) points else emptyList()
        this.stops = stops
        focus = null
        draw()
        fit()
    }

    fun clear() {
        route = emptyList(); stops = emptyList(); vehicle = null; walk = emptyList(); selectedId = null
        draw()
    }

    /** Shows (or hides, with null) the student's own position without moving the camera. */
    fun setStudent(point: GeoPoint?) {
        student = point
        style?.getSourceAs<GeoJsonSource>(STUDENT_SOURCE)?.setGeoJson(collection(listOfNotNull(point?.let {
            Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude))
        })))
    }

    /** Draws (or clears, with an empty list) a walking route. */
    fun setWalk(points: List<GeoPoint>) {
        walk = if (points.size >= 2) points else emptyList()
        style?.getSourceAs<GeoJsonSource>(WALK_SOURCE)?.setGeoJson(line(walk))
    }

    /** Moves the camera so all [points] are in view, e.g. the student and their pickup. */
    fun frame(points: List<GeoPoint>) {
        focus = points
        fit()
    }

    /** Moves (or hides, with null) the vehicle dot without moving the camera. */
    fun setVehicle(point: GeoPoint?) {
        vehicle = point
        style?.getSourceAs<GeoJsonSource>(VEHICLE_SOURCE)?.setGeoJson(collection(listOfNotNull(point?.let {
            Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude))
        })))
    }

    /** Highlights one pin, e.g. the pickup already chosen in the dropdown. */
    fun select(id: Int?) {
        selectedId = id
        draw()
    }

    /** For maps without a lifecycle owner, such as the one inside a dialog. */
    fun start() { if (available) { view.onStart(); view.onResume() } }
    fun stop() { if (available) { view.onPause(); view.onStop(); view.onDestroy() } }

    private fun addLayers(s: Style) {
        val context = view.context
        val red = context.getColor(R.color.campus_red)
        val ink = context.getColor(R.color.map_ink)   // the map stays light, so its labels stay dark
        s.addSource(GeoJsonSource(ROUTE_SOURCE))
        s.addSource(GeoJsonSource(STOP_SOURCE))
        s.addSource(GeoJsonSource(VEHICLE_SOURCE))
        s.addSource(GeoJsonSource(WALK_SOURCE))
        s.addSource(GeoJsonSource(STUDENT_SOURCE))
        val green = context.getColor(R.color.student_green)
        val round = arrayOf(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        s.addLayer(LineLayer(ROUTE_CASING, ROUTE_SOURCE).withProperties(
            PropertyFactory.lineColor(Color.WHITE), PropertyFactory.lineWidth(9f), *round))
        s.addLayer(LineLayer(ROUTE_LINE, ROUTE_SOURCE).withProperties(
            PropertyFactory.lineColor(context.getColor(R.color.route_blue)), PropertyFactory.lineWidth(5f), *round))
        s.addLayer(LineLayer(WALK_LINE, WALK_SOURCE).withProperties(
            PropertyFactory.lineColor(green), PropertyFactory.lineWidth(4f),
            PropertyFactory.lineDasharray(arrayOf(1.2f, 1.2f)), *round))
        s.addLayer(CircleLayer(STOP_LAYER, STOP_SOURCE).withProperties(
            PropertyFactory.circleRadius(Expression.toNumber(Expression.get(RADIUS))),
            PropertyFactory.circleColor(Expression.switchCase(
                Expression.get(DESTINATION), Expression.color(ink), Expression.color(red))),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(2.5f)))
        s.addLayer(SymbolLayer(STOP_LABELS, STOP_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get(NAME)),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(12f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 1.1f)),
            PropertyFactory.textColor(ink),
            PropertyFactory.textHaloColor(Color.WHITE),
            PropertyFactory.textHaloWidth(1.5f)))
        s.addLayer(CircleLayer(VEHICLE_LAYER, VEHICLE_SOURCE).withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(context.getColor(R.color.route_blue)),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(3f)))
        s.addLayer(CircleLayer(STUDENT_HALO, STUDENT_SOURCE).withProperties(
            PropertyFactory.circleRadius(16f),
            PropertyFactory.circleColor(green),
            PropertyFactory.circleOpacity(0.2f)))
        s.addLayer(CircleLayer(STUDENT_DOT, STUDENT_SOURCE).withProperties(
            PropertyFactory.circleRadius(7f),
            PropertyFactory.circleColor(green),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(3f)))
    }

    private fun draw() {
        val s = style ?: return
        s.getSourceAs<GeoJsonSource>(ROUTE_SOURCE)?.setGeoJson(line(route))
        s.getSourceAs<GeoJsonSource>(WALK_SOURCE)?.setGeoJson(line(walk))
        setStudent(student)
        s.getSourceAs<GeoJsonSource>(STOP_SOURCE)?.setGeoJson(collection(stops.map { stop ->
            Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
                addNumberProperty(ID, stop.id)
                addStringProperty(NAME, stop.name)
                addBooleanProperty(DESTINATION, stop.isDestination)
                addNumberProperty(RADIUS, if (stop.id == selectedId) 11 else 8)
            }
        }))
        setVehicle(vehicle)
    }

    private fun fit() {
        val loaded = map
        val points = (focus ?: route.ifEmpty { stops.map { GeoPoint(it.latitude, it.longitude) } })
            .map { LatLng(it.latitude, it.longitude) }
        if (loaded == null || view.width == 0 || points.isEmpty()) {
            pendingFit = points.isNotEmpty()
            return
        }
        pendingFit = false
        val padding = (56 * density).toInt()   // room for pin labels, the logo and the attribution button
        val update = try {
            CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(points).build(), padding)
        } catch (_: RuntimeException) {   // one point, or all points identical
            CameraUpdateFactory.newLatLngZoom(points.first(), 15.0)
        }
        loaded.moveCamera(update)
    }

    private fun tapped(loaded: MapLibreMap, point: LatLng): Boolean {
        val listener = onStopTapped ?: return false
        val screen = loaded.projection.toScreenLocation(point)
        val reach = 24 * density
        val hit = loaded.queryRenderedFeatures(
            RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach), STOP_LAYER).firstOrNull()
        val id = hit?.getNumberProperty(ID)?.toInt() ?: return false
        val stop = stops.firstOrNull { it.id == id } ?: return false
        select(id)
        listener(stop)
        return true
    }

    /** Pages scroll vertically; without this a drag on the map would scroll the page instead. */
    @SuppressLint("ClickableViewAccessibility")
    private fun keepGesturesInsideMap() {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false   // let MapLibre handle the gesture itself
        }
    }

    private fun collection(features: List<Feature>) = FeatureCollection.fromFeatures(features)

    private fun line(points: List<GeoPoint>) = collection(
        if (points.size < 2) emptyList()
        else listOf(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.longitude, it.latitude) }))))

    companion object {
        /** Sent with every map request. MapTiler keys can be restricted to this value. */
        const val USER_AGENT = "CampusLift-Android"
        private val FREDERICTON = LatLng(45.9450, -66.6450)
        private const val ROUTE_SOURCE = "campuslift-route"
        private const val STOP_SOURCE = "campuslift-stops"
        private const val VEHICLE_SOURCE = "campuslift-vehicle"
        private const val ROUTE_CASING = "campuslift-route-casing"
        private const val ROUTE_LINE = "campuslift-route-line"
        private const val STOP_LAYER = "campuslift-stop-pins"
        private const val STOP_LABELS = "campuslift-stop-labels"
        private const val VEHICLE_LAYER = "campuslift-vehicle-dot"
        private const val WALK_SOURCE = "campuslift-walk"
        private const val WALK_LINE = "campuslift-walk-line"
        private const val STUDENT_SOURCE = "campuslift-student"
        private const val STUDENT_HALO = "campuslift-student-halo"
        private const val STUDENT_DOT = "campuslift-student-dot"
        private const val ID = "id"
        private const val NAME = "name"
        private const val DESTINATION = "destination"
        private const val RADIUS = "radius"
        private var initialized = false
        private const val GLES_3_0 = 0x30000

        /** Tests set this to check the no-map path on any device. */
        @VisibleForTesting
        var forceUnsupported = false

        /**
         * MapLibre's OpenGL renderer needs OpenGL ES 3.0. On a GPU with only ES 2.0 it crashes
         * natively (seen on the API 26/27 emulators), so screens check this and skip the map.
         */
        fun isSupported(context: Context): Boolean {
            if (forceUnsupported) return false
            val activityManager = context.getSystemService(ActivityManager::class.java) ?: return false
            return activityManager.deviceConfigurationInfo.reqGlEsVersion >= GLES_3_0
        }

        /** Call before inflating any layout that contains a MapLibre MapView. */
        fun init(context: Context) {
            if (initialized) return
            MapLibre.getInstance(context.applicationContext)
            HttpRequestUtil.setOkHttpClient(OkHttpClient.Builder()
                .addNetworkInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
                }
                .build())
            initialized = true
        }
    }
}
