#!/usr/bin/env bash
# Android SDK packages the build needs (compileSdk 37.2) on a GitHub runner.
set -euo pipefail
sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
yes | "$sdkmanager" --licenses > /dev/null || true
"$sdkmanager" --install "platforms;android-37.2" "build-tools;36.1.0" > /dev/null
echo "Installed: platforms;android-37.2 build-tools;36.1.0"
