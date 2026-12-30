#!/usr/bin/env bash
# Builds the app to use for real: dist/parsley.apk, signed with your own key.
# Keep a copy of the key folder. Without it, no later version can update the installed app.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KEYS="${PARSLEY_KEYS:-$HOME/.config/parsley-signing}"
[ -f "$KEYS/parsley.jks" ] || { echo "No signing key in $KEYS. Put your copy back there; a new key cannot update the installed app." >&2; exit 1; }
export CI_KEYSTORE_PATH="$KEYS/parsley.jks" CI_KEYSTORE_ALIAS=parsley
CI_KEYSTORE_PASSWORD="$(cat "$KEYS/password.txt")"
export CI_KEYSTORE_PASSWORD
export SIDEPHONE_VARIANT=prodWebsiteRelease SIDEPHONE_HEAP="${SIDEPHONE_HEAP:-5000m}"
# Lint is left out because it crashes on the linked folders. It only checks code and does not change the app.
# No configuration cache, so the password is not stored by Gradle. No daemon, so it does not stay in memory.
"$ROOT/scripts/gradle.sh" --no-daemon --no-configuration-cache :app:assembleProdWebsiteRelease -x lintVitalAnalyzeProdWebsiteRelease -x lintVitalReportProdWebsiteRelease -x lintVitalProdWebsiteRelease "$@"
mkdir -p "$ROOT/dist"
cp "$ROOT"/upstream/app/build/outputs/apk/prodWebsite/release/*.apk "$ROOT/dist/parsley.apk"
