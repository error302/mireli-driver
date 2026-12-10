package com.mireli.driver.domain

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AirportCommitmentTest {
    private fun ride(id: String, time: String, status: String = "confirmed") = JSONObject()
        .put("id", id).put("pickupAt", time).put("status", status)

    @Test fun selectsEarliestConfirmedAssignmentAndIgnoresOffers() {
        val data = JSONObject().put("eligible", true)
            .put("requests", JSONArray().put(ride("offer", "2026-12-09T03:00:00Z")))
            .put("assigned", JSONArray()
                .put(ride("later", "2026-12-09T10:00:00Z"))
                .put(ride("cancelled", "2026-12-09T04:00:00Z", "cancelled"))
                .put(ride("bad-time", "unknown"))
                .put(ride("earliest", "2026-12-09T09:00:00Z")))

        assertEquals("earliest", AirportCommitment.next(data)?.ride?.optString("id"))
        assertNull(AirportCommitment.next(data.put("eligible", false)))
        assertNull(AirportCommitment.next(data.put("eligible", true).put("assigned", JSONArray())))
    }

    @Test fun prioritizesTheCurrentRideAndUsesOnlyTheRequestedNavigationLeg() {
        val current = ride("current", "2026-12-09T10:00:00Z", "in_progress")
            .put("navigation", JSONObject()
                .put("pickup", JSONObject().put("name", "Airport meeting point"))
                .put("dropoff", JSONObject().put("name", "Booked drop-off").put("lat", -4.1).put("lng", 39.6)))
        val data = JSONObject().put("eligible", true).put("assigned", JSONArray()
            .put(ride("earlier", "2026-12-09T09:00:00Z")).put(current))

        assertEquals("current", AirportCommitment.next(data)?.ride?.optString("id"))
        assertNull(current.airportNavigationStop("pickup"))
        assertEquals(NavigationStop("airport-current-dropoff", "Booked drop-off", -4.1, 39.6),
            current.airportNavigationStop("dropoff"))
    }

    @Test fun onwardCandidateUsesTheSameAirportAndTheAuthorizedRequestList() {
        val pickup = Instant.parse("2026-12-09T10:00:00Z")
        val current = ride("current", pickup.toString()).put("airport", "mba").put("direction", "to")
        fun request(id: String, airport: String, time: String, direction: String = "from") =
            ride(id, time, "requested").put("airport", airport).put("direction", direction)
        val data = JSONObject().put("eligible", true).put("requests", JSONArray()
            .put(request("early", "mba", "2026-12-09T09:00:00Z"))
            .put(request("other-airport", "uka", "2026-12-09T10:15:00Z"))
            .put(request("wrong-direction", "mba", "2026-12-09T10:30:00Z", "to"))
            .put(request("candidate", "mba", "2026-12-09T10:45:00Z")))
        val assignment = AirportCommitment(current, pickup)
        assertEquals(Instant.parse("2026-12-09T10:45:00Z"), onwardAirportPickup(data, assignment, pickup))
        assertNull(onwardAirportPickup(data.put("eligible", false), assignment, pickup))
    }
}
