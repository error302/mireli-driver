package com.mireli.driver.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownPlacesTest {
    @Test fun coastalDestinationsRemainSearchableWithoutThePlacesProvider() {
        val mombasa = GeoPoint(-4.05, 39.67)
        val destinations = mapOf(
            "Miritini" to "known-mombasa-terminus",
            "Mwembe Tayari" to "known-mombasa-cbd",
            "Likoni" to "known-likoni",
            "Nyali" to "known-nyali",
            "Bamburi" to "known-bamburi",
            "Shanzu" to "known-shanzu",
            "Mtwapa" to "known-mtwapa",
            "Diani" to "known-diani",
            "Moi Airport" to "known-moi-airport",
            "Likoni Ferry" to "known-likoni-ferry",
            "Dongo Kundu" to "known-dongo-kundu",
        )

        destinations.forEach { (query, expectedId) ->
            val matches = KnownPlaces.search(query, mombasa)
            assertTrue("Missing navigable offline result for $query", matches.any { it.id == expectedId && it.point.valid })
        }
    }

    @Test fun stationSearchUsesProximityWhenTheDriverLocationIsKnown() {
        val mombasa = GeoPoint(-4.05, 39.67)
        val nairobi = GeoPoint(-1.35, 36.89)

        assertEquals("known-mombasa-terminus", KnownPlaces.search("SGR", mombasa).first().id)
        assertEquals("known-nairobi-terminus", KnownPlaces.search("SGR", nairobi).first().id)
    }

    @Test fun popularPlacesFollowTheDriversAreaWithoutAnOnlineSearch() {
        val coast = KnownPlaces.suggestions(GeoPoint(-4.04, 39.6))
        val nairobi = KnownPlaces.suggestions(GeoPoint(-1.35, 36.9))
        assertTrue(coast.any { it.id == "known-mombasa-terminus" })
        assertTrue(nairobi.any { it.id == "known-jkia" })
        assertTrue(nairobi.none { it.id == "known-moi-airport" })
    }

    @Test fun coastStationSearchCannotSwapMiritiniForSyokimau() {
        val coast = GeoPoint(-4.04, 39.60)
        val exact = KnownPlaces.search("Mombasa SGR Terminus", GeoPoint(-1.35, 36.90)).single()
        assertEquals(GeoPoint(-4.02178, 39.57947), exact.point)
        assertTrue(KnownPlaces.search("SGR", coast).none { it.id == "known-nairobi-terminus" })
        assertEquals("known-nairobi-terminus", KnownPlaces.search("Nairobi SGR Terminus", coast).single().id)
    }
}
