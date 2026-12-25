#!/usr/bin/env bash
# Aligns and signs an APK: sign-apk.sh <unsigned.apk> <signed.apk>. The key comes from the environment.

set -euo pipefail

unsigned="$1"
signed="$2"
"$(dirname "${BASH_SOURCE[0]}")/require-values.sh" \
    ANDROID_RELEASE_KEYSTORE_BASE64 ANDROID_RELEASE_KEYSTORE_PASSWORD ANDROID_RELEASE_KEY_ALIAS

tools="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)"
umask 077
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

base64 --decode <<<"$ANDROID_RELEASE_KEYSTORE_BASE64" >"$work/release.keystore"
"$tools/zipalign" -P 16 -f 4 "$unsigned" "$work/aligned.apk"
"$tools/apksigner" sign \
    --ks "$work/release.keystore" \
    --ks-pass env:ANDROID_RELEASE_KEYSTORE_PASSWORD \
    --ks-key-alias "$ANDROID_RELEASE_KEY_ALIAS" \
    --out "$work/signed.apk" \
    "$work/aligned.apk"
# The digest of the certificate is public. The owner compares it with the one of the key.
"$tools/apksigner" verify --verbose --print-certs "$work/signed.apk"
install -m 644 "$work/signed.apk" "$signed"
