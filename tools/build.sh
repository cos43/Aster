#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.cache/aster-gradle}"
if [ -n "${ASTER_JAVA_HOME:-}" ]; then
  export JAVA_HOME="$ASTER_JAVA_HOME"
elif [ -d /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home ]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
fi
if [ -x "$HOME/.cache/aster-toolchains/go/bin/go" ]; then
  export PATH="$HOME/.cache/aster-toolchains/go/bin:$PATH"
fi
./gradlew --no-daemon "-Paster.abis=${ASTER_ABIS:-arm64-v8a}" :app:assembleMetaDebug :service:testMetaDebugUnitTest "$@"
mkdir -p dist
cp app/build/outputs/apk/meta/debug/*-arm64-v8a-debug.apk dist/Aster-1.0-arm64.apk
printf '\nBuilt: %s/dist/Aster-1.0-arm64.apk\n' "$PWD"
