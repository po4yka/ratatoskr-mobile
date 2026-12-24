#!/usr/bin/env bash
# Refuses a release that does not come from main, or whose version is not MAJOR.MINOR.PATCH.

set -euo pipefail

if [[ "${GITHUB_REF:-}" != refs/heads/main ]]; then
    echo "::error::Start a release from main only."
    exit 1
fi

number='(0|[1-9][0-9]{0,3})'
if [[ ! "${RELEASE_VERSION:-}" =~ ^$number\.$number\.$number$ ]]; then
    echo "::error::The version must look like 1.2.3."
    exit 1
fi
