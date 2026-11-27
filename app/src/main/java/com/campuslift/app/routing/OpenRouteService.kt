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

class OpenRouteService(private val apiKey: String = BuildConfig.ORS_API_KEY) {
    /** Driving route between two stored locations. */
    suspend fun route(pickup: Location, destination: Location): RouteResult {
        fun point(location: Location): GeoPoint? {
            val lat = location.latitude ?: return null
            val lon = location.longitude ?: return null
            return GeoPoint(lat, lon)
        }
        val from = point(pickup)
        val to = point(destination)
        if (from == null || to == null) return RouteResult.Failure(RouteError.MISSING_COORDINATES)
        return directions("driving-car", from, to)
    }

    /** Walking route, e.g. from the student's current position to their pickup. */
    suspend fun walk(from: GeoPoint, to: GeoPoint): RouteResult = directions("foot-walking", from, to)

    private suspend fun directions(profile: String, from: GeoPoint, to: GeoPoint): RouteResult = withContext(Dispatchers.IO) {
        fun valid(p: GeoPoint) = p.latitude.isFinite() && p.longitude.isFinite() &&
            p.latitude in -90.0..90.0 && p.longitude in -180.0..180.0
        if (!valid(from) || !valid(to)) return@withContext RouteResult.Failure(RouteError.MISSING_COORDINATES)
        if (apiKey.isBlank()) return@withContext RouteResult.Failure(RouteError.MISSING_KEY)
        // api.openrouteservice.org was shut down in November 2026; the same keys work on api.heigit.org.
        val connection = URL("https://api.heigit.org/openrouteservice/v2/directions/$profile/geojson")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", apiKey)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/geo+json")
            connection.doOutput = true
            val body = Gson().toJson(mapOf("coordinates" to listOf(
                listOf(from.longitude, from.latitude), listOf(to.longitude, to.latitude)
            )))
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body) }
            if (connection.responseCode !in 200..299) return@withContext RouteResult.Failure(RouteError.SERVICE)
            val route = connection.inputStream.bufferedReader().use {
                Gson().fromJson(it, DirectionsResponse::class.java).toRoute()
            }
            route?.let { RouteResult.Success(it) } ?: RouteResult.Failure(RouteError.NO_ROUTE)
        } catch (_: IOException) {
            RouteResult.Failure(RouteError.NETWORK)
        } catch (_: JsonParseException) {
            RouteResult.Failure(RouteError.INVALID_RESPONSE)
        } catch (_: IllegalArgumentException) {
            RouteResult.Failure(RouteError.INVALID_RESPONSE)
        } catch (_: NullPointerException) {
            RouteResult.Failure(RouteError.INVALID_RESPONSE)
        } finally {
            connection.disconnect()
        }
    }
}
