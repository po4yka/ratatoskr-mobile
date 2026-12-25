#!/usr/bin/env bash

set -u

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
script="$repository_root/tooling/ci/instrumentation-failures.py"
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

results="$work/app/build/outputs/androidTest-results/connected/debug"
mkdir -p "$results" "$work/empty"
cat >"$results/TEST-synthetic.xml" <<'XML'
<testsuite tests="3" failures="1" errors="1">
  <testcase classname="com.example.PassingTest" name="passes" />
  <testcase classname="com.example.FirstTest" name="fails">
    <failure>java.lang.AssertionError: expected:&lt;1&gt; but was:&lt;2&gt;
	at com.example.FirstTest.fails(FirstTest.kt:7)</failure>
  </testcase>
  <testcase classname="com.example.SecondTest" name="crashes">
    <error>java.lang.IllegalStateException: synthetic</error>
  </testcase>
</testsuite>
XML

each_failed_test_is_named_with_its_message() {
    local output
    output="$(python3 "$script" "$work")" || return 1
    grep -Fq 'com.example.FirstTest.fails' <<<"$output" &&
        grep -Fq 'expected:<1> but was:<2>' <<<"$output" &&
        grep -Fq 'FirstTest.kt:7' <<<"$output" &&
        grep -Fq 'com.example.SecondTest.crashes' <<<"$output" &&
        ! grep -Fq 'PassingTest' <<<"$output"
}

missing_or_broken_results_are_said() {
    python3 "$script" "$work/empty" | grep -Fq 'No instrumentation results' || return 1
    mkdir -p "$work/broken/build/outputs/androidTest-results/connected"
    printf '<testsuite>' >"$work/broken/build/outputs/androidTest-results/connected/TEST-cut.xml"
    python3 "$script" "$work/broken" | grep -Fq 'TEST-cut.xml cannot be read'
}

for check in each_failed_test_is_named_with_its_message missing_or_broken_results_are_said; do
    "$check"
    report "$check" "$?"
done

exit "$failures"
