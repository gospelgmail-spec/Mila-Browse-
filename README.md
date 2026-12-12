# Mila Browse

The complete native Android project is stored in ordered Base64 bundle parts named `mila-browse-source.zip.b64.00` through `mila-browse-source.zip.b64.11`.

## Build locally

```bash
cat mila-browse-source.zip.b64.* | base64 --decode > mila-browse-source.zip
unzip mila-browse-source.zip -d mila-browse
python3 scripts/apply_compiler_fixes.py mila-browse
python3 scripts/install_branding.py mila-browse
cd mila-browse
gradle clean assembleDebug assembleRelease
```

## Included app

- One launcher activity: `BrowserActivity` (no separate main, settings, or profiles activity).
- Custom squirrel-and-globe launcher icon with a four-colour gradient-inspired tail; the build installs it into the Android manifest and resources.
- Minimal header/logo/name, search field, and browser surface.
- Settings and profiles open inside the browser activity.
- 20 wallpaper gradient palettes and 20 Material 3 seed palettes.
- AndroidX WebKit multi-profiles isolate profile cookies and web storage. Extra profiles are disabled if the installed System WebView lacks `MULTI_PROFILE`; shared storage is never presented as isolated.
- Release minification and resource shrinking.

## Build verification

The GitHub Actions workflow reconstructs the archive, applies the verified source fixes, installs the squirrel launcher icon, and runs clean Debug and Release builds with JDK 17, Gradle 9.6.0, and Android SDK 37.2. It checks that the unsigned release APK is between 1 and 15 MiB, runs Android emulator instrumentation tests for browser navigation and profile cookie isolation, and uploads the signed-release-independent debug and unsigned release build artifacts together with instrumentation test reports.

Google OAuth authorization is not guaranteed inside an embedded WebView because Google's OAuth policy disallows embedded user-agents. External browser or Custom Tabs sign-in is the compliant option, but does not share this app's isolated WebView cookies.

## Signing and publishing v1.0.1

The protected v1.0.1 release job requires the original v1.0.0 signing identity and all five v2 Actions secrets. It creates a signing lineage from the original certificate, signs the APK with the rotated certificate for Android 13 and newer, and verifies the v2, v3, and v3.1 APK signature schemes plus both certificate fingerprints before publishing. Missing or inconsistent signing material stops the job before a release is created.

Provision the rotated key on a trusted machine with GitHub CLI, `keytool`, and `openssl`:

```sh
bash scripts/configure-release-v2-secrets.sh
```

The helper keeps the private keystore and credential backup locally, uploads only the required encrypted Actions secret values through GitHub CLI, and dispatches the release workflow. Back up both local files in a secure offline vault. Never commit or share the keystore or passwords.

A main-branch commit whose message starts with `release: publish v1.0.1` also invokes the protected release job after the build and emulator tests pass.
