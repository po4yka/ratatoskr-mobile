#!/usr/bin/env bash

set -u

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
release="$repository_root/tooling/release"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
failures=0

report() {
    if [[ "$2" -eq 0 ]]; then
        echo "ok - $1"
    else
        echo "not ok - $1"
        failures=$((failures + 1))
    fi
}

missing_values_are_named_and_values_are_never_printed() {
    local output
    output="$(PRESENT=private-canary EMPTY='' "$release/require-values.sh" PRESENT EMPTY ABSENT 2>&1)" && return 1
    grep -Fq 'EMPTY' <<<"$output" && grep -Fq 'ABSENT' <<<"$output" &&
        grep -Fq 'docs/RELEASE.md' <<<"$output" && ! grep -Fq 'PRESENT' <<<"$output" &&
        ! grep -Fq 'private-canary' <<<"$output" &&
        PRESENT=private-canary "$release/require-values.sh" PRESENT
}

only_a_plain_version_from_main_is_released() {
    local version
    for version in 1.2 v1.2.3 1.2.3-rc1 01.2.3 '1.2.3; id' '1.2.3
4.5.6' ''; do
        GITHUB_REF=refs/heads/main RELEASE_VERSION="$version" "$release/check-request.sh" >/dev/null 2>&1 && return 1
    done
    GITHUB_REF=refs/heads/topic RELEASE_VERSION=1.2.3 "$release/check-request.sh" >/dev/null 2>&1 && return 1
    GITHUB_REF=refs/heads/main RELEASE_VERSION=1.2.3 "$release/check-request.sh" >/dev/null
}

release_workflows_start_only_by_hand_and_keep_secrets_in_a_protected_job() {
    local workflow
    for workflow in release-android release-ios; do
        workflow="$repository_root/.github/workflows/$workflow.yml"
        [[ -f "$workflow" ]] || return 1
        # The only trigger is workflow_dispatch.
        [[ "$(awk '/^on:/ { on = 1; next } /^[^ #]/ { on = 0 } on && /^  [a-z_]+:/ { print $1 }' "$workflow")" == \
            'workflow_dispatch:' ]] || return 1
        # A job that reads a secret names its environment before it.
        awk '
            /^  [a-z_-]+:$/ { environment = 0 }
            /^    environment:/ { environment = 1 }
            /secrets\./ && !environment { bad = 1 }
            /secrets\./ { found = 1 }
            END { exit (bad || !found) }
        ' "$workflow" || return 1
    done
    ! grep -Fq 'secrets.' "$repository_root/.github/workflows/ci.yml"
}

release_stays_a_draft_and_never_replaces_another_one() {
    mkdir -p "$work/bin"
    cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
if [[ "$1" == api ]]; then printf '%s\n' v1.0.0; exit 0; fi
printf '%s\n' "$@" >"$GH_CALLS"
STUB
    chmod +x "$work/bin/gh"
    printf 'apk' >"$work/Ratatoskr-1.0.1.apk"
    local calls="$work/calls"
    local run=(env "PATH=$work/bin:$PATH" "GH_CALLS=$calls" GITHUB_REPOSITORY=owner/name GITHUB_SHA=abc)
    "${run[@]}" RELEASE_VERSION=1.0.0 "$release/create-draft.sh" "$work/Ratatoskr-1.0.1.apk" >/dev/null 2>&1 && return 1
    [[ ! -e "$calls" ]] || return 1
    "${run[@]}" RELEASE_VERSION=1.0.1 "$release/create-draft.sh" "$work/Ratatoskr-1.0.1.apk" >/dev/null || return 1
    grep -Fxq -- '--draft' "$calls" && grep -Fxq 'v1.0.1' "$calls" && grep -Fxq 'abc' "$calls"
}

apk_is_signed_with_the_given_key_and_a_wrong_password_leaves_no_apk() {
    local tools platform
    tools="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)"
    platform="$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -1)"
    cat >"$work/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ratatoskr.synthetic">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
    <application android:hasCode="false" />
</manifest>
XML
    "$tools/aapt2" link -I "$platform" --manifest "$work/AndroidManifest.xml" -o "$work/unsigned.apk" || return 1
    keytool -genkeypair -keystore "$work/synthetic.p12" -storetype PKCS12 -storepass synthetic -alias release \
        -keyalg RSA -keysize 2048 -validity 1 -dname 'CN=Synthetic' >/dev/null 2>&1 || return 1
    local expected
    expected="$(keytool -list -v -keystore "$work/synthetic.p12" -storepass synthetic 2>/dev/null |
        sed -n 's/.*SHA256: //p' | head -1 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
    local key
    key="$(base64 <"$work/synthetic.p12")"
    local run=(env "ANDROID_RELEASE_KEYSTORE_BASE64=$key" ANDROID_RELEASE_KEY_ALIAS=release)
    "${run[@]}" ANDROID_RELEASE_KEYSTORE_PASSWORD=wrong \
        "$release/sign-apk.sh" "$work/unsigned.apk" "$work/wrong.apk" >/dev/null 2>&1 && return 1
    [[ ! -e "$work/wrong.apk" ]] || return 1
    "${run[@]}" ANDROID_RELEASE_KEYSTORE_PASSWORD=synthetic \
        "$release/sign-apk.sh" "$work/unsigned.apk" "$work/signed.apk" >"$work/sign.log" 2>&1 || return 1
    [[ -n "$expected" ]] && grep -Fq "$expected" "$work/sign.log"
}

for check in \
    missing_values_are_named_and_values_are_never_printed \
    only_a_plain_version_from_main_is_released \
    release_workflows_start_only_by_hand_and_keep_secrets_in_a_protected_job \
    release_stays_a_draft_and_never_replaces_another_one \
    apk_is_signed_with_the_given_key_and_a_wrong_password_leaves_no_apk; do
    "$check"
    report "$check" "$?"
done

exit "$failures"
