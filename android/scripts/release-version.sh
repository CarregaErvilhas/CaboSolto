#!/usr/bin/env bash
# Says whether the app's version still has to be released. Reads the tags of the releases
# there are, one per line, and prints what android-release.yml needs:
#
#   gh release list ... | android/scripts/release-version.sh
set -euo pipefail

file="$(dirname "$0")/../app/build.gradle.kts"
version=$(sed -n 's/^val appVersion = "\(.*\)"$/\1/p' "$file")
if ! grep -Eqx '(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)' <<< "$version"; then
  echo "::error::appVersion '$version' must be X.Y.Z, with Y and Z up to 99" >&2
  exit 1
fi
newest=$(sed -n 's/^android-v//p' | sort -V | tail -n 1)
publish=true
if [ "$version" = "$newest" ]; then
  echo "$version is already out" >&2
  publish=false
elif [ -n "$newest" ] && [ "$(printf '%s\n' "$version" "$newest" | sort -V | tail -n 1)" = "$newest" ]; then
  # After a revert, say. Phones don't go back to a lower version.
  echo "::warning::$version is older than $newest, which is already out: nothing to release" >&2
  publish=false
fi
echo "version=$version"
echo "publish=$publish"
