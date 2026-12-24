#!/usr/bin/env bash
# Archives the iOS app and its extension with the distribution certificate and the two profiles from the
# environment. Leaves the archive and the export options in the directory IOS_RELEASE_WORK.

set -euo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
umask 077
mkdir -p "$IOS_RELEASE_WORK"
keychain="$IOS_RELEASE_WORK/release.keychain-db"
keychain_password="$(uuidgen)"
profiles="$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles"
mkdir -p "$profiles"

value() {
    /usr/libexec/PlistBuddy -c "Print :$2" "$1"
}

# Installs a profile and leaves its content in <name>.plist. Refuses one that is for another app.
install_profile() {
    local name="$1" encoded="$2" bundle="$3"
    local plist="$IOS_RELEASE_WORK/$name.plist"
    base64 --decode <<<"$encoded" >"$IOS_RELEASE_WORK/$name.mobileprovision"
    security cms -D -i "$IOS_RELEASE_WORK/$name.mobileprovision" >"$plist"
    if [[ "$(value "$plist" Entitlements:application-identifier)" != *".$bundle" ]]; then
        echo "::error::The $name profile is not for $bundle."
        exit 1
    fi
    if [[ "$(value "$plist" Entitlements:com.apple.security.application-groups)" != *group.com.ratatoskr.mobile* ]]; then
        echo "::error::The $name profile does not have the app group group.com.ratatoskr.mobile."
        exit 1
    fi
    if [[ "$(value "$plist" Entitlements:get-task-allow)" != false ]]; then
        echo "::error::The $name profile is for development. Create an App Store Connect profile."
        exit 1
    fi
    cp "$IOS_RELEASE_WORK/$name.mobileprovision" "$profiles/$(value "$plist" UUID).mobileprovision"
}

install_profile app "$IOS_APP_PROFILE_BASE64" com.ratatoskr.mobile
install_profile share "$IOS_SHARE_PROFILE_BASE64" com.ratatoskr.mobile.share
team="$(value "$IOS_RELEASE_WORK/app.plist" TeamIdentifier:0)"
app_profile="$(value "$IOS_RELEASE_WORK/app.plist" Name)"
share_profile="$(value "$IOS_RELEASE_WORK/share.plist" Name)"

security create-keychain -p "$keychain_password" "$keychain"
security set-keychain-settings -lut 7200 "$keychain"
security unlock-keychain -p "$keychain_password" "$keychain"
base64 --decode <<<"$IOS_DISTRIBUTION_CERTIFICATE_BASE64" >"$IOS_RELEASE_WORK/distribution.p12"
security import "$IOS_RELEASE_WORK/distribution.p12" -P "$IOS_DISTRIBUTION_CERTIFICATE_PASSWORD" \
    -T /usr/bin/codesign -t cert -f pkcs12 -k "$keychain"
rm "$IOS_RELEASE_WORK/distribution.p12"
security set-key-partition-list -S apple-tool:,apple: -s -k "$keychain_password" "$keychain" >/dev/null
security list-keychains -d user -s "$keychain" login.keychain-db

# The build runs Gradle and its plugins, so they do not get the values that are no longer needed.
unset IOS_DISTRIBUTION_CERTIFICATE_BASE64 IOS_DISTRIBUTION_CERTIFICATE_PASSWORD keychain_password
unset IOS_APP_PROFILE_BASE64 IOS_SHARE_PROFILE_BASE64

# Xcode expands TARGET_NAME, so that each target gets its own profile.
# shellcheck disable=SC2016
profile_setting='PROVISIONING_PROFILE_SPECIFIER=$(RATATOSKR_PROFILE_$(TARGET_NAME))'
xcodebuild -project "$repository_root/iosApp/Ratatoskr.xcodeproj" -scheme Ratatoskr -configuration Release \
    -destination 'generic/platform=iOS' -archivePath "$IOS_RELEASE_WORK/Ratatoskr.xcarchive" \
    CODE_SIGN_STYLE=Manual 'CODE_SIGN_IDENTITY=Apple Distribution' "DEVELOPMENT_TEAM=$team" \
    "$profile_setting" \
    "RATATOSKR_PROFILE_Ratatoskr=$app_profile" "RATATOSKR_PROFILE_RatatoskrShare=$share_profile" \
    "MARKETING_VERSION=$RELEASE_VERSION" "CURRENT_PROJECT_VERSION=$RELEASE_BUILD" \
    "RATATOSKR_LINK_HOST=${RATATOSKR_LINK_HOST:-links.ratatoskr.test}" \
    archive

options="$IOS_RELEASE_WORK/ExportOptions.plist"
plutil -create xml1 "$options"
plutil -insert method -string app-store-connect "$options"
plutil -insert destination -string upload "$options"
plutil -insert signingStyle -string manual "$options"
plutil -insert signingCertificate -string 'Apple Distribution' "$options"
plutil -insert teamID -string "$team" "$options"
plutil -insert manageAppVersionAndBuildNumber -bool false "$options"
plutil -insert provisioningProfiles -dictionary "$options"
plutil -insert 'provisioningProfiles.com\.ratatoskr\.mobile' -string "$app_profile" "$options"
plutil -insert 'provisioningProfiles.com\.ratatoskr\.mobile\.share' -string "$share_profile" "$options"
