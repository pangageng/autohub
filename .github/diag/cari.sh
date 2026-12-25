#!/bin/bash
# Uji kolom cari, perintah suara (tanpa AI), dan HP jadi joystick (di layar HP)
L=diag/cari-log.txt
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local B
  B=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | grep -oE "text=\"[^\"]*$1[^\"]*\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  echo "tombol $1: $B" >> $L
  [ -z "$B" ] && return 1
  set -- $(echo "$B" | tr -c '0-9' ' ')
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
adb shell am force-stop id.autohub.app
adb logcat -c
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es panel search >/dev/null
sleep 6
for c in n e t; do adb shell input text $c; sleep 0.7; done
sleep 3
adb logcat -d | grep -E "CARI " >> $L
adb exec-out screencap -p > diag/cari-ketik.png
adb shell dumpsys input_method | grep -E "mInputShown" >> $L
tap_text "Netflix" && sleep 6 && adb exec-out screencap -p > diag/cari-buka.png
adb shell am force-stop id.autohub.app
adb logcat -c
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es cmd "'buka file'" >/dev/null
sleep 9
adb exec-out screencap -p > diag/perintah-buka-file.png
adb logcat -d | grep -E "PERINTAH" >> $L
adb shell am force-stop id.autohub.app
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es cmd "'sebutkan voice command'" >/dev/null
sleep 8
adb exec-out screencap -p > diag/perintah-daftar.png
adb shell am force-stop id.autohub.app
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es cmd "'buat perintah santai untuk buka file'" >/dev/null
sleep 8
adb shell am force-stop id.autohub.app
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es cmd "'santai dong'" >/dev/null
sleep 8
adb exec-out screencap -p > diag/perintah-sendiri.png
adb logcat -d | grep -E "PERINTAH" >> $L
adb shell am force-stop id.autohub.app
adb shell am start -W -n id.autohub.app/.diag.DiagnosticActivity --es mode panel --es panel gamepad >/dev/null
sleep 6
adb exec-out screencap -p > diag/joystick.png
tap_text "Tata letak" && sleep 2 && adb exec-out screencap -p > diag/joystick-balap.png
tap_text "Atur tombol" && sleep 2 && adb exec-out screencap -p > diag/joystick-atur.png
adb shell am force-stop id.autohub.app
# Layanan sentuh mobil dimatikan sistem (seperti di HP pengguna): AutoHub harus menyalakannya sendiri saat dibuka
adb shell settings put secure enabled_accessibility_services "''"
adb logcat -c
adb shell am start -W -n id.autohub.app/.setup.MainActivity >/dev/null
sleep 10
echo "SENTUH-PULIH terdaftar: $(adb shell settings get secure enabled_accessibility_services)" >> $L
adb logcat -d | grep -E "layanan sentuh|SENTUH-PERBAIKI" >> $L
adb exec-out screencap -p > diag/sentuh-pulih.png
adb shell am force-stop id.autohub.app
