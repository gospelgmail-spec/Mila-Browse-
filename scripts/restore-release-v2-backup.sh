#!/usr/bin/env bash
# Restore the encrypted v1.0.1 signing-key backup.
# The backup encryption key is derived from the original v1.0.0 keystore bytes.
set -euo pipefail
umask 077

usage() {
  echo "Usage: $0 --old-keystore PATH --encrypted-backup PATH --backup-hmac PATH --output-dir PATH" >&2
}

OLD_KEYSTORE=""
ENCRYPTED_BACKUP=""
BACKUP_HMAC=""
OUTPUT_DIR=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --old-keystore) OLD_KEYSTORE="${2:-}"; shift 2 ;;
    --encrypted-backup) ENCRYPTED_BACKUP="${2:-}"; shift 2 ;;
    --backup-hmac) BACKUP_HMAC="${2:-}"; shift 2 ;;
    --output-dir) OUTPUT_DIR="${2:-}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; usage; exit 2 ;;
  esac
done

if [[ -z "$OLD_KEYSTORE" || -z "$ENCRYPTED_BACKUP" || -z "$BACKUP_HMAC" || -z "$OUTPUT_DIR" ]]; then
  usage
  exit 2
fi

for tool in openssl tar sha256sum keytool realpath awk tr python3; do
  command -v "$tool" >/dev/null 2>&1 || { echo "Required command not found: $tool" >&2; exit 127; }
done

OLD_KEYSTORE="$(realpath -e "$OLD_KEYSTORE")"
ENCRYPTED_BACKUP="$(realpath -e "$ENCRYPTED_BACKUP")"
BACKUP_HMAC="$(realpath -e "$BACKUP_HMAC")"
test -s "$OLD_KEYSTORE"
test -s "$ENCRYPTED_BACKUP"
test -s "$BACKUP_HMAC"

mkdir -p "$OUTPUT_DIR"
OUTPUT_DIR="$(realpath -e "$OUTPUT_DIR")"
chmod 700 "$OUTPUT_DIR"
if [[ -e "$OUTPUT_DIR/mila-browse-release-v2.jks" || -e "$OUTPUT_DIR/credentials.env" ]]; then
  echo "Refusing to overwrite existing signing-key files in $OUTPUT_DIR." >&2
  exit 1
fi

TEMP_TAR="$(mktemp)"
trap 'rm -f "$TEMP_TAR"' EXIT

MILA_BACKUP_ENCRYPTION_KEY="$(sha256sum "$OLD_KEYSTORE" | awk '{print $1}')"
MILA_BACKUP_MAC_KEY="$(printf 'mila-browse-v2-backup-hmac:%s' "$MILA_BACKUP_ENCRYPTION_KEY" | sha256sum | awk '{print $1}')"
export MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY
python3 - "$ENCRYPTED_BACKUP" "$BACKUP_HMAC" <<'PY'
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
  -in "$ENCRYPTED_BACKUP" -out "$TEMP_TAR" \
  -pass env:MILA_BACKUP_ENCRYPTION_KEY
unset MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY

mapfile -t members < <(tar -tzf "$TEMP_TAR")
if [[ "${#members[@]}" -ne 2 ]] ||
   [[ "${members[0]}" != "mila-browse-release-v2.jks" ]] ||
   [[ "${members[1]}" != "credentials.env" ]]; then
  echo "The encrypted backup archive has an unexpected file layout." >&2
  exit 1
fi

tar -xzf "$TEMP_TAR" -C "$OUTPUT_DIR"
chmod 600 "$OUTPUT_DIR/mila-browse-release-v2.jks" "$OUTPUT_DIR/credentials.env"

# This generated file contains only the private keystore's generated passwords,
# alias, and public certificate fingerprint. Keep it private.
# shellcheck disable=SC1090
source "$OUTPUT_DIR/credentials.env"
if [[ -z "${STORE_PASSWORD:-}" || -z "${KEY_PASSWORD:-}" ||
      -z "${KEY_ALIAS:-}" || -z "${CERT_SHA256:-}" ]]; then
  echo "The restored credential file is incomplete." >&2
  exit 1
fi
if [[ ! "$CERT_SHA256" =~ ^[0-9a-f]{64}$ ]]; then
  echo "The restored certificate fingerprint is invalid." >&2
  exit 1
fi

keytool -list -keystore "$OUTPUT_DIR/mila-browse-release-v2.jks" \
  -storetype JKS -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" >/dev/null 2>&1
validation_csr="$OUTPUT_DIR/.validation.csr"
if ! printf '%s\n%s\n' "$STORE_PASSWORD" "$KEY_PASSWORD" |
  keytool -certreq -keystore "$OUTPUT_DIR/mila-browse-release-v2.jks" \
    -storetype JKS -alias "$KEY_ALIAS" -file "$validation_csr" >/dev/null 2>&1; then
  rm -f "$validation_csr"
  echo "The restored private-key password did not validate." >&2
  exit 1
fi
rm -f "$validation_csr"

actual_fingerprint="$(
  keytool -list -v -keystore "$OUTPUT_DIR/mila-browse-release-v2.jks" \
    -storetype JKS -storepass "$STORE_PASSWORD" -alias "$KEY_ALIAS" 2>/dev/null |
    awk '/SHA256:/{print $2; exit}' | tr -d ':' | tr '[:upper:]' '[:lower:]'
)"
if [[ "$actual_fingerprint" != "$CERT_SHA256" ]]; then
  echo "The restored certificate fingerprint does not match the credential backup." >&2
  exit 1
fi

unset STORE_PASSWORD KEY_PASSWORD CERT_SHA256 KEY_ALIAS actual_fingerprint
echo "Signing-key backup restored and validated in: $OUTPUT_DIR"
echo "Keep the keystore and credentials.env private and backed up offline."
