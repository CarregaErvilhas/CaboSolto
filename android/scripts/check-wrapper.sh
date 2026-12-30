#!/usr/bin/env bash
# The wrapper is a binary that runs before anything else: compare it with the checksum
# Gradle publishes for the version in gradle-wrapper.properties.
set -euo pipefail
cd "$(dirname "$0")/../gradle/wrapper"
version=$(sed -n 's/^distributionUrl=.*gradle-\([0-9.]*\)-bin\.zip$/\1/p' gradle-wrapper.properties)
grep -q '^distributionSha256Sum=[0-9a-f]\{64\}$' gradle-wrapper.properties
sum=$(curl -fsSL --retry 3 "https://services.gradle.org/distributions/gradle-$version-wrapper.jar.sha256")
echo "$sum  gradle-wrapper.jar" | sha256sum -c -
