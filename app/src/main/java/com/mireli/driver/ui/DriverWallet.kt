package com.mireli.driver.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mireli.driver.DriverServiceState
import com.mireli.driver.domain.EarningsTotals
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
    runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).format(walletStamp) }.getOrNull()
} ?: ""

internal fun moneyOrHidden(minor: Long, hidden: Boolean): String = if (hidden) "KSh ••••" else money(minor)

internal fun walletTypeLabel(type: String): String = when (type) {
    "trip_earning" -> "Trip earning"
    "commission" -> "Mireli commission"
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
        "succeeded", "available" -> colors.secondaryContainer to colors.onSecondaryContainer
        "failed", "rejected" -> colors.errorContainer to colors.onErrorContainer
        "unknown", "review_required", "pending_review" -> Color(0xFFFFE9C2) to Color(0xFF6B4A00)
        else -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(50), color = background) {
        Text(walletStatusLabel(status), Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = content)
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
    item("wallet-hero") {
        if (snapshot == null) {
            WalletSkeleton(state.walletLoading)
        } else {
            WalletHero(snapshot, hidden, onToggleHidden, onWithdraw)
        }
    }
    snapshot?.let { wallet ->
        item("wallet-notices") { WalletNotices(wallet, state.walletStale, state.walletSyncedAt, state.walletError, onDismissError, onRefresh) }
        item("wallet-withdrawal-status") {
            state.withdrawalStatus?.let { WithdrawalStatusCard(it, onDismissWithdrawal) }
        }
        item("wallet-overview") { WalletOverview(state.walletSummary, wallet, hidden) }
        item("wallet-chart") { EarningsChartCard(state.walletSummary, hidden) }
        item("wallet-filters") { WalletFilters(state.walletFilterType, state.walletFilterDays, onFilter) }
        item("wallet-history-title") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DepartureSection("Wallet activity")
                Text("Every line is posted to Mireli's ledger. Tap a line for the full breakdown.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.walletLines.isEmpty() && !state.walletLoading) {
            item("wallet-empty") {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No activity yet", style = MaterialTheme.typography.titleSmall)
                        Text("Completed trips, commissions and withdrawals will appear here with their references.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(state.walletLines, key = { it.id }) { line ->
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
                    wallet.destination.masked?.let { "Verified M-PESA number $it" } ?: "No verified payout number yet",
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
        TextButton(onClick = onRefresh) { Text("Retry") }
    }
}

@Composable
private fun WalletHero(
    wallet: WalletSnapshot,
    hidden: Boolean,
    onToggleHidden: () -> Unit,
    onWithdraw: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
        DriverEarningsHero(
            label = "Available to withdraw",
            amount = wallet.availableMinor,
            detail = when {
                wallet.policy.payoutsPaused -> "Withdrawals are temporarily paused. Your balance is safe."
                !wallet.policy.walletEnabled -> "Your account settles per completed trip."
                !wallet.policy.livePayoutsEnabled -> "Payouts are opening soon. Your balance is safe."
                wallet.destination.approved -> "Verified M-PESA destination · ${wallet.destination.masked ?: ""}"
                else -> "Verify your M-PESA payout number to withdraw"
            },
            hidden = hidden,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            OutlinedButton(onClick = onWithdraw, enabled = wallet.policy.open && wallet.destination.approved && wallet.availableMinor > 0,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(if (wallet.policy.payoutsPaused) "Payouts paused" else "Withdraw to M-PESA")
            }
            TextButton(onClick = onToggleHidden, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (hidden) "Show" else "Hide")
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MireliDesign.Space.xs)) {
            WalletFact("Pending", moneyOrHidden(wallet.pendingMinor, hidden), "Awaiting trip completion")
            WalletFact("Processing", moneyOrHidden(wallet.processingMinor, hidden), "Withdrawal in flight")
            WalletFact("Last withdrawal", wallet.lastWithdrawal?.let { moneyOrHidden(it.amountMinor, hidden) } ?: "—",
                wallet.lastWithdrawal?.settledAt?.let { stamp(it) } ?: "None yet")
        }
    }
}

@Composable
private fun WalletFact(label: String, value: String, note: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WalletNotices(
    wallet: WalletSnapshot,
    stale: Boolean,
    syncedAt: Long?,
    error: String?,
    onDismissError: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (stale || error != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFFFF4DB)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (stale) "Showing your last saved balance" else "Wallet could not be refreshed",
                        style = MaterialTheme.typography.titleSmall, color = Color(0xFF6B4A00))
                    Text(error ?: "Check your connection. Balances are read-only until the server is reachable.",
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF6B4A00))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onRefresh) { Text("Retry") }
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
            }
        }
        if (wallet.policy.payoutsPaused) {
            Text("Withdrawals are paused by Mireli. Your earnings and records are unchanged.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Text(syncedAt?.let { "Updated ${stamp(Instant.ofEpochMilli(it).toString())}" } ?: "Not yet synced",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WalletSkeleton(loading: Boolean) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (loading) "Loading your wallet…" else "Wallet unavailable",
                style = MaterialTheme.typography.titleMedium)
            Text(if (loading) "Fetching your verified balance from Mireli." else "Sign in again or refresh to load your balance.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WithdrawalStatusCard(status: WithdrawalStatus, onDismiss: () -> Unit) {
    val tone = when (status.status) {
        "succeeded" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        "failed" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> Color(0xFFFFE9C2) to Color(0xFF6B4A00)
    }
    Surface(shape = RoundedCornerShape(12.dp), color = tone.first) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Withdrawal ${walletStatusLabel(status.status).lowercase()}", style = MaterialTheme.typography.titleSmall, color = tone.second)
            Text("${money(status.amountMinor)} · reference ${status.reference}", style = MaterialTheme.typography.bodySmall, color = tone.second)
            status.failureReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tone.second) }
            if (status.status !in setOf("succeeded", "failed")) {
                Text("An accepted request is not a completed payment. This updates when Safaricom confirms.",
                    style = MaterialTheme.typography.labelSmall, color = tone.second)
            }
            TextButton(onClick = onDismiss) { Text("Dismiss", color = tone.second) }
        }
    }
}

@Composable
private fun WalletOverview(summary: WalletSummary?, wallet: WalletSnapshot, hidden: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DepartureSection("Earnings overview")
        if (summary == null) {
            Text("Overview is loading…", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val totals: EarningsTotals = summary.totals
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DepartureValueRow("Today's net", moneyOrHidden(summary.today.netMinor, hidden))
                DepartureValueRow("Yesterday", moneyOrHidden(summary.yesterday.netMinor, hidden))
                DepartureValueRow("This week", moneyOrHidden(summary.week.netMinor, hidden))
                DepartureValueRow("This month", moneyOrHidden(summary.month.netMinor, hidden))
                DepartureValueRow("Lifetime net", moneyOrHidden(summary.lifetime.netMinor, hidden))
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DepartureValueRow("Gross earnings", moneyOrHidden(totals.grossMinor, hidden))
                DepartureValueRow("Mireli commission", "− " + moneyOrHidden(totals.commissionMinor, hidden))
                DepartureValueRow("Fees", moneyOrHidden(totals.platformFeesMinor, hidden))
                DepartureValueRow("Completed trips", totals.trips.toString())
                DepartureValueRow("Average per trip", moneyOrHidden(totals.averageNetMinor, hidden))
                DepartureValueRow("Successful withdrawals", moneyOrHidden(wallet.totalWithdrawnMinor, hidden))
            }
            summary.previous?.changePercent?.let { change ->
                Text(
                    (if (change >= 0) "+" else "") + String.format(Locale.forLanguageTag("en-KE"), "%.1f", change) +
                        "% versus the previous period (${summary.previous.trips} trips)",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EarningsChartCard(summary: WalletSummary?, hidden: Boolean) {
    if (summary == null || summary.daily.all { it.trips == 0 }) return
    val points = summary.daily.takeLast(30)
    val max = points.maxOf { it.netMinor }.coerceAtLeast(1L)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Net earnings · last ${points.size} days", style = MaterialTheme.typography.titleSmall)
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val gap = size.width / points.size.coerceAtLeast(1)
                val barWidth = (gap * 0.62f).coerceAtLeast(2f)
                points.forEachIndexed { index, point ->
                    val ratio = point.netMinor.toFloat() / max.toFloat()
                    val height = (size.height - 6f) * ratio
                    drawRoundRect(
                        color = Color(0xFF007F79),
                        topLeft = androidx.compose.ui.geometry.Offset(index * gap + (gap - barWidth) / 2, size.height - height),
                        size = androidx.compose.ui.geometry.Size(barWidth, height.coerceAtLeast(1.5f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(points.firstOrNull()?.label?.takeLast(5) ?: "", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Peak ${moneyOrHidden(max, hidden)}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WalletFilters(type: String?, days: Int?, onFilter: (String?, Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(null to "All", "trip_earning" to "Trip earnings", "withdrawal" to "Withdrawals", "adjustment" to "Adjustments")
                .forEach { (value, label) ->
                    FilterChip(selected = type == value, onClick = { onFilter(value, days) }, label = { Text(label) })
                }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(null to "Any date", 7 to "7 days", 30 to "30 days", 90 to "90 days").forEach { (value, label) ->
                FilterChip(selected = days == value, onClick = { onFilter(type, value) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun WalletLineRow(line: WalletLine, hidden: Boolean, onOpen: (WalletLine) -> Unit) {
    Surface(onClick = { onOpen(line) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(walletTypeLabel(line.type), style = MaterialTheme.typography.titleSmall)
                    Text(stamp(line.occurredAt), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    (if (line.isDebit) "− " else "+ ") + moneyOrHidden(line.amountMinor, hidden),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (line.isDebit) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.secondary,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WalletStatusPill(line.status)
                Text(line.receipt ?: line.withdrawalReference ?: line.reference,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Itemized trip breakdown — the driver sees every deduction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletLineSheet(line: WalletLine, hidden: Boolean, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(walletTypeLabel(line.type), style = MaterialTheme.typography.headlineSmall)
            WalletStatusPill(line.status)
            Text(line.description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            line.grossMinor?.let { DepartureValueRow("Gross fare", moneyOrHidden(it, hidden)) }
            line.commissionMinor?.let { DepartureValueRow("Mireli commission", "− " + moneyOrHidden(it, hidden)) }
            line.platformFeeMinor?.takeIf { it > 0 }?.let { DepartureValueRow("Booking fee", "− " + moneyOrHidden(it, hidden)) }
            line.surchargeMinor?.takeIf { it > 0 }?.let { DepartureValueRow("Home surcharge (yours)", moneyOrHidden(it, hidden)) }
            line.netMinor?.let { DepartureValueRow("Net earnings", moneyOrHidden(it, hidden)) }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DepartureValueRow("Date", stamp(line.occurredAt))
            line.tripId?.let { DepartureValueRow("Trip reference", it.take(12)) }
            line.bookingId?.let { DepartureValueRow("Booking reference", it.take(12)) }
            line.withdrawalReference?.let { DepartureValueRow("Withdrawal reference", it) }
            line.receipt?.let { DepartureValueRow("M-PESA receipt", it) }
            DepartureValueRow("Ledger reference", line.reference)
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
) {
    var amountText by rememberSaveable { mutableStateOf("") }
    var requestId by rememberSaveable { mutableStateOf<String?>(null) }
    val policy = wallet.policy
    val amountMinor = (amountText.toLongOrNull() ?: 0L) * 100
    val fee = if (amountMinor > 0) minOf(policy.feeMinor, amountMinor) else 0
    val received = (amountMinor - fee).coerceAtLeast(0)
    val remaining = (wallet.availableMinor - amountMinor).coerceAtLeast(0)
    val problem = when {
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
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Withdraw to M-PESA", style = MaterialTheme.typography.headlineSmall)
            Text("Available ${money(wallet.availableMinor)}", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = amountText,
                onValueChange = { raw -> amountText = raw.filter(Char::isDigit).take(9); requestId = null },
                label = { Text("Amount (KSh)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                enabled = !submitting,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val quick = buildList {
                    add(policy.minMinor)
                    listOf(100_000L, 250_000L, 500_000L).filter { it in policy.minMinor..minOf(policy.maxMinor, wallet.availableMinor) }.forEach(::add)
                    if (wallet.availableMinor >= policy.minMinor) add(wallet.availableMinor)
                }.distinct()
                quick.forEach { value ->
                    FilterChip(selected = amountMinor == value,
                        onClick = { amountText = (value / 100).toString(); requestId = null },
                        label = { Text(if (value == wallet.availableMinor) "Max" else money(value)) })
                }
            }
            HorizontalDivider()
            DepartureValueRow("Destination", wallet.destination.masked ?: "Not verified")
            DepartureValueRow("Withdrawal fee", money(fee))
            DepartureValueRow("You receive", money(received))
            DepartureValueRow("Balance after", money(remaining))
            problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (requestId == null) {
                Button(onClick = { requestId = java.util.UUID.randomUUID().toString() },
                    enabled = problem == null, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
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
                    Button(onClick = { requestId?.let { onSubmit(amountMinor, it) } }, enabled = !submitting,
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                        Text(if (submitting) "Sending…" else "Confirm and send")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletStatementSheet(statement: WalletStatement?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mireli earnings statement", style = MaterialTheme.typography.headlineSmall)
            if (statement == null) {
                Text("Preparing your statement…", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text("${statement.from} to ${statement.to}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DepartureValueRow("Opening balance", money(statement.openingMinor))
            DepartureValueRow("Gross trip earnings", money(statement.grossTripMinor))
            DepartureValueRow("Commission deductions", "− " + money(statement.commissionMinor))
            DepartureValueRow("Fees", "− " + money(statement.platformFeesMinor))
            DepartureValueRow("Adjustments", money(statement.adjustmentsMinor))
            DepartureValueRow("Withdrawals", "− " + money(statement.withdrawnMinor))
            DepartureValueRow("Closing balance", money(statement.closingMinor))
            DepartureValueRow("Completed trips", statement.trips.toString())
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DepartureValueRow("Statement reference", statement.statementReference)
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
