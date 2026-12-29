#!/bin/bash
# Builds the bundle (.aab) to upload to Google Play and writes it to the given path. It leaves out Google Translate's
# unofficial address (see forPlay in app/build.gradle.kts), which this script checks.
#
# Usage: tools/build-play-bundle.sh OUTPUT.aab
# Needs JAVA_HOME, ANDROID_HOME, and the key folder next to the repository (see app/build.gradle.kts).
set -euo pipefail
out=$(realpath -m "$1")
cd "$(dirname "$0")/.."

./gradlew bundleRelease -Pvsmobile.play=true
bundle=app/build/outputs/bundle/release/app-release.aab
if unzip -p "$bundle" 'base/dex/*.dex' | grep -aq "translate.googleapis.com"; then
    echo "The bundle still holds Google Translate's unofficial address" >&2
    exit 1
fi
if unzip -p "$bundle" base/manifest/AndroidManifest.xml | grep -aq "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"; then
    echo "The bundle still asks for REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" >&2
    exit 1
fi
if unzip -l "$bundle" | grep -q "META-INF/ANDROIDD"; then
    echo "The bundle is signed with the debug key: the key folder wasn't found" >&2
    exit 1
fi
cp "$bundle" "$out"
echo "Wrote $out"
