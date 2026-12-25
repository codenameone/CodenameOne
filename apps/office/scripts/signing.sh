#!/usr/bin/env bash
#
# Office's signing keys live outside the repository, in one directory per user
# that every checkout and every repository on the machine can read:
#
#   ${CN1_SECRETS_DIR:-~/.config/codenameone}/office/
#     android.jks          the Android upload key
#     signing.properties   codename1.android.keystore / keystoreAlias / keystorePassword
#
# codenameone_settings.properties carries none of them, and must not: a build
# that finds an empty keystore path there generates a throwaway key into
# common/androidCerts and writes its password back into the tracked file.
#
#   signing.sh args            print the build's -D arguments, one per line
#   signing.sh check           confirm the key opens with the stored password
#   signing.sh from-env        CI: write the directory from the OFFICE_ANDROID_*
#                              secrets, then behave as `check`
#   signing.sh upload-secrets  copy this machine's keys into the GitHub
#                              repository secrets the CI job reads
#
# A build passes the arguments on the command line, where they override the
# settings file:
#
#   mapfile -t SIGN < <(apps/office/scripts/signing.sh args)
#   mvn -f apps/office/pom.xml -pl common package -Dcodename1.platform=android "${SIGN[@]}"
set -euo pipefail

DIR="${CN1_SECRETS_DIR:-$HOME/.config/codenameone}/office"
PROPS="$DIR/signing.properties"
REPO="${OFFICE_SECRETS_REPO:-codenameone/CodenameOne}"

value() {
  sed -n "s/^$1=//p" "$PROPS" | head -n 1
}

guide() {
  cat >&2 <<EOF
Office's signing keys are not set up on this machine.

They belong in $DIR (outside every checkout):

  1. Copy android.jks there from the machine that has it, or from the
     OFFICE_ANDROID_KEYSTORE_BASE64 secret (base64 -d).
  2. Create $PROPS with:
       codename1.android.keystore=$DIR/android.jks
       codename1.android.keystoreAlias=<alias>
       codename1.android.keystorePassword=<password>
  3. chmod 700 "$DIR"; chmod 600 "$DIR"/*
  4. Run: $0 check

Never create a new key for a published app: Google Play only accepts updates
signed by the key it already knows.
EOF
  exit 3
}

check() {
  [ -f "$PROPS" ] || guide
  local ks alias pass
  ks="$(value codename1.android.keystore)"
  alias="$(value codename1.android.keystoreAlias)"
  pass="$(value codename1.android.keystorePassword)"
  if [ -z "$ks" ] || [ -z "$alias" ] || [ -z "$pass" ] || [ ! -f "$ks" ]; then
    echo "signing: $PROPS names no readable keystore, alias and password" >&2
    guide
  fi
  # the password goes through the environment, never the command line
  if ! OFFICE_KS_PASS="$pass" keytool -list -keystore "$ks" -storepass:env OFFICE_KS_PASS \
      -alias "$alias" >/dev/null 2>&1; then
    echo "signing: $ks does not open with the stored password and alias '$alias'" >&2
    exit 4
  fi
  echo "signing: the Android key '$alias' opens ($ks)" >&2
}

case "${1:-args}" in
  args)
    check
    grep '^codename1\.' "$PROPS" | sed 's/^/-D/'
    ;;
  check)
    check
    ;;
  from-env)
    : "${OFFICE_ANDROID_KEYSTORE_BASE64:?the OFFICE_ANDROID_KEYSTORE_BASE64 secret is not available to this job}"
    : "${OFFICE_ANDROID_KEYSTORE_PASSWORD:?the OFFICE_ANDROID_KEYSTORE_PASSWORD secret is not available to this job}"
    : "${OFFICE_ANDROID_KEY_ALIAS:?the OFFICE_ANDROID_KEY_ALIAS secret is not available to this job}"
    umask 077
    mkdir -p "$DIR"
    printf '%s' "$OFFICE_ANDROID_KEYSTORE_BASE64" | base64 -d > "$DIR/android.jks"
    {
      echo "codename1.android.keystore=$DIR/android.jks"
      echo "codename1.android.keystoreAlias=$OFFICE_ANDROID_KEY_ALIAS"
      echo "codename1.android.keystorePassword=$OFFICE_ANDROID_KEYSTORE_PASSWORD"
    } > "$PROPS"
    check
    ;;
  upload-secrets)
    check
    base64 < "$(value codename1.android.keystore)" | tr -d '\n' \
      | gh secret set OFFICE_ANDROID_KEYSTORE_BASE64 -R "$REPO"
    value codename1.android.keystorePassword | tr -d '\n' \
      | gh secret set OFFICE_ANDROID_KEYSTORE_PASSWORD -R "$REPO"
    value codename1.android.keystoreAlias | tr -d '\n' \
      | gh secret set OFFICE_ANDROID_KEY_ALIAS -R "$REPO"
    echo "signing: uploaded the Android key to $REPO's secrets" >&2
    ;;
  *)
    sed -n '2,26p' "$0" >&2
    exit 2
    ;;
esac
