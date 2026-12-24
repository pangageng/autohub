#!/bin/bash
# Uji Ruang Virtual di dalam AutoHub: di layar HP, lalu di layar seperti mobil (kunci saat jalan, Netflix, layar HP mati).
# Izin shell dinyalakan langsung lewat adb sebagai ganti Wireless debugging.
H=${H:-diag}; mkdir -p "$H"; L=$H/ruang-log.txt; : > "$L"
ADB=$(type -P adb); adb() { timeout 90 "$ADB" "$@"; }
P=id.autohub.app; D=$P/.diag.DiagnosticActivity
GAGAL=0
tulis() { echo "$*" | tee -a "$L"; }
cek() { if [ "$2" = ya ]; then tulis "LULUS  $1"; else tulis "GAGAL  $1 ($3)"; GAGAL=1; fi; }
log() { adb logcat -d | grep -E "RUANG|FATAL|E AndroidRuntime" | cut -c1-300; }
ada() { log | grep -qE "$1" && echo ya || echo tidak; }
tunggu() { for i in $(seq 1 "$2"); do log | grep -qE "$1" && return 0; sleep 2; done; return 1; }
foto() { adb exec-out screencap -p > "$H/ruang-$1.png"; }
aksi() { adb shell am start --activity-single-top -n $D --es aksi "$1" --es nilai "'$2'" >/dev/null 2>&1; sleep "${3:-2}"; }
fotomobil() { aksi foto "$1" 1; adb pull "/sdcard/Android/data/$P/files/diag_ruang_$1.png" "$H/ruang-mobil-$1.png" >/dev/null; }
layar() { log | grep -oE "RUANG layar .* id=[0-9]+" | tail -1 | grep -oE "[0-9]+$"; }
atas() { adb shell dumpsys activity activities | awk -v d="Display #$(layar) " 'index($0,d){a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}'; }

adb shell wm size 1080x2400; adb shell wm density 420; sleep 4
adb shell am force-stop $P; adb logcat -G 8M; adb logcat -c
tulis "== layar HP"
adb shell am start -W -n $D --es mode ruang >/dev/null
tunggu "RUANG MULAI" 10
CMD=$(adb logcat -d | grep -o "RUANG MULAI .*" | head -1 | sed 's/RUANG MULAI //' | tr -d '\r')
adb shell "$CMD"
tunggu "RUANG tersambung=true" 20; cek "proses shell tersambung" "$(ada 'tersambung=true')" "$(adb shell cat /data/local/tmp/ruang.log | tail -5)"
sleep 6; foto hp-perkenalan
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local B; B=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | tr '>' '\n' | grep "text=\"$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  [ -z "$B" ] && { tulis "tombol $1 tidak ditemukan"; return 1; }
  set -- $(echo "$B" | tr -c '0-9' ' '); adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
tap "Buat Ruang Virtual"
tunggu "RUANG beranda [1-9]" 60; cek "ruang dibuat dan daftar aplikasi tampil" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -4)"
U=$(adb shell pm list users | grep RuangAutoHub | grep -oE '\{[0-9]+' | tr -d '{'); tulis "ruang=$U"
for p in com.google.android.apps.maps com.android.chrome; do adb shell pm install-existing --user "$U" $p >/dev/null; done
sleep 3; foto hp-daftar
tap "Play Store"; tunggu "RUANG terlihat .*vending" 20; cek "Play Store terbuka di layar virtual" "$(ada 'RUANG terlihat .*com.android.vending')" "$(log | tail -4)"
sleep 12; foto hp-playstore
adb shell input tap 420 $((63+58)); sleep 3; foto hp-kembali-daftar

tulis "== APK dari luar Play Store"
if [ -f apk-uji/baru.apk ] && [ -f apk-uji/lama.apk ]; then
  adb push apk-uji/baru.apk /data/local/tmp/baru.apk >/dev/null; adb push apk-uji/lama.apk /data/local/tmp/lama.apk >/dev/null
  tulis "belum ada di HP utama: $(adb shell pm install --user "$U" /data/local/tmp/lama.apk 2>&1 | tr '\n' ' ')"
  tulis "HP utama versi baru: $(adb shell pm install -r --user 0 /data/local/tmp/baru.apk 2>&1 | tr '\n' ' ')"
  adb shell pm uninstall --user "$U" id.autohub.ruang
  tulis "ruang versi lama, HP utama versi baru: $(adb shell pm install --user "$U" /data/local/tmp/lama.apk 2>&1 | tr '\n' ' ')"
  tulis "ruang versi sama: $(adb shell pm install --user "$U" /data/local/tmp/baru.apk 2>&1 | tr '\n' ' ')"
  adb shell pm uninstall id.autohub.ruang >/dev/null
fi

tulis "== AutoHub ditutup paksa: proses shell harus menyambung lagi sendiri"
adb shell am force-stop $P; sleep 4; adb logcat -c
tulis "== layar mobil 1280x720"
adb shell am start -W -n $D --es mode ruang --ez mobil true >/dev/null
tunggu "RUANG beranda [1-9]" 30; cek "menyambung lagi tanpa ADB" "$(ada 'RUANG beranda [1-9]')" "$(adb shell cat /data/local/tmp/ruang.log | tail -5)"
sleep 3; fotomobil daftar
aksi buka com.android.vending; tunggu "RUANG terlihat .*vending" 20; sleep 8; fotomobil playstore
A=$(atas); case "$A" in *vending*) R=ya;; *) R=tidak;; esac; cek "Play Store di layar mobil" $R "$A"
adb shell uiautomator dump --display-id "$(layar)" /sdcard/v.xml >/dev/null 2>&1
XY=$(adb shell cat /sdcard/v.xml | tr -d '\r' | tr '>' '\n' | grep -iE 'text="sign in"' | grep -oE 'bounds="[^"]*"' | tail -1 | grep -oE '[0-9]+' | tr '\n' ' '); tulis "tombol masuk: $XY"
set -- $XY
if [ $# = 4 ]; then
  T="$(( ($1+$3)/2 )),$(( ($2+$4)/2 + 44 ))"
  aksi jalan ya 3; fotomobil jalan-ditutup
  cek "mobil jalan: Play Store ditutup" "$(ada 'RUANG penutup=true')" "$(log | tail -3)"
  aksi ketuk "$T" 6; case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac; cek "mobil jalan: ketukan tidak tembus" $R "$(atas)"
  aksi jalan tidak 3; cek "mobil berhenti: penutup dibuka" "$(ada 'RUANG penutup=false')" "$(log | tail -3)"
  aksi ketuk "$T" 14; fotomobil masuk; case "$(atas)" in *vending*|"") R=tidak;; *) R=ya;; esac; cek "ketukan layar mobil sampai ke aplikasi" $R "$(atas)"
else cek "tombol masuk ditemukan" tidak "$(adb shell cat /sdcard/v.xml | head -c 300)"; fi
tulis "== dua jari dan tombol gamepad"
aksi duajari "" 2; N=$(adb shell dumpsys input | grep -A12 "TouchStatesByDisplay" | grep -oE "pointerIds?=[^,]*|pointers?=[^,]*" | head -4 | tr '\n' ' ')
adb shell dumpsys input | grep -iE "TouchStates|pointerId|touchingPointers" | cut -c1-240 | head -20 >> "$L"
sleep 5; adb shell dumpsys input | grep -E "RecentQueue" -A12 | cut -c1-260 >> "$L"; tulis "jari: $N"
tulis "== mobil jalan: Maps boleh, Chrome yang muncul di atasnya langsung ditutup"
aksi panel ruang 6; aksi jalan ya 2; aksi buka com.android.chrome 3; case "$(atas)" in *chrome*) R=tidak;; *) R=ya;; esac; cek "Chrome ditolak saat jalan" $R "$(atas)"
aksi buka com.google.android.apps.maps 12; fotomobil maps-jalan; cek "Maps tampil saat jalan" "$(ada 'terlihat \[com.google.android.apps.maps\] aman=true')" "$(log | tail -4)"
adb logcat -c
adb shell am start --user "$U" --display "$(adb shell dumpsys display | grep -oE 'Display [0-9]+: .*AutoHubRuang|mDisplayId=[0-9]+' | tail -1 | grep -oE '[0-9]+' | head -1)" -f 0x10200000 -a android.intent.action.VIEW -d https://example.com -n com.android.chrome/com.google.android.apps.chrome.Main >> "$L" 2>&1
sleep 4; fotomobil chrome-jalan; cek "Chrome di atas Maps ditutup" "$(ada 'RUANG penutup=true')" "$(log | tail -4)"
aksi jalan tidak 4; fotomobil chrome-parkir
tulis "== layar HP mati 60 detik, layar virtual harus tetap hidup"
adb shell settings put system screen_off_timeout 15000; adb shell input keyevent KEYCODE_SLEEP; sleep 60
adb shell dumpsys display | grep -E "AutoHubRuang" | grep -oE "AutoHubRuang.*(state|committedState) [A-Z]+" | head -2 | cut -c1-300 >> "$L"
case "$(adb shell dumpsys display | grep AutoHubRuang | grep -oE 'state (ON|OFF|DOZE)' | head -1)" in *ON) R=ya;; *) R=tidak;; esac; cek "layar virtual tetap menyala" $R "$(adb shell dumpsys display | grep AutoHubRuang | head -2 | cut -c1-300)"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell settings put system screen_off_timeout 1800000; sleep 3; fotomobil setelah-mati
tulis "== kembali ke daftar, beranda, buka lagi"
aksi beranda "" 3; fotomobil beranda; aksi panel ruang 6; fotomobil daftar-lagi
cek "buka lagi memakai layar yang sama" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -4)"
adb logcat -d | grep -E "RUANG|FATAL|AndroidRuntime" | cut -c1-300 >> "$L"; adb shell cat /data/local/tmp/ruang.log >> "$L"
[ "$(adb logcat -d | grep -cE 'FATAL EXCEPTION')" = 0 ] && R=ya || R=tidak; cek "tidak ada crash" $R ""
adb shell cat /sdcard/Android/data/$P/files/crash.txt 2>/dev/null | head -40 >> "$L"
[ $GAGAL = 0 ] && tulis "UJI RUANG LULUS" || tulis "UJI RUANG ADA YANG GAGAL"
adb shell am force-stop $P; adb shell wm size reset; adb shell wm density reset
exit $GAGAL
