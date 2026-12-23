#!/usr/bin/env bash
# Writes download/latest.json for the APK in download/NotchClip.apk. Installed copies of NotchClip
# read this file to find and verify new versions.
#
# Usage: commit the new download/NotchClip.apk first, then run  scripts/update-latest-json.sh <commit>
# and commit latest.json. The URL then names that exact commit, so a cached latest.json and the APK
# it points to always match. Without <commit> the URL follows main (only for local testing).
set -euo pipefail
cd "$(dirname "$0")/.."
APK=download/NotchClip.apk
AAPT2=$(ls -d "${ANDROID_HOME:-/opt/android-sdk}"/build-tools/*/aapt2 | sort -V | tail -1)
BADGING=$("$AAPT2" dump badging "$APK" 2>/dev/null)
CODE=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$BADGING" | head -1)
NAME=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$BADGING" | head -1)
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c %s "$APK")
REF=${1:-main}
if [ "$REF" != "main" ]; then
  # The APK in that commit must be this exact file.
  [ "$(git show "$REF:$APK" | sha256sum | cut -d' ' -f1)" = "$SHA" ] || { echo "$APK in $REF is not this file" >&2; exit 1; }
  URL="https://raw.githubusercontent.com/Sowan3k/NotchClip/$REF/download/NotchClip.apk"
else
  URL="https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk"
fi
cat > download/latest.json <<JSON
{
  "versionCode": $CODE,
  "versionName": "$NAME",
  "sha256": "$SHA",
  "size": $SIZE,
  "url": "$URL"
}
JSON
echo "download/latest.json -> $NAME, $SIZE bytes, $SHA, $URL"
