#!/bin/bash
# Builds the release APK to install and writes it to the given path.
#
# The app used to be signed with the debug key. This adds the proof that the new key replaces it (key rotation, APK
# signature scheme v3, Android 9+), so the APK updates an app signed with either key and keeps its data.
#
# Usage: tools/sign-release.sh OUTPUT.apk
# Needs JAVA_HOME, ANDROID_HOME, and the key folder next to the repository (or SIGNING_DIR).
set -euo pipefail
out=$(realpath -m "$1")
cd "$(dirname "$0")/.."
keys=${SIGNING_DIR:-../../vocabsieve-mobile-key}
prop() { sed -n "s/^$1=//p" "$keys/signing.properties" | tr -d '\r'; }
export VS_PASS; VS_PASS=$(prop password)

./gradlew assembleRelease
apksigner=$(ls -d "$ANDROID_HOME"/build-tools/*/lib/apksigner.jar | sort -V | tail -1)
sign() { "$JAVA_HOME/bin/java" --enable-native-access=ALL-UNNAMED -jar "$apksigner" "$@"; }
sign sign --ks "$keys/$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" --ks-pass env:VS_PASS \
    --lineage "$keys/lineage.bin" --rotation-min-sdk-version 28 \
    --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false \
    --out "$out" app/build/outputs/apk/release/app-release.apk
sign verify --verbose --print-certs "$out" | grep -E "^Verifie[sd]|certificate (DN|SHA-256)"
