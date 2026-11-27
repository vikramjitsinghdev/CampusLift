package com.campuslift.app.routing

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchTest {
    @Test fun parsesPeliasFeaturesLongitudeFirst() {
        val json = """{"features":[
            {"properties":{"name":"Tim Hortons","label":"Tim Hortons, Fredericton, NB, Canada"},"geometry":{"coordinates":[-66.661042,45.939511]}},
            {"properties":{"name":"Kings Place","label":"Kings Place, Fredericton, NB, Canada"},"geometry":{"coordinates":[-66.642894,45.961484]}}
        ]}"""
        val places = Gson().fromJson(json, PeliasResponse::class.java).toPlaces()
        assertEquals(2, places.size)
        assertEquals("Tim Hortons", places[0].name)
        assertEquals("Tim Hortons, Fredericton, NB, Canada", places[0].label)
        assertEquals(45.939511, places[0].latitude, 0.0)
        assertEquals(-66.661042, places[0].longitude, 0.0)
    }

    @Test fun skipsBrokenFeaturesAndDuplicates() {
        val json = """{"features":[
            {"properties":{"name":"","label":"No name"},"geometry":{"coordinates":[-66.6,45.9]}},
            {"properties":{"name":"Bad","label":"Bad"},"geometry":{"coordinates":[-66.6]}},
            {"properties":{"name":"Out of range","label":"Out"},"geometry":{"coordinates":[-66.6,95.0]}},
            {"properties":{"name":"Library","label":"Library, Fredericton"},"geometry":{"coordinates":[-66.64,45.96]}},
            {"properties":{"name":"Library","label":"Library, Fredericton"},"geometry":{"coordinates":[-66.64,45.96]}}
        ]}"""
        val places = Gson().fromJson(json, PeliasResponse::class.java).toPlaces()
        assertEquals(listOf("Library, Fredericton"), places.map { it.label })
        assertTrue(Gson().fromJson("{}", PeliasResponse::class.java).toPlaces().isEmpty())
    }

    @Test fun searchedPlaceIdsAreStableNegativeAndDistinct() {
        val a = Place.idFor(45.939511, -66.661042)
        assertEquals(a, Place.idFor(45.939511, -66.661042))
        assertTrue(a < 0)
        assertNotEquals(a, Place.idFor(45.961484, -66.642894))
        assertEquals(a, Place("Tim Hortons", "Tim Hortons", 45.939511, -66.661042).toLocation().locationId)
    }
}
