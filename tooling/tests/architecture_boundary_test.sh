#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
adr="$repo_root/docs/adr/0001-kmp-boundary.md"
test_name="adr_0001_assigns_every_required_boundary"

fail() {
  printf 'not ok - %s: %s\n' "$test_name" "$1" >&2
  exit 1
}

[[ -f "$adr" ]] || fail "ADR-0001 is absent"

required_terms=(
  "Status: Accepted"
  "Compose Multiplatform"
  "Navigation 3"
  "AndroidX ViewModel"
  "UDF/MVVM"
  "StateFlow"
  "capture queue"
  "Ktor Client"
  "Android lifecycle"
  "iOS lifecycle"
  "ACTION_SEND"
  "Share Extension"
  "Keystore"
  "Keychain"
  "WorkManager"
  "background URLSession"
  "file access"
  "notifications"
  "accessibility"
  "Objective-C framework"
  "Swift Export"
)

for term in "${required_terms[@]}"; do
  grep -Fq "$term" "$adr" || fail "ADR-0001 does not assign or explain: $term"
done

printf 'ok - %s\n' "$test_name"

test_name="adr_0002_records_android_share_lifecycle_boundary"
android_share_adr="$repo_root/docs/adr/0002-android-share-target.md"
[[ -f "$android_share_adr" ]] || fail "ADR-0002 is absent"

android_share_terms=(
  "Status: Accepted"
  "ACTION_SEND"
  "text/plain"
  "Android Activity"
  "shared Compose"
  "CaptureQueue"
  "WorkManager"
  "Platform public API"
  "operation UUID"
  "bounded polling"
  "deep link"
  "notification"
)

for term in "${android_share_terms[@]}"; do
  grep -Fq "$term" "$android_share_adr" || fail "ADR-0002 does not record: $term"
done

printf 'ok - %s\n' "$test_name"

test_name="adr_0003_records_ios_share_lifecycle_boundary"
ios_share_adr="$repo_root/docs/adr/0003-ios-share-extension.md"
[[ -f "$ios_share_adr" ]] || fail "ADR-0003 is absent"

ios_share_terms=(
  "Status: Accepted"
  "Share Extension"
  "App Group"
  "shared Compose"
  "Room queue"
  "idempotency key"
  "BGAppRefreshTask"
  "Keychain access group"
  "scene phase"
  "Platform contract"
)

for term in "${ios_share_terms[@]}"; do
  grep -Fq "$term" "$ios_share_adr" || fail "ADR-0003 does not record: $term"
done

printf 'ok - %s\n' "$test_name"

test_name="adr_0004_records_current_schema_and_queue_semantics"
queue_adr="$repo_root/docs/adr/0004-durable-offline-capture-queue.md"
[[ -f "$queue_adr" ]] || fail "ADR-0004 is absent"

queue_terms=(
  "Status: Accepted"
  "Room 3.0.3 KMP"
  "one current schema"
  "No migrations"
  "CaptureQueue"
  "Captures are independent"
  "idempotency key"
  "equal jitter"
  "finite lease"
  "claim token"
  "resolution conflict"
  "NSFileProtectionCompleteUntilFirstUserAuthentication"
  'android:allowBackup="false"'
)

for term in "${queue_terms[@]}"; do
  grep -Fq "$term" "$queue_adr" || fail "ADR-0004 does not record: $term"
done

printf 'ok - %s\n' "$test_name"
