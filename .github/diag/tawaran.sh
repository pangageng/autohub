#!/bin/bash
# Uji: aplikasi baru terpasang -> AutoHub menawarkan "Tambahkan ke AutoHub?" dengan ikon aslinya
P=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep -oE "^ *[a-z0-9_.]+/" | tr -d ' /' | grep -E "calendar|deskclock|contacts|camera|webview_shell|messaging|dialer" | head -1)
echo "aplikasi uji: $P" > diag/tawaran-log.txt
adb shell pm uninstall -k --user 0 "$P" >> diag/tawaran-log.txt 2>&1
sleep 3
adb shell cmd package install-existing "$P" >> diag/tawaran-log.txt 2>&1
sleep 6
adb exec-out screencap -p > diag/tawaran-aplikasi.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
B=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | grep -oE 'text="Tambahkan"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
echo "tombol: $B" >> diag/tawaran-log.txt
if [ -n "$B" ]; then
  set -- $(echo "$B" | tr -c '0-9' ' ')
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
fi
sleep 4
adb exec-out screencap -p > diag/tawaran-ditambahkan.png
adb logcat -d | grep -E "TAWARAN|ikon situs|pemantau" >> diag/tawaran-log.txt
exit 0
