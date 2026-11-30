#!/usr/bin/env bash
# Packages SpecForge for the operating system it runs on, with its own Java runtime, so nothing else needs
# installing. Run it after building the jar:
#   (cd frontend && npm ci && npm run build) && (cd backend && mvn -B package)
#   packaging/package.sh 1.0.0
# Gives, in dist/:
#   Windows: SpecForge-<version>-windows-x64.zip   (SpecForge\SpecForge.exe)
#   Linux:   SpecForge-<version>-linux-x64.tar.gz  (SpecForge/bin/SpecForge)
#   macOS:   SpecForge-<version>-macos-<arch>.zip  (SpecForge.app)
# and, once, SpecForge-<version>-jar.zip: the jar and start scripts for any system with Java 21.
# Needs a JDK 21 (for jpackage) on the PATH or in JAVA_HOME. On Windows, run it from Git Bash.
set -euo pipefail

version="${1:?usage: packaging/package.sh <version, e.g. 1.0.0>}"
root="$(cd "$(dirname "$0")/.." && pwd)"
jar="$(ls "$root"/backend/target/spec-builder-backend-*.jar 2>/dev/null | grep -v -- '-plain' | head -1 || true)"
[ -n "$jar" ] || { echo "No backend jar: build it first (see the top of this script)." >&2; exit 1; }
jpackage="${JAVA_HOME:+$JAVA_HOME/bin/}jpackage"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) os=windows ;;
  Darwin) os=macos ;;
  *) os=linux ;;
esac
case "$(uname -m)" in
  x86_64|amd64) arch=x64 ;;
  aarch64|arm64) arch=arm64 ;;
  *) arch="$(uname -m)" ;;
esac

work="$root/build/package"
out="$root/dist"
rm -rf "$work" && mkdir -p "$work/input" "$out"
cp "$jar" "$work/input/specforge.jar"

# jpackage wants a plain version number: 1.0.0 from v1.0.0 or 1.0.0-rc1.
app_version="$(echo "$version" | sed -E 's/^v//; s/[^0-9.].*$//')"
[ -n "$app_version" ] || app_version=1.0.0

args=(--type app-image --name SpecForge --input "$work/input" --main-jar specforge.jar
      --app-version "$app_version" --vendor SpecForge
      --description "Design APIs and generate specs, code and diagrams"
      --java-options "-Dspring.profiles.active=desktop" --java-options "-Dfile.encoding=UTF-8"
      --dest "$work/image")
icon_dir="$root/packaging/icons"
case "$os" in
  windows) args+=(--win-console); [ -f "$icon_dir/specforge.ico" ] && args+=(--icon "$icon_dir/specforge.ico") ;;
  linux) [ -f "$icon_dir/specforge.png" ] && args+=(--icon "$icon_dir/specforge.png") ;;
  macos) [ -f "$icon_dir/specforge.icns" ] && args+=(--icon "$icon_dir/specforge.icns") ;;
esac
"$jpackage" "${args[@]}"
cp "$root/packaging/README.txt" "$work/image/"

name="SpecForge-$version-$os-$arch"
case "$os" in
  windows)
    rm -f "$out/$name.zip"
    (cd "$work/image" && powershell -NoProfile -Command "Compress-Archive -Path SpecForge, README.txt -DestinationPath '$(cygpath -w "$out/$name.zip")'")
    echo "$out/$name.zip" ;;
  linux)
    tar -C "$work/image" -czf "$out/$name.tar.gz" SpecForge README.txt
    echo "$out/$name.tar.gz" ;;
  macos)
    (cd "$work/image" && zip -qry "$out/$name.zip" SpecForge.app README.txt)
    echo "$out/$name.zip" ;;
esac

# The jar with start scripts, for any system with Java 21 (made on Linux in the release build).
if [ "${MAKE_JAR_ZIP:-}" = 1 ]; then
  jar_dir="$work/SpecForge-$version-jar"
  mkdir -p "$jar_dir"
  cp "$jar" "$jar_dir/specforge.jar"
  cp "$root/packaging/start-specforge.sh" "$root/packaging/start-specforge.cmd" "$root/packaging/README.txt" "$jar_dir/"
  chmod +x "$jar_dir/start-specforge.sh"
  (cd "$work" && rm -f "$out/SpecForge-$version-jar.zip" && zip -qr "$out/SpecForge-$version-jar.zip" "SpecForge-$version-jar")
  echo "$out/SpecForge-$version-jar.zip"
fi
