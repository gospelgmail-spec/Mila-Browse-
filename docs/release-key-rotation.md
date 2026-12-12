# Mila Browse v1.0.1 signing-key rotation

The v1.0.0 APK is signed by the existing release certificate. The v1.0.1 release workflow creates one new 4096-bit RSA JKS signing identity and retains an Android signing lineage from the v1.0.0 certificate. For Android 13 (API 33) and newer, the APK uses the rotated certificate in the v3.1 signature block. For Android 12L (API 32) and older, it retains the original certificate in the v3 block so existing installations can continue to update. See Android's [apksigner guide](https://developer.android.com/tools/apksigner#rotate-keys).

## How the release job handles the new key

No additional v2 Actions secrets are required. The protected release job:

1. Reads the original v1.0.0 keystore from the existing three repository Actions secrets.
2. Generates a new 4096-bit RSA JKS key on the protected GitHub Actions runner.
3. Creates a signing lineage from the original certificate to the new certificate.
4. Signs the APK with the rotated key and verifies the APK v2, v3, and v3.1 schemes plus both certificate fingerprints.
5. Creates an encrypted backup containing the new keystore and its generated credentials.

The backup uses AES-256-CBC with PBKDF2 (600,000 iterations). An HMAC-SHA-256 sidecar authenticates the ciphertext before decryption. Its encryption key is derived from the SHA-256 digest of the original v1.0.0 private keystore file. The release uploads only the encrypted backup asset, never the plaintext key or passwords. The temporary plaintext signing material is removed from the Actions runner. If the workflow is retried after publication, it restores the exact same signing key from the encrypted asset rather than generating a different key.

The original v1.0.0 keystore must remain private and must be retained: it is needed both for signing lineage and to decrypt the new key backup.

## Restore the rotated key

From the v1.0.1 GitHub Release, download:
- `Mila-Browse-v1.0.1-signing-backup.tar.gz.enc`
- `Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac`

Keep a private copy of the original v1.0.0 JKS keystore. On a trusted machine with Bash, OpenSSL, and Java `keytool`, restore the v2 keystore and credentials:

```sh
bash scripts/restore-release-v2-backup.sh \
  --old-keystore /secure/path/mila-browse-v1.jks \
  --encrypted-backup /secure/path/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc \
  --backup-hmac /secure/path/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac \
  --output-dir ~/.local/share/mila-browse-release-v2
```

The helper validates the restored keystore, private-key password, and certificate fingerprint without printing any credential values. Keep `mila-browse-release-v2.jks` and `credentials.env` private and backed up offline. Never commit the plaintext files or upload them to the repository.

## Release checks

The workflow publishes `Mila-Browse-v1.0.1.apk`, its SHA-256 file, and the encrypted signing backup only after the Android API 36 emulator tests, APK size check, APK signature checks, and signing-lineage checks all pass.
