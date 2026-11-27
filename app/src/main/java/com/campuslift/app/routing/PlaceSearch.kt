package com.campuslift.app.routing

import com.campuslift.app.BuildConfig
import com.campuslift.app.data.Location
import com.google.gson.Gson
import com.google.gson.JsonParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToLong

/** A place the student can pick as their destination. [label] is the full line shown in the list. */
data class Place(
    val name: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    /** Set for places that are also campus locations in the app's own data. */
    val locationId: Int? = null,
) {
    /** Shown by the suggestion list. */
    override fun toString() = label

    /** As a [Location] for routing and booking. Searched places get a stable negative id. */
    fun toLocation() = Location(locationId ?: idFor(latitude, longitude), name, latitude, longitude)

    companion object {
        /** Stable id from the coordinates, negative so it never clashes with seeded locations. */
        fun idFor(latitude: Double, longitude: Double): Int {
            val key = (latitude * 100_000).roundToLong() * 31 + (longitude * 100_000).roundToLong()
            return -(1 + Math.floorMod(key, 1_000_000_000L)).toInt()
        }
    }
}

sealed interface PlaceResult {
    data class Success(val places: List<Place>) : PlaceResult
    data class Failure(val error: RouteError) : PlaceResult
}

/**
 * Destination search with OpenRouteService's geocoder (Pelias), using the same ORS key.
 * Results are limited to [RADIUS_KM] around campus, which is the SafeRide service area here.
 */
class PlaceSearch(private val apiKey: String = BuildConfig.ORS_API_KEY) {
    suspend fun suggest(text: String): PlaceResult = withContext(Dispatchers.IO) {
        val query = text.trim()
        if (query.length < MIN_CHARS) return@withContext PlaceResult.Success(emptyList())
        if (apiKey.isBlank()) return@withContext PlaceResult.Failure(RouteError.MISSING_KEY)
        val url = "https://api.heigit.org/pelias/v1/autocomplete?text=${URLEncoder.encode(query, "UTF-8")}" +
            "&focus.point.lat=$CAMPUS_LAT&focus.point.lon=$CAMPUS_LON" +
            "&boundary.circle.lat=$CAMPUS_LAT&boundary.circle.lon=$CAMPUS_LON&boundary.circle.radius=$RADIUS_KM" +
            "&size=$MAX_RESULTS"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", apiKey)
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return@withContext PlaceResult.Failure(RouteError.SERVICE)
            val places = connection.inputStream.bufferedReader().use {
                Gson().fromJson(it, PeliasResponse::class.java).toPlaces()
            }
            PlaceResult.Success(places)
        } catch (_: IOException) {
            PlaceResult.Failure(RouteError.NETWORK)
        } catch (_: JsonParseException) {
            PlaceResult.Failure(RouteError.INVALID_RESPONSE)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val CAMPUS_LAT = 45.945
        const val CAMPUS_LON = -66.645
        const val RADIUS_KM = 15
        const val MIN_CHARS = 2
        private const val MAX_RESULTS = 6
    }
}

// Pelias GeoJSON: only the fields we use. Coordinates are longitude first.
data class PeliasResponse(val features: List<PeliasFeature>?)
data class PeliasFeature(val properties: PeliasProperties?, val geometry: PeliasGeometry?)
data class PeliasProperties(val name: String?, val label: String?)
data class PeliasGeometry(val coordinates: List<Double>?)

/** Valid places only, without duplicates of the same label. */
fun PeliasResponse.toPlaces(): List<Place> = features.orEmpty().mapNotNull { feature ->
    val coordinates = feature.geometry?.coordinates ?: return@mapNotNull null
    if (coordinates.size < 2) return@mapNotNull null
    val (lon, lat) = coordinates
    if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
    val name = feature.properties?.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    Place(name, feature.properties?.label?.takeIf { it.isNotBlank() } ?: name, lat, lon)
}.distinctBy { it.label }
