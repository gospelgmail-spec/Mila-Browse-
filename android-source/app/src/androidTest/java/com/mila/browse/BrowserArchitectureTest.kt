package com.mila.browse

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BrowserArchitectureTest {
    @Test
    fun tabControllerRetainsWebViewsAndUsesOneDownloadCoordinator() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var controller: BrowserController? = null
        var originalWebView: android.webkit.WebView? = null
        var secondWebView: android.webkit.WebView? = null

        instrumentation.runOnMainSync {
            controller = BrowserController(context)
            originalWebView = controller!!.activeTab!!.webView
            val second = controller!!.createTab(activate = false)!!
            secondWebView = second.webView
            controller!!.activateTab(second.id)
        }

        try {
            assertEquals(2, controller!!.tabs.size)
            assertNotSame(originalWebView, secondWebView)
            instrumentation.runOnMainSync {
                controller!!.activateTab(controller!!.tabs.first().id)
            }
            assertSame(originalWebView, controller!!.activeTab!!.webView)
            controller!!.tabs.forEach { tab ->
                assertSame(
                    "Every tab, including tabs from other profiles, must use the app-wide download coordinator.",
                    controller!!.downloads,
                    tab.downloads,
                )
            }
            if (controller!!.multiProfileSupported) {
                val isolated = controller!!.createTab(
                    profileId = "test_profile_${UUID.randomUUID().toString().replace("-", "")}",
                    activate = false,
                )
                assertTrue("A supported isolated profile should create a tab.", isolated != null)
                assertSame(controller!!.downloads, isolated!!.downloads)
            }
        } finally {
            instrumentation.runOnMainSync { controller?.dispose() }
        }
    }

    @Test
    fun privateSessionCanBeExitedAndItsTabsAreRemoved() {
        assumeTrue(
            "The test device must support AndroidX WebKit isolated profiles.",
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE),
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var controller: BrowserController? = null
        var privateProfileId = ""
        instrumentation.runOnMainSync {
            controller = BrowserController(context)
            controller!!.openPrivateMode()
            privateProfileId = controller!!.activeTab!!.storageProfileId
        }
        try {
            assertTrue(controller!!.privateModeActive)
            assertTrue(controller!!.activeTab!!.isPrivate)
            instrumentation.runOnMainSync { controller!!.exitPrivateMode() }
            assertFalse(controller!!.privateModeActive)
            assertFalse(controller!!.tabs.any { it.isPrivate })
            assertTrue(controller!!.activeTab?.isPrivate != true)
            assertTrue(
                "Closed private profile IDs must be queued for deletion in the next fresh app process.",
                BrowserPreferences(context).pendingPrivateProfileCleanup().contains(privateProfileId),
            )
        } finally {
            instrumentation.runOnMainSync { controller?.dispose() }
        }
    }

    @Test
    fun scriptsAreEnabledOnlyOnAllowedHostsAndNeverOnDetectedAuthRoutes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = UserScriptRepository(context)
        val id = "test_" + UUID.randomUUID().toString()
        val script = UserScript(
            id = id,
            name = "Host scope test",
            code = "document.documentElement.dataset.milaTest = 'true';",
            hosts = listOf("example.com", "*.sample.test"),
            enabled = false,
        )
        try {
            repository.save(script)
            assertFalse(repository.matching("https://example.com/").any { it.id == id })
            repository.setEnabled(id, true)
            assertTrue(repository.matching("https://example.com/path").any { it.id == id })
            assertTrue(repository.matching("https://shop.sample.test/").any { it.id == id })
            assertFalse(repository.matching("https://other.test/").any { it.id == id })
            assertFalse(repository.matching("https://accounts.google.com/o/oauth2/v2/auth").any { it.id == id })
            assertFalse(repository.matching("https://example.com/oauth/authorize").any { it.id == id })
        } finally {
            repository.delete(id)
        }
    }
}
