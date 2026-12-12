#!/usr/bin/env bash
# Round-trip test for the encrypted rotated-key release backup.
set -euo pipefail

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
old_store_pass="$(openssl rand -hex 24)"
old_key_pass="$(openssl rand -hex 24)"
new_store_pass="$(openssl rand -hex 24)"
new_key_pass="$(openssl rand -hex 24)"
alias="mila-browse-v2"
old_keystore="$tmp/original-v1.jks"
new_keystore="$tmp/mila-browse-release-v2.jks"
backup_dir="$tmp/backup"
backup_tar="$tmp/backup.tar.gz"
backup_enc="$tmp/backup.tar.gz.enc"
backup_hmac="$tmp/backup.tar.gz.enc.hmac"
restored="$tmp/restored"

mkdir -m 700 "$backup_dir" "$restored"

printf '%s\n%s\n%s\n%s\n' "$old_store_pass" "$old_store_pass" "$old_key_pass" "$old_key_pass" |
  keytool -genkeypair -noprompt -keystore "$old_keystore" -storetype JKS \
    -alias mila-browse-v1-test -keyalg RSA -keysize 2048 -validity 2 \
    -dname "CN=Mila Browse v1 Test, O=Mila Browse, C=NG" >/dev/null 2>&1

printf '%s\n%s\n%s\n%s\n' "$new_store_pass" "$new_store_pass" "$new_key_pass" "$new_key_pass" |
  keytool -genkeypair -noprompt -keystore "$new_keystore" -storetype JKS \
    -alias "$alias" -keyalg RSA -keysize 2048 -validity 2 \
    -dname "CN=Mila Browse v2 Test, O=Mila Browse, C=NG" >/dev/null 2>&1

fingerprint="$(
  keytool -list -v -keystore "$new_keystore" -storetype JKS \
    -storepass "$new_store_pass" -alias "$alias" 2>/dev/null |
    awk '/SHA256:/{print $2; exit}' | tr -d ':' | tr '[:upper:]' '[:lower:]'
)"
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]]

cp "$new_keystore" "$backup_dir/mila-browse-release-v2.jks"
{
  printf "STORE_PASSWORD='%s'\n" "$new_store_pass"
  printf "KEY_PASSWORD='%s'\n" "$new_key_pass"
  printf "KEY_ALIAS='%s'\n" "$alias"
  printf "CERT_SHA256='%s'\n" "$fingerprint"
} > "$backup_dir/credentials.env"
chmod 600 "$backup_dir/mila-browse-release-v2.jks" "$backup_dir/credentials.env"

tar -C "$backup_dir" -czf "$backup_tar" \
  mila-browse-release-v2.jks credentials.env
MILA_BACKUP_ENCRYPTION_KEY="$(sha256sum "$old_keystore" | awk '{print $1}')"
MILA_BACKUP_MAC_KEY="$(printf 'mila-browse-v2-backup-hmac:%s' "$MILA_BACKUP_ENCRYPTION_KEY" | sha256sum | awk '{print $1}')"
export MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY
openssl enc -aes-256-cbc -salt -pbkdf2 -iter 600000 \
  -in "$backup_tar" -out "$backup_enc" -pass env:MILA_BACKUP_ENCRYPTION_KEY
python3 - "$backup_enc" "$backup_hmac" <<'PY'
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
unset MILA_BACKUP_ENCRYPTION_KEY MILA_BACKUP_MAC_KEY

bash scripts/restore-release-v2-backup.sh \
  --old-keystore "$old_keystore" \
  --encrypted-backup "$backup_enc" \
  --backup-hmac "$backup_hmac" \
  --output-dir "$restored" >/dev/null

test -s "$restored/mila-browse-release-v2.jks"
test -s "$restored/credentials.env"
test "$(stat -c '%a' "$restored/mila-browse-release-v2.jks")" = "600"
test "$(stat -c '%a' "$restored/credentials.env")" = "600"

# Tampering with the ciphertext must be detected before extraction.
tampered="$tmp/tampered.tar.gz.enc"
tampered_hmac="$tmp/tampered.tar.gz.enc.hmac"
tampered_output="$tmp/tampered-output"
cp "$backup_enc" "$tampered"
cp "$backup_hmac" "$tampered_hmac"
python3 - "$tampered" <<'PY'
import pathlib
import sys

path = pathlib.Path(sys.argv[1])
data = bytearray(path.read_bytes())
data[-1] ^= 0x01
path.write_bytes(data)
PY
mkdir -m 700 "$tampered_output"
if bash scripts/restore-release-v2-backup.sh \
  --old-keystore "$old_keystore" \
  --encrypted-backup "$tampered" \
  --backup-hmac "$tampered_hmac" \
  --output-dir "$tampered_output" >/dev/null 2>&1; then
  echo "Tampered backup unexpectedly passed integrity verification." >&2
  exit 1
fi
test ! -e "$tampered_output/mila-browse-release-v2.jks"

echo "Encrypted signing backup round-trip and tamper tests passed."
