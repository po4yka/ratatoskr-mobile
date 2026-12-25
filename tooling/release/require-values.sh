#!/usr/bin/env bash
# Fails when one of the named environment variables is empty. Prints names only, never a value.

set -euo pipefail

missing=()
for name in "$@"; do
    [[ -n "${!name:-}" ]] || missing+=("$name")
done

if [[ "${#missing[@]}" -gt 0 ]]; then
    echo "::error::The release stopped, because these values are not set: ${missing[*]}."
    echo "docs/RELEASE.md says how to create each one and in which GitHub environment to save it."
    exit 1
fi
