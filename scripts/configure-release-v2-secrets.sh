#!/usr/bin/env bash
# Generate Mila Browse v1.0.1 signing credentials locally and store them as
# GitHub Actions repository secrets. The private keystore never enters Git.
set -euo pipefail
set +x
umask 077

readonly REPO="gospelgmail-spec/Mila-Browse-"
readonly KEY_ALIAS="mila-browse-v2"
readonly STATE_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/mila-browse-release"
readonly KEYSTORE="$STATE_DIR/mila-browse-release-v2.jks"
readonly CREDENTIALS="$STATE_DIR/mila-browse-release-v2-credentials.txt"

for tool in gh keytool openssl base64 awk tr; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "Required command not found: $tool" >&2
    exit 127
  fi
done

if ! gh auth status --hostname github.com >/dev/null 2>&1; then
  echo "Authenticate GitHub CLI first with: gh auth login" >&2
  exit 1
fi

if ! gh repo view "$REPO" --json name >/dev/null 2>&1; then
  echo "The authenticated GitHub account cannot access $REPO." >&2
  exit 1
fi

mkdir -p "$STATE_DIR"
chmod 700 "$STATE_DIR"

if [[ -f "$KEYSTORE" && -f "$CREDENTIALS" ]]; then
  # This file was created by this script and contains only generated hex
  # passwords, a fixed alias, and a SHA-256 fingerprint.
  # shellcheck disable=SC1090
  source "$CREDENTIALS"
  if [[ -z "${STORE_PASSWORD:-}" || -z "${KEY_PASSWORD:-}" || -z "${CERT_SHA256:-}" ]]; then
    echo "Existing credential file is incomplete: $CREDENTIALS" >&2
    exit 1
  fi
  echo "Reusing the existing local v2 keystore so retrying cannot rotate to a different key."
elif [[ ! -e "$KEYSTORE" && ! -e "$CREDENTIALS" ]]; then
  echo "This will create a new private v2 signing key and upload five GitHub Actions secrets to $REPO."
  read -r -p "Continue? [y/N] " answer
  case "$answer" in
    y|Y|yes|YES) ;;
    *) echo "Cancelled."; exit 0 ;;
  esac

  STORE_PASSWORD="$(openssl rand -hex 32)"
  KEY_PASSWORD="$(openssl rand -hex 32)"

  # Feed passwords to keytool through stdin, not command-line arguments.
  # keytool asks twice for the keystore password and twice for the distinct key password.
  printf '%s\n%s\n%s\n%s\n' "$STORE_PASSWORD" "$STORE_PASSWORD" "$KEY_PASSWORD" "$KEY_PASSWORD" |
    keytool -genkeypair -noprompt -v \
      -keystore "$KEYSTORE" \
      -storetype JKS \
      -alias "$KEY_ALIAS" \
      -keyalg RSA \
      -keysize 4096 \
      -validity 10000 \
      -dname "CN=Mila Browse Release v2, O=Mila Browse, C=NG"

  chmod 600 "$KEYSTORE"

  CERT_SHA256="$(
    printf '%s\n' "$STORE_PASSWORD" |
      keytool -list -v -keystore "$KEYSTORE" -storetype JKS -alias "$KEY_ALIAS" 2>/dev/null |
      awk '/SHA256:/{print $2; exit}' |
      tr -d ':' |
      tr '[:upper:]' '[:lower:]'
  )"

  if [[ ! "$CERT_SHA256" =~ ^[0-9a-f]{64}$ ]]; then
    echo "Could not read a valid SHA-256 certificate fingerprint from the new keystore." >&2
    exit 1
  fi

  {
    printf "STORE_PASSWORD='%s'\n" "$STORE_PASSWORD"
    printf "KEY_PASSWORD='%s'\n" "$KEY_PASSWORD"
    printf "CERT_SHA256='%s'\n" "$CERT_SHA256"
  } > "$CREDENTIALS"
  chmod 600 "$CREDENTIALS"
else
  echo "Only one of the local key files exists. Refusing to generate or overwrite a key." >&2
  echo "Inspect $STATE_DIR and restore both files before retrying." >&2
  exit 1
fi

# Verify both passwords unlock the keystore and private key before uploading.
# Passwords are passed through stdin, never command-line arguments.
validation_csr="$STATE_DIR/.mila-browse-release-v2-validation.csr"
rm -f "$validation_csr"
if ! printf '%s\n%s\n' "$STORE_PASSWORD" "$KEY_PASSWORD" |
  keytool -certreq -keystore "$KEYSTORE" -storetype JKS -alias "$KEY_ALIAS" -file "$validation_csr" >/dev/null 2>&1; then
  rm -f "$validation_csr"
  echo "The local v2 keystore could not be unlocked with the saved passwords; refusing to upload secrets." >&2
  exit 1
fi
rm -f "$validation_csr"


upload_secret() {
  local name="$1"
  # gh reads the secret value from stdin. Never print it to the terminal.
  gh secret set "$name" --repo "$REPO"
}

echo "Uploading the new keystore and metadata as repository Actions secrets..."
base64 < "$KEYSTORE" | tr -d '\r\n' | upload_secret "MILA_RELEASE_V2_KEYSTORE_BASE64"
printf '%s' "$STORE_PASSWORD" | upload_secret "MILA_RELEASE_V2_STORE_PASSWORD"
printf '%s' "$KEY_ALIAS" | upload_secret "MILA_RELEASE_V2_KEY_ALIAS"
printf '%s' "$KEY_PASSWORD" | upload_secret "MILA_RELEASE_V2_KEY_PASSWORD"
printf '%s' "$CERT_SHA256" | upload_secret "MILA_RELEASE_V2_CERT_SHA256"

echo "All five v2 Actions secrets were uploaded successfully."
echo "Certificate SHA-256: $CERT_SHA256"
echo "Private keystore backup: $KEYSTORE"
echo "Credential backup: $CREDENTIALS"
echo "Keep both backup files private and store copies in a secure offline vault."

echo "Dispatching the Android workflow on main to build, test, sign, verify, and publish v1.0.1..."
gh workflow run android.yml --ref main --repo "$REPO"
echo "GitHub accepted the workflow dispatch. Follow the Actions run at:"
echo "https://github.com/$REPO/actions/workflows/android.yml"

unset STORE_PASSWORD KEY_PASSWORD CERT_SHA256
