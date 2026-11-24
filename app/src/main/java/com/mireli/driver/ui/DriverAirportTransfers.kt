package com.mireli.driver.ui

import android.net.Uri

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val pickupFormat = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm 'EAT'").withZone(ZoneId.of("Africa/Nairobi"))

@Composable
internal fun DriverAirportTransfersCard(
    data: JSONObject?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onService: (String) -> Unit,
    onCommand: (String, String) -> Unit,
) {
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
                AirportTransferRows(data.optJSONArray("assigned"), loading, onCommand)
                AirportTransferRows(data.optJSONArray("requests"), loading, onCommand)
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
    onCommand: (String, String) -> Unit,
) {
    val links = LocalUriHandler.current
    for (index in 0 until (rows?.length() ?: 0)) {
        val ride = rows?.optJSONObject(index) ?: continue
        val id = ride.getString("id")
        val airport = if (ride.optString("airport") == "mba") "Moi International Airport, Mombasa" else "Ukunda Airstrip, Diani"
        val from = ride.optString("direction") == "from"
        val address = ride.optString("address")
        val pickup = runCatching { Instant.parse(ride.getString("pickupAt")) }.getOrNull()
        val status = ride.optString("status")
        var directionsError by remember(id) { mutableStateOf(false) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (from) "$airport to $address" else "$address to $airport", style = MaterialTheme.typography.titleSmall)
                Text("${pickup?.let(pickupFormat::format).orEmpty()} · ${ride.optInt("passengers")} passengers")
                (ride.opt("flight") as? String)?.let { Text("Flight $it") }
                (ride.opt("luggage") as? String)?.let { Text("Luggage: $it") }
                (ride.opt("contactPhone") as? String)?.let { Text("Passenger: $it") }
                if (status == "requested") {
                    Button(enabled = !loading, onClick = { onCommand(id, "accept") }) {
                        Text("Accept transfer")
                    }
                } else {
                    Text(if (status == "confirmed") "Confirmed" else "On the road")
                    TextButton(onClick = {
                        val destination = if (status == "confirmed") {
                            if (from) airport else address
                        } else {
                            if (from) address else airport
                        }
                        val directions = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
                            .appendQueryParameter("api", "1")
                            .appendQueryParameter("destination", destination)
                            .appendQueryParameter("travelmode", "driving")
                            .build()
                        directionsError = runCatching { links.openUri(directions.toString()) }.isFailure
                    }) { Text(if (status == "confirmed") "Directions to pickup" else "Directions to drop-off") }
                    if (directionsError) Text("Could not open directions.", color = MaterialTheme.colorScheme.error)
                    if (status == "confirmed") {
                        Button(
                            onClick = { onCommand(id, "start") },
                            enabled = !loading && pickup?.minusSeconds(1_800)?.let { !Instant.now().isBefore(it) } == true,
                        ) { Text("Start transfer") }
                    }
                    if (status == "in_progress") {
                        Button(onClick = { onCommand(id, "complete") }, enabled = !loading) { Text("Complete transfer") }
                    } else {
                        TextButton(onClick = { onCommand(id, "cancel") }, enabled = !loading) {
                            Text("Cancel transfer")
                        }
                    }
                }
            }
        }
    }
}
