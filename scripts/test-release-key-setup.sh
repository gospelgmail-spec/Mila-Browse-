#!/usr/bin/env bash
# Regression test: ensure the provisioning helper's keytool stdin sequence
# stores a private-key password distinct from the JKS store password.
set -euo pipefail

tmpdir="$(mktemp -d)"
trap 'rm -rf "$tmpdir"' EXIT

store_password="mila-ci-keystore-password"
key_password="mila-ci-private-key-password"

printf '%s\n%s\n%s\n%s\n' \
  "$store_password" "$store_password" "$key_password" "$key_password" |
  keytool -genkeypair -noprompt \
    -keystore "$tmpdir/test.jks" \
    -storetype JKS \
    -alias mila-browse-ci-test \
    -keyalg RSA \
    -keysize 2048 \
    -validity 1 \
    -dname "CN=Mila Browse CI Test, O=Mila Browse, C=NG" \
    >"$tmpdir/keytool-generation.log" 2>&1

# This operation requires the private key, so it detects an incorrect key password.
keytool -certreq \
  -keystore "$tmpdir/test.jks" \
  -storetype JKS \
  -storepass "$store_password" \
  -keypass "$key_password" \
  -alias mila-browse-ci-test \
  -file "$tmpdir/test.csr" \
  >"$tmpdir/cert-request.log" 2>&1

test -s "$tmpdir/test.csr"
fingerprint="$(
  keytool -list -v \
    -keystore "$tmpdir/test.jks" \
    -storetype JKS \
    -storepass "$store_password" \
    -alias mila-browse-ci-test 2>/dev/null |
    awk '/SHA256:/{print $2; exit}' |
    tr -d ':' |
    tr '[:upper:]' '[:lower:]'
)"
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]]

echo "Release-key provisioning regression test passed."
