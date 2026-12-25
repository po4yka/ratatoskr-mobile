#!/usr/bin/env bash
# Uploads the archive of archive-ios.sh to App Store Connect. TestFlight offers it after Apple processed it.

set -euo pipefail

umask 077
key="$IOS_RELEASE_WORK/app-store-connect.p8"
trap 'rm -f "$key"' EXIT
base64 --decode <<<"$APP_STORE_CONNECT_KEY_BASE64" >"$key"

xcodebuild -exportArchive -archivePath "$IOS_RELEASE_WORK/Ratatoskr.xcarchive" \
    -exportPath "$IOS_RELEASE_WORK/export" -exportOptionsPlist "$IOS_RELEASE_WORK/ExportOptions.plist" \
    -allowProvisioningUpdates -authenticationKeyPath "$key" \
    -authenticationKeyID "$APP_STORE_CONNECT_KEY_ID" -authenticationKeyIssuerID "$APP_STORE_CONNECT_ISSUER_ID"
