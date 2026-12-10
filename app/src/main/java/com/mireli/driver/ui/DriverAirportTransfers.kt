package com.mireli.driver.ui

import android.location.Location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mireli.driver.domain.AirportCommitment
import com.mireli.driver.domain.DriverNavigation
import com.mireli.driver.domain.DriverRoute
import com.mireli.driver.domain.GeoPoint
import com.mireli.driver.domain.NavigationStop
import com.mireli.driver.domain.airportNavigationStop
import com.mireli.driver.domain.airportPickupInstant
import com.mireli.driver.domain.onwardAirportPickup
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val pickupFormat = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm 'EAT'").withZone(ZoneId.of("Africa/Nairobi"))

@Composable
internal fun AirportCommitmentCard(commitment: AirportCommitment, syncedAt: Instant?, scheduled: Boolean = false, onManage: () -> Unit) {
    val ride = commitment.ride
    val leg = if (commitment.driving) "dropoff" else "pickup"
    val stop = ride.airportNavigationStop(leg)
    DriverOverviewSurface {
        Text(when {
            commitment.driving -> "Airport trip in progress"
            scheduled -> "Airport pickup"
            else -> "Next airport pickup"
        },
            style = MaterialTheme.typography.titleMedium)
        if (!commitment.driving) Text(pickupFormat.format(commitment.pickupAt))
        val name = ride.optJSONObject("navigation")?.optJSONObject(leg)?.opt("name") as? String
        name?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        if (scheduled && !commitment.driving) {
            (ride.optJSONObject("navigation")?.optJSONObject("dropoff")?.opt("name") as? String)
                ?.takeIf(String::isNotBlank)?.let { Text("Drop-off · $it", style = MaterialTheme.typography.bodySmall) }
        }
        val passengers = ride.optInt("passengers")
        if (passengers > 0) Text(if (passengers == 1) "1 passenger" else "$passengers passengers")
        if (!commitment.driving) {
            (ride.opt("flight") as? String)?.takeIf(String::isNotBlank)?.let { Text("Flight $it") }
            (ride.opt("luggage") as? String)?.takeIf(String::isNotBlank)?.let { Text("Luggage: $it") }
            if (!scheduled) Text("Departure guidance needs a road travel estimate.", style = MaterialTheme.typography.bodySmall)
        }
        AirportDirectionsButton(stop, commitment.driving)
        syncedAt?.let { Text("Checked ${pickupFormat.format(it)}", style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = onManage) { Text("Manage airport transfers") }
    }
}

@Composable
private fun AirportDirectionsButton(stop: NavigationStop?, driving: Boolean) {
    val url = stop?.let { DriverNavigation.directions(it) }
    if (url == null) {
        Text(if (driving) "Drop-off pin unavailable" else "Pickup pin unavailable",
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val links = LocalUriHandler.current
    var directionsError by remember(url) { mutableStateOf(false) }
    TextButton(onClick = { directionsError = runCatching { links.openUri(url) }.isFailure }) {
        Text(if (driving) "Drop-off in Google Maps" else "Pickup in Google Maps")
    }
    if (directionsError) Text("Could not open directions.", color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun DriverAirportTransfersCard(
    data: JSONObject?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onService: (String) -> Unit,
    onCommand: (String, String) -> Unit,
    onRoute: suspend (GeoPoint, GeoPoint, Boolean) -> DriverRoute,
    onSharePosition: suspend (String, String, Location, Int?) -> Unit,
) {
    var navigationId by rememberSaveable { mutableStateOf<String?>(null) }
    val now by produceState(Instant.now()) {
        while (true) { delay(15_000); value = Instant.now() }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ride services", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onRefresh, enabled = !loading) {
                Text(if (data == null) "Load ride services" else "Refresh airport rides")
            }
            if (data != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("sgr" to "SGR only", "airport" to "Airport only", "both" to "Both").forEach { (value, label) ->
                        FilterChip(
                            selected = data.optString("rideService") == value,
                            enabled = !loading && data.optBoolean("eligible"),
                            onClick = { onService(value) },
                            label = { Text(label) },
                        )
                    }
                }
                AirportTransferRows(data.optJSONArray("assigned"), loading, now, onCommand,
                    navigationId, { navigationId = it }, onRoute, onSharePosition)
                onwardAirportPickup(data, AirportCommitment.next(data), now)?.let { pickup ->
                    Text("Possible onward pickup at your airport drop-off", style = MaterialTheme.typography.titleSmall)
                    Text("${pickupFormat.format(pickup)} · Travel time and availability must be confirmed.",
                        style = MaterialTheme.typography.bodySmall)
                }
                AirportTransferRows(data.optJSONArray("requests"), loading, now, onCommand,
                    navigationId, { navigationId = it }, onRoute, onSharePosition)
                if (data.optString("rideService") != "sgr" &&
                    data.optJSONArray("assigned")?.length() == 0 && data.optJSONArray("requests")?.length() == 0) {
                    Text("No airport requests right now.")
                }
            }
        }
    }
}

@Composable
private fun AirportTransferRows(
    rows: JSONArray?,
    loading: Boolean,
    now: Instant,
    onCommand: (String, String) -> Unit,
    navigationId: String?,
    onNavigate: (String?) -> Unit,
    onRoute: suspend (GeoPoint, GeoPoint, Boolean) -> DriverRoute,
    onSharePosition: suspend (String, String, Location, Int?) -> Unit,
) {
    for (index in 0 until (rows?.length() ?: 0)) {
        val ride = rows?.optJSONObject(index) ?: continue
        val id = ride.getString("id")
        key(id) {
            val airport = if (ride.optString("airport") == "mba") "Moi International Airport, Mombasa" else "Ukunda Airstrip, Diani"
            val from = ride.optString("direction") == "from"
            val address = ride.optString("address")
            val pickupAt = ride.airportPickupInstant()
            val status = ride.optString("status")
            val nav = ride.optJSONObject("navigation")
            val arrived = nav?.opt("arrivedAt") is String
            val driving = status == "in_progress"
            val active = status == "confirmed" || driving
            val withinWindow = driving || pickupAt?.let { !now.isBefore(it.minusSeconds(1_800)) } == true
            val phase = if (driving) "in_progress" else if (arrived) "at_pickup" else "accepted"
            val leg = if (driving) "dropoff" else "pickup"
            val stop = ride.airportNavigationStop(leg)

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (from) "$airport to $address" else "$address to $airport", style = MaterialTheme.typography.titleSmall)
                    Text("${pickupAt?.let(pickupFormat::format).orEmpty()} · ${ride.optInt("passengers")} passengers")
                    if (!ride.isNull("flight")) (ride.opt("flight") as? String)?.let { Text("Flight $it") }
                    if (!ride.isNull("luggage")) (ride.opt("luggage") as? String)?.let { Text("Luggage: $it") }
                    (ride.opt("contactPhone") as? String)?.let { Text("Passenger: $it") }
                    if (status == "requested") {
                        Button(enabled = !loading, onClick = { onCommand(id, "accept") }) { Text("Accept transfer") }
                    } else if (active) {
                        Text(if (driving) "On the road" else if (arrived) "Arrived at pickup" else "Confirmed")
                        if (!driving) (nav?.opt("pickupNote") as? String)?.let { Text("Pickup instructions: $it") }
                        if (stop != null) {
                            TextButton(onClick = { onNavigate(if (navigationId == id) null else id) }) {
                                Text(if (navigationId == id) "Close transfer map" else if (driving) "Navigate to drop-off in Mireli" else "Navigate to pickup in Mireli")
                            }
                            if (navigationId == id) {
                                val context = remember(id, phase) { JSONObject().put("id", id).put("phase", phase) }
                                TripNavigation(context, onPickupRoute = onRoute,
                                    directStop = stop,
                                    onShareProgress = { location, eta ->
                                        if (withinWindow) onSharePosition(id, leg, location, eta)
                                    })
                            }
                        }
                        AirportDirectionsButton(stop, driving)
                        when {
                            driving -> Button(onClick = { onNavigate(null); onCommand(id, "complete") }, enabled = !loading) { Text("Complete transfer") }
                            arrived -> Button(onClick = { onCommand(id, "start") }, enabled = !loading && withinWindow) { Text("Start transfer") }
                            else -> Button(onClick = { onCommand(id, "arrive") }, enabled = !loading && withinWindow) { Text("Arrived at pickup") }
                        }
                        if (!driving) TextButton(onClick = { onNavigate(null); onCommand(id, "cancel") }, enabled = !loading) { Text("Cancel transfer") }
                    }
                }
            }
        }
    }
}
