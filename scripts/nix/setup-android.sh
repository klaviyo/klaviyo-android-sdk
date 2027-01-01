#!/usr/bin/env bash
#
# Installs JDK 17 into $KLAVIYO_TOOLS_DIR/jdk and the Android SDK packages given
# as arguments into $ANDROID_HOME. Linux x86_64 only. Anything already installed
# is left alone. Google names API 37 and later platforms android-<n>.0, so
# "platforms;android-<n>" is expanded to that name.
set -euo pipefail

JDK_URL="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21%2B9/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21_9.tar.gz"
JDK_SHA256="8b9b611d917e3dfd8419d3566b5949226f69b052fed7e109c1368add1dfe8711"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip"
CMDLINE_TOOLS_SHA256="7ec965280a073311c339e571cd5de778b9975026cfcbe79f2b1cdcb1e15317ee"

log() { echo "==> $*" >&2; }

fetch() {
  local url="$1" dest="$2" sha="$3"
  curl -fsSL --retry 3 -o "$dest" "$url"
  echo "$sha  $dest" | sha256sum -c --quiet -
}

mkdir -p "$KLAVIYO_TOOLS_DIR"
tmp=""
trap '[ -z "$tmp" ] || rm -rf "$tmp"' EXIT

make_tmp() {
  [ -n "$tmp" ] || tmp="$(mktemp -d "$KLAVIYO_TOOLS_DIR/tmp.XXXXXX")"
}

jdk="$KLAVIYO_TOOLS_DIR/jdk"
if [ ! -x "$jdk/bin/java" ]; then
  log "installing temurin jdk 17"
  make_tmp
  fetch "$JDK_URL" "$tmp/jdk.tar.gz" "$JDK_SHA256"
  mkdir "$tmp/jdk"
  tar -xzf "$tmp/jdk.tar.gz" -C "$tmp/jdk" --strip-components=1
  rm -rf "$jdk"
  mv "$tmp/jdk" "$jdk"
fi

missing=()
for package in "$@"; do
  if [[ "$package" == *[-\;] ]]; then
    echo "error: no version given for android package '$package'" >&2
    exit 1
  fi
  if [[ "$package" =~ ^platforms\;android-([0-9]+)$ ]] && [ "${BASH_REMATCH[1]}" -ge 37 ]; then
    package="$package.0"
  fi
  dir="$ANDROID_HOME/${package//;//}"
  if [ ! -f "$dir/package.xml" ] && [ ! -f "$dir/source.properties" ]; then
    missing+=("$package")
  fi
done
[ ${#missing[@]} -gt 0 ] || exit 0

sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$sdkmanager" ]; then
  log "installing android command-line tools"
  make_tmp
  fetch "$CMDLINE_TOOLS_URL" "$tmp/cmdline-tools.zip" "$CMDLINE_TOOLS_SHA256"
  unzip -q "$tmp/cmdline-tools.zip" -d "$tmp"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi

log "installing android sdk packages: ${missing[*]}"
yes | JAVA_HOME="$jdk" "$sdkmanager" --sdk_root="$ANDROID_HOME" --licenses >/dev/null || true
JAVA_HOME="$jdk" "$sdkmanager" --sdk_root="$ANDROID_HOME" "${missing[@]}" >/dev/null
