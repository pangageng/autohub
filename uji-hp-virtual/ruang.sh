#!/bin/bash
# Uji aplikasi "Ruang Virtual (uji)": perintah shell dijalankan dari luar sebagai ganti Wireless debugging.
H=uji-hp-virtual/hasil; mkdir -p $H; rm -f $H/ruang-*
exec > >(tee $H/ruang-log.txt) 2>&1
ADB=$(type -P adb); adb() { timeout 60 $ADB "$@"; }
foto() { adb exec-out screencap -p > $H/ruang-$1.png; }
catatan() { adb logcat -d | grep -E "RUANG|FATAL|AndroidRuntime: " | cut -c1-400; }
adb shell wm size 1080x2400; adb shell wm density 420; sleep 5
adb install -r -g RuangVirtual-uji-*.apk
adb logcat -c
adb shell am start -W -n id.autohub.ruang/id.autohub.app.setup.MainActivity --ez uji true | grep Status
sleep 4
CMD=$(adb logcat -d | grep -o "RUANG MULAI .*" | head -1 | sed 's/RUANG MULAI //' | tr -d '\r')
echo "perintah: $CMD"
adb shell "$CMD"
for i in $(seq 1 40); do sleep 3; adb logcat -d | grep -q "RUANG buka" && break; adb logcat -d | grep -q "FATAL" && break; done
echo "--- ruang.log"; adb shell cat /data/local/tmp/ruang.log
sleep 15; catatan; foto play; BUKA=$(adb logcat -d | grep 'RUANG buka')
adb shell dumpsys activity activities | grep -E "^Display #|topResumedActivity" 
echo "--- ketuk Sign in lewat layar HP (diteruskan ke layar virtual)"
adb shell uiautomator dump --display-id $(adb logcat -d | grep -o 'RUANG layar .*OK [0-9]*' | tail -1 | grep -o '[0-9]*$') /sdcard/v.xml
adb shell cat /sdcard/v.xml | tr '>' '\n' | grep -o 'text="[^"]\+".*bounds="[^"]*"' | sed 's/ resource-id.*bounds/ bounds/' | head -20
XY=$(adb shell cat /sdcard/v.xml | tr '>' '\n' | grep -i 'text="sign in"' | grep -o 'bounds="[^"]*"' | tail -1 | grep -o '[0-9]*' | tr '\n' ' '); echo "tombol: $XY"
adb shell dumpsys window windows | grep -E "id.autohub.ruang.*RuangActivity|mGivenContentInsets|frame=" | head -4
if [ -n "$XY" ]; then set -- $XY; X=$((($1+$3)/2)); Y=$((($2+$4)/2)); else X=540; Y=1420; fi
adb shell input tap $X $((Y+63)); sleep 40; foto login; adb logcat -d | grep -E "START u|Displayed|GmsAuth|AccountManager|MinuteMaid|DISALLOW|Finsky.*(sign|account)" | tail -25 | cut -c1-300; adb shell dumpsys user | grep -A40 "UserInfo{10" | grep -i -A8 restrict | head -20; catatan | tail -5
adb shell dumpsys activity activities | grep -E "^Display #|topResumedActivity"
echo "--- keyboard: ketuk kolom email, ketik lewat tombol di layar"
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell input tap 540 830; sleep 6; foto keyboard
adb shell dumpsys input_method | grep -E "mInputShown|mCurTokenDisplayId" | head -3
adb logcat -c
n=0; for x in 160 270 380 480 590; do n=$((n+1)); adb shell input tap $x 1440; sleep 2; foto ketik$n; done
adb logcat -d | grep -E "START u|finish|Force stopping|Killing|died|Exception|Input[MD]|ImeTracker|focus|Focus|RUANG|Minute" | grep -v "SystemServerTiming" | head -90 | cut -c1-260 > $H/ruang-ketik-log.txt
echo "--- keyboard di aplikasi lain (Setelan ruang: Chrome, kolom alamat)"
adb shell am start --user 10 --display 2 -f 0x10200000 -a android.intent.action.VIEW -d https://example.com -n com.android.chrome/com.google.android.apps.chrome.Main; sleep 12; foto chrome
echo "--- tombol Beranda dan Kembali"
adb shell input tap 563 1857; sleep 3; foto beranda
adb shell input tap 325 1857; sleep 3; catatan | tail -2
echo "--- layar HP mati lalu nyala"
adb shell input keyevent KEYCODE_SLEEP; sleep 3; adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 6; foto nyala; catatan | tail -4
adb logcat -d | grep -q "FATAL" && echo "ADA CRASH"
echo "$BUKA" | grep -q "OK" || { echo "UJI GAGAL"; exit 1; }
echo "UJI SELESAI"
