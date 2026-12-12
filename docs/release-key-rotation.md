# Mila Browse v1.0.1 signing-key rotation

The v1.0.0 APK is signed by the existing release certificate. The v1.0.1 release workflow rotates to a **new** signing certificate while retaining an Android signing lineage from the v1.0.0 certificate. For Android 13 (API 33) and newer, the APK uses the rotated certificate in the v3.1 signature block. For Android 12L (API 32) and older, it retains the original certificate in the v3 block so existing installations can continue to update. Android documents this default rotation behavior in its [apksigner guide](https://developer.android.com/tools/apksigner#rotate-keys).

## Generate the new key and upload its secrets

The easiest route is to run the repository helper on a trusted machine. It requires GitHub CLI (`gh`), `keytool`, and `openssl`. Authenticate first with `gh auth login`, using an account that can manage Actions secrets in this repository.

From a trusted local clone of the repository, run:

```sh
bash scripts/configure-release-v2-secrets.sh
```

The script generates a new 4096-bit RSA JKS keystore locally, creates unique passwords, computes the certificate fingerprint, and uploads the five v2 values directly to GitHub Actions repository secrets using `gh secret set`. After all five uploads succeed, it automatically dispatches the Android workflow on `main` to build, run the emulator tests, sign, verify, and publish v1.0.1. It never commits or uploads the raw keystore to a repository file, issue, pull request, or chat.

The private keystore and a local credential backup are stored with restrictive permissions under:

```
~/.local/share/mila-browse-release/
```

Back up both files to a secure offline vault and do not delete them. The script reuses the same local keystore if it is rerun, so a partial secret upload does not accidentally create a different signing identity.

The script provisions these five secrets:

- `MILA_RELEASE_V2_KEYSTORE_BASE64`: the new keystore, Base64 encoded.
- `MILA_RELEASE_V2_STORE_PASSWORD`: the new keystore password.
- `MILA_RELEASE_V2_KEY_ALIAS`: `mila-browse-v2`.
- `MILA_RELEASE_V2_KEY_PASSWORD`: the new private-key password.
- `MILA_RELEASE_V2_CERT_SHA256`: the new certificate fingerprint, 64 lowercase hex characters without colons.

Keep the existing `MILA_RELEASE_KEYSTORE_BASE64`, `MILA_RELEASE_STORE_PASSWORD`, and `MILA_RELEASE_KEY_ALIAS` secrets: they hold the v1.0.0 signing identity and are required to create the update lineage. The workflow intentionally has no fallback to the old key if any v2 secret is missing.

## Release checks

After all five v2 secrets have been added, the protected release workflow will:

1. Build and test the app on the API 36 emulator.
2. Create an APK signing lineage connecting the existing v1.0.0 key to the new v1.0.1 key.
3. Sign with the rotated key, target rotation from API 33, and verify the v2, v3 and v3.1 signatures plus both certificate identities.
4. Publish `Mila-Browse-v1.0.1.apk` and its SHA-256 file only when all checks succeed.

Do not delete the old signing secrets after rotation. Retain secure offline backups of both keystores.
