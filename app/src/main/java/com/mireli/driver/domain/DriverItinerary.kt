package com.mireli.driver.domain

import org.json.JSONObject
import java.time.Duration
import java.time.Instant

internal enum class DriverServiceFilter(val label: String) { All("All"), Sgr("SGR"), Airport("Airport") }

internal data class ItineraryEntry(
    val service: DriverServiceFilter,
    val trip: JSONObject,
    val scheduledAt: Instant?,
    val confirmedPickupAt: Instant?,
    val committed: Boolean,
) {
    val key get() = "${service.name}-${trip.optString("id")}"
    val driving get() = trip.optString("phase") == "in_progress" || trip.optString("status") == "in_progress"
}

internal fun driverItinerary(
    sgr: List<JSONObject>,
    airportData: JSONObject?,
): List<ItineraryEntry> {
    val trains = sgr.filter { it.optString("id").isNotBlank() }.map { trip ->
        val committed = trip.optString("phase") in setOf("accepted", "at_pickup", "in_progress")
        val pickup = trip.itineraryTime("pickupAt").takeIf { committed }
        ItineraryEntry(DriverServiceFilter.Sgr, trip, pickup ?: trip.itineraryTime("departureAt"), pickup, committed)
    }
    val air = AirportCommitment.assigned(airportData).map { assignment ->
        ItineraryEntry(DriverServiceFilter.Airport, assignment.ride, assignment.pickupAt,
            assignment.pickupAt, committed = true)
    }
    return (trains + air).sortedWith(compareBy<ItineraryEntry> { it.scheduledAt ?: Instant.MAX }.thenBy { it.key })
}

internal fun List<ItineraryEntry>.nextConfirmedPickup(): ItineraryEntry? = asSequence()
    .filter { it.committed && !it.driving && it.confirmedPickupAt != null }
    .minByOrNull { it.confirmedPickupAt ?: Instant.MAX }

internal enum class ScheduleWarning(val label: String) {
    Overlap("Another commitment overlaps this scheduled window."),
    Unknown("Travel time between commitments is unknown."),
}

/** Match the shared dispatch reservation window for scheduled airport transfers. */
internal fun List<ItineraryEntry>.scheduleWarnings(): Map<String, ScheduleWarning> {
    val commitments = filter { it.committed && it.scheduledAt != null }
    if (commitments.size < 2) return emptyMap()
    val overlapping = mutableSetOf<String>()
    commitments.forEachIndexed { index, first ->
        commitments.drop(index + 1).forEach { second ->
            val firstTime = requireNotNull(first.scheduledAt)
            val secondTime = requireNotNull(second.scheduledAt)
            val start = if (second.service == DriverServiceFilter.Airport) secondTime.minus(Duration.ofMinutes(30)) else secondTime
            val end = if (first.service == DriverServiceFilter.Airport) firstTime.plus(Duration.ofHours(4)) else firstTime
            if (start < end || firstTime == secondTime) overlapping.addAll(listOf(first.key, second.key))
        }
    }
    return commitments.associate { it.key to if (it.key in overlapping) ScheduleWarning.Overlap else ScheduleWarning.Unknown }
}

private fun JSONObject.itineraryTime(field: String): Instant? =
    runCatching { Instant.parse(optString(field)) }.getOrNull()
