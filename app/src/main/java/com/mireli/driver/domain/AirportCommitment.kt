package com.mireli.driver.domain

import org.json.JSONObject
import java.time.Instant

internal data class AirportCommitment(val ride: JSONObject, val pickupAt: Instant) {
    val driving: Boolean get() = ride.optString("status") == "in_progress"

    companion object {
        fun assigned(data: JSONObject?): List<AirportCommitment> {
            if (data?.optBoolean("eligible") != true) return emptyList()
            val assigned = data.optJSONArray("assigned") ?: return emptyList()
            return (0 until assigned.length()).asSequence()
                .mapNotNull(assigned::optJSONObject)
                .filter { it.optString("id").isNotBlank() && it.optString("status") in setOf("confirmed", "in_progress") }
                .mapNotNull { ride -> ride.airportPickupInstant()?.let { AirportCommitment(ride, it) } }
                .toList()
        }

        fun next(data: JSONObject?): AirportCommitment? = assigned(data)
            .minWithOrNull(compareBy<AirportCommitment> { !it.driving }.thenBy { it.pickupAt })
    }
}

/** Candidate only. The API has already filtered requests by service, capacity and eligibility. */
internal fun onwardAirportPickup(data: JSONObject?, assignment: AirportCommitment?, now: Instant): Instant? {
    if (data?.optBoolean("eligible") != true || assignment?.ride?.optString("direction") != "to") return null
    val airport = assignment.ride.optString("airport").takeIf(String::isNotBlank) ?: return null
    val requests = data.optJSONArray("requests") ?: return null
    val earliest = maxOf(now, assignment.pickupAt)
    return (0 until requests.length()).asSequence().mapNotNull(requests::optJSONObject)
        .filter { it.optString("status") == "requested" && it.optString("direction") == "from" && it.optString("airport") == airport }
        .mapNotNull(JSONObject::airportPickupInstant).filter { it > earliest }.minOrNull()
}

internal fun JSONObject.airportPickupInstant(): Instant? =
    runCatching { Instant.parse(optString("pickupAt")) }.getOrNull()

internal fun JSONObject.airportNavigationStop(leg: String): NavigationStop? {
    val point = optJSONObject("navigation")?.optJSONObject(leg) ?: return null
    val name = (point.opt("name") as? String)?.takeIf(String::isNotBlank)
        ?: if (leg == "pickup") "Pickup" else "Drop-off"
    return NavigationStop("airport-${optString("id")}-$leg", name, point.optDouble("lat"), point.optDouble("lng"))
        .takeIf(NavigationStop::valid)
}
