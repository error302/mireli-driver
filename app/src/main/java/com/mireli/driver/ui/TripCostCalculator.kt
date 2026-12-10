package com.mireli.driver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import com.mireli.driver.domain.TripCostEstimate

@Composable
internal fun TripCostCalculator(payoutMinor: Long, hidden: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var distance by rememberSaveable { mutableStateOf("") }
    var efficiency by rememberSaveable { mutableStateOf("") }
    var fuel by rememberSaveable { mutableStateOf("") }
    var maintenance by rememberSaveable { mutableStateOf("") }
    var parking by rememberSaveable { mutableStateOf("") }
    var tolls by rememberSaveable { mutableStateOf("") }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide trip cost estimate" else "Estimate trip costs")
    }
    if (!expanded) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Include any empty driving in the estimated distance.", style = MaterialTheme.typography.bodySmall)
        CostInput("Estimated distance (km)", distance) { distance = it }
        CostInput("Fuel efficiency (km/L)", efficiency) { efficiency = it }
        CostInput("Fuel price (KSh/L)", fuel) { fuel = it }
        CostInput("Maintenance (KSh/km, optional)", maintenance) { maintenance = it }
        CostInput("Parking (KSh, optional)", parking) { parking = it }
        CostInput("Tolls (KSh, optional)", tolls) { tolls = it }
        val estimate = TripCostEstimate.calculate(payoutMinor, distance, efficiency, fuel, maintenance, parking, tolls)
        if (estimate == null) {
            Text("Enter valid distance and costs, and a fuel efficiency greater than zero.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Estimated operating cost: ${moneyOrHidden(estimate.costMinor, hidden)}")
            Text("Estimated earnings after costs: ${moneyOrHidden(estimate.afterCostsMinor, hidden)}",
                style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun CostInput(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.take(11)) }, Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
