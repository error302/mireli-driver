package com.mireli.driver.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripCostEstimateTest {
    @Test fun combinesFuelMaintenanceAndFixedCostsWithServerPayout() {
        val estimate = TripCostEstimate.calculate(200_000, "50", "10", "180", "2,5", "100", "75")
        assertEquals(TripCostEstimate(120_000, 80_000), estimate)
    }

    @Test fun rejectsInvalidInputsAndAllowsANetLoss() {
        assertNull(TripCostEstimate.calculate(50_000, "50", "0", "180", "", "", ""))
        assertNull(TripCostEstimate.calculate(50_000, "50", "10", "180", "", "-50", ""))
        assertEquals(TripCostEstimate(90_000, -40_000), TripCostEstimate.calculate(50_000, "50", "10", "180", "", "", ""))
    }
}
