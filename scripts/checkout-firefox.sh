#!/usr/bin/env bash
set -euo pipefail

readonly UPSTREAM_URL="https://github.com/mozilla-firefox/firefox.git"
readonly UPSTREAM_BRANCH="release"
readonly PINNED_COMMIT="6adea71a4273defa0fa5ffd899e91a01f730df13"
readonly DESTINATION="${1:-upstream/firefox}"

if [[ -e "$DESTINATION" ]]; then
  echo "Refusing to overwrite existing path: $DESTINATION" >&2
  exit 1
fi

mkdir -p "$(dirname "$DESTINATION")"
git clone --depth 1 --branch "$UPSTREAM_BRANCH" "$UPSTREAM_URL" "$DESTINATION"

actual_commit="$(git -C "$DESTINATION" rev-parse HEAD)"
if [[ "$actual_commit" != "$PINNED_COMMIT" ]]; then
  echo "Upstream release branch moved." >&2
  echo "Expected: $PINNED_COMMIT" >&2
  echo "Received: $actual_commit" >&2
  echo "Stop and review the new upstream revision before updating the pin." >&2
  exit 2
fi

echo "Firefox source checked out at pinned revision $actual_commit"
echo "Fenix project: $DESTINATION/mobile/android/fenix"
