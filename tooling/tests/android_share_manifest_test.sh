#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
manifest="$repo_root/androidApp/src/main/AndroidManifest.xml"
activity="$repo_root/androidApp/src/main/kotlin/com/ratatoskr/mobile/MainActivity.kt"
test_name="manifest_offers_only_one_link_or_one_pdf"

fail() {
  printf 'not ok - %s: %s\n' "$test_name" "$1" >&2
  exit 1
}

[[ -f "$manifest" ]] || fail "Android manifest is absent"
[[ -f "$activity" ]] || fail "MainActivity is absent"

required_manifest_terms=(
  '<action android:name="android.intent.action.SEND" />'
  '<category android:name="android.intent.category.DEFAULT" />'
  '<data android:mimeType="text/plain" />'
  '<data android:mimeType="application/pdf" />'
  'android:allowBackup="false"'
)

for term in "${required_manifest_terms[@]}"; do
  grep -Fq "$term" "$manifest" || fail "manifest does not contain: $term"
done

if grep -Fq 'android.intent.action.SEND_MULTIPLE' "$manifest"; then
  fail "manifest offers more than one item"
fi
offered="$(grep -o 'android:mimeType="[^"]*"' "$manifest" | sort)"
expected=$'android:mimeType="application/pdf"\nandroid:mimeType="text/plain"'
[[ "$offered" == "$expected" ]] || fail "manifest offers other types: $offered"

grep -Fq 'ACTION_VIEW_OPERATION' "$activity" || fail "internal operation-detail action is absent"
grep -Fq 'EXTRA_OPERATION_ID' "$activity" || fail "operation-detail identifier contract is absent"

printf 'ok - %s\n' "$test_name"
