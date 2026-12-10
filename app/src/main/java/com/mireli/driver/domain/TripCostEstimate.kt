package com.mireli.driver.domain

import java.math.BigDecimal
import java.math.RoundingMode

internal data class TripCostEstimate(val costMinor: Long, val afterCostsMinor: Long) {
    companion object {
        fun calculate(payoutMinor: Long, distance: String, efficiency: String, fuelPrice: String,
                      maintenance: String, parking: String, tolls: String): TripCostEstimate? {
            val kilometres = distance.amount() ?: return null
            val kilometresPerLitre = efficiency.amount()?.takeIf { it.signum() > 0 } ?: return null
            val pricePerLitre = fuelPrice.amount() ?: return null
            val maintenancePerKm = maintenance.ifBlank { "0" }.amount() ?: return null
            val parkingCost = parking.ifBlank { "0" }.amount() ?: return null
            val tollCost = tolls.ifBlank { "0" }.amount() ?: return null
            val fuel = kilometres.multiply(pricePerLitre).divide(kilometresPerLitre, 10, RoundingMode.HALF_UP)
            return runCatching {
                val cost = (fuel + kilometres.multiply(maintenancePerKm) + parkingCost + tollCost)
                    .movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
                TripCostEstimate(cost, Math.subtractExact(payoutMinor, cost))
            }.getOrNull()
        }

        private fun String.amount(): BigDecimal? {
            val normalized = trim().replace(',', '.')
            if (!normalized.matches(Regex("[0-9]{1,7}(\\.[0-9]{0,3})?"))) return null
            return normalized.toBigDecimalOrNull()
        }
    }
}
