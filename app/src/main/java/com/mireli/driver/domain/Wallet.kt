package com.mireli.driver.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * Typed view of the server-side driver wallet. Every amount is an integer number
 * of minor units (KSh × 100); the app never computes an authoritative balance.
 */
data class WalletDestination(
    val status: String,
    val masked: String?,
    val accountName: String?,
    val version: Int,
    val editable: Boolean,
) {
    val approved: Boolean get() = status == "approved"
}

data class WithdrawalPolicy(
    val minMinor: Long,
    val maxMinor: Long,
    val feeMinor: Long,
    val dailyLimitMinor: Long,
    val dailyCount: Int,
    val usedTodayMinor: Long,
    val usedTodayCount: Int,
    val payoutsPaused: Boolean,
    val livePayoutsEnabled: Boolean,
    val walletEnabled: Boolean,
) {
    /** True only when the server says payouts can actually be sent right now. */
    val open: Boolean get() = walletEnabled && livePayoutsEnabled && !payoutsPaused
    val remainingTodayMinor: Long get() = (dailyLimitMinor - usedTodayMinor).coerceAtLeast(0)
    val requestsLeftToday: Int get() = (dailyCount - usedTodayCount).coerceAtLeast(0)
}

data class LastWithdrawal(
    val reference: String,
    val amountMinor: Long,
    val receivedMinor: Long,
    val settledAt: String?,
    val receipt: String?,
)

data class WalletSnapshot(
    val availableMinor: Long,
    val reservedMinor: Long,
    val pendingMinor: Long,
    val processingMinor: Long,
    val lifetimeEarningsMinor: Long,
    val totalWithdrawnMinor: Long,
    val withdrawalsCount: Int,
    val commissionPaidMinor: Long,
    val platformFeesPaidMinor: Long,
    val lastWithdrawal: LastWithdrawal?,
    val destination: WalletDestination,
    val policy: WithdrawalPolicy,
    val serverTime: String?,
) {
    companion object {
        fun fromJson(json: JSONObject): WalletSnapshot {
            val destination = json.optJSONObject("destination")
            val policy = json.optJSONObject("policy") ?: JSONObject()
            val last = json.optJSONObject("lastWithdrawal")
            return WalletSnapshot(
                availableMinor = json.optLong("availableMinor"),
                reservedMinor = json.optLong("reservedMinor"),
                pendingMinor = json.optLong("pendingMinor"),
                processingMinor = json.optLong("processingMinor"),
                lifetimeEarningsMinor = json.optLong("lifetimeEarningsMinor"),
                totalWithdrawnMinor = json.optLong("totalWithdrawnMinor"),
                withdrawalsCount = json.optInt("withdrawalsCount"),
                commissionPaidMinor = json.optLong("commissionPaidMinor"),
                platformFeesPaidMinor = json.optLong("platformFeesPaidMinor"),
                lastWithdrawal = last?.let {
                    LastWithdrawal(
                        reference = it.optString("reference"),
                        amountMinor = it.optLong("amountMinor"),
                        receivedMinor = it.optLong("receivedMinor"),
                        settledAt = it.stringOrNull("settledAt"),
                        receipt = it.stringOrNull("receipt"),
                    )
                },
                destination = WalletDestination(
                    status = destination?.optString("status") ?: "not_configured",
                    masked = destination?.stringOrNull("masked"),
                    accountName = destination?.stringOrNull("accountName"),
                    version = destination?.optInt("version") ?: 0,
                    editable = destination?.optBoolean("editable") ?: true,
                ),
                policy = WithdrawalPolicy(
                    minMinor = policy.optLong("minMinor"),
                    maxMinor = policy.optLong("maxMinor"),
                    feeMinor = policy.optLong("feeMinor"),
                    dailyLimitMinor = policy.optLong("dailyLimitMinor"),
                    dailyCount = policy.optInt("dailyCount"),
                    usedTodayMinor = policy.optLong("usedTodayMinor"),
                    usedTodayCount = policy.optInt("usedTodayCount"),
                    payoutsPaused = policy.optBoolean("payoutsPaused"),
                    livePayoutsEnabled = policy.optBoolean("livePayoutsEnabled"),
                    walletEnabled = policy.optBoolean("walletEnabled"),
                ),
                serverTime = json.stringOrNull("serverTime"),
            )
        }
    }
}

data class EarningsTotals(
    val grossMinor: Long,
    val netMinor: Long,
    val commissionMinor: Long,
    val platformFeesMinor: Long,
    val incentivesMinor: Long,
    val tipsMinor: Long,
    val trips: Int,
    val averageNetMinor: Long,
) {
    companion object {
        fun fromJson(json: JSONObject?) = EarningsTotals(
            grossMinor = json?.optLong("grossMinor") ?: 0,
            netMinor = json?.optLong("netMinor") ?: 0,
            commissionMinor = json?.optLong("commissionMinor") ?: 0,
            platformFeesMinor = json?.optLong("platformFeesMinor") ?: 0,
            incentivesMinor = json?.optLong("incentivesMinor") ?: 0,
            tipsMinor = json?.optLong("tipsMinor") ?: 0,
            trips = json?.optInt("trips") ?: 0,
            averageNetMinor = json?.optLong("averageNetMinor") ?: 0,
        )
    }
}

data class EarningsPoint(val label: String, val grossMinor: Long, val netMinor: Long, val trips: Int)

data class EarningsComparison(val netMinor: Long, val trips: Int, val changePercent: Double?)

/** Server-computed overview. Windows and series are always real ledger data. */
data class WalletSummary(
    val period: String,
    val totals: EarningsTotals,
    val previous: EarningsComparison?,
    val today: EarningsTotals,
    val yesterday: EarningsTotals,
    val week: EarningsTotals,
    val month: EarningsTotals,
    val lifetime: EarningsTotals,
    val daily: List<EarningsPoint>,
    val serverTime: String?,
) {
    companion object {
        fun fromJson(json: JSONObject): WalletSummary {
            val windows = json.optJSONObject("windows") ?: JSONObject()
            val chart = json.optJSONObject("chart")
            val comparison = json.optJSONObject("previous")
            return WalletSummary(
                period = json.optString("period", "month"),
                totals = EarningsTotals.fromJson(json.optJSONObject("totals")),
                previous = comparison?.let {
                    EarningsComparison(
                        netMinor = it.optLong("netMinor"),
                        trips = it.optInt("trips"),
                        changePercent = if (it.isNull("changePercent")) null else it.optDouble("changePercent"),
                    )
                },
                today = EarningsTotals.fromJson(windows.optJSONObject("today")),
                yesterday = EarningsTotals.fromJson(windows.optJSONObject("yesterday")),
                week = EarningsTotals.fromJson(windows.optJSONObject("week")),
                month = EarningsTotals.fromJson(windows.optJSONObject("month")),
                lifetime = EarningsTotals.fromJson(windows.optJSONObject("lifetime")),
                daily = chart?.optJSONArray("daily")?.points("date").orEmpty(),
                serverTime = json.stringOrNull("serverTime"),
            )
        }
    }
}

data class WalletLine(
    val id: String,
    val type: String,
    val direction: String,
    val amountMinor: Long,
    val occurredAt: String,
    val reference: String,
    val description: String,
    val status: String,
    val tripId: String?,
    val bookingId: String?,
    val withdrawalId: String?,
    val withdrawalReference: String?,
    val grossMinor: Long?,
    val commissionMinor: Long?,
    val platformFeeMinor: Long?,
    val surchargeMinor: Long?,
    val netMinor: Long?,
    val receipt: String?,
    val failureReason: String?,
) {
    val isDebit: Boolean get() = direction == "debit"

    companion object {
        fun fromJson(json: JSONObject) = WalletLine(
            id = json.optString("id"),
            type = json.optString("type", "adjustment"),
            direction = json.optString("direction", "credit"),
            amountMinor = json.optLong("amountMinor"),
            occurredAt = json.optString("occurredAt"),
            reference = json.optString("reference"),
            description = json.optString("description"),
            status = json.optString("status", "completed"),
            tripId = json.stringOrNull("tripId"),
            bookingId = json.stringOrNull("bookingId"),
            withdrawalId = json.stringOrNull("withdrawalId"),
            withdrawalReference = json.stringOrNull("withdrawalReference"),
            grossMinor = json.longOrNull("grossMinor"),
            commissionMinor = json.longOrNull("commissionMinor"),
            platformFeeMinor = json.longOrNull("platformFeeMinor"),
            surchargeMinor = json.longOrNull("surchargeMinor"),
            netMinor = json.longOrNull("netMinor"),
            receipt = json.stringOrNull("receipt"),
            failureReason = json.stringOrNull("failureReason"),
        )
    }
}

data class WalletPage(val lines: List<WalletLine>, val nextCursor: String?, val serverTime: String?) {
    companion object {
        fun fromJson(json: JSONObject): WalletPage {
            val rows = json.optJSONArray("lines") ?: JSONArray()
            return WalletPage(
                lines = (0 until rows.length()).mapNotNull { runCatching { WalletLine.fromJson(rows.getJSONObject(it)) }.getOrNull() },
                nextCursor = json.stringOrNull("nextCursor"),
                serverTime = json.stringOrNull("serverTime"),
            )
        }
    }
}

data class WalletStatement(
    val from: String,
    val to: String,
    val openingMinor: Long,
    val closingMinor: Long,
    val grossTripMinor: Long,
    val commissionMinor: Long,
    val platformFeesMinor: Long,
    val withdrawnMinor: Long,
    val adjustmentsMinor: Long,
    val trips: Int,
    val statementReference: String,
    val generatedAt: String?,
    val netCreditedMinor: Long? = null,
) {
    companion object {
        fun fromJson(json: JSONObject): WalletStatement {
            val period = json.optJSONObject("period") ?: JSONObject()
            val totals = json.optJSONObject("totals") ?: JSONObject()
            return WalletStatement(
                from = period.optString("from"),
                to = period.optString("to"),
                openingMinor = json.optLong("openingMinor"),
                closingMinor = json.optLong("closingMinor"),
                grossTripMinor = totals.optLong("grossTripMinor"),
                commissionMinor = totals.optLong("commissionMinor"),
                platformFeesMinor = totals.optLong("platformFeesMinor"),
                withdrawnMinor = totals.optLong("withdrawnMinor"),
                adjustmentsMinor = totals.optLong("adjustmentsMinor"),
                trips = totals.optInt("trips"),
                statementReference = json.optString("statementReference"),
                generatedAt = json.stringOrNull("generatedAt"),
                netCreditedMinor = totals.longOrNull("netCreditedMinor"),
            )
        }
    }
}

/** Result of a withdrawal submission, for the status card. */
data class WithdrawalStatus(
    val reference: String,
    val status: String,
    val amountMinor: Long,
    val failureReason: String?,
    val submittedAt: Long = System.currentTimeMillis(),
)

private fun JSONObject.stringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else optLong(key)

private fun JSONArray.points(dateKey: String): List<EarningsPoint> =
    (0 until length()).mapNotNull { index ->
        runCatching {
            val row = getJSONObject(index)
            EarningsPoint(
                label = row.optString(dateKey),
                grossMinor = row.optLong("grossMinor"),
                netMinor = row.optLong("netMinor"),
                trips = row.optInt("trips"),
            )
        }.getOrNull()
    }
