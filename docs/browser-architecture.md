# Browser architecture

## Source and build

The browser implementation is maintained in reviewable Kotlin sources under
`android-source/app/src/main/java/com/mila/browse`. Instrumentation tests live in
`android-source/app/src/androidTest/java/com/mila/browse`.

The CI build still reconstructs the historical Android project bundle, applies
its Gradle/SDK compatibility setup, then overlays the versioned browser sources
and tests with `scripts/apply_browser_sources.py`. The overlay replaces the old
`BrowserActivity.kt`; the reconstructed placeholder activity is not compiled
alongside the new implementation.

## Runtime ownership

- `BrowserActivity` owns one `BrowserController` for its lifetime and forwards
  activity pause/resume/destroy events.
- `BrowserController` owns the app's tab list, profile list, current route,
  navigation state, preferences, user-script repository, and the sole
  `SharedDownloadCoordinator`.
- Each `BrowserTab` owns one `WebView` and its page state, title, progress,
  error state, and preview bitmap.
- `BrowserWebViewHost` only attaches/detaches the currently selected WebView.
  It does not destroy a WebView when the user changes tab or visits an app
  section. WebViews are destroyed when a tab closes or the activity is
  disposed.
- Compose routes are selected by `BrowserSection`. Browser, Tabs, Profiles,
  Tools, Downloads, Settings, Customizations, Site Information, Find in Page,
  and User Scripts are sections of the same activity and share the same
  Material 3 theme and navigation bar.

## Profiles, tabs, and private sessions

Standard profiles use AndroidX WebKit named profiles when the installed
System WebView advertises `MULTI_PROFILE`. On devices without that feature,
additional profiles and private mode are disabled rather than silently
sharing the default profile's cookies.

A private browsing session receives a random, never-reused WebKit profile name.
Private tabs in that session share the private profile; standard profiles
remain separate. Closing private mode destroys all private WebViews, clears
their history/cache/form data, and requests removal of the profile's cookies
and web storage. The private profile ID is queued in local preferences. On the
next fresh app process, Mila Browse asks `ProfileStore.deleteProfile()` to
delete queued profiles before it loads any of them. Private URLs are never
written to the normal profile's last-visited URL preference.

**Platform limitation:** AndroidX WebKit `ProfileStore.deleteProfile()` rejects
profiles already loaded into memory by `getOrCreateProfile()`/`getProfile()`,
and some deletion may complete asynchronously. For that reason, deletion is
deferred to a fresh process and is not represented as synchronous secure
erasure. If WebView refuses the deletion, the pending ID is retained and
retried on a later fresh process.

## Downloads

There is exactly one app-wide `SharedDownloadCoordinator`, backed by Android's
system `DownloadManager`. Every tab in every profile installs a WebView
`DownloadListener` that enqueues into that same coordinator and shared
`Downloads/Mila Browse` destination. The Downloads route queries the same
system queue; there is no per-profile download manager, list, or storage path.

HTTP(S) downloads inherit the WebView user agent, MIME type, suggested file
name, and current profile cookie header. On Android 8/9, the app requests the
legacy public-storage permission before enqueueing and resumes pending downloads
after it is granted; Android 10 and later use scoped storage without that
permission. Non-HTTP(S) URLs are rejected by this queue; Blob/object-URL
downloads are not yet implemented.

## User scripts and permissions

Scripts are stored locally in one repository shared by browser profiles. Users
can create or edit JavaScript, import a local JavaScript file, save, enable,
disable, and delete scripts. Each script has an explicit allowlist of hostnames.
A rule can be an exact hostname (for example `example.com`) or a subdomain
wildcard (for example `*.example.org`).

Only enabled scripts matching the current HTTP(S) hostname are injected after
the page finishes loading. Detected authentication hosts and sign-in/OAuth
routes are excluded. Scripts execute in the website's JavaScript context and
can change that website's content; users should enable only scripts they trust.
The current implementation runs on normal page-finish navigation and does not
promise userscript-manager compatibility for every SPA route or browser API.

## Popups and authentication

WebView JavaScript windows are only accepted for user-gesture requests and are
represented as regular browser tabs, not as opaque overlays over the parent
page. Google OAuth authorization endpoints are handed to the external browser.
Google does not permit OAuth authorization inside embedded WebViews. The app
does not claim that an OAuth session opened externally will share the cookies
of an isolated in-app WebView profile.

## Rendering and keyboard behavior

WebViews and their host surfaces use an opaque white background. The initial
page is not transparent. Changing tabs reattaches an existing WebView instead
of recreating it; visiting a Compose section detaches but does not destroy it.
The address field remains below the Mila Browse header. Go/IME submission
clears Compose focus and hides the keyboard before navigation.

## Instrumentation coverage

The API 36 emulator suite includes:
- HTTPS address submission and page load/title verification.
- Named-profile cookie isolation (existing instrumentation test).
- Tab identity retention and a shared download coordinator.
- Private-session open/exit and removal of private tabs.
- User-script enablement, host allowlisting, wildcard matching, and
  authentication-route exclusions.
- UI navigation through Tabs, Settings, Customizations, Tools, User Scripts,
  Profiles, profile-color selection, and private-mode exit.

The UI tests save screenshots for tabs, customization, tools, script manager,
private mode, profile color selection, and profiles. CI also captures a fresh
browser-home screenshot and Logcat from the emulator.

A green build does not replace manual browser testing against arbitrary sites.
WebView provider version, third-party authentication behavior, file downloads,
and website-specific JavaScript remain device/provider dependent.
