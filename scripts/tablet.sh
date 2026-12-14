#!/usr/bin/env bash
# Práca s tabletom cez adb (testovacia DEBUG verzia aplikácie).
#
#   scripts/tablet.sh run          zostaví DEBUG verziu, nainštaluje ju a spustí
#   scripts/tablet.sh shot [súbor] screenshot obrazovky tabletu (predvolene build/tablet.png)
#   scripts/tablet.sh log          výpis logu DEBUG aplikácie (Ctrl+C ukončí)
#   scripts/tablet.sh crash        posledné pády a chyby aplikácie
#   scripts/tablet.sh pr <číslo>   nainštaluje podpísané testovacie APK z PR (ostrá aplikácia, poznámky ostanú)
#
# Ostrú aplikáciu (sk.peropoznamky) tento skript nikdy neodinštaluje.
set -euo pipefail
cd "$(dirname "$0")/.."

PKG=sk.peropoznamky.debug
ACTIVITY=sk.peropoznamky.MainActivity
REPO=martinnecpal/mynotes

need_device() {
  if ! adb get-state >/dev/null 2>&1; then
    echo "Tablet nie je pripojený. Na tablete: Možnosti vývojára › Bezdrôtové ladenie," >&2
    echo "potom: adb connect <IP>:<port>   (adb devices ho musí ukázať)" >&2
    exit 1
  fi
}

case "${1:-}" in
  run)
    need_device
    ./gradlew --quiet installDebug
    adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
    echo "Spustené: Pero Poznámky DEBUG"
    ;;
  shot)
    need_device
    out="${2:-build/tablet.png}"
    mkdir -p "$(dirname "$out")"
    adb exec-out screencap -p > "$out"
    echo "$out"
    ;;
  log)
    need_device
    pid=$(adb shell pidof "$PKG" | tr -d '\r')
    [ -n "$pid" ] || { echo "Aplikácia nebeží (spusti: scripts/tablet.sh run)" >&2; exit 1; }
    adb logcat --pid="$pid"
    ;;
  crash)
    need_device
    adb logcat -d -b crash -t 200
    adb logcat -d '*:E' -t 300 | grep -iE "peropoznamky|AndroidRuntime|FATAL" || true
    ;;
  pr)
    need_device
    n="${2:?Zadaj číslo PR}"
    tmp=$(mktemp --suffix=.apk)
    curl -fsSL -o "$tmp" "https://github.com/$REPO/releases/download/pr-$n/PeroPoznamky.apk"
    adb install -r "$tmp"
    rm -f "$tmp"
    adb shell monkey -p sk.peropoznamky -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
    echo "Nainštalované testovacie APK z PR #$n"
    ;;
  *)
    sed -n '2,10p' "$0"
    exit 1
    ;;
esac
