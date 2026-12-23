#!/usr/bin/env bash
# Writes download/latest.json for the APK in download/NotchClip.apk. Installed copies of NotchClip
# read this file to find and verify new versions. Run it after copying a new signed release APK.
set -euo pipefail
cd "$(dirname "$0")/.."
APK=download/NotchClip.apk
AAPT2=$(ls -d "${ANDROID_HOME:-/opt/android-sdk}"/build-tools/*/aapt2 | sort -V | tail -1)
BADGING=$("$AAPT2" dump badging "$APK" 2>/dev/null)
CODE=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$BADGING" | head -1)
NAME=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$BADGING" | head -1)
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(stat -c %s "$APK")
cat > download/latest.json <<JSON
{
  "versionCode": $CODE,
  "versionName": "$NAME",
  "sha256": "$SHA",
  "size": $SIZE,
  "url": "https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk"
}
JSON
echo "download/latest.json -> $NAME ($CODE), $SIZE bytes, $SHA"
