#!/usr/bin/env bash
# Android SDK packages the build needs (compileSdk 37.2) on a GitHub runner.
# Skips what the runner image already has. Exports BUILD_TOOLS for later steps (release: apksigner).
set -euo pipefail
PLATFORM="android-37.2"
BUILD_TOOLS="36.1.0"

missing=()
[ -d "$ANDROID_HOME/platforms/$PLATFORM" ] || missing+=("platforms;$PLATFORM")
[ -x "$ANDROID_HOME/build-tools/$BUILD_TOOLS/apksigner" ] || missing+=("build-tools;$BUILD_TOOLS")

if [ ${#missing[@]} -gt 0 ]; then
  sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  yes | "$sdkmanager" --licenses > /dev/null || true
  # Quiet on success, full output on failure.
  out=$("$sdkmanager" --install "${missing[@]}" 2>&1) || {
    echo "$out"
    echo "::error::sdkmanager could not install ${missing[*]}"
    exit 1
  }
  echo "Installed: ${missing[*]}"
else
  echo "Already installed: platforms;$PLATFORM build-tools;$BUILD_TOOLS"
fi

if [ -n "${GITHUB_ENV:-}" ]; then
  echo "BUILD_TOOLS=$BUILD_TOOLS" >> "$GITHUB_ENV"
fi
