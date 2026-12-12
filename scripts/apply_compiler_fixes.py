#!/usr/bin/env python3
"""Apply narrowly scoped, verified source fixes to the Mila Browse bundle."""

from pathlib import Path
import sys


def replace_exact(content: str, old: str, new: str, expected: int = 1) -> str:
    if content.count(new) == expected:
        return content
    actual = content.count(old)
    if actual != expected:
        raise SystemExit(
            f"Refusing unexpected source state: expected {expected} occurrence(s) "
            f"of {old!r}, found {actual}."
        )
    return content.replace(old, new)


root = Path(sys.argv[1] if len(sys.argv) > 1 else ".")

browser_source = root / "app/src/main/java/com/mila/browse/BrowserActivity.kt"
if not browser_source.is_file():
    raise SystemExit(f"Browser source not found: {browser_source}")

browser = browser_source.read_text(encoding="utf-8")
browser = replace_exact(
    browser,
    "import com.materialkolor.dynamicColorScheme",
    "import com.materialkolor.material3.rememberDynamicColorScheme",
)
browser = replace_exact(
    browser,
    "import androidx.webkit.WebViewCompat",
    "import androidx.webkit.ProfileStore\nimport androidx.webkit.WebViewCompat",
)
browser = replace_exact(
    browser,
    "val colorScheme = dynamicColorScheme(",
    "val colorScheme = rememberDynamicColorScheme(",
)
browser = replace_exact(
    browser,
    "windowInsets = WindowInsets.navigationBars,",
    "contentWindowInsets = { WindowInsets.navigationBars },",
    expected=2,
)
browser = replace_exact(
    browser,
    """        if (multiProfileSupported && profileId != DEFAULT_PROFILE_ID) {
            // Assign the profile before touching settings, clients, or navigation.
            WebViewCompat.setProfile(this, profileId)
        }""",
    """        if (multiProfileSupported && profileId != DEFAULT_PROFILE_ID) {
            ProfileStore.getInstance().getOrCreateProfile(profileId)
            // Assign the profile before touching settings, clients, or navigation.
            WebViewCompat.setProfile(this, profileId)
        }""",
)
if "com.materialkolor.dynamicColorScheme" in browser:
    raise SystemExit("Old MaterialKolor import remains.")
if "val colorScheme = dynamicColorScheme(" in browser:
    raise SystemExit("Old MaterialKolor function call remains.")
if "windowInsets = WindowInsets.navigationBars," in browser:
    raise SystemExit("Old ModalBottomSheet inset parameter remains.")
if "ProfileStore.getInstance().getOrCreateProfile(profileId)" not in browser:
    raise SystemExit("Secondary WebView profiles are not created before assignment.")
browser_source.write_text(browser, encoding="utf-8")

gradle_file = root / "app/build.gradle.kts"
if not gradle_file.is_file():
    raise SystemExit(f"Android build file not found: {gradle_file}")

gradle = gradle_file.read_text(encoding="utf-8")
gradle = replace_exact(
    gradle,
    "compileSdk = 36",
    """compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }""",
)
gradle = replace_exact(
    gradle,
    '        versionCode = 1\n        versionName = "1.0.0"',
    '        versionCode = 2\n        versionName = "1.0.1"\n        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"',
)
gradle = replace_exact(
    gradle,
    '    debugImplementation("androidx.compose.ui:ui-tooling")',
    """    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")""",
)
if "compileSdk = 36" in gradle:
    raise SystemExit("Old compileSdk setting remains.")
gradle_file.write_text(gradle, encoding="utf-8")

profile_test_file = (
    root / "app/src/androidTest/java/com/mila/browse/WebViewProfileIsolationTest.kt"
)
profile_test = """package com.mila.browse

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class WebViewProfileIsolationTest {
    @Test
    fun cookiesAreIsolatedBetweenDefaultAndNamedProfiles() {
        assertTrue(
            "The emulator WebView must support isolated profiles.",
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE),
        )

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val names = listOf(
            "mila_test_${UUID.randomUUID().toString().replace("-", "")}",
            "mila_test_${UUID.randomUUID().toString().replace("-", "")}",
        )
        val cookieName = "mila_${UUID.randomUUID().toString().replace("-", "")}"
        val url = "https://profiles.example/"
        val values = listOf("default", "first", "second")
        val webViews = mutableListOf<WebView>()
        val cookieManagers = mutableListOf<CookieManager>()
        val cookiesReady = CountDownLatch(values.size)
        var cookiesByProfile = emptyList<String>()

        try {
            instrumentation.runOnMainSync {
                webViews += WebView(context)
                names.forEach { name ->
                    ProfileStore.getInstance().getOrCreateProfile(name)
                    webViews += WebView(context).also { WebViewCompat.setProfile(it, name) }
                }
                webViews.forEach { webView ->
                    cookieManagers += WebViewCompat.getProfile(webView).getCookieManager()
                }
                cookieManagers.forEachIndexed { index, manager ->
                    manager.setAcceptCookie(true)
                    manager.setCookie(url, "$cookieName=${values[index]}") {
                        cookiesReady.countDown()
                    }
                }
            }

            assertTrue(
                "Timed out waiting for profile cookies to persist.",
                cookiesReady.await(10, TimeUnit.SECONDS),
            )

            instrumentation.runOnMainSync {
                cookieManagers.forEach(CookieManager::flush)
                cookiesByProfile = cookieManagers.map { it.getCookie(url).orEmpty() }
            }

            cookiesByProfile.forEachIndexed { index, cookies ->
                assertEquals(
                    "Profile ${values[index]} must only see its own cookie.",
                    "$cookieName=${values[index]}",
                    cookies.split(";").map(String::trim).singleOrNull { it.startsWith("$cookieName=") },
                )
            }
        } finally {
            instrumentation.runOnMainSync {
                webViews.forEach(WebView::destroy)
            }
        }
    }
}
"""
if profile_test_file.exists():
    if profile_test_file.read_text(encoding="utf-8") != profile_test:
        raise SystemExit(f"Refusing unexpected profile test source: {profile_test_file}")
else:
    profile_test_file.parent.mkdir(parents=True, exist_ok=True)
    profile_test_file.write_text(profile_test, encoding="utf-8")

navigation_test_file = (
    root / "app/src/androidTest/java/com/mila/browse/BrowserNavigationTest.kt"
)
navigation_test = """package com.mila.browse

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<BrowserActivity>()

    @Test
    fun submittingHttpsAddressLoadsPageInWebView() {
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput("https://example.com")
        composeRule.onNode(hasSetTextAction()).assertTextEquals("https://example.com")
        composeRule.onNode(hasSetTextAction()).performImeAction()
        composeRule.onNodeWithContentDescription("Go").performClick()

        composeRule.waitUntil(timeoutMillis = 30_000) {
            var loaded = false
            composeRule.runOnIdle {
                val webView = findWebView(composeRule.activity.window.decorView)
                loaded = webView?.url == "https://example.com/" &&
                    webView.title == "Example Domain"
            }
            loaded
        }

        var finalUrl: String? = null
        var finalTitle: String? = null
        composeRule.runOnIdle {
            val webView = findWebView(composeRule.activity.window.decorView)
            finalUrl = webView?.url
            finalTitle = webView?.title
        }
        assertEquals("https://example.com/", finalUrl)
        assertEquals("Example Domain", finalTitle)
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findWebView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
"""
if navigation_test_file.exists():
    if navigation_test_file.read_text(encoding="utf-8") != navigation_test:
        raise SystemExit(f"Refusing unexpected navigation test source: {navigation_test_file}")
else:
    navigation_test_file.parent.mkdir(parents=True, exist_ok=True)
    navigation_test_file.write_text(navigation_test, encoding="utf-8")

print("Mila Browse API, multi-profile, and compile SDK fixes applied.")
