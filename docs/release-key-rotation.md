# Mila Browse v1.0.1 signing-key rotation

The v1.0.0 APK is signed by the existing release certificate. The v1.0.1 release workflow rotates to a **new** signing certificate while retaining an Android signing lineage from the v1.0.0 certificate. For Android 13 (API 33) and newer, the APK uses the rotated certificate in the v3.1 signature block. For Android 12L (API 32) and older, it retains the original certificate in the v3 block so existing installations can continue to update. Android documents this default rotation behavior in its [apksigner guide](https://developer.android.com/tools/apksigner#rotate-keys).

## Create the new key locally

Run this on a trusted machine. Do not commit the keystore, paste it into an issue or pull request, or send it in chat.

```sh
keytool -genkeypair -v \
  -keystore mila-browse-release-v2.jks \
  -alias mila-browse-v2 \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

Choose strong, unique passwords. Record the keystore password and key password separately in your password manager.

Get the SHA-256 certificate fingerprint:

```sh
keytool -list -v \
  -keystore mila-browse-release-v2.jks \
  -alias mila-browse-v2
```

Copy the SHA-256 fingerprint, remove the colons, and use lowercase hexadecimal (64 characters).

## Store the new key in GitHub Actions

In the repository, open **Settings → Secrets and variables → Actions → New repository secret** and add these five secrets:

- `MILA_RELEASE_V2_KEYSTORE_BASE64`: the keystore file encoded as one Base64 line.
- `MILA_RELEASE_V2_STORE_PASSWORD`: the new keystore password.
- `MILA_RELEASE_V2_KEY_ALIAS`: `mila-browse-v2` (or the alias you chose).
- `MILA_RELEASE_V2_KEY_PASSWORD`: the new key password.
- `MILA_RELEASE_V2_CERT_SHA256`: the new certificate fingerprint, 64 hex characters with no colons.

On Linux, produce the one-line Base64 value with:

```sh
base64 -w0 mila-browse-release-v2.jks
```

Keep the existing `MILA_RELEASE_KEYSTORE_BASE64`, `MILA_RELEASE_STORE_PASSWORD`, and `MILA_RELEASE_KEY_ALIAS` secrets: they hold the v1.0.0 signing identity and are required to create the update lineage. The workflow intentionally has no fallback to the old key if any v2 secret is missing.

## Release checks

After all five v2 secrets have been added, the protected release workflow will:

1. Build and test the app on the API 36 emulator.
2. Create an APK signing lineage connecting the existing v1.0.0 key to the new v1.0.1 key.
3. Sign with the rotated key, target rotation from API 33, and verify the v2, v3 and v3.1 signatures plus both certificate identities.
4. Publish `Mila-Browse-v1.0.1.apk` and its SHA-256 file only when all checks succeed.

Do not delete the old signing secrets after rotation. Retain secure offline backups of both keystores.
