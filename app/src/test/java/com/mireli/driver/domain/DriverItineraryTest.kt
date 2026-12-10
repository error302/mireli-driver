package com.mireli.driver.domain

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriverItineraryTest {
    private fun train(id: String, departure: String, phase: String = "accepted") = JSONObject()
        .put("id", id).put("departureAt", departure).put("phase", phase)

    private fun airport(time: String, eligible: Boolean = true) = JSONObject().put("eligible", eligible)
        .put("assigned", JSONArray().put(JSONObject().put("id", "airport-trip").put("status", "confirmed").put("pickupAt", time)))
        .put("requests", JSONArray().put(JSONObject().put("id", "offer").put("status", "requested")))

    @Test fun mixedScheduleOrdersByAuthoritativeTimesAndKeepsDepartureDistinctFromPickup() {
        val scheduled = train("sgr-departure", "2026-12-09T08:00:00Z")
        val booked = train("sgr-pickup", "2026-12-09T10:00:00Z").put("pickupAt", "2026-12-09T09:05:00Z")
        val entries = driverItinerary(listOf(booked, scheduled), airport("2026-12-09T09:15:00Z"))
        assertEquals(listOf("Sgr-sgr-departure", "Sgr-sgr-pickup", "Airport-airport-trip"), entries.map { it.key })
        assertNull(entries.first().confirmedPickupAt)
        assertEquals("Sgr-sgr-pickup", entries.nextConfirmedPickup()?.key)
        assertEquals("Airport-airport-trip", driverItinerary(listOf(scheduled), airport("2026-12-09T09:15:00Z")).nextConfirmedPickup()?.key)
        assertEquals(listOf("Sgr-sgr-departure"), driverItinerary(listOf(scheduled), airport("2026-12-09T09:15:00Z", eligible = false)).map { it.key })
    }

    @Test fun supportsOverlapAndUnknownWithoutTreatingUnacceptedOffersAsCommitments() {
        val confirmed = train("confirmed", "2026-12-09T09:05:00Z")
        val later = train("later", "2026-12-09T17:00:00Z")
        val unaccepted = train("pending", "2026-12-09T09:00:00Z", "assigned")
        val warnings = driverItinerary(listOf(later, unaccepted, confirmed), airport("2026-12-09T09:15:00Z")).scheduleWarnings()
        assertEquals(ScheduleWarning.Overlap, warnings["Sgr-confirmed"])
        assertEquals(ScheduleWarning.Overlap, warnings["Airport-airport-trip"])
        assertEquals(ScheduleWarning.Unknown, warnings["Sgr-later"])
        assertNull(warnings["Sgr-pending"])
    }

    @Test fun nextPickupSkipsAnAirportTransferAlreadyOnTheRoad() {
        val data = airport("2026-12-09T09:15:00Z")
        data.getJSONArray("assigned").put(JSONObject().put("id", "driving").put("status", "in_progress")
            .put("pickupAt", "2026-12-09T08:00:00Z"))
        assertEquals("Airport-airport-trip", driverItinerary(emptyList(), data).nextConfirmedPickup()?.key)
    }
}
