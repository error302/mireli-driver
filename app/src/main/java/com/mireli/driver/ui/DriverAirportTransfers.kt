package com.mireli.driver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
    onQuote: (String, Int) -> Unit,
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
                AirportTransferRows(data.optJSONArray("assigned"), loading, onQuote, onCommand)
                AirportTransferRows(data.optJSONArray("requests"), loading, onQuote, onCommand)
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
    onQuote: (String, Int) -> Unit,
    onCommand: (String, String) -> Unit,
) {
    for (index in 0 until (rows?.length() ?: 0)) {
        val ride = rows?.optJSONObject(index) ?: continue
        val id = ride.getString("id")
        val airport = if (ride.optString("airport") == "mba") "Moi Airport" else "Ukunda Airstrip"
        val from = ride.optString("direction") == "from"
        val address = ride.optString("address")
        val pickup = runCatching { Instant.parse(ride.getString("pickupAt")) }.getOrNull()
        val status = ride.optString("status")
        var fare by rememberSaveable(id) { mutableStateOf("") }
        val amount = fare.toIntOrNull()
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (from) "$airport to $address" else "$address to $airport", style = MaterialTheme.typography.titleSmall)
                Text("${pickup?.let(pickupFormat::format).orEmpty()} · ${ride.optInt("passengers")} passengers")
                (ride.opt("flight") as? String)?.let { Text("Flight $it") }
                (ride.opt("luggage") as? String)?.let { Text("Luggage: $it") }
                (ride.opt("contactPhone") as? String)?.let { Text("Passenger: $it") }
                if (status == "requested") {
                    OutlinedTextField(
                        value = fare,
                        onValueChange = { fare = it.filter(Char::isDigit).take(7) },
                        label = { Text("Total fare (KSh)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        enabled = !loading,
                    )
                    Button(enabled = !loading && amount != null && amount in 1..1_000_000, onClick = { amount?.let { onQuote(id, it) } }) {
                        Text("Send fare quote")
                    }
                } else {
                    Text("KSh ${ride.optInt("quoteKes")} · " + when (status) {
                        "quoted" -> "Awaiting passenger confirmation"
                        "confirmed" -> "Confirmed"
                        else -> "On the road"
                    })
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
                            Text(if (status == "quoted") "Withdraw quote" else "Cancel transfer")
                        }
                    }
                }
            }
        }
    }
}
