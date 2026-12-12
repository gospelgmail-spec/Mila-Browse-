# Mila Browse

The complete native Android project is stored in ordered Base64 bundle parts named `mila-browse-source.zip.b64.00` through `mila-browse-source.zip.b64.11`.

## Build locally

```bash
cat mila-browse-source.zip.b64.* | base64 --decode > mila-browse-source.zip
unzip mila-browse-source.zip -d mila-browse
python3 scripts/apply_compiler_fixes.py mila-browse
python3 scripts/apply_browser_sources.py mila-browse
python3 scripts/install_branding.py mila-browse
cd mila-browse
gradle clean assembleDebug assembleRelease
```

## Included app

- One launcher activity: `BrowserActivity` (no separate main, settings, or profiles activity).
- Custom squirrel-and-globe launcher icon with a four-colour gradient-inspired tail; the build installs it into the Android manifest and resources.
- One browser activity with a shared tab/profile/navigation controller and retained WebView instances.
- Address/search field directly below the Mila Browse header, with explicit focus and keyboard dismissal on navigation.
- Two-column tab overview with page previews, plus consistent Tabs, Profiles, Tools, Downloads, Site Information, Settings, Customizations, and User Scripts routes.
- Private browsing uses a separate, randomly named AndroidX WebKit profile for each private session; closing private mode destroys private tabs and clears their cookies and web storage.
- All profiles and tabs feed one app-wide Android `DownloadManager` queue and one Downloads interface.
- User Scripts supports importing JavaScript, in-app editing, save/enable/disable/delete, exact or wildcard host allowlists, and exclusions for detected authentication routes.
- 20 wallpaper gradient palettes and 20 Material 3 seed palettes; profile colors are selectable and persisted.
- AndroidX WebKit profiles are used only when the installed System WebView supports `MULTI_PROFILE`. Extra profiles and private mode are disabled rather than silently sharing storage when that feature is unavailable.
- Release minification and resource shrinking.

See [the browser architecture notes](docs/browser-architecture.md) for lifecycle, download, script permission, OAuth, and private-profile limitations.

## Build verification

The GitHub Actions workflow reconstructs the historical project bundle, applies the compatibility setup, overlays the versioned browser source and tests, installs the squirrel launcher icon, and runs clean Debug and Release builds with JDK 17, Gradle 9.6.0, and Android SDK 37.2. It checks the unsigned release APK size and runs API 36 emulator instrumentation for HTTPS navigation, profile isolation, tab retention, private-session exit, user-script permissions, and browser UI routes. The emulator job uploads test reports, screenshots of key browser screens, and Logcat for visual/runtime review.

Google OAuth authorization is not guaranteed inside an embedded WebView because Google's OAuth policy disallows embedded user-agents. External browser or Custom Tabs sign-in is the compliant option, but does not share this app's isolated WebView cookies.

## Signing and publishing v1.0.1

The release workflow uses the existing v1.0.0 signing identity and generates one new 4096-bit RSA JKS signing identity during the protected v1.0.1 release job. It builds a signing lineage from the original certificate to the new certificate, signs for Android 13 and newer with the rotated key, retains the original signer for older Android versions, and verifies the v2, v3, and v3.1 signature schemes plus both certificate identities.

The five additional v2 Actions secrets are not required. The new keystore and its generated credentials are packaged together and encrypted with AES-256-CBC using PBKDF2 (600,000 iterations). An HMAC-SHA-256 sidecar authenticates the ciphertext before decryption. The encryption key is derived from the SHA-256 digest of the original v1.0.0 private keystore file. Only the encrypted backup is attached to the public GitHub Release; the plaintext keystore and credentials are removed from the Actions runner after signing. The workflow reuses that exact encrypted backup if the release job is retried, and refuses to generate a different v2 signing identity after v1.0.1 exists.

### Restore and keep the rotated signing key

Download these files and keep them in a private location:
- The original v1.0.0 keystore used to sign the first release.
- The encrypted `Mila-Browse-v1.0.1-signing-backup.tar.gz.enc` asset and its `.hmac` integrity tag from the v1.0.1 release.

On a trusted machine with OpenSSL, Bash, and Java `keytool`, restore the rotated key:

```sh
bash scripts/restore-release-v2-backup.sh \
  --old-keystore /secure/path/mila-browse-v1.jks \
  --encrypted-backup /secure/path/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc \
  --backup-hmac /secure/path/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac \
  --output-dir ~/.local/share/mila-browse-release-v2
```

The helper decrypts and validates the JKS file and its credential backup. It never prints the passwords. Keep both restored files private, back them up offline, and never commit them or upload the plaintext keystore to GitHub.

A main-branch commit whose message starts with `release: publish v1.0.1` starts the protected release job after the Android build and emulator tests pass.
