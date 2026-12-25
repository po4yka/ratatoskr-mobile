#!/usr/bin/env bash
# Creates a draft GitHub release with one file: create-draft.sh <file>. GitHub creates the tag only when the
# owner publishes the draft.

set -euo pipefail

file="$1"
tag="v$RELEASE_VERSION"

existing="$(gh api --paginate "repos/$GITHUB_REPOSITORY/releases" --jq '.[].tag_name')"
if grep -Fxq -- "$tag" <<<"$existing"; then
    echo "::error::A release or a draft for $tag already exists. Choose another version, or delete the draft first."
    exit 1
fi

if command -v sha256sum >/dev/null; then
    digest="$(sha256sum "$file" | cut -d ' ' -f 1)"
else
    digest="$(shasum -a 256 "$file" | cut -d ' ' -f 1)"
fi

gh release create "$tag" "$file" \
    --repo "$GITHUB_REPOSITORY" \
    --draft \
    --target "$GITHUB_SHA" \
    --title "Ratatoskr $RELEASE_VERSION" \
    --notes "Android build of commit $GITHUB_SHA. SHA-256 of $(basename "$file"): $digest"
