package com.campuslift.app.location

import com.campuslift.app.data.Location
import com.campuslift.app.routing.GeoPoint
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances on the ground. Pure Kotlin, so it is unit-tested without Android. */
object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0
    /** A relaxed walking pace (about 4.8 km/h). */
    const val WALK_METERS_PER_MINUTE = 80.0
    /** Within this distance of the pickup counts as "arrived". */
    const val ARRIVED_METERS = 60.0
    /** Beyond this, walking directions are not useful (and a phone far from campus is ignored). */
    const val WALKABLE_METERS = 10_000.0
    /** A searched place this close to a pickup is the pickup itself (for example "Head Hall" from search). */
    const val SAME_PLACE_METERS = 150.0

    /** Straight-line (great-circle) distance in metres. */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** True when both places are known and within [SAME_PLACE_METERS] of each other. */
    fun samePlace(a: Location?, b: Location?): Boolean {
        val aLat = a?.latitude ?: return false
        val aLon = a.longitude ?: return false
        val bLat = b?.latitude ?: return false
        val bLon = b.longitude ?: return false
        return distanceMeters(GeoPoint(aLat, aLon), GeoPoint(bLat, bLon)) <= SAME_PLACE_METERS
    }

    /** Minutes on foot, never less than 1. */
    fun walkingMinutes(meters: Double): Int = ceil(meters / WALK_METERS_PER_MINUTE).toInt().coerceAtLeast(1)

    /** The closest location that has coordinates, with its distance in metres. */
    fun nearest(from: GeoPoint, places: List<Location>): Pair<Location, Double>? = places
        .mapNotNull { place ->
            val lat = place.latitude ?: return@mapNotNull null
            val lon = place.longitude ?: return@mapNotNull null
            place to distanceMeters(from, GeoPoint(lat, lon))
        }
        .minByOrNull { it.second }
}
