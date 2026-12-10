package com.mireli.driver.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mireli.driver.DriverServiceState
import com.mireli.driver.domain.WalletLine
import com.mireli.driver.domain.WalletSnapshot
import com.mireli.driver.domain.WalletStatement
import com.mireli.driver.domain.WalletSummary
import com.mireli.driver.domain.WithdrawalStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val walletStamp = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("en-KE"))

private fun stamp(raw: String?): String = raw?.let {
    runCatching { Instant.parse(it).atZone(ZoneId.of("Africa/Nairobi")).format(walletStamp) }.getOrNull()
} ?: ""

internal fun moneyOrHidden(minor: Long, hidden: Boolean): String = if (hidden) "KSh ••••" else money(minor)

internal fun walletTypeLabel(type: String): String = when (type) {
    "trip_earning" -> "Trip earning"
    "withdrawal" -> "Withdrawal"
    "withdrawal_reversal" -> "Withdrawal returned"
    "adjustment" -> "Adjustment"
    "incentive" -> "Incentive"
    "tip" -> "Tip"
    "refund" -> "Refund"
    else -> type.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

internal fun walletStatusLabel(status: String): String = when (status) {
    "succeeded" -> "Successful"
    "processing" -> "Processing"
    "submitted" -> "Processing"
    "requested" -> "Requested"
    "reserved" -> "Queued"
    "failed" -> "Failed"
    "unknown", "review_required" -> "Under review"
    "reversed" -> "Reversed"
    else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Compact status pill: colour plus text, never colour alone. */
@Composable
internal fun WalletStatusPill(status: String) {
    val colors = MaterialTheme.colorScheme
    val (background, content) = when (status) {
        "succeeded", "available" -> colors.primaryContainer to colors.onPrimaryContainer
        "failed", "rejected" -> colors.errorContainer to colors.onErrorContainer
        "unknown", "review_required", "pending_review" -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(50), color = background) {
        Text(walletStatusLabel(status), Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium, color = content)
    }
}

/** The wallet tab: balance, overview, chart, real ledger history and actions. */
internal fun LazyListScope.driverWalletItems(
    state: DriverServiceState,
    hidden: Boolean,
    onToggleHidden: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onFilter: (String?, Int?) -> Unit,
    onWithdraw: () -> Unit,
    onPayoutDetails: () -> Unit,
    onStatement: () -> Unit,
    onOpenLine: (WalletLine) -> Unit,
    onDismissError: () -> Unit,
    onDismissWithdrawal: () -> Unit,
) {
    val snapshot = state.wallet
    val visibleLines = state.walletLines.filterNot { it.type == "commission" }
    item("wallet-hero") {
        if (snapshot == null) {
            WalletSkeleton(state.walletLoading)
        } else {
            WalletHero(snapshot, hidden, onToggleHidden, onWithdraw,
                current = !state.walletStale && !state.walletLoading && !state.withdrawalSubmitting)
        }
    }
    snapshot?.let { wallet ->
        item("wallet-notices") { WalletNotices(state.walletStale, state.walletSyncedAt, state.walletError, onDismissError, onRefresh) }
        item("wallet-withdrawal-status") {
            state.withdrawalStatus?.let { WithdrawalStatusCard(it, hidden, onDismissWithdrawal) }
        }
        item("wallet-overview") { WalletOverview(state.walletSummary, wallet, hidden) }
        item("wallet-chart") { EarningsChartCard(state.walletSummary, hidden) }
        item("wallet-filters") { WalletFilters(state.walletFilterType, state.walletFilterDays, onFilter) }
        item("wallet-history-title") {
            DepartureSection("Wallet activity")
            if (state.walletLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = MireliDesign.Space.xs))
        }
        if (visibleLines.isEmpty() && !state.walletLoading) {
            item("wallet-empty") {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (state.walletFilterType != null || state.walletFilterDays != null)
                            "No matching activity" else "No activity yet", style = MaterialTheme.typography.titleSmall)
                        Text(if (state.walletFilterType != null || state.walletFilterDays != null)
                            "Choose another type or date range." else
                            "Your completed trips and withdrawals will appear here.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(visibleLines, key = { it.id }) { line ->
            WalletLineRow(line, hidden, onOpenLine)
        }
        if (state.walletNextCursor != null) {
            item("wallet-more") {
                TextButton(onClick = onLoadMore, enabled = !state.walletLoading) {
                    Text(if (state.walletLoading) "Loading…" else "Load earlier activity")
                }
            }
        }
        item("wallet-actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DepartureSection("Payout account & statements")
                Text(
                    if (wallet.destination.approved) wallet.destination.masked?.let { "Approved M-PESA number $it" }
                        ?: "Payout account approved" else when (wallet.destination.status) {
                            "pending", "pending_review" -> "Payout account in review"
                            "rejected" -> "Payout account needs attention"
                            else -> "Set up your M-PESA payout account"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPayoutDetails, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Payout account")
                    }
                    OutlinedButton(onClick = onStatement, enabled = !state.walletStatementLoading,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (state.walletStatementLoading) "Preparing…" else "Statement")
                    }
                }
            }
        }
    } ?: item("wallet-retry") {
        if (!state.walletLoading) {
            Text(state.walletError ?: "Check your connection and refresh your wallet.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRefresh) { Text("Retry") }
        }
    }
}

@Composable
private fun WalletHero(
    wallet: WalletSnapshot,
    hidden: Boolean,
    onToggleHidden: () -> Unit,
    onWithdraw: () -> Unit,
    current: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.sm)) {
        Surface(shape = MaterialTheme.shapes.medium, color = StatementBlue, contentColor = StatementInk) {
            Column(Modifier.fillMaxWidth().padding(MireliDesign.Space.md),
                verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Available to withdraw", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge, color = StatementMuted)
                    IconButton(onClick = onToggleHidden, modifier = Modifier.size(MireliDesign.TouchTarget)) {
                        Icon(if (hidden) MireliIcons.Visibility else MireliIcons.VisibilityOff,
                            if (hidden) "Show balances" else "Hide balances", tint = StatementInk,
                            modifier = Modifier.size(20.dp))
                    }
                }
                if (hidden) {
                    Text(moneyOrHidden(wallet.availableMinor, true), style = MaterialTheme.typography.earningsAmount)
                } else {
                    RollingMetric(money(wallet.availableMinor), MaterialTheme.typography.earningsAmount)
                }
                Text(when {
                    wallet.policy.payoutsPaused -> "Withdrawals temporarily paused"
                    !wallet.policy.walletEnabled -> "Settled after each completed trip"
                    !wallet.policy.livePayoutsEnabled -> "Live withdrawals are not available yet"
                    !wallet.destination.approved -> "Verify your M-PESA payout account"
                    else -> "To M-PESA ${wallet.destination.masked.orEmpty()}"
                }, style = MaterialTheme.typography.bodySmall, color = StatementMuted)
            }
        }
        DepartureButton(onClick = onWithdraw, drivingAction = true,
            enabled = current && wallet.policy.open && wallet.destination.approved &&
                wallet.availableMinor >= wallet.policy.minMinor && wallet.availableMinor > 0 &&
                wallet.policy.remainingTodayMinor >= wallet.policy.minMinor && wallet.policy.requestsLeftToday > 0,
            modifier = Modifier.fillMaxWidth()) {
            Text("Withdraw to M-PESA", textAlign = TextAlign.Center)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
                    WalletFact("Pending", moneyOrHidden(wallet.pendingMinor, hidden), "Awaiting trip completion", Modifier.fillMaxWidth())
                    WalletFact("Processing", moneyOrHidden(wallet.processingMinor, hidden), "Withdrawal in progress", Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
                    WalletFact("Pending", moneyOrHidden(wallet.pendingMinor, hidden), "Awaiting trip completion", Modifier.weight(1f))
                    WalletFact("Processing", moneyOrHidden(wallet.processingMinor, hidden), "Withdrawal in progress", Modifier.weight(1f))
                }
            }
        }
        wallet.lastWithdrawal?.let { last ->
            WalletValueRow("Last withdrawal · ${stamp(last.settledAt)}", moneyOrHidden(last.amountMinor, hidden))
        }
    }
}

@Composable
private fun WalletFact(label: String, value: String, note: String, modifier: Modifier) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(MireliDesign.Space.sm),
            verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xxs)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.drivingMetric)
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun WalletValueRow(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = MireliDesign.Space.xxs)) {
        if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xxs)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.numericDetail)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.sm),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.numericDetail, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun WalletNotices(
    stale: Boolean,
    syncedAt: Long?,
    error: String?,
    onDismissError: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (stale || error != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (stale) "Showing your last saved balance" else "Wallet could not be refreshed",
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(error ?: "Check your connection. Balances are read-only until the server is reachable.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onRefresh) { Text("Retry") }
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
            }
        }
        Text(syncedAt?.let { "Updated ${stamp(Instant.ofEpochMilli(it).toString())}" } ?: "Not yet synced",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WalletSkeleton(loading: Boolean) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(MireliDesign.Space.md),
            verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.sm)) {
            Text(if (loading) "Loading wallet…" else "Wallet unavailable", style = MaterialTheme.typography.titleMedium)
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Surface(Modifier.fillMaxWidth(.65f).height(28.dp), shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest) {}
            }
        }
    }
}

@Composable
private fun WithdrawalStatusCard(status: WithdrawalStatus, hidden: Boolean, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tone = when (status.status) {
        "succeeded" -> colors.primaryContainer to colors.onPrimaryContainer
        "failed" -> colors.errorContainer to colors.onErrorContainer
        else -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Surface(shape = MaterialTheme.shapes.small, color = tone.first, contentColor = tone.second) {
        Column(Modifier.fillMaxWidth().padding(MireliDesign.Space.sm),
            verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            Text("Withdrawal ${walletStatusLabel(status.status).lowercase()}", style = MaterialTheme.typography.titleSmall)
            WalletValueRow("Amount", moneyOrHidden(status.amountMinor, hidden))
            Text("Reference · ${status.reference}", style = MaterialTheme.typography.bodySmall)
            status.failureReason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (status.status in setOf("requested", "reserved", "submitted", "processing", "unknown", "review_required")) {
                Text("Waiting for Safaricom confirmation.", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismiss) { Text("Dismiss", color = tone.second) }
        }
    }
}

@Composable
private fun WalletOverview(summary: WalletSummary?, wallet: WalletSnapshot, hidden: Boolean) {
    var period by rememberSaveable { mutableStateOf("month") }
    Column(verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
        DepartureSection("Earnings")
        if (summary == null) {
            Text("Earnings overview unavailable. Refresh to try again.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs),
                verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xxs)) {
                listOf("today" to "Today", "yesterday" to "Yesterday", "week" to "Week",
                    "month" to "Month", "lifetime" to "All time").forEach { (value, label) ->
                    FilterChip(selected = period == value, onClick = { period = value }, border = null,
                        modifier = Modifier.heightIn(min = MireliDesign.TouchTarget),
                        label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) })
                }
            }
            val totals = when (period) {
                "today" -> summary.today
                "yesterday" -> summary.yesterday
                "week" -> summary.week
                "lifetime" -> summary.lifetime
                else -> summary.month
            }
            WalletValueRow("Your earnings", moneyOrHidden(totals.netMinor, hidden))
            WalletValueRow("Completed trips", totals.trips.toString())
            DepartureDisclosure("Earnings breakdown") {
                Column {
                    if (totals.incentivesMinor != 0L) WalletValueRow("Incentives", moneyOrHidden(totals.incentivesMinor, hidden))
                    if (totals.tipsMinor != 0L) WalletValueRow("Tips", moneyOrHidden(totals.tipsMinor, hidden))
                    WalletValueRow("Average per trip", moneyOrHidden(totals.averageNetMinor, hidden))
                }
            }
            WalletValueRow("Total withdrawn · all time", moneyOrHidden(wallet.totalWithdrawnMinor, hidden))
        }
    }
}

@Composable
private fun EarningsChartCard(summary: WalletSummary?, hidden: Boolean) {
    if (summary == null || summary.daily.isEmpty() || summary.daily.all { it.trips == 0 }) return
    val points = summary.daily.takeLast(30)
    val maximum = points.maxOf { it.netMinor }.coerceAtLeast(1L)
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.small, color = colors.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(MireliDesign.Space.sm),
            verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            Text("Daily net earnings · ${points.size} days", style = MaterialTheme.typography.titleSmall)
            if (hidden) {
                Text("Show balances to view the chart.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            } else {
                val chartDescription = points.joinToString(". ") { "${it.label}, ${money(it.netMinor)}" }
                Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = chartDescription }) {
                    val gap = size.width / points.size
                    val barWidth = gap * .62f
                    points.forEachIndexed { index, point ->
                        val height = size.height * (point.netMinor.toDouble() / maximum).coerceIn(0.0, 1.0).toFloat()
                        if (height > 0f) drawRoundRect(
                            color = colors.primary,
                            topLeft = androidx.compose.ui.geometry.Offset(index * gap + (gap - barWidth) / 2, size.height - height),
                            size = androidx.compose.ui.geometry.Size(barWidth, height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(points.first().label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    Text("Peak ${money(maximum)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun WalletFilters(type: String?, days: Int?, onFilter: (String?, Int?) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("wallet_filters"),
        verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
        Text("Filter activity", style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            listOf(null to "All", "trip_earning" to "Trip earnings", "withdrawal" to "Withdrawals", "adjustment" to "Adjustments")
                .forEach { (value, label) ->
                    FilterChip(selected = type == value, onClick = { onFilter(value, days) }, border = null,
                        modifier = Modifier.heightIn(min = MireliDesign.TouchTarget),
                        label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) })
                }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            listOf(null to "Any date", 7 to "7 days", 30 to "30 days", 90 to "90 days").forEach { (value, label) ->
                FilterChip(selected = days == value, onClick = { onFilter(type, value) }, border = null,
                    modifier = Modifier.heightIn(min = MireliDesign.TouchTarget),
                    label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) })
            }
        }
    }
}

@Composable
private fun WalletLineRow(line: WalletLine, hidden: Boolean, onOpen: (WalletLine) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = { onOpen(line) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        color = colors.surface) {
        Column(Modifier.fillMaxWidth().padding(vertical = MireliDesign.Space.xs),
            verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xxs)) {
            WalletValueRow(walletTypeLabel(line.type),
                (if (line.isDebit) "− " else "+ ") + moneyOrHidden(line.amountMinor, hidden))
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs),
                verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xxs)) {
                WalletStatusPill(line.status)
                Text(stamp(line.occurredAt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Text(line.receipt ?: line.withdrawalReference ?: line.reference,
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}



/** Itemized trip breakdown — the driver sees every deduction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletLineSheet(line: WalletLine, hidden: Boolean, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().widthIn(max = 640.dp).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(walletTypeLabel(line.type), style = MaterialTheme.typography.titleLarge)
            WalletStatusPill(line.status)
            Text(line.description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            line.surchargeMinor?.takeIf { it > 0 }?.let { WalletValueRow("Home surcharge (yours)", moneyOrHidden(it, hidden)) }
            WalletValueRow(if (line.type == "trip_earning") "Your earnings" else "Amount",
                moneyOrHidden(line.netMinor ?: line.amountMinor, hidden))
            if (line.type == "trip_earning") TripCostCalculator(line.netMinor ?: line.amountMinor, hidden)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            WalletValueRow("Date", stamp(line.occurredAt))
            line.tripId?.let { WalletValueRow("Trip reference", it) }
            line.bookingId?.let { WalletValueRow("Booking reference", it) }
            line.withdrawalReference?.let { WalletValueRow("Withdrawal reference", it) }
            line.receipt?.let { WalletValueRow("M-PESA receipt", it) }
            WalletValueRow("Ledger reference", line.reference)
            line.failureReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Text("Discrepancy? Contact support with the ledger reference.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Two-step withdrawal: review the exact amount, fee and destination, then send.
 * The idempotency key is created at review and kept for any retry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WithdrawalSheet(
    wallet: WalletSnapshot,
    submitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (Long, String) -> Unit,
    current: Boolean = true,
    error: String? = null,
) {
    var amountText by rememberSaveable { mutableStateOf("") }
    var requestId by rememberSaveable { mutableStateOf<String?>(null) }
    val policy = wallet.policy
    val amountMinor = amountText.takeIf { text -> text.isNotEmpty() && text.all { it in '0'..'9' } }
        ?.toLongOrNull()?.takeIf { it <= Long.MAX_VALUE / 100 }?.times(100) ?: 0L
    val fee = if (amountMinor > 0) minOf(policy.feeMinor, amountMinor) else 0
    val received = (amountMinor - fee).coerceAtLeast(0)
    val remaining = (wallet.availableMinor - amountMinor).coerceAtLeast(0)
    val problem = when {
        !current -> "Refresh your wallet before withdrawing."
        !policy.open -> if (policy.payoutsPaused) "Withdrawals are paused right now." else "Live withdrawals are not enabled yet."
        !wallet.destination.approved -> "Verify your M-PESA payout number first."
        amountMinor <= 0 -> "Enter the amount you want to withdraw."
        amountMinor < policy.minMinor -> "The minimum withdrawal is ${money(policy.minMinor)}."
        amountMinor > policy.maxMinor -> "The maximum withdrawal is ${money(policy.maxMinor)}."
        amountMinor > wallet.availableMinor -> "You can withdraw up to ${money(wallet.availableMinor)}."
        amountMinor > policy.remainingTodayMinor -> "Today's remaining limit is ${money(policy.remainingTodayMinor)}."
        policy.requestsLeftToday <= 0 -> "You have reached today's withdrawal count limit."
        else -> null
    }
    ModalBottomSheet(onDismissRequest = { if (!submitting) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().widthIn(max = 640.dp).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Withdraw to M-PESA", style = MaterialTheme.typography.titleLarge)
            Text("Available ${money(wallet.availableMinor)}", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = amountText,
                onValueChange = { raw -> amountText = raw.take(20); requestId = null },
                label = { Text("Amount (KSh)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                enabled = !submitting,
                modifier = Modifier.fillMaxWidth(),
            )
            val maximum = minOf(policy.maxMinor, wallet.availableMinor, policy.remainingTodayMinor) / 100 * 100
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val quick = (listOf(policy.minMinor, 100_000L, 250_000L, 500_000L, maximum))
                    .filter { it > 0 && it % 100 == 0L && it in policy.minMinor..maximum }.distinct()
                quick.forEach { value ->
                    FilterChip(selected = amountMinor == value,
                        enabled = !submitting,
                        onClick = { amountText = (value / 100).toString(); requestId = null },
                        modifier = Modifier.heightIn(min = MireliDesign.TouchTarget),
                        label = { Text(if (value == maximum) "Max" else money(value),
                            style = MaterialTheme.typography.labelMedium, maxLines = 1) })
                }
            }
            HorizontalDivider()
            WalletValueRow("Destination", wallet.destination.masked ?: "Not verified")
            WalletValueRow("Amount to deduct", money(amountMinor))
            WalletValueRow("Withdrawal fee", money(fee))
            WalletValueRow("You receive", money(received))
            WalletValueRow("Balance after", money(remaining))
            problem?.takeIf { amountText.isNotBlank() || !current || !policy.open || !wallet.destination.approved }
                ?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (requestId == null) {
                Button(onClick = { requestId = java.util.UUID.randomUUID().toString() },
                    enabled = problem == null, modifier = Modifier.fillMaxWidth().heightIn(min = MireliDesign.PrimaryActionHeight)) {
                    Text("Review withdrawal")
                }
            } else {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Confirm", style = MaterialTheme.typography.titleSmall)
                        Text("Send ${money(amountMinor)} to ${wallet.destination.masked}. " +
                            "You receive ${money(received)} after the ${money(fee)} fee.",
                            style = MaterialTheme.typography.bodySmall)
                        Text("Mireli never asks for your M-PESA PIN.", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { requestId = null }, enabled = !submitting,
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp)) { Text("Back") }
                    Button(onClick = { requestId?.let { onSubmit(amountMinor, it) } }, enabled = !submitting && problem == null,
                        modifier = Modifier.weight(1f).heightIn(min = MireliDesign.PrimaryActionHeight)) {
                        Text(if (submitting) "Sending…" else "Confirm and send", textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletStatementSheet(statement: WalletStatement?, onDismiss: () -> Unit, hidden: Boolean = false, error: String? = null) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().widthIn(max = 640.dp).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mireli earnings statement", style = MaterialTheme.typography.titleLarge)
            if (statement == null) {
                Text(error ?: "Preparing your statement…", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text("${statement.from} to ${statement.to}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            WalletValueRow("Opening balance", moneyOrHidden(statement.openingMinor, hidden))
            statement.netCreditedMinor?.let { WalletValueRow("Earnings credited", moneyOrHidden(it, hidden)) }
            WalletValueRow("Withdrawals", "− " + moneyOrHidden(statement.withdrawnMinor, hidden))
            WalletValueRow("Closing balance", moneyOrHidden(statement.closingMinor, hidden))
            WalletValueRow("Completed trips", statement.trips.toString())
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            WalletValueRow("Statement reference", statement.statementReference)
            Text("Generated ${stamp(statement.generatedAt)} from Mireli's ledger. Pending earnings are not included.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun WithdrawalConfirmNotice(status: WithdrawalStatus, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Withdrawal ${walletStatusLabel(status.status).lowercase()}") },
        text = {
            Text("Reference ${status.reference}. " + when (status.status) {
                "succeeded" -> "Safaricom confirmed the payment."
                "failed" -> status.failureReason ?: "The transfer did not complete. Your balance was restored."
                else -> "Mireli sent the request. This is not yet a completed payment; it updates when Safaricom confirms."
            })
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
