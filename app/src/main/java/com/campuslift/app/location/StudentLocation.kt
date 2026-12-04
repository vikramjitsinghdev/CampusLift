package com.campuslift.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.campuslift.app.R
import com.campuslift.app.routing.GeoPoint
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Location permission and settings checks. */
object LocationAccess {
    val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun granted(context: Context) = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun enabled(context: Context): Boolean = context.getSystemService(LocationManager::class.java)
        ?.let(LocationManagerCompat::isLocationEnabled) == true
}

/** Thrown into the flow when the phone has no usable location provider. */
class LocationUnavailableException : Exception()

/**
 * The student's live position from the phone's own GPS and network providers.
 * Uses the platform LocationManager, so it needs no Google Play services and works on emulators.
 * Updates only run while the flow is being collected (the screen is open).
 */
class StudentLocationSource(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission")   // callers check LocationAccess.granted() first
    /** [lastKnownMaxAgeMs]: how old a cached fix may be to show at once (0 = live fixes only). */
    fun updates(intervalMs: Long = 2_000L, lastKnownMaxAgeMs: Long = 2 * 60_000L): Flow<GeoPoint> = callbackFlow {
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { manager != null && it in manager.allProviders && manager.isProviderEnabled(it) }
        if (manager == null || providers.isEmpty()) {
            close(LocationUnavailableException())
            return@callbackFlow
        }
        // A recent last-known fix shows the dot straight away while GPS warms up.
        providers.mapNotNull { manager.getLastKnownLocation(it) }
            .filter { System.currentTimeMillis() - it.time < lastKnownMaxAgeMs }
            .maxByOrNull { it.time }
            ?.let { trySend(GeoPoint(it.latitude, it.longitude)) }
        val listener = LocationListenerCompat { trySend(GeoPoint(it.latitude, it.longitude)) }
        val request = LocationRequestCompat.Builder(intervalMs)
            .setMinUpdateDistanceMeters(3f)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .build()
        providers.forEach {
            LocationManagerCompat.requestLocationUpdates(manager, it, request,
                ContextCompat.getMainExecutor(appContext), listener)
        }
        awaitClose { LocationManagerCompat.removeUpdates(manager, listener) }
    }

    /** One position, or null if none arrives in time (or location is unavailable). */
    suspend fun current(timeoutMs: Long = 20_000L): GeoPoint? = withTimeoutOrNull(timeoutMs) {
        runCatching { updates().first() }.getOrNull()
    }
}

/** "350 m" or "1.2 km". */
fun Context.distanceText(meters: Double): String =
    if (meters < 1_000) getString(R.string.distance_m, (meters / 10).roundToInt() * 10)
    else getString(R.string.distance_km, meters / 1_000)
