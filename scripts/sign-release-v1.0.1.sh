#!/usr/bin/env bash
# Protected GitHub Actions signing and publication preparation for Mila Browse v1.0.1.
set -euo pipefail
test -n "$MILA_OLD_RELEASE_KEYSTORE_BASE64"
test -n "$MILA_OLD_RELEASE_STORE_PASSWORD"
test -n "$MILA_OLD_RELEASE_KEY_ALIAS"

old_keystore="$RUNNER_TEMP/mila-browse-release-v1.keystore"
new_keystore="$RUNNER_TEMP/mila-browse-release-v2.jks"
lineage="$RUNNER_TEMP/mila-browse-signing-lineage.bin"
backup_dir="$RUNNER_TEMP/mila-browse-v2-backup"
backup_plain="$RUNNER_TEMP/mila-browse-v2-backup.tar.gz"
backup_asset="dist/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc"
backup_hmac_asset="dist/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac"
unsigned_apk="dist/release/app-release-unsigned.apk"
aligned_apk="$RUNNER_TEMP/mila-browse-aligned.apk"
signed_apk="dist/Mila-Browse-v1.0.1.apk"
validation_csr="$RUNNER_TEMP/mila-browse-v2-validation.csr"

cleanup() {
  rm -f "$old_keystore" "$new_keystore" "$lineage" "$aligned_apk" \
    "$backup_plain" "$validation_csr"
  rm -rf "$backup_dir"
}
trap cleanup EXIT

mkdir -p "$backup_dir"
chmod 700 "$backup_dir"
printf '%s' "$MILA_OLD_RELEASE_KEYSTORE_BASE64" | base64 --decode > "$old_keystore"
chmod 600 "$old_keystore"
test -s "$unsigned_apk"
keytool -list -keystore "$old_keystore" -storepass "$MILA_OLD_RELEASE_STORE_PASSWORD" \
  -alias "$MILA_OLD_RELEASE_KEY_ALIAS" >/dev/null

# The v2 signing identity is generated once. For retries after a
# successful publication, restore that exact key from its encrypted
# release asset; never silently create a different update identity.
if gh release view v1.0.1 >/dev/null 2>&1; then
  echo "Restoring the existing v1.0.1 signing identity from its encrypted backup asset."
  gh release download v1.0.1 \
    --pattern "Mila-Browse-v1.0.1-signing-backup.tar.gz.enc" \
    --pattern "Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac" \
    --dir "$RUNNER_TEMP"
  downloaded_backup="$RUNNER_TEMP/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc"
  downloaded_hmac="$RUNNER_TEMP/Mila-Browse-v1.0.1-signing-backup.tar.gz.enc.hmac"
  test -s "$downloaded_backup"
  test -s "$downloaded_hmac"
  MILA_BACKUP_ENCRYPTION_KEY="$(sha256sum "$old_keystore" | awk '{print $1}')"
  MILA_BACKUP_MAC_KEY="$(printf 'mila-browse-v2-backup-hmac:%s' "$MILA_BACKUP_ENCRYPTION_KEY" | sha256sum | awk '{print $1}')"
  export MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY
  python3 - "$downloaded_backup" "$downloaded_hmac" <<'PY'
import hashlib
import hmac
import os
import pathlib
import sys

ciphertext = pathlib.Path(sys.argv[1]).read_bytes()
expected = pathlib.Path(sys.argv[2]).read_text(encoding="ascii").strip()
key = os.environ["MILA_BACKUP_MAC_KEY"].encode("ascii")
actual = hmac.new(key, ciphertext, hashlib.sha256).hexdigest()
if not hmac.compare_digest(actual, expected):
    raise SystemExit("Encrypted signing backup integrity verification failed.")
PY
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 \
    -in "$downloaded_backup" -out "$backup_plain" \
    -pass env:MILA_BACKUP_ENCRYPTION_KEY
  unset MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY
  mapfile -t backup_members < <(tar -tzf "$backup_plain")
  if [[ "${#backup_members[@]}" -ne 2 ]] ||
     [[ "${backup_members[0]}" != "mila-browse-release-v2.jks" ]] ||
     [[ "${backup_members[1]}" != "credentials.env" ]]; then
    echo "The stored signing backup has an unexpected file layout." >&2
    exit 1
  fi
  tar -xzf "$backup_plain" -C "$backup_dir"
  cp "$downloaded_backup" "$backup_asset"
  cp "$downloaded_hmac" "$backup_hmac_asset"
else
  echo "Generating the new v2 signing identity on this protected release runner."
  NEW_STORE_PASSWORD="$(openssl rand -hex 32)"
  NEW_KEY_PASSWORD="$(openssl rand -hex 32)"
  NEW_KEY_ALIAS="mila-browse-v2"

  printf '%s\n%s\n%s\n%s\n' \
    "$NEW_STORE_PASSWORD" "$NEW_STORE_PASSWORD" \
    "$NEW_KEY_PASSWORD" "$NEW_KEY_PASSWORD" |
    keytool -genkeypair -noprompt \
      -keystore "$backup_dir/mila-browse-release-v2.jks" \
      -storetype JKS \
      -alias "$NEW_KEY_ALIAS" \
      -keyalg RSA -keysize 4096 -validity 10000 \
      -dname "CN=Mila Browse Release v2, O=Mila Browse, C=NG"

  chmod 600 "$backup_dir/mila-browse-release-v2.jks"
  NEW_CERT_SHA256="$(
    keytool -list -v -keystore "$backup_dir/mila-browse-release-v2.jks" \
      -storetype JKS -storepass "$NEW_STORE_PASSWORD" -alias "$NEW_KEY_ALIAS" 2>/dev/null |
      awk '/SHA256:/{print $2; exit}' | tr -d ':' | tr '[:upper:]' '[:lower:]'
  )"
  if [[ ! "$NEW_CERT_SHA256" =~ ^[0-9a-f]{64}$ ]]; then
    echo "Could not read a valid v2 certificate fingerprint." >&2
    exit 1
  fi

  {
    printf "STORE_PASSWORD='%s'\n" "$NEW_STORE_PASSWORD"
    printf "KEY_PASSWORD='%s'\n" "$NEW_KEY_PASSWORD"
    printf "KEY_ALIAS='%s'\n" "$NEW_KEY_ALIAS"
    printf "CERT_SHA256='%s'\n" "$NEW_CERT_SHA256"
  } > "$backup_dir/credentials.env"
  chmod 600 "$backup_dir/credentials.env"

  # Encrypt the backup with a key derived from the original private
  # v1 keystore bytes. Only ciphertext is uploaded to the public release.
  tar -C "$backup_dir" -czf "$backup_plain" \
    mila-browse-release-v2.jks credentials.env
  MILA_BACKUP_ENCRYPTION_KEY="$(sha256sum "$old_keystore" | awk '{print $1}')"
  export MILA_BACKUP_ENCRYPTION_KEY
  openssl enc -aes-256-cbc -salt -pbkdf2 -iter 600000 \
    -in "$backup_plain" -out "$backup_asset" \
    -pass env:MILA_BACKUP_ENCRYPTION_KEY
  MILA_BACKUP_MAC_KEY="$(printf 'mila-browse-v2-backup-hmac:%s' "$MILA_BACKUP_ENCRYPTION_KEY" | sha256sum | awk '{print $1}')"
  export MILA_BACKUP_MAC_KEY
  python3 - "$backup_asset" "$backup_hmac_asset" <<'PY'
import hashlib
import hmac
import os
import pathlib
import sys

ciphertext = pathlib.Path(sys.argv[1]).read_bytes()
key = os.environ["MILA_BACKUP_MAC_KEY"].encode("ascii")
tag = hmac.new(key, ciphertext, hashlib.sha256).hexdigest()
pathlib.Path(sys.argv[2]).write_text(tag + "\n", encoding="ascii")
PY
  unset MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY NEW_STORE_PASSWORD NEW_KEY_PASSWORD NEW_KEY_ALIAS NEW_CERT_SHA256
fi

# Load and validate the new signer without emitting any credential values.
# shellcheck disable=SC1090
source "$backup_dir/credentials.env"
if [[ -z "${STORE_PASSWORD:-}" || -z "${KEY_PASSWORD:-}" ||
      -z "${KEY_ALIAS:-}" || -z "${CERT_SHA256:-}" ]]; then
  echo "The v2 signing backup is incomplete." >&2
  exit 1
fi
if [[ "$KEY_ALIAS" != "mila-browse-v2" || ! "$CERT_SHA256" =~ ^[0-9a-f]{64}$ ]]; then
  echo "The v2 alias or certificate fingerprint is invalid." >&2
  exit 1
fi
cp "$backup_dir/mila-browse-release-v2.jks" "$new_keystore"
chmod 600 "$new_keystore"
keytool -list -keystore "$new_keystore" -storetype JKS \
  -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" >/dev/null
if ! printf '%s\n%s\n' "$STORE_PASSWORD" "$KEY_PASSWORD" |
  keytool -certreq -keystore "$new_keystore" -storetype JKS \
    -alias "$KEY_ALIAS" -file "$validation_csr" >/dev/null 2>&1; then
  echo "The v2 private key could not be unlocked with its saved password." >&2
  exit 1
fi

actual_fingerprint="$(
  keytool -list -v -keystore "$new_keystore" -storetype JKS \
    -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" 2>/dev/null |
    awk '/SHA256:/{print $2; exit}' | tr -d ':' | tr '[:upper:]' '[:lower:]'
)"
if [[ "$actual_fingerprint" != "$CERT_SHA256" ]]; then
  echo "The v2 certificate does not match its signing backup." >&2
  exit 1
fi

export MILA_RELEASE_V2_STORE_PASSWORD="$STORE_PASSWORD"
export MILA_RELEASE_V2_KEY_PASSWORD="$KEY_PASSWORD"
export MILA_RELEASE_V2_KEY_ALIAS="$KEY_ALIAS"
export MILA_RELEASE_V2_CERT_SHA256="$CERT_SHA256"
unset STORE_PASSWORD KEY_PASSWORD KEY_ALIAS CERT_SHA256 actual_fingerprint

"$ANDROID_HOME/build-tools/37.0.0/zipalign" -p -f 4 "$unsigned_apk" "$aligned_apk"

# Link the original v1.0.0 signer to the generated v2 signer.
"$ANDROID_HOME/build-tools/37.0.0/apksigner" rotate \
  --out "$lineage" \
  --old-signer \
  --ks "$old_keystore" \
  --ks-key-alias "$MILA_OLD_RELEASE_KEY_ALIAS" \
  --ks-pass env:MILA_OLD_RELEASE_STORE_PASSWORD \
  --key-pass env:MILA_OLD_RELEASE_STORE_PASSWORD \
  --new-signer \
  --ks "$new_keystore" \
  --ks-key-alias "$MILA_RELEASE_V2_KEY_ALIAS" \
  --ks-pass env:MILA_RELEASE_V2_STORE_PASSWORD \
  --key-pass env:MILA_RELEASE_V2_KEY_PASSWORD

"$ANDROID_HOME/build-tools/37.0.0/apksigner" sign \
  --ks "$old_keystore" \
  --ks-key-alias "$MILA_OLD_RELEASE_KEY_ALIAS" \
  --ks-pass env:MILA_OLD_RELEASE_STORE_PASSWORD \
  --key-pass env:MILA_OLD_RELEASE_STORE_PASSWORD \
  --next-signer \
  --ks "$new_keystore" \
  --ks-key-alias "$MILA_RELEASE_V2_KEY_ALIAS" \
  --ks-pass env:MILA_RELEASE_V2_STORE_PASSWORD \
  --key-pass env:MILA_RELEASE_V2_KEY_PASSWORD \
  --lineage "$lineage" \
  --rotation-min-sdk-version 33 \
  --out "$signed_apk" "$aligned_apk"

"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs "$signed_apk" |
  tee "$RUNNER_TEMP/apksigner-verification.txt"
grep -Eiq 'Verified using v2 scheme .*: true' "$RUNNER_TEMP/apksigner-verification.txt"
grep -Eiq 'Verified using v3 scheme .*: true' "$RUNNER_TEMP/apksigner-verification.txt"
grep -Eiq 'Verified using v3.1 scheme .*: true' "$RUNNER_TEMP/apksigner-verification.txt"
grep -Eiq "certificate SHA-256 digest: $MILA_RELEASE_V2_CERT_SHA256" \
  "$RUNNER_TEMP/apksigner-verification.txt"

"$ANDROID_HOME/build-tools/37.0.0/apksigner" lineage --in "$lineage" --print-certs |
  tee "$RUNNER_TEMP/apksigner-lineage-verification.txt"
grep -Eiq "certificate SHA-256 digest: 6852cccbfe52eaaf78b96b7e171bd0e1d675853dae829ee67fb3c11218d38ef8" \
  "$RUNNER_TEMP/apksigner-lineage-verification.txt"
grep -Eiq "certificate SHA-256 digest: $MILA_RELEASE_V2_CERT_SHA256" \
  "$RUNNER_TEMP/apksigner-lineage-verification.txt"

sha256sum "$signed_apk" > "$signed_apk.sha256"
test -s "$backup_asset"
test -s "$backup_hmac_asset"
# Remove plaintext signing material before the job ends; encrypted
# backup is the only retained copy generated by this workflow.
rm -f "$new_keystore" "$lineage" "$aligned_apk" "$validation_csr"
rm -rf "$backup_dir"
unset MILA_RELEASE_V2_STORE_PASSWORD MILA_RELEASE_V2_KEY_PASSWORD \
  MILA_RELEASE_V2_KEY_ALIAS MILA_RELEASE_V2_CERT_SHA256
