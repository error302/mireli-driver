package com.mireli.driver

import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mireli.driver.domain.WalletSnapshot
import com.mireli.driver.domain.WalletStatement
import com.mireli.driver.ui.MireliTheme
import com.mireli.driver.ui.WalletFilters
import com.mireli.driver.ui.WalletStatementSheet
import com.mireli.driver.ui.WalletValueRow
import com.mireli.driver.ui.WithdrawalSheet
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WalletUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun allActivityFiltersFitOnSmallScreensWithEnlargedText() {
        val type = mutableStateOf<String?>(null)
        val days = mutableStateOf<Int?>(null)
        rule.setContent {
            MireliTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                    Surface(Modifier.width(320.dp)) {
                        WalletFilters(type.value, days.value) { selectedType, selectedDays ->
                            type.value = selectedType
                            days.value = selectedDays
                        }
                    }
                }
            }
        }
        listOf("All", "Trip earnings", "Withdrawals", "Adjustments", "Any date", "7 days", "30 days", "90 days")
            .forEach { rule.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(18.dp) }
        val bounds = rule.onNodeWithTag("wallet_filters").fetchSemanticsNode().boundsInRoot
        assertTrue("Filters must stay compact", bounds.height < with(rule.density) { 400.dp.toPx() })
        rule.onNodeWithText("Adjustments").performClick()
        rule.onNodeWithText("90 days").performClick()
        assertEquals("adjustment", type.value)
        assertEquals(90, days.value)
    }

    @Test fun longReferencesHaveTheirOwnRowWhenTextIsEnlarged() {
        val reference = "MR-WITHDRAWAL-12345678901234567890"
        rule.setContent {
            MireliTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                    Surface(Modifier.width(280.dp)) { WalletValueRow("Withdrawal reference", reference) }
                }
            }
        }
        val label = rule.onNodeWithText("Withdrawal reference").fetchSemanticsNode().boundsInRoot
        val value = rule.onNodeWithText(reference).fetchSemanticsNode().boundsInRoot
        assertTrue(value.top >= label.bottom)
        assertTrue(value.right <= with(rule.density) { 280.dp.toPx() } + 1f)
    }

    @Test fun statementRespectsHiddenBalances() {
        val statement = WalletStatement.fromJson(JSONObject("""
            {"period":{"from":"2026-12-01","to":"2026-12-03"},"openingMinor":12345600,
             "closingMinor":12345600,"totals":{"netCreditedMinor":12345600},"statementReference":"MR-TEST"}
        """))
        rule.setContent { MireliTheme { WalletStatementSheet(statement, {}, hidden = true) } }
        rule.onNodeWithText("KSh 123,456").assertDoesNotExist()
        rule.onAllNodesWithText("KSh ••••", substring = true).assertCountEquals(4)
        rule.onNodeWithText("Commission deductions").assertDoesNotExist()
    }

    @Test fun withdrawalCannotProceedWithAStaleBalance() {
        rule.setContent {
            MireliTheme { WithdrawalSheet(wallet(), false, {}, { _, _ -> error("Unexpected submission") }, current = false) }
        }
        rule.onNodeWithText("Amount (KSh)").performTextInput("1000")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        rule.onNodeWithText("Review withdrawal").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Refresh your wallet before withdrawing.").performScrollTo().assertIsDisplayed()
    }

    @Test fun confirmingAWithdrawalShowsBusyStateAndLocksTheAmount() {
        val submitting = mutableStateOf(false)
        var calls = 0
        rule.setContent { MireliTheme {
            WithdrawalSheet(wallet(), submitting.value, {}, { amount, request ->
                assertEquals(100000L, amount)
                assertTrue(request.isNotBlank())
                calls++
                submitting.value = true
            })
        } }
        rule.onNodeWithText("Amount (KSh)").performTextInput("1000")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        rule.onNodeWithText("Review withdrawal").performScrollTo().performClick()
        rule.onNodeWithText("Confirm and send").performScrollTo().performClick()
        rule.onNodeWithText("Sending…").assertIsNotEnabled()
        rule.onNodeWithText("Amount (KSh)").performScrollTo().assertIsNotEnabled()
        assertEquals(1, calls)
    }

    private fun wallet() = WalletSnapshot.fromJson(JSONObject("""
        {"availableMinor":250000,"destination":{"status":"approved","masked":"••••1234"},
         "policy":{"walletEnabled":true,"livePayoutsEnabled":true,"payoutsPaused":false,
         "minMinor":10000,"maxMinor":5000000,"feeMinor":0,"dailyLimitMinor":10000000,
         "dailyCount":3,"usedTodayMinor":0,"usedTodayCount":0}}
    """))
}
