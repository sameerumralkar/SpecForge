#!/usr/bin/env bash
# Starts the package packaging/package.sh made for this system (and, with MAKE_JAR_ZIP=1, the jar zip),
# checks that SpecForge answers (its pages, its API and the sample project), then stops it.
# The release build runs this on Windows and Linux before publishing anything.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
work="$root/build/smoke"
port=18080
rm -rf "$work" && mkdir -p "$work"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) os=windows ;;
  Darwin) os=macos ;;
  *) os=linux ;;
esac

stop() {
  if [ "$os" = windows ]; then taskkill //F //IM SpecForge.exe >/dev/null 2>&1 || true; taskkill //F //IM java.exe >/dev/null 2>&1 || true
  else kill "$1" 2>/dev/null || true; fi
  wait "$1" 2>/dev/null || true
}

check() { # check <label> <launcher...>
  local label="$1"; shift
  local data="$work/data-$label"
  echo "== $label: $*"
  "$@" --server.port=$port --specforge.data-dir="$data" --specforge.open-browser=false > "$work/$label.log" 2>&1 &
  local pid=$!
  local up=
  for _ in $(seq 1 90); do
    if curl -fs --max-time 2 "http://127.0.0.1:$port/actuator/health" | grep -q UP; then up=1; break; fi
    sleep 2
  done
  if [ -z "$up" ]; then echo "SpecForge did not start:"; tail -50 "$work/$label.log"; stop $pid; exit 1; fi
  for page in / /capability-map /reports /guide/specforge; do
    curl -fs "http://127.0.0.1:$port$page" | grep -q '<div id="root">' || { echo "page $page is not the app"; stop $pid; exit 1; }
  done
  curl -fs "http://127.0.0.1:$port/api/projects" | grep -q 'Order Service' || { echo "the sample project is missing"; stop $pid; exit 1; }
  curl -fs "http://127.0.0.1:$port/api/reports/projects" | grep -q '"projects"' || { echo "reports don't answer"; stop $pid; exit 1; }
  grep -q 'SpecForge is running at' "$work/$label.log" || { echo "no start message"; stop $pid; exit 1; }
  ls "$data" | grep -q specbuilder || { echo "no database in $data"; stop $pid; exit 1; }
  stop $pid
  echo "   ok: pages, API, sample project and data folder"
}

case "$os" in
  windows)
    zip="$(ls "$root"/dist/SpecForge-*-windows-*.zip)"
    powershell -NoProfile -Command "Expand-Archive -Path '$(cygpath -w "$zip")' -DestinationPath '$(cygpath -w "$work/app")'"
    check app "$work/app/SpecForge/SpecForge.exe" ;;
  linux)
    tar -C "$work" -xzf "$(ls "$root"/dist/SpecForge-*-linux-*.tar.gz)"
    check app "$work/SpecForge/bin/SpecForge" ;;
  macos)
    (cd "$work" && unzip -q "$(ls "$root"/dist/SpecForge-*-macos-*.zip)")
    check app "$work/SpecForge.app/Contents/MacOS/SpecForge" ;;
esac

if [ "${MAKE_JAR_ZIP:-}" = 1 ]; then
  (cd "$work" && unzip -q "$(ls "$root"/dist/SpecForge-*-jar.zip)")
  check jar "$(ls -d "$work"/SpecForge-*-jar)/start-specforge.sh"
fi
echo "All good."
