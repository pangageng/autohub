#!/bin/bash
# Uji game web di Chrome komputer: Hill Climb Racing Lite (2D) dan Don't Drop 'Em (3D, menulis pesan bila WebGL tidak ada).
# Harus lewat dari logo sampai bisa dimainkan; pesan konsol dicatat.
mkdir -p diag
uji() {
  nama=$1; url=$2
  adb shell am force-stop id.autohub.app
  adb logcat -c
  adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es chrome "$url" >/dev/null
  sleep 50; adb exec-out screencap -p > diag/game-$nama-50.png || true
  sleep 40; adb exec-out screencap -p > diag/game-$nama-90.png || true
  adb logcat -d | grep -E "GAME-WEB|CONSOLE|WebGL|webgl|GPU|gpu|swiftshader|SwiftShader|Uncaught|AndroidRuntime" | grep -v "DIAG SENTUH" | tail -200 > diag/game-$nama-konsol.txt || true
}
uji hillclimb "https://poki.com/id/g/hill-climb-racing-lite"
uji dontdrop "https://poki.com/id/g/dont-drop-em"
adb shell am force-stop id.autohub.app
true
