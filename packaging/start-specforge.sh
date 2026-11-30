#!/usr/bin/env sh
# Starts SpecForge with the Java 21 on this computer (Linux or macOS), then opens it in the browser.
# Projects are saved in ~/.specforge. Add options after the script name, e.g. --server.port=8090
cd "$(dirname "$0")"
java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if ! command -v "$java" >/dev/null 2>&1; then
  echo "SpecForge needs Java 21 or later: install it (e.g. from https://adoptium.net), or download the SpecForge" >&2
  echo "package for your system, which brings its own Java." >&2
  exit 1
fi
exec "$java" -Dspring.profiles.active=desktop -Dfile.encoding=UTF-8 -jar specforge.jar "$@"
