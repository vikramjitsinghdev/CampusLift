package com.campuslift.app.location

import com.campuslift.app.data.Location
import com.campuslift.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {
    private val sub = Location(4, "Student Union Building (SUB)", 45.94521, -66.64149)
    private val currie = Location(3, "J. Currie Center", 45.94645, -66.63803)
    private val collegeHill = Location(1, "College Hill Road", 45.93999, -66.64728)

    @Test fun searchedPlaceAtAPickupIsTheSamePlace() {
        val headHall = Location(2, "Head Hall", 45.94964, -66.64195)
        val searchedHeadHall = Location(-1, "Head Hall, UNB Fredericton", 45.9502, -66.6413)   // ~80 m away
        assertTrue(GeoMath.samePlace(headHall, searchedHeadHall))
        assertFalse(GeoMath.samePlace(sub, headHall))               // ~490 m apart: different stops
        assertFalse(GeoMath.samePlace(headHall, Location(9, "No coordinates", null, null)))
        assertFalse(GeoMath.samePlace(null, headHall))
    }

    @Test fun distanceMatchesKnownCampusGap() {
        // SUB to Regent Mall is about 2.1 km in a straight line.
        val meters = GeoMath.distanceMeters(GeoPoint(45.94521, -66.64149), GeoPoint(45.93531, -66.66455))
        assertTrue("was $meters", meters in 2_000.0..2_200.0)
        assertEquals(0.0, GeoMath.distanceMeters(GeoPoint(45.9, -66.6), GeoPoint(45.9, -66.6)), 0.001)
    }

    @Test fun nearestPickupIsTheClosestOne() {
        val nearSub = GeoPoint(45.9450, -66.6420)   // a few dozen metres from the SUB
        val (place, meters) = GeoMath.nearest(nearSub, listOf(collegeHill, currie, sub))!!
        assertEquals(sub, place)
        assertTrue(meters < GeoMath.ARRIVED_METERS)
    }

    @Test fun placesWithoutCoordinatesAreSkipped() {
        assertNull(GeoMath.nearest(GeoPoint(45.9, -66.6), listOf(Location(9, "Unknown"))))
    }

    @Test fun walkingMinutesNeverBelowOne() {
        assertEquals(1, GeoMath.walkingMinutes(0.0))
        assertEquals(1, GeoMath.walkingMinutes(80.0))
        assertEquals(2, GeoMath.walkingMinutes(81.0))
        assertEquals(5, GeoMath.walkingMinutes(350.0))
    }
}
