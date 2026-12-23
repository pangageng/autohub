#!/bin/bash
# Uji: aplikasi baru terpasang -> chip "Aplikasi baru" di baris atas -> diketuk -> kartu "Tambahkan ke AutoHub?" -> Tambahkan
tap_text() {
  local PAT="${2:-[^\"]*$1[^\"]*}"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local B
  B=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | grep -oE "text=\"$PAT\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  echo "tombol $1: $B" >> diag/tawaran-log.txt
  [ -z "$B" ] && return 1
  set -- $(echo "$B" | tr -c '0-9' ' ')
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
P=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep -oE "^ *[a-z0-9_.]+/" | tr -d ' /' | grep -E "calendar|deskclock|contacts|camera|webview_shell|messaging|dialer" | head -1)
echo "aplikasi uji: $P" > diag/tawaran-log.txt
adb shell pm uninstall -k --user 0 "$P" >> diag/tawaran-log.txt 2>&1
sleep 3
adb shell cmd package install-existing "$P" >> diag/tawaran-log.txt 2>&1
sleep 6
adb exec-out screencap -p > diag/tawaran-chip.png
tap_text "Aplikasi baru"; sleep 2
adb exec-out screencap -p > diag/tawaran-aplikasi.png
tap_text "Tambahkan" "Tambahkan"; sleep 4
adb exec-out screencap -p > diag/tawaran-ditambahkan.png
tap_text "⋮"; sleep 2
adb exec-out screencap -p > diag/menu-titik-tiga.png
adb shell input keyevent KEYCODE_BACK
adb logcat -d | grep -E "TAWARAN|ikon situs|pemantau" >> diag/tawaran-log.txt
exit 0
