package com.mila.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewFeature
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserUiFlowTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<BrowserActivity>()

    @Test
    fun tabsRouteShowsTwoColumnTabCardsAndCreatesTabs() {
        composeRule.onNodeWithText("Tabs").performClick()
        composeRule.onNodeWithText("1 open").assertExists()
        composeRule.onNodeWithText("New tab").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("2 open").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("2 open").assertExists()
        captureUi("tabs-two-column")
    }

    @Test
    fun settingsCustomizationsToolsAndScriptsRoutesAreConnected() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Customizations").performClick()
        composeRule.onNodeWithText("Wallpaper gradients · 20 palettes").assertExists()
        captureUi("customizations")
        composeRule.onNodeWithText("Tools").performClick()
        composeRule.onNodeWithText("Browser tools").assertExists()
        captureUi("tools")
        composeRule.onNodeWithText("User scripts").performClick()
        composeRule.onNodeWithText("User scripts").assertExists()
        captureUi("user-scripts")
    }

    @Test
    fun privateModeHeaderProvidesWorkingExitAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
        composeRule.onNodeWithText("Private").performClick()
        composeRule.onNodeWithText("Private browsing").assertExists()
        captureUi("private-mode")
        composeRule.onNodeWithText("Exit private").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Exit private").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun createProfileUsesNameAndColorDialog() {
        composeRule.onAllNodesWithText("Profiles").onLast().performClick()
        composeRule.onNodeWithText("Create").performClick()
        captureUi("profile-color-pills")
        composeRule.onNode(hasSetTextAction()).performTextInput("Work profile")
        composeRule.onAllNodesWithText("Create").onLast().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Work profile").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Work profile").assertExists()
        captureUi("profiles")
    }

    private fun captureUi(name: String) {
        composeRule.runOnIdle {
            val root = composeRule.activity.window.decorView
            if (root.width > 0 && root.height > 0) {
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                val directory = File(composeRule.activity.filesDir, "ui-screens")
                directory.mkdirs()
                File(directory, "$name.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
        }
    }
}
