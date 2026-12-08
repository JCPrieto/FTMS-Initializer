package es.jcprieto.ftmsinitializer

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InitializerUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun settingsSurviveActivityRecreationAndCanReturnToMain() {
        node(R.string.settings).performClick()
        node(R.string.target_heading).assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        node(R.string.target_heading).assertIsDisplayed()
        node(R.string.back).performClick()
        node(R.string.app_name).assertIsDisplayed()
    }

    @Test
    fun selectingBikeOpensScanScreenWithoutStartingInitialization() {
        val selection = hasText(compose.activity.getString(R.string.select_bike)) or
            hasText(compose.activity.getString(R.string.change_bike))
        val button = selection and isEnabled()
        compose.waitUntil(5_000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(button).performClick()
        node(R.string.scan_title).assertIsDisplayed()
        node(R.string.scanning).assertDoesNotExist()
        node(R.string.connecting).assertDoesNotExist()
    }

    private fun node(@StringRes id: Int) = compose.onNodeWithText(compose.activity.getString(id))
}
