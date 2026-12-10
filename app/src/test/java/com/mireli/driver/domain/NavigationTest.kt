package com.mireli.driver.domain

import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class NavigationTest {
    // Pure in-memory coordinates; no records are seeded into any service.
    private val terminus=NavigationStop("t","Terminus",-4.01,39.60)
    private val coast=NavigationStop("c","Coast",-4.04,39.70)
    @Test fun inboundAndOutboundUseTheCorrectPickupAndDestination(){
        val stops=listOf(terminus,coast)
        assertEquals(terminus,DriverNavigation.primaryStop(stops,"FROM_TERMINUS","accepted"))
        assertEquals(coast,DriverNavigation.primaryStop(stops,"FROM_TERMINUS","in_progress"))
        assertEquals(coast,DriverNavigation.primaryStop(stops,"TO_TERMINUS","at_pickup"))
        assertEquals(terminus,DriverNavigation.primaryStop(stops,"TO_TERMINUS","in_progress"))
    }
    @Test fun invalidLocationsNeverSilentlyRouteToAnotherStop(){
        assertNull(DriverNavigation.primaryStop(listOf(terminus.copy(latitude=Double.NaN),coast),"FROM_TERMINUS","accepted"))
        assertNull(DriverNavigation.directions(coast.copy(longitude=181.0)))
        assertNull(DriverNavigation.directions(coast.copy(latitude=0.0,longitude=0.0)))
        assertNull(DriverNavigation.primaryStop(emptyList(),"TO_TERMINUS","accepted"))
        assertNull(DriverNavigation.primaryStop(listOf(terminus),"UNKNOWN","accepted"))
        assertNull(DriverNavigation.primaryStop(listOf(terminus),"TO_TERMINUS","completed"))
    }
    @Test fun passengerEndUsesBookedStopsInTravelOrder() {
        val ferry = NavigationStop("ferry", "Ferry", -4.02, 39.61)
        val fayaz = NavigationStop("fayaz", "Fayaz", -4.03, 39.62)
        val shikaAdabu = NavigationStop("shika", "Shika Adabu", -4.04, 39.63)
        val stops = listOf(terminus, ferry, fayaz, shikaAdabu)
        val booked = setOf(ferry.id, fayaz.id)
        assertEquals(terminus, DriverNavigation.primaryStop(stops, "FROM_TERMINUS", "accepted", booked))
        assertEquals(ferry, DriverNavigation.primaryStop(stops, "FROM_TERMINUS", "in_progress", booked))
        assertEquals(fayaz, DriverNavigation.primaryStop(stops, "TO_TERMINUS", "at_pickup", booked))
        assertNull(DriverNavigation.primaryStop(stops, "TO_TERMINUS", "accepted"))
        assertNull(DriverNavigation.primaryStop(stops, "TO_TERMINUS", "accepted", setOf("missing")))
        assertNull(DriverNavigation.primaryStop(stops, "TO_TERMINUS", "accepted", booked, hasDoorAddress = true))
    }
    @Test fun mapsTargetsAreHttpsDrivingDirectionsWithoutPassengerIdentity(){
        val url=DriverNavigation.directions(coast)!!
        assertEquals("www.google.com",URI(url).host)
        assertTrue(url.startsWith("https://www.google.com/maps/dir/?api=1"))
        assertTrue(url.contains("travelmode=driving"));assertTrue(url.contains("dir_action=navigate"))
        assertFalse(url.contains(coast.name))
    }
    @Test fun addressInputCannotChangeDestinationHostOrAddUrlParameters(){
        val url=DriverNavigation.addressSearch("Nyali &destination=javascript:alert(1)#<script>")!!
        assertEquals("www.google.com",URI(url).host)
        assertNull(URI(url).fragment)
        assertFalse(url.contains("&destination="));assertFalse(url.contains("<script>"))
        assertNull(DriverNavigation.addressSearch("A\nB"));assertNull(DriverNavigation.addressSearch(" "))
    }

    @Test fun ferryAvoidanceOpensGoogleRoutePreviewBeforeGuidance() {
        val url = requireNotNull(DriverNavigation.directions(coast, avoidFerries = true))
        assertTrue(url.contains("avoid=ferries"))
        assertFalse(url.contains("dir_action=navigate"))
    }

    @Test fun ferryAlternativeDependsOnBothEndsOfTheRoute() {
        val checkpoint = NavigationStop("checkpoint", "Shika Adabu", -4.1143, 39.63691)
        val likoni = GeoPoint(-4.096, 39.663)
        val nyali = GeoPoint(-4.032, 39.698)
        val bamburi = NavigationStop("bamburi", "Bamburi", -3.991, 39.716)
        val nakuru = NavigationStop("nakuru", "Nakuru", -0.303, 36.08)
        assertTrue(DriverNavigation.hasKnownFerryAlternative(likoni, bamburi))
        assertTrue(DriverNavigation.hasKnownFerryAlternative(nyali, checkpoint))
        assertFalse(DriverNavigation.hasKnownFerryAlternative(likoni, checkpoint))
        assertFalse(DriverNavigation.hasKnownFerryAlternative(nyali, bamburi))
        assertFalse(DriverNavigation.hasKnownFerryAlternative(GeoPoint(-1.286, 36.817), nakuru))
        assertFalse(DriverNavigation.hasKnownFerryAlternative(null, checkpoint))
        assertFalse(DriverNavigation.hasKnownFerryAlternative(nyali, null))
    }

    @Test fun googlePreviewUsesDongoKunduForCrossBankRoutesInBothDirections() {
        val ukunda = NavigationStop("ukunda", "Ukunda", -4.2777, 39.5686)
        val miritini = NavigationStop("miritini", "Miritini", -4.02178, 39.57947)
        val south = GeoPoint(ukunda.latitude, ukunda.longitude)
        val north = GeoPoint(miritini.latitude, miritini.longitude)

        val northbound = requireNotNull(DriverNavigation.directions(miritini, true, south))
        val southbound = requireNotNull(DriverNavigation.directions(ukunda, true, north))
        assertTrue(URI(northbound).query.contains("waypoints=-4.0734347,39.5763768"))
        assertTrue(URI(southbound).query.contains("waypoints=-4.0734986,39.5770146"))
        assertFalse(requireNotNull(DriverNavigation.directions(ukunda, true, south)).contains("waypoints="))
        assertFalse(requireNotNull(DriverNavigation.directions(ukunda, false, north)).contains("waypoints="))
    }

    @Test fun missingFerryMetadataCannotHideALikoniCrossing() {
        val southLanding = GeoPoint(-4.08236, 39.66266)
        val northLanding = GeoPoint(-4.07829, 39.66558)
        val ukunda = GeoPoint(-4.2877, 39.5653)
        val miritini = GeoPoint(-4.02178, 39.57947)
        val ferry = DriverRoute(listOf(southLanding, northLanding), 600, 400, emptyList(), false)
        assertTrue(ferry.usesFerry())
        assertTrue(ferry.copy(geometry = ferry.geometry.reversed()).usesFerry())
        assertTrue(ferry.missesDongoKundu(ukunda, miritini))
        assertFalse(ferry.copy(geometry = listOf(ukunda, southLanding)).usesFerry())
        val road = ferry.copy(geometry = listOf(ukunda, GeoPoint(-4.0734347, 39.5763768), miritini))
        assertFalse(road.usesFerry())
        assertFalse(road.missesDongoKundu(ukunda, miritini))
    }

    @Test fun routeDetectsExplicitFerryManeuversWithoutMatchingStreetNames() {
        val road = DriverRoute(emptyList(), 1, 1, listOf(RouteManeuver("Continue onto Ferry Road", 1, 1, 0, 0)))
        assertFalse(road.usesFerry())
        assertTrue(road.copy(includesFerry = true).usesFerry())
        assertTrue(road.copy(maneuvers = listOf(RouteManeuver("Take the ferry", 1, 1, 0, 0))).usesFerry())
    }
}
