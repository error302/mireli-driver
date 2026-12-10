package com.mireli.driver

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import com.mireli.driver.ui.DriverNavigationScreen
import com.mireli.driver.domain.DriverRoute
import com.mireli.driver.domain.GeoPoint
import com.mireli.driver.domain.NavigationStop
import com.mireli.driver.domain.SimulatedDrive
import com.mireli.driver.ui.MireliTheme
import com.mireli.driver.ui.TripNavigation
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NavigationUiTest {
    @get:Rule val rule=createComposeRule()

    @Test fun mapSearchPinsALocalDestinationBeforeRequestingDirections() {
        var searches = 0
        var routes = 0
        rule.setContent {
            MireliTheme {
                DriverNavigationScreen(tripId = null, stop = null, onRequestRoute = null, onClose = {},
                    onSearch = { _, _ -> searches++; emptyList() },
                    onDestinationRoute = { _, _, _ -> routes++; error("Route request was not expected") })
            }
        }
        rule.onNodeWithText("Route options").assertDoesNotExist()
        rule.onNodeWithTag("driver_destination_search")
            .performSemanticsAction(SemanticsActions.SetText) { setText -> setText(AnnotatedString("Shanzu")) }
        rule.onNode(hasText("Shanzu, Mombasa") and hasClickAction()).performClick()
        rule.onNodeWithText("Preview route").assertIsDisplayed()
        rule.onNode(hasText("in Google Maps", substring = true) and hasClickAction()).assertIsDisplayed()
        rule.onNodeWithText("Avoid ferries").assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, searches); assertEquals(0, routes) }
    }

    @Test fun mapShowsFerryWarningOnlyForTheFerryFixture() {
        val fixtures = listOf(
            listOf(GeoPoint(-4.05, 39.65), GeoPoint(-4.02178, 39.57947)),
            listOf(GeoPoint(-4.15, 39.61), GeoPoint(-4.0734347, 39.5763768), GeoPoint(-4.02178, 39.57947)),
            listOf(GeoPoint(-4.0169, 39.7167), GeoPoint(-3.9939, 39.7231)),
            listOf(GeoPoint(-4.088, 39.664), GeoPoint(-4.075, 39.663)),
        )
        val scenario = androidx.compose.runtime.mutableIntStateOf(0)
        rule.setContent {
            MireliTheme {
                androidx.compose.runtime.key(scenario.intValue) {
                    val index = scenario.intValue
                    val points = fixtures[index]
                    val target = points.last()
                    val route = DriverRoute(points, 5000, 600, emptyList(), includesFerry = index == 3)
                    DriverNavigationScreen(tripId = null, stop = NavigationStop("fixture", "Sample destination", target.latitude, target.longitude),
                        onRequestRoute = null, onClose = {}, simulated = SimulatedDrive(route))
                }
            }
        }
        for (index in fixtures.indices) {
            rule.runOnIdle { scenario.intValue = index }
            val warning = rule.onNodeWithText("Includes a ferry crossing")
            if (index == 3) warning.assertIsDisplayed() else warning.assertDoesNotExist()
        }
    }
    // Test-package-only in-memory input: no API, database or account writes.
    private fun trip()=JSONObject("""{"id":"navigation-test","direction":"TO_TERMINUS","phase":"in_progress","stages":[{"id":"t","name":"SGR Terminus","latitude":-4.01,"longitude":39.60},{"id":"c","name":"Coast stop","latitude":-4.04,"longitude":39.70}]}""")
    @Test fun destinationAndStopSelectionSendOnlyTheExpectedMapsUrl(){
        var opened:String?=null
        rule.setContent{MireliTheme{Surface{Column{TripNavigation(trip(),onNavigate={opened=it;true})}}}}
        rule.onNodeWithText("Start in-app navigation").assertDoesNotExist()
        rule.onNodeWithText("In-app directions are unavailable.",substring=true).assertExists()
        rule.onNodeWithText("Open destination in Google Maps").performClick()
        assertTrue(opened!!.contains("destination=-4.01%2C39.6"))
        assertFalse(opened!!.contains("avoid=ferries"))
        assertTrue(opened!!.contains("dir_action=navigate"))
        rule.onNodeWithText("Coast stop").performClick()
        rule.onNodeWithText("Open destination in Google Maps").performClick()
        assertTrue(opened!!.contains("destination=-4.04%2C39.7"))
    }
    @Test fun missingMapsHandlerShowsAnActionableError(){
        rule.setContent{MireliTheme{Surface{Column{TripNavigation(trip(),onNavigate={false})}}}}
        rule.onNodeWithText("Open destination in Google Maps").performClick()
        rule.onNodeWithText("No maps app or browser could open. Install one and try again.").assertExists()
    }
}
