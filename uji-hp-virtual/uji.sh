#!/bin/bash
# Uji kelayakan: aplikasi HP dibuka di layar virtual milik shell (jalur scrcpy), bukan di layar HP.
H=uji-hp-virtual/hasil; mkdir -p $H
exec > >(tee $H/log-login.txt) 2>&1
S=/tmp/scrcpy/scrcpy
adb() { timeout 60 $(type -P adb) "$@"; }
buka_layar() { # nama
  $S --new-display=1280x720/160 --no-window --no-audio --video-codec=h264 --record=/tmp/$1.mkv > /tmp/$1.txt 2>&1 & SP=$!
  for i in $(seq 1 30); do sleep 1; ID=$(grep -o 'id=[0-9]*' /tmp/$1.txt | head -1 | cut -d= -f2); [ -n "$ID" ] && break; done
  echo "layar virtual: id=$ID"; [ -z "$ID" ] && cat /tmp/$1.txt
}
tutup_layar() { # nama: gambar terakhir disimpan
  kill -TERM $SP; for i in 1 2 3 4 5 6; do kill -0 $SP 2>/dev/null || break; sleep 1; done; kill -KILL $SP 2>/dev/null; wait $SP 2>/dev/null
  timeout 40 ffmpeg -loglevel error -y -sseof -0.5 -i /tmp/$1.mkv -update 1 $H/$1.png || timeout 40 ffmpeg -loglevel error -y -i /tmp/$1.mkv -update 1 $H/$1.png
}
di_mana() { # paket: di layar mana aktivitas teratasnya
  adb shell dumpsys activity activities | awk -v p="$1" '/^Display #/{d=$2} /^ *\* Hist/ && index($0,p"/") {print "   " p " ada di layar " d; f=1; exit} END{if(!f) print "   " p " tidak ditemukan"}'
}
adb install -r /tmp/tamu/tamu.apk
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard

if [ "$LENGKAP" = 1 ]; then
echo "== 1. aplikasi asli di layar virtual"
for p in com.android.chrome com.android.vending com.google.android.youtube com.google.android.apps.maps com.android.settings id.uji.tamu; do
  n=app-${p##*.}; adb logcat -c; buka_layar $n
  C=$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $p | tail -1 | tr -d '\r')
  adb shell am start -W --display $ID -n "'$C'" | grep -E "Status|Error|Warning|Exception"
  sleep 12; di_mana $p
  if [ $p = id.uji.tamu ]; then adb shell input -d $ID tap 640 360; sleep 2; adb logcat -d -s TAMU; fi
  if [ $p = com.android.settings ]; then adb shell input -d $ID tap 640 300; sleep 4; di_mana $p; fi
  adb exec-out screencap -p > $H/layar-hp-saat-$n.png
  tutup_layar $n
done

echo "== 2. aplikasi sudah terbuka di HP lalu dipindah ke layar virtual"
adb shell am start -W -n id.uji.tamu/.Layar >/dev/null; sleep 2; di_mana id.uji.tamu
buka_layar pindah; adb shell am start -W --display $ID -n id.uji.tamu/.Layar | grep -E "Status|Warning"; sleep 3; di_mana id.uji.tamu; tutup_layar pindah

echo "== 3. tautan dari satu aplikasi ke aplikasi lain"
buka_layar tautan
adb shell am start -W --display $ID -a android.intent.action.VIEW -d "'market://details?id=com.vidio.android'" | grep -E "Status|Activity|Error"
sleep 10; di_mana com.android.vending; tutup_layar tautan

echo "== 4. isi terlindungi (FLAG_SECURE)"
adb logcat -c; buka_layar aman; adb shell am start -W --display $ID -n id.uji.tamu/.Aman | grep Status; sleep 4; adb logcat -d -s TAMU; tutup_layar aman
adb shell dumpsys package com.android.shell | grep -E "CAPTURE_|INJECT_EVENTS|ADD_TRUSTED|CREATE_USERS|INTERACT_ACROSS" | sort -u

echo "== 5. layar HP dimatikan"
adb logcat -c; buka_layar hpmati; adb shell am start -W --display $ID -n id.uji.tamu/.Layar | grep Status; sleep 2
adb shell input keyevent KEYCODE_SLEEP; sleep 5
adb shell dumpsys power | grep -E "mWakefulness=|mWakefulnessRaw" ; adb shell dumpsys display | grep -E "mState=|state O(N|FF)" | head -8
adb shell input -d $ID tap 300 300; sleep 2; adb logcat -d -s TAMU; tutup_layar hpmati
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2

fi

echo "== 6. ruang terpisah (profil) khusus AutoHub"
adb uninstall id.uji.tamu
R=$(adb shell pm create-user --profileOf 0 --managed AutoHub | tr -d '\r'); echo "$R"; U=$(echo "$R" | grep -o '[0-9]*$')
if [ -n "$U" ]; then
  adb shell am start-user -w $U
  adb install -r --user $U /tmp/tamu/tamu.apk
  echo "di HP utama: [$(adb shell pm list packages --user 0 id.uji.tamu)] di ruang AutoHub: [$(adb shell pm list packages --user $U id.uji.tamu)]"
  echo "Play Store di ruang itu: [$(adb shell pm list packages --user $U com.android.vending)]"
  adb logcat -c; buka_layar profil; adb shell am start -W --user $U --display $ID -n id.uji.tamu/.Layar | grep -E "Status|Error|Exception"; sleep 3; adb logcat -d -s TAMU; di_mana id.uji.tamu; tutup_layar profil
  adb shell pm list users; adb shell dumpsys user | grep -A12 "UserInfo{$U" | grep -E "Type|State|Flags" 
  adb shell pm install-existing --user $U com.android.vending; adb shell pm install-existing --user $U com.google.android.gms; adb shell pm install-existing --user $U com.android.chrome
  adb shell pm enable --user $U com.android.vending
  echo "data ruang AutoHub: $(adb shell dumpsys package id.uji.tamu | grep -E 'User '$U':' | tr -d '\r')"
  buka_layar profil-play
  C=$(adb shell cmd package resolve-activity --user $U --brief -c android.intent.category.LAUNCHER com.android.vending | tail -1 | tr -d '\r')
  adb shell am start -W --user $U --display $ID -n "'$C'" | grep -E "Status|Error|Exception"; sleep 15; di_mana com.android.vending
  adb shell uiautomator dump --display-id $ID /sdcard/d.xml >/dev/null 2>&1
  XY=$(adb shell cat /sdcard/d.xml | tr '>' '\n' | grep -i 'text="sign in"' | grep -o 'bounds="[^"]*"' | tail -1 | grep -o '[0-9]*' | tr '\n' ' '); echo "tombol Sign in: $XY"
  if [ -n "$XY" ]; then set -- $XY; adb shell input -d $ID tap $((($1+$3)/2)) $((($2+$4)/2)); else adb shell input -d $ID tap 640 455; fi
  sleep 35; di_mana com.google.android.gms; adb exec-out screencap -p > $H/layar-hp-saat-login.png
  adb shell dumpsys activity activities | grep -E "^Display #|topResumedActivity|ResumedActivity" | head -20
  tutup_layar profil-play
  buka_layar profil-akun; adb shell am start -W --user $U --display $ID -a android.settings.ADD_ACCOUNT_SETTINGS | grep -E "Status|Error|Activity"; sleep 10
  adb shell dumpsys activity activities | grep -E "^Display #|ResumedActivity" | head; tutup_layar profil-akun
  buka_layar profil-chrome; adb shell am start -W --user $U --display $ID -n com.android.chrome/com.google.android.apps.chrome.Main | grep -E "Status|Error|Exception"; sleep 12; di_mana com.android.chrome; tutup_layar profil-chrome
fi
echo "== 7. setelah HP dinyalakan ulang"
adb reboot; sleep 20; timeout 120 $(type -P adb) wait-for-device; for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 15
adb shell pm list users; echo "masih terpasang di ruang AutoHub: [$(adb shell pm list packages --user $U id.uji.tamu)]"
echo "== selesai"; ls -la $H
