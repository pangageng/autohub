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
# Kenapa sistem menutup atau memulai ulang sebuah aplikasi
sistem() { adb logcat -d -b main,system,events | grep -E "$1" | grep -E "Killing|has died|Force stop|am_kill|am_proc_died|am_proc_start|wm_finish_activity|wm_destroy|wm_task_removed|wm_task_moved|START u|am_crash|removeTask|ANR|lowmemorykiller|installPackageLI" | tail -${2:-25} | cut -c1-260 | tee -a "$L"; }
foto() { adb exec-out screencap -p > "$H/ruang-$1.png"; }
aksi() { adb shell am start --activity-single-top -n $D --es aksi "$1" --es nilai "'$2'" >/dev/null 2>&1; sleep "${3:-2}"; }
fotomobil() { aksi foto "$1" 1; adb pull "/sdcard/Android/data/$P/files/diag_ruang_$1.png" "$H/ruang-mobil-$1.png" >/dev/null; }
# Tinggi area aplikasi di layar mobil tiruan 1280x720 (tanpa baris bawah)
tinggipanel() { local T; T=$(log | grep -oE "panel=1280x[0-9]+" | tail -1); echo "${T:-panel=1280x684}" | grep -oE "[0-9]+$"; }
layar() { log | grep -oE "RUANG layar .* id=[0-9]+" | tail -1 | grep -oE "[0-9]+$"; }
atas() { adb shell dumpsys activity activities | awk -v d="Display #$(layar) " 'index($0,d){a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}'; }

adb shell wm size 1080x2400; adb shell wm density 420; sleep 4
adb shell am force-stop $P; adb logcat -G 8M; adb logcat -c; adb shell settings put global hide_error_dialogs 1; adb shell settings put secure immersive_mode_confirmations confirmed
# Kotak "sistem tidak merespons" (emulator kelebihan beban) disembunyikan supaya tidak menutupi uji, tapi tetap dicatat dengan bebannya
anr() { adb shell dumpsys activity lastanr 2>/dev/null | head -45 | cut -c1-200; }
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
# Izin shell mati di dua titik penyiapan (terjadi di POCO F6): harus dilanjutkan sendiri sampai selesai
bunuh() { for i in $(seq 1 150); do adb logcat -d | grep -q "$1" && { adb shell pkill -f ruang.RuangServer; tulis "dibunuh saat: $1"; sleep 1; adb shell "$CMD"; return; }; sleep 0.2; done; tulis "tidak sempat dibunuh saat: $1"; }
tap "Buat Ruang Virtual"
bunuh "RUANG langkah menyalakan"
tunggu "RUANG beranda [1-9]" 60; cek "ruang dibuat dan daftar aplikasi tampil" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -4)"
cek "penyiapan dilanjutkan walau izin shell mati di tengah" "$([ "$(log | grep -c 'proses shell berhenti')" -ge 1 ] && ada 'RUANG beranda [1-9]')" "$(log | tail -25)"
U=$(adb shell pm list users | grep RuangAutoHub | grep -oE '\{[0-9]+' | tr -d '{'); tulis "ruang=$U"
for p in com.google.android.apps.maps com.android.chrome; do adb shell pm install-existing --user "$U" $p >/dev/null; done
sleep 3
# Hanya di emulator: ADB-nya lewat jaringan, jadi sambungan AutoHub memunculkan kotak izin USB debugging. Ditolak seperti pengguna menekan Cancel.
for k in 1 2 3; do adb shell dumpsys activity activities | grep -m1 topResumedActivity | grep -q UsbDebugging || break; tulis "kotak izin USB debugging emulator ditutup"; tap Cancel; sleep 2; done; foto hp-daftar
tap "Play Store"; tunggu "RUANG terlihat .*vending" 20; cek "Play Store terbuka di layar virtual" "$(ada 'RUANG terlihat .*com.android.vending')" "$(log | tail -4)"
sleep 12; foto hp-playstore
nav() { adb shell input tap "$1" $((1920-60)); sleep "${2:-3}"; }
nav 285; foto hp-pilihan; R=$(ada 'RUANG pilihan \[.*vending')
if [ $R = tidak ] && adb logcat -d | grep -q "stop com.android.vending due to"; then tulis "Play Store sedang diperbarui sistem, diulang"
  sleep 20; nav 540; tap "Play Store"; sleep 15; foto hp-playstore; nav 285; foto hp-pilihan; R=$(ada 'RUANG pilihan \[.*vending'); fi
if [ $R = tidak ] && [ "$(ada 'dibuat ulang, dilanjutkan ke')" = ya ]; then tulis "layar AutoHub dibuat ulang tepat saat diketuk, diulang"; sleep 6; nav 285; foto hp-pilihan; R=$(ada 'RUANG pilihan \[.*vending'); fi
cek "kotak pindah aplikasi menampilkan Play Store" $R "$(log | tail -45)"; [ $R = ya ] || sistem vending
# Android mengubah setelan layar atau membuat ulang layar AutoHub saat aplikasi terbuka: aplikasinya harus tetap tampil
nav 540; tap "Play Store"; sleep 8; S0=$(log | grep -c "RUANG siap dalam"); adb shell cmd uimode night yes >/dev/null; sleep 5; S1=$(log | grep -c "RUANG siap dalam")
[ "$S0" = "$S1" ] && R=ya || R=tidak; cek "mode gelap HP berganti: aplikasi tetap terbuka" $R "$S0 $S1 $(log | tail -8)"; adb shell cmd uimode night no >/dev/null; sleep 3
depan() { adb shell dumpsys activity activities | awk '/^Display #0 /{a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}'; }
case "$(depan)" in *"$P"*) ;; *) tulis "AutoHub tidak lagi di depan: $(depan)"; adb logcat -d -b crash | tail -20 | cut -c1-200 | tee -a "$L"; sistem "$P|webview|nexuslauncher" 40
  cek "AutoHub tidak crash saat aplikasi ruang tampil" "$(ada 'FATAL' | sed 's/ya/x/;s/tidak/ya/;s/x/tidak/')" "$(log | tail -12)"; adb shell am start -W -n $D --es mode ruang >/dev/null; sleep 8; tap "Play Store"; sleep 8;; esac
W0=$(log | grep -c "RUANG buka com.android.vending"); adb shell "settings put secure theme_customization_overlay_packages '{\"android.theme.customization.system_palette\":\"FF0000\",\"android.theme.customization.accent_color\":\"FF0000\",\"android.theme.customization.color_source\":\"preset\"}'"; sleep 12
S2=$(log | grep -c "RUANG siap dalam"); tulis "layar dibuat ulang: $((S2-S1)) kali"; if [ "$S2" -gt "$S1" ]; then [ "$(ada 'dibuat ulang, dilanjutkan ke')" = ya ] && [ "$(log | grep -c 'RUANG buka com.android.vending')" -gt "$W0" ] && R=ya || R=tidak; cek "layar AutoHub dibuat ulang: kembali ke aplikasi" $R "$(log | tail -12)"; fi; foto hp-dibuat-ulang; nav 285
nav 540; foto hp-beranda; nav 1022; foto hp-menu; nav 1022 1
U0=$(adb shell pm list users | grep RuangAutoHub); tap "Semua"; sleep 2; foto hp-semua; nav 795; foto hp-beranda2
tulis "== keluar lalu masuk lagi 3 kali: ruang harus sama dan data tetap ada"
adb shell "run-as com.android.shell true" >/dev/null 2>&1; adb shell settings --user "$U" put secure autohub_uji tetap
adb shell "kill -10 \$(ps -A -o PID,ARGS | grep [R]uangServer | awk '{print \$1}')"; sleep 2 # SIGUSR1 = bersihkan memori, seperti setelah lama dipakai
for k in 1 2 3; do adb shell am force-stop $P; adb shell am start -W -n $D --es mode ruang >/dev/null; sleep 9; done; foto hp-masuk-lagi
[ "$(adb shell pm list users | grep RuangAutoHub | cut -d' ' -f1)" = "$(echo "$U0" | cut -d' ' -f1)" ] && [ "$(adb shell pm list users | grep -c RuangAutoHub)" = 1 ] && [ "$(adb shell settings --user "$U" get secure autohub_uji | tr -d '\r')" = tetap ] && R=ya || R=tidak
cek "ruang yang sama dipakai lagi" $R "$(adb shell pm list users)"; cek "tidak minta membuat ruang lagi" "$([ "$(ada 'tersimpan=[0-9]+ dipakai=null')" = tidak ] && [ "$(log | grep -cE 'tersimpan=[0-9]+ dipakai=[0-9]+')" -ge 3 ] && echo ya || echo tidak)" "$(log | grep dipakai)"
W=$(log | grep -oE "siap dalam [0-9]+" | grep -oE "[0-9]+$" | tail -3 | sort -n | tr '\n' ' '); tulis "waktu buka (ms): $W"; [ "$(echo $W | awk '{print ($NF>0 && $NF<=5000)?1:0}')" = 1 ] && R=ya || R=tidak; cek "terbuka lagi paling lama 5 detik" $R "$W"
tulis "== ruang yang penyiapannya terputus (Play Store belum ada) dilengkapi saat dibuka"
adb shell am force-stop $P; adb shell pm uninstall --user "$U" com.android.vending | tee -a "$L"; adb logcat -c
adb shell am start -W -n $D --es mode ruang >/dev/null; bunuh "RUANG langkah memasang com.android.vending"; tunggu "RUANG beranda [1-9]" 20
cek "ruang setengah jadi dilengkapi, nomornya tetap" "$([ "$(ada "dipakai=$U")" = ya ] && adb shell pm list packages -e --user "$U" com.android.vending | grep -q vending && ada 'RUANG beranda [1-9]')" "$(log | tail -8)"
tulis "== ruang dalam keadaan mati: dinyalakan lagi saat dibuka"
adb shell am force-stop $P; tulis "$(adb shell am stop-user -w -f "$U" 2>&1) $(adb shell am get-started-user-state "$U" 2>&1)"; adb logcat -c
adb shell am start -W -n $D --es mode ruang >/dev/null; tunggu "RUANG beranda [1-9]" 20
cek "ruang yang mati dinyalakan lagi, isinya tetap" "$([ "$(ada 'RUANG langkah menyalakan')" = ya ] && [ "$(adb shell settings --user "$U" get secure autohub_uji | tr -d '\r')" = tetap ] && ada 'RUANG beranda [1-9]')" "$(log | tail -12)"
log | grep -E "jeda|keadaan" | head -6 | tee -a "$L"
tulis "== apakah ruang kedua bisa dibuat"
adb shell getprop | grep -iE "max_(profiles|users)" >> "$L"; tulis "max-users: $(adb shell pm get-max-users)"
tulis "profil kedua: $(adb shell pm create-user --profileOf 0 --managed RuangUji2 2>&1 | tr '\n' ' ')"
adb shell setprop fw.sys.max_profiles 5 2>&1 | tee -a "$L"; tulis "setelah setprop: $(adb shell getprop fw.sys.max_profiles) $(adb shell pm create-user --profileOf 0 --managed RuangUji2 2>&1 | tr '\n' ' ')"
tulis "profil klon: $(adb shell pm create-user --profileOf 0 --user-type android.os.usertype.profile.CLONE RuangUji3 2>&1 | tr '\n' ' ')"
K=$(adb shell pm list users | grep RuangUji3 | grep -oE '\{[0-9]+' | tr -d '{')
if [ -n "$K" ]; then adb shell am start-user -w "$K" | tee -a "$L"; for p in com.google.android.gsf com.google.android.gms com.android.vending; do tulis "klon $p: $(adb shell pm install-existing --user "$K" $p 2>&1)"; done
  tulis "klon buka: $(adb shell am start --user "$K" -n com.android.vending/.AssetBrowserActivity 2>&1 | tr '\n' ' ')"; sleep 12; foto klon; fi
for n in RuangUji2 RuangUji3; do X=$(adb shell pm list users | grep $n | grep -oE '\{[0-9]+' | tr -d '{'); [ -n "$X" ] && adb shell pm remove-user "$X"; done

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

# Uji pendek (pesan commit berisi [ketik]): seberapa sering keyboard muncul dari satu ketukan setelah layar HP dipakai
if [ "$HANYA" = ketik ]; then
  tap "Play Store"; sleep 10
  adb shell am start -W -f 0x10008000 -n $D --es mode ruang --ez mobil true >/dev/null; sleep 12; aksi buka com.android.vending 12; fotomobil ketik-awal
  [ -z "$(layar)" ] && { tulis "layar virtual tidak ada"; log | tail -40 | tee -a "$L"; exit 1; }
  adb shell am start --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiKetikActivity; sleep 5
  N=0; for k in 1 2 3 4 5 6 7 8 9 10 11 12; do adb logcat -c; aksi ketikcepat "" 6; adb shell dumpsys input_method | grep -E "mInputShown|mCurTokenDisplayId" | tr '\n' ' '; sleep 18
    B=$(log | grep -c "RUANG BIDANG"); HU=$(log | grep 'RUANG KETIK panjang' | tail -1 | grep -oE '[0-9]+$'); tulis "putaran $k: huruf=$HU, ketukan sampai $B dari 3"
    if [ "$B" = 3 ]; then N=$((N+1)); else adb logcat -d -b main,system,events | grep -E "ImeTracker|InputMethodManager|RUANG|input_focus|imf_|wm_set_resumed|wm_focused|wm_finish|am_proc|LatinIME|InputMethodService" | grep -v "RUANG BIDANG" | cut -c1-230 | awk '/uji ketikcepat/{a=1} {b[NR%12]=$0} a&&!m{for(i=NR+1;i<=NR+12;i++)if(b[i%12]!="")print b[i%12];m=1;next} m&&++n<45' | tee -a "$L"; fi
    case "$(atas)" in *UjiKetik*) ;; *) adb shell am start --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiKetikActivity >/dev/null 2>&1; sleep 3;; esac; done
  tulis "keyboard muncul dan sentuhan tetap sampai: $N dari 12"
  adb shell cat /data/local/tmp/ruang.log | tail -20 | tee -a "$L"; exit 0
fi
tulis "== game yang mengunci ukuran gambarnya: utuh di HP dan mobil, ketukan tepat"
# Ketuk dekat empat sudut gambar yang terlihat di area mobil 1280x674, bandingkan dengan titik yang diterima game
sudut() { local UK DL R=ya t DAPAT HARUS; UK=$(log | grep -oE "RUANG KUNCI [0-9]+x[0-9]+" | tail -1); UK=${UK#RUANG KUNCI }; case "$UK" in *x*) ;; *) R=tidak;; esac
  DL=$(log | grep -oE "RUANG layar [0-9]+x[0-9]+" | tail -1); DL=${DL#RUANG layar }; TP=$(tinggipanel)
  for t in 0.02,0.03 0.98,0.03 0.02,0.97 0.98,0.97; do
    set -- $(echo "$t ${UK:-1x1} ${DL:-1x1} $TP" | awk '{split($1,t,",");split($2,u,"x");split($3,d,"x"); s=1280/d[1]; if($4/d[2]<s)s=$4/d[2]; x=int((1280-d[1]*s)/2+t[1]*u[1]*s); y=int(($4-d[2]*s)/2+t[2]*u[2]*s); printf "%d,%d %d %d",x,y,t[1]*u[1],t[2]*u[2]}')
    aksi ketuk "$1" 2; DAPAT=$(log | grep -oE "RUANG TITIK .*" | tail -1); tulis "$NAMA gambar=$UK layar=$DL ketuk $1 seharusnya $2 $3 dapat $DAPAT"
    echo "$2 $3 ${DAPAT#RUANG TITIK }" | awk '{exit !(NF==4 && ($1-$3)^2<=64 && ($2-$4)^2<=64)}' || R=tidak; done
  cek "$NAMA" $R "$UK $(log | grep 'RUANG layar' | tail -3)"; }
adb shell pm install-existing --user "$U" $P >/dev/null
tap "Play Store"; sleep 8
adb shell am start --user "$U" --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiKunciActivity >> "$L" 2>&1; sleep 6; foto hp-game
tulis "di HP: $(log | grep 'RUANG KUNCI\|RUANG layar' | tail -3)"
adb shell am start -W -f 0x10008000 -n $D --es mode ruang --ez mobil true >/dev/null; sleep 12
aksi buka $P/.diag.UjiKunciActivity 7; fotomobil game-dari-hp; NAMA="game dari HP utuh di mobil"; sudut
aksi tomboljoystick "" 9; foto hp-joystick; adb shell dumpsys activity activities | awk '/^Display #0 /{a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}' | grep -q PhoneHubActivity && R=ya || R=tidak; cek "tombol joystick di mobil membuka joystick di HP" $R "$(log | grep joystick | tail -2)"
# Gambar game harus terlihat di HP, dan jari sungguhan di HP harus sampai ke titik yang sama di game
G=$(log | grep -oE "JOYSTICK-RUANG gambar .* OK true" | tail -1); set -- $(echo "$G" | sed 's/.*gambar //; s/x/ /; s/ di / /; s/: OK.*//'); tulis "$G"
if [ $# = 6 ]; then
  adb exec-out screencap > /tmp/hp.raw; W1=$(python3 - "$@" <<'PY'
import struct,sys
d=open('/tmp/hp.raw','rb').read(); w,h=struct.unpack('<II',d[:8]); o=len(d)-w*h*4
gw,gh,x,y,lw,lh=map(int,sys.argv[1:])
def t(a,b): i=o+4*((y+int(b*lh))*w+x+int(a*lw)); return tuple(d[i:i+3])
harus=[(.5,.5,(255,194,60)),(.04,.06,(224,32,32)),(.96,.06,(32,160,32)),(.04,.94,(32,80,224)),(.96,.94,(0,0,0))]
print('ya' if all(max(abs(p-q) for p,q in zip(t(a,b),c))<40 for a,b,c in harus) else 'tidak '+str([t(a,b) for a,b,_ in harus]))
PY
); cek "joystick: gambar game utuh di HP" "$W1" "$G"
  R=ya; for t in "25 60" "80 30" "50 90"; do set -- "$1" "$2" "$3" "$4" "$5" "$6" $t; adb shell input -d 0 tap $(($3+$5*$7/100)) $(($4+$6*$8/100)); sleep 1; TT=$(log | grep -oE "RUANG TITIK .*" | tail -1); tulis "HP $t% -> $TT dari $1x$2"
    echo "$TT $(($1*$7/100)) $(($2*$8/100))" | awk '{exit !(NF==6 && ($3-$5)^2<=36 && ($4-$6)^2<=36)}' || R=tidak; shift 6; shift 2; set -- $(echo "$G" | sed 's/.*gambar //; s/x/ /; s/ di / /; s/: OK.*//'); done
  cek "joystick: jari di HP sampai ke titik yang sama" $R "$TT"
  adb shell input -d 0 swipe $(($3+$5/2)) $(($4+$6/2)) $(($3+$5/2)) $(($4+$6/2)) 2500; sleep 1; T9=$(log | grep -oE "RUANG LEPAS .*" | tail -1); echo "$T9" | awk '{exit !($3>=2200 && $3<=3200)}' && R=ya || R=tidak; cek "joystick: tombol game bisa ditahan" $R "$T9"
  adb shell input gamepad -d 0 keyevent KEYCODE_BUTTON_A; sleep 1; [ "$(ada 'RUANG TOMBOL 96 turun')" = ya ] && [ "$(ada 'RUANG TOMBOL 96 naik')" = ya ] && R=ya || R=tidak; cek "joystick: gamepad yang tersambung ke HP sampai ke game" $R "$(log | grep 'TOMBOL\|JOYSTICK' | tail -4)"
  tulis "jeda jari HP sampai game: $(log | grep -oE 'RUANG JEDA [0-9]+ ms' | tail -4 | tr '\n' ' ')"
else cek "joystick: gambar game tampil di HP" tidak "$(log | grep JOYSTICK | tail -4)"; fi
adb shell am start --activity-single-top --activity-clear-top -n $D --es aksi keadaanvideo >/dev/null 2>&1; sleep 4
aksi hp "" 6; tap "Play Store"; sleep 6; foto hp-rebut; adb shell am start --activity-single-top --activity-clear-top -n $D --es aksi beranda >/dev/null 2>&1; sleep 4; aksi beranda "" 3; aksi panel ruang 6
aksi buka $P/.diag.UjiKunciActivity 7; fotomobil game-kembali; NAMA="game utuh lagi setelah dipakai HP"; sudut
aksi buka com.android.vending 8; A=$(log | grep -oE "RUANG layar [0-9]+x[0-9]+" | tail -1); [ "$A" = "RUANG layar 1280x$(tinggipanel)" ] && R=ya || R=tidak; cek "aplikasi biasa tetap memakai seluruh panel" $R "$A"; fotomobil sesudah-game
adb shell am force-stop --user "$U" $P; sleep 3
aksi buka $P/.diag.UjiKunciActivity 7; fotomobil game-dari-mobil; adb logcat -d | grep -q "MIRROR-SUARA minta fokus hasil=1" && adb shell dumpsys audio | grep -A 6 "Audio Focus stack" | grep -q "$P" && R=ya || R=tidak; cek "jalur suara mobil dibuka untuk game" $R "$(adb logcat -d | grep MIRROR-SUARA | tail -3)"; NAMA="game dibuka baru dari mobil utuh"; sudut
T0=$(log | grep -oE "RUANG LEPAS .*" | tail -1); tulis "$T0"; echo "$T0" | awk '{exit !($3>=60)}' && R=ya || R=tidak; cek "ketukan cukup lama untuk dibaca game" $R "$T0"
J0=$(log | grep -c "RUANG TITIK"); aksi kemudi "" 6; J1=$(log | grep -c "RUANG TITIK"); T3=$(log | grep -oE "RUANG LEPAS .*" | tail -1); tulis "kemudi: $((J1-J0)) jari pertama, $T3, $(log | grep -oE 'RUANG JARI .*' | tail -1)"
[ $((J1-J0)) = 1 ] && [ "$(ada 'RUANG JARI 2')" = ya ] && echo "$T3" | awk '{exit !($3>=1500 && $3<=2600)}' && R=ya || R=tidak; cek "ketukan panjang: kemudi tetap ditahan, jari kedua ikut" $R "$T3"
aksi gesermobil "-200,0,400,300" 4; T1=$(log | grep -oE "RUANG TITIK .*" | tail -2 | tr '\n' ' '); T2=$(log | grep -oE "RUANG LEPAS .*" | tail -1); tulis "geser dari ketukan: $T1 $T2"
echo "$T1 $T2" | awk '{exit !(($3-$7)^2<=64 && ($4-$8)^2<=64 && $13>300)}' && R=ya || R=tidak; cek "geseran di game mulai dari titik yang diketuk" $R "$T1 $T2"
aksi buka $P/.diag.UjiLayarHpActivity 7; fotomobil game-ukuran-hp; NAMA="game yang memakai ukuran layar HP utuh"; sudut
tulis "== game yang dibuka pertama kali setelah ruang menyala ulang mendapat ukuran HP"
adb logcat -d | grep -E "RUANG" | cut -c1-300 >> "$L"; aksi beranda "" 2; adb logcat -c; adb shell pkill -f ruang.RuangServer; sleep 1; adb shell "$CMD"; aksi panel ruang 3; tunggu "RUANG beranda [1-9]" 15
aksi buka $P/.diag.UjiLayarHpActivity 7; fotomobil game-pertama; A=$(log | grep -oE "RUANG layar [0-9]+x[0-9]+" | tail -1 | grep -oE "[0-9]+$"); [ "${A:-0}" -ge 1000 ] && R=ya || R=tidak; cek "game pertama setelah ruang menyala mendapat ukuran HP" $R "$(log | grep 'RUANG layar\|RUANG buka' | tail -4)"
adb logcat -d | grep -E "RUANG" | cut -c1-300 >> "$L"
adb shell am force-stop $P; adb shell pm uninstall --user "$U" $P >/dev/null

tulis "== AutoHub ditutup paksa: proses shell harus menyambung lagi sendiri"
adb shell am force-stop $P; sleep 4; adb logcat -c
tulis "== layar mobil 1280x720"
adb shell am start -W -n $D --es mode ruang --ez mobil true >/dev/null
tunggu "RUANG beranda [1-9]" 30; cek "menyambung lagi tanpa ADB" "$(ada 'RUANG beranda [1-9]')" "$(adb shell cat /data/local/tmp/ruang.log | tail -5)"
sleep 3; fotomobil daftar
if [ -f apk-uji/baru.apk ]; then adb push apk-uji/baru.apk /data/local/tmp/baru.apk >/dev/null; adb shell pm install -r --user 0 /data/local/tmp/baru.apk >/dev/null; sleep 2
  aksi beranda "" 3; fotomobil tawaran-chip; aksi tekan "📲 Aplikasi baru" 2; fotomobil tawaran; aksi tekan Tambahkan 1; tunggu "RUANG tambah id.autohub.ruang" 15; sleep 2; fotomobil tambah; adb shell pm list packages -e --user "$U" id.autohub.ruang | grep -q ruang && [ "$(ada 'RUANG tambah id.autohub.ruang')" = ya ] && R=ya || R=tidak; cek "tawaran aplikasi baru memasukkannya ke ruang" $R "$(adb logcat -d | grep -E 'TAWARAN|RUANG (tambah|tekan|permintaan)' | tail -5)"
  adb shell pm uninstall --user "$U" id.autohub.ruang >/dev/null; sleep 2; aksi minta "buka:id.autohub.ruang" 1; tunggu "RUANG buka id.autohub.ruang: OK" 20; sleep 3
  # Kotak izin milik aplikasi itu bisa langsung menutupinya, jadi seluruh tumpukan di layar ruang yang diperiksa
  adb shell dumpsys activity activities | awk -v d="Display #$(layar) " 'index($0,d){a=1;next} /^Display #/{a=0} a' | grep -qE "ActivityRecord\{[^ ]+ u$U id.autohub.ruang/" && R=ya || R=tidak
  cek "aplikasi HP ditambahkan lalu langsung terbuka di ruang" $R "$(atas) $(log | tail -8)"; sleep 2; fotomobil langsung-buka
  adb shell pm uninstall id.autohub.ruang >/dev/null; fi
# Ikon aplikasi HP di layar utama AutoHub: aplikasi yang belum ada di ruang ditambahkan lalu langsung terbuka di sana
ikonhp() { adb shell cmd package query-activities --brief --user "$1" -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep -oE '[A-Za-z0-9_.]+/' | tr -d / | sort -u; }
BARU=$(comm -23 <(ikonhp 0) <(ikonhp "$U") | grep -v autohub | grep -E 'calendar|clock|contacts|photos|messaging|dialer|settings' | head -1); tulis "aplikasi HP yang belum ada di ruang: $BARU"
aksi pintasan "$BARU" 1; tunggu "RUANG tambah $BARU" 20; sleep 3; [ "$(ada "RUANG permintaan buka:$BARU")" = ya ] && { case "$(atas)" in *"$BARU"*) true;; *) log | grep -q "RUANG $BARU tidak bisa dipakai di ruang";; esac; } && R=ya || R=tidak; cek "ikon di layar utama menuju Ruang Virtual, atau dijelaskan bila tidak bisa" $R "$BARU $(atas) $(log | tail -8)"; fotomobil pintasan
aksi beranda "" 2; aksi panel apps 3; fotomobil tambah-aplikasi; aksi tekan "📱  Aplikasi dari HP ke Ruang Virtual" 6; cek "daftar aplikasi HP terbuka dari Tambah Aplikasi" "$(ada 'RUANG permintaan daftar-hp')" "$(log | tail -5)"; fotomobil daftar-hp
aksi beranda "" 2; aksi panel ruang 6
aksi buka com.android.vending; tunggu "RUANG terlihat .*vending" 20; sleep 8; fotomobil playstore
A=$(atas); case "$A" in *vending*) R=ya;; *) R=tidak;; esac; cek "Play Store di layar mobil" $R "$A $(log | tail -25)"
aksi ucapan "game balap" 8; fotomobil ucapan; adb logcat -d | grep -q "START u.*market://search" && R=ya || R=tidak; cek "hasil ucapan dicari di Play Store" $R "$(log | grep ucapan | tail -2)"
T="640,444" # tombol Sign in Play Store di layar 1280x720
if true; then
  aksi jalan ya 3; fotomobil jalan-ditutup
  cek "mobil jalan: Play Store ditutup" "$(ada 'RUANG penutup=true')" "$(log | tail -3)"
  T="640,300"; hitung() { adb logcat -d | grep -cE "$1"; }
  B=$(hitung "RUANG sentuhan diteruskan"); aksi ketuk "$T" 3; aksi ketuk "$T" 3; N=$(hitung "RUANG sentuhan diteruskan"); [ "$N" = "$B" ] && [ "$(log | grep -oE 'RUANG penutup=(true|false)' | tail -1)" = "RUANG penutup=true" ] && R=ya || R=tidak
  cek "mobil jalan: ketukan tidak tembus" $R "$B $N $(log | tail -3)"
  aksi jalan tidak 3; cek "mobil berhenti: penutup dibuka" "$(ada 'RUANG penutup=false')" "$(log | tail -3)"
  # Setelan dipakai karena Play Store dan Maps di emulator sering ditutup sistem yang memperbarui diri
  adb shell am start --user "$U" --display "$(layar)" -f 0x10008000 -a android.settings.SETTINGS >> "$L" 2>&1; sleep 8
  B=$(hitung "START u.*(SubSettings|NetworkDashboard)"); aksi ketuk "$T" 6; fotomobil masuk; N=$(hitung "START u.*(SubSettings|NetworkDashboard)"); [ "$N" -gt "$B" ] && [ "$(ada 'RUANG sentuhan diteruskan: OK true')" = ya ] && R=ya || R=tidak
  cek "ketukan layar mobil sampai ke aplikasi" $R "$B $N $(atas)"; [ $R = ya ] || sistem "settings"
  # Mengetik lama lalu mengetuk aplikasi lagi, tiga putaran (Play Store di mobil macet setelah mengetik)
  adb shell am start --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiKetikActivity >> "$L" 2>&1; sleep 5; R=ya; bidang() { log | grep -c "RUANG BIDANG"; }
  pidketik() { adb shell pidof com.google.android.inputmethod.latin | tr -d "\r"; }; ULANG=0
  for k in 1 2 3; do N0=$(bidang); K0=$(pidketik); aksi ketikcepat "" 8; sleep 16; K1=$(pidketik)
    # Proses keyboard dimatikan sistem di tengah putaran (memori emulator habis): diulang sekali, dan dicatat
    [ "$K0" != "$K1" ] && [ $ULANG = 0 ] && { tulis "putaran $k diulang: proses keyboard berganti $K0 -> $K1"; sistem inputmethod 8; ULANG=1; adb shell am start --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiKetikActivity >/dev/null 2>&1; sleep 4; N0=$(bidang); aksi ketikcepat "" 8; sleep 16; }
    N1=$(bidang); HU=$(log | grep 'RUANG KETIK panjang' | tail -1 | grep -oE '[0-9]+$')
    tulis "putaran $k: huruf=$HU, ketukan sampai $((N1-N0)) dari 3"; [ $((N1-N0)) = 3 ] && [ "${HU:-0}" -ge $((k*25)) ] || { R=tidak; adb logcat -d | grep -E "ImeTracker|InputMethodManager|RUANG (uji|fokus)" | cut -c1-200 | tail -40 >> "$L"; log | grep -E 'KETIK|BIDANG' | awk '/fokus/||++n<4' | tail -12 >> "$L"; adb shell "date; tail -5 /data/local/tmp/ruang.log; dumpsys input_method | grep -E 'mCurTokenDisplayId|mInputShown|mCurFocusedWindow|mShowRequested' | head; dumpsys activity activities | grep -E 'mFocusedApp|ResumedActivity' | head" >> "$L"; adb shell dumpsys input | grep -A3 -iE "touchableRegion|InputMethod" | cut -c1-220 | head -30 >> "$L"; fotomobil macet-$k; }; done
  cek "sentuhan tetap sampai setelah mengetik" $R "$(log | grep 'KETIK\|BIDANG' | tail -4)"; adb shell am start --display "$(layar)" --user "$U" -f 0x10008000 -a android.settings.SETTINGS >/dev/null 2>&1; sleep 5
  tulis "catatan pulih: $(adb shell grep pulih /data/local/tmp/ruang.log | tail -6)"
  # Aplikasi tegak di layar mendatar: gambarnya dikecilkan ke tengah, ketukan harus tetap tepat (terjadi di mobil)
  adb shell am start --display "$(layar)" -f 0x10000000 -n $P/.diag.UjiTegakActivity >> "$L" 2>&1; sleep 5; fotomobil tegak
  UK=$(log | grep -oE "RUANG TEGAK [0-9]+x[0-9]+" | tail -1); tulis "$UK $(adb shell wm size -d "$(layar)" | tr '\n' ' ')"
  R=ya; for t in 640,337 520,150 740,600; do aksi ketuk "$t" 2; DAPAT=$(log | grep -oE "RUANG TITIK .*" | tail -1)
    HARUS=$(echo "$t" "${UK#RUANG TEGAK } $(tinggipanel)" | awk '{split($1,t,",");split($2,u,"x"); s=1280/u[1]; if($3/u[2]<s)s=$3/u[2]; printf "%d %d",(t[1]-(1280-u[1]*s)/2)/s,(t[2]-($3-u[2]*s)/2)/s}')
    tulis "ketuk $t seharusnya $HARUS dapat $DAPAT"; echo "$HARUS ${DAPAT#RUANG TITIK }" | awk '{exit !(NF==4 && ($1-$3)^2<=16 && ($2-$4)^2<=16)}' || R=tidak; done
  case "$UK" in *x*) ;; *) R=tidak;; esac
  cek "ketukan tepat di aplikasi tegak" $R "$UK"
  N0=$(log | grep -c "RUANG TITIK"); aksi gesermobil "-150,-100,740,600" 3; N1=$(log | grep -c "RUANG TITIK"); G=$(log | grep -oE "RUANG GESER .*" | tail -1); M=$(log | grep -oE "RUANG TITIK .*" | tail -1)
  W=$(echo "${UK#RUANG TEGAK } $(tinggipanel)" | awk '{split($1,u,"x"); s=1280/u[1]; if($2/u[2]<s)s=$2/u[2]; printf "%d %d",150/s,100/s}'); tulis "geser: $((N1-N0)) sentuhan, mulai $M, $G, seharusnya $W"
  echo "$W ${G#RUANG GESER }" | awk '{exit !(NF==4 && ($1-$3)^2<=36 && ($2-$4)^2<=36)}' && [ $((N1-N0)) = 2 ] && R=ya || R=tidak; cek "geseran tersendat tetap satu geseran utuh" $R "$G / $W"
  aksi gulir "4,3" 2; N2=$(log | grep -c "RUANG TITIK"); [ "$N2" = "$N1" ] && R=ya || R=tidak; cek "jari sedikit goyang tidak jadi ketukan lain" $R "$N1 $N2"
  adb shell input -d "$(layar)" keyevent 4; sleep 2
# Kotak izin Android: ketukan layar mobil pada tombol izinkan, lalu halaman izin di layar HP
  for p in CAMERA ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm revoke --user "$U" com.android.camera2 android.permission.$p >/dev/null 2>&1; done
  adb shell am start --user "$U" --display "$(layar)" -f 0x10008000 -a android.media.action.STILL_IMAGE_CAMERA -p com.android.camera2 >> "$L" 2>&1; sleep 7; fotomobil izin
  tulis "kotak izin: $(atas)"; adb shell uiautomator dump --windows /sdcard/w.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/w.xml | tr -d '\r' | tr '>' '\n' | grep -E 'permission_allow(_foreground_only)?_button"' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1); tulis "tombol izinkan: $B"
  I0=$(adb shell dumpsys package com.android.camera2 | grep -cE "(LOCATION|CAMERA): granted=true"); T2=$(echo "$B" | tr -c '0-9' ' ' | awk '{printf "%d,%d",($1+$3)/2,($2+$4)/2}')
  aksi ketuk "$T2" 4; I1=$(adb shell dumpsys package com.android.camera2 | grep -cE "(LOCATION|CAMERA): granted=true"); [ "$I1" -gt "$I0" ] && R=ya || R=tidak
  cek "kotak izin menerima ketukan layar mobil" $R "$I0 $I1 $T2 $(atas)"; fotomobil izin-sesudah
  tulis "halaman izin di HP: $(adb shell am start --user "$U" --display 0 -f 0x10008000 -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.android.camera2 2>&1 | tr '\n' ' ')"
  # Kembali hanya ditekan bila Setelan benar-benar di depan; kalau tidak, layar mobil tiruan yang tertutup dan uji berikutnya tidak sah
  for k in 1 2 3 4 5 6; do R=$(adb shell dumpsys activity activities | awk '/^Display #0 /{a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}'); case "$R" in *android.settings*) break;; esac; sleep 2; done; foto izin-hp
  case "$R" in *android.settings*) cek "halaman izin terbuka di layar HP" ya "$R"; adb shell input keyevent 4;; *) cek "halaman izin terbuka di layar HP" tidak "$R"; adb logcat -d | grep -iE "START u.*DETAILS|android.settings.*(died|crash|ANR|kill)|Force stopping.*settings" | tail -12 | cut -c1-240 | tee -a "$L";; esac
  adb shell am force-stop --user "$U" com.android.camera2; sleep 2
# Beban menampilkan ruang: layar Setelan digulir 10 detik
  cpu() { adb shell "cat /proc/\$(pidof -s $1)/stat" | awk '{print $14+$15}'; }
  S=$(adb shell "ps -A -o PID,ARGS | grep [R]uangServer" | awk '{print $1}' | head -1)
  adb shell dumpsys gfxinfo $P reset >/dev/null; C1=$(cpu $P); F1=$(cpu surfaceflinger); R1=$(adb shell cat /proc/$S/stat | awk '{print $14+$15}')
  adb shell "for i in 1 2 3 4 5; do input -d $(layar) swipe 300 600 300 100 900; input -d $(layar) swipe 300 100 300 600 900; done"
  tulis "beban 10 detik (1/100 detik CPU): AutoHub=$(( $(cpu $P)-C1 )) surfaceflinger=$(( $(cpu surfaceflinger)-F1 )) shell=$(( $(adb shell cat /proc/$S/stat | awk '{print $14+$15}')-R1 )) $(adb shell dumpsys gfxinfo $P | grep -E 'Total frames|Janky frames:' | tr '\n' ' ')"
  tulis "== video AutoHub yang masih main tidak boleh merebut suara dari Ruang Virtual"
  aksi video "" 9; for k in 1 2 3 4 5; do aksi keadaanvideo "" 3; [ "$(ada 'uji video AutoHub: "main"')" = ya ] && break; done; cek "video AutoHub sedang main" "$(ada 'uji video AutoHub: "main"')" "$(log | grep 'media:\|uji video' | tail -4)"
  aksi musiklain "" 10; cek "video AutoHub tidak merebut suara musik lain" "$([ "$(ada 'musik lain mulai 1')" = ya ] && [ "$(ada 'musik lain kehilangan suara')" = tidak ] && echo ya || echo tidak)" "$(log | grep 'media:\|musik lain' | tail -8)"
  aksi video "" 9; aksi panel ruang 6; sleep 4; aksi keadaanvideo "" 2; A=$(log | grep -oE 'uji video AutoHub: .*' | tail -1)
  FK=$(adb shell dumpsys audio | grep -A 6 "Audio Focus stack" | grep -c "$P"); case "$A" in *jeda*) [ "$FK" = 0 ] && R=ya || R=tidak;; *) R=tidak;; esac; cek "video AutoHub diam di Ruang Virtual" $R "$A fokus=$FK"
  aksi buka com.android.settings 8
  aksi laporan "" 12; adb shell cat /sdcard/Android/data/$P/files/ruang-laporan.txt | head -150 | cut -c1-200 >> "$L"
  adb shell am force-stop com.android.settings
  tulis "== Play Store ditutup sistem (pembaruan sendiri): dibuka lagi"
  aksi panel ruang 3; aksi buka com.android.vending 8; adb shell pm disable-user --user "$U" com.android.vending >/dev/null
  sleep 7; adb shell pm enable --user "$U" com.android.vending >/dev/null; sleep 12 # tidak bisa dibuka 7 detik, seperti saat diperbarui
  case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac; cek "Play Store dibuka lagi sendiri" "$([ "$(ada 'Play Store tertutup sendiri')" = ya ] && echo $R || echo tidak)" "$(log | tail -5)"
  tulis "== Play Store ditutup sistem saat ada aplikasi lain di bawahnya: dibuka lagi dengan jeda, tidak beruntun"
  kalitoko() { log | grep -c "Play Store tertutup sendiri"; }; sleep 45 # batas 60 detik dari percobaan sebelumnya
  aksi buka com.android.settings 8; aksi buka com.android.vending 10; K0=$(kalitoko); adb shell pm disable-user --user "$U" com.android.vending >/dev/null
  sleep 12; adb shell pm enable --user "$U" com.android.vending >/dev/null; sleep 14; K1=$(( $(kalitoko)-K0 )); tulis "dibuka ulang $K1 kali"
  case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac; [ "$K1" -ge 1 ] && [ "$K1" -le 7 ] || R=tidak; cek "Play Store dibuka lagi dengan jeda" $R "$K1 kali, $(atas) $(log | tail -5)"
  tulis "== Play Store berhenti saat pengguna sudah pindah ke aplikasi lain: aplikasi itu tidak tertimpa"
  aksi buka com.android.vending 8; adb shell am start --user "$U" --display "$(layar)" -f 0x10008000 -a android.settings.SETTINGS >/dev/null 2>&1; sleep 5
  K0=$(kalitoko); adb shell am force-stop --user "$U" com.android.vending; sleep 9
  case "$(atas)" in *settings*) R=ya;; *) R=tidak;; esac; [ "$(kalitoko)" = "$K0" ] || R=tidak; cek "aplikasi lain tidak tertimpa Play Store" $R "$(atas) $(log | tail -5)"; adb shell am force-stop com.android.settings
fi
tulis "== dua jari dan tombol gamepad"
aksi duajari "" 2; N=$(adb shell dumpsys input | grep -A12 "TouchStatesByDisplay" | grep -oE "pointerIds?=[^,]*|pointers?=[^,]*" | head -4 | tr '\n' ' ')
adb shell dumpsys input | grep -iE "TouchStates|pointerId|touchingPointers" | cut -c1-240 | head -20 >> "$L"
sleep 5; adb shell dumpsys input | grep -E "RecentQueue" -A12 | cut -c1-260 >> "$L"; tulis "jari: $N"
tulis "== HP jadi joystick untuk game di Ruang Virtual (dua jari sebagai sentuhan, lalu satu tombol gamepad)"
aksi joystick "" 8
cek "joystick: dua jari sampai ke layar game" "$(ada 'JOYSTICK-RUANG sentuh aksi=5 jari=2 hasil=OK true')" "$(log | grep JOYSTICK | tail -4)"
cek "joystick: tombol gamepad terkirim" "$(ada 'JOYSTICK-RUANG tombol 96 turun=true')" "$(log | grep JOYSTICK | tail -4)"
cek "layar mobil tiruan masih hidup" "$(adb shell dumpsys display | grep -q "AutoHubDiag" && echo ya || echo tidak)" ""
tulis "== mobil jalan: Maps boleh, Chrome yang muncul di atasnya langsung ditutup"
aksi panel ruang 6; aksi jalan ya 2; aksi buka com.android.chrome 3; case "$(atas)" in *chrome*) R=tidak;; *) R=ya;; esac; cek "Chrome ditolak saat jalan" $R "$(atas)"
aksi buka com.google.android.apps.maps 12; fotomobil maps-jalan; cek "Maps tampil saat jalan" "$(ada 'terlihat \[com.google.android.apps.maps\] aman=true')" "$(log | tail -4)"
case "$(atas)" in *apps.maps*) ;; *) tulis "Maps sudah tidak terbuka: $(atas)"; log | tail -6 | tee -a "$L"; sistem apps.maps 30
  adb logcat -d -b crash | tail -30 | cut -c1-200 | tee -a "$L"; for k in 1 2 3; do tulis "Maps dibuka sekali lagi"; sleep 10; aksi buka com.google.android.apps.maps 15; case "$(atas)" in *apps.maps*) break;; esac; done; fotomobil maps-jalan;; esac
aksi gesermobil "250,150,1100,560" 4; fotomobil maps-digeser
# Penutup sebelum Chrome muncul: bila sudah menutup, tidak ada catatan baru, dan ia harus tetap menutup
TUTUP0=$(log | grep -oE "RUANG penutup=(true|false)" | tail -1); tulis "sebelum Chrome: $TUTUP0"; LAYAR=$(layar); adb logcat -c
adb shell am start --user "$U" --display "$LAYAR" -f 0x10200000 -a android.intent.action.VIEW -d https://example.com -n com.android.chrome/com.google.android.apps.chrome.Main >> "$L" 2>&1
sleep 4; fotomobil chrome-jalan; T1=$(log | grep -oE "RUANG penutup=(true|false)" | tail -1)
[ "${T1:-$TUTUP0}" = "RUANG penutup=true" ] && [ "$(ada 'terlihat .*chrome.* aman=false')" = ya ] && R=ya || R=tidak; cek "Chrome di atas Maps ditutup" $R "$(log | tail -4)"
aksi jalan tidak 4; fotomobil chrome-parkir
tulis "== layar HP mati 60 detik, layar virtual harus tetap hidup"
adb shell settings put system screen_off_timeout 15000; adb shell input keyevent KEYCODE_SLEEP; sleep 60
adb shell dumpsys display | grep -E "AutoHubRuang" | grep -oE "AutoHubRuang.*(state|committedState) [A-Z]+" | head -2 | cut -c1-300 >> "$L"
case "$(adb shell dumpsys display | grep AutoHubRuang | grep -oE 'state (ON|OFF|DOZE)' | head -1)" in *ON) R=ya;; *) R=tidak;; esac; cek "layar virtual tetap menyala" $R "$(adb shell dumpsys display | grep AutoHubRuang | head -2 | cut -c1-300)"; [ $R = ya ] || sistem "chrome|lowmemory" 40
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell settings put system screen_off_timeout 1800000; sleep 3; fotomobil setelah-mati
tulis "== kembali ke daftar, beranda, buka lagi"
aksi beranda "" 3; fotomobil beranda; aksi panel ruang 6; fotomobil daftar-lagi
cek "buka lagi memakai layar yang sama" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -4)"
tulis "== izin shell berhenti saat aplikasi tampil: harus pulih sendiri"
aksi buka com.android.vending 8; adb logcat -d | grep -E "RUANG" | cut -c1-300 >> "$L"; adb logcat -c
adb shell pkill -f ruang.RuangServer; sleep 1; adb shell "$CMD"
tunggu "RUANG beranda [1-9]" 15; cek "pulih sendiri setelah izin shell berhenti" "$([ "$(ada 'proses shell berhenti')" = ya ] && ada 'RUANG beranda [1-9]')" "$(log | tail -5)"
aksi buka com.android.vending 1; tunggu "RUANG terlihat .*vending" 15; case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac
cek "aplikasi bisa dibuka lagi di layar virtual baru" $R "$(log | tail -5)"; sleep 3; fotomobil pulih
tulis "== aplikasi ruang yang terbuka di layar HP kembali ke ruang"
adb logcat -c; adb shell am start --user "$U" --display 0 -f 0x10000000 -a android.intent.action.VIEW -d https://example.com -n com.android.chrome/com.google.android.apps.chrome.Main >/dev/null 2>&1
for i in 1 2 3 4 5; do sleep 2; adb logcat -d | grep -q "dikembalikan dari layar HP" && break; done; sleep 2
case "$(adb shell dumpsys activity activities | awk '/^Display #0 /{a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}')" in *"u$U "*) R=tidak;; *) adb logcat -d | grep -q "dikembalikan dari layar HP" && R=ya || R=tidak;; esac; cek "aplikasi ruang tidak tertinggal di layar HP" $R "$(adb logcat -d | grep 'RUANG' | tail -5)"
aksi minta "lihat:https://example.com/?a=1&b=2" 1; tunggu "RUANG terlihat .*chrome" 20; case "$(atas)" in *chrome*) R=ya;; *) R=tidak;; esac; cek "alamat web terbuka di Chrome ruang" $R "$(atas) $(log | tail -5)"; sleep 5; fotomobil lihat-web
aksi minta "lihat:market://search?q=catur&c=apps" 1; tunggu "RUANG buka com.android.vending: OK" 20; sleep 5; case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac; cek "pencarian Play Store terbuka di ruang" $R "$(atas) $(log | tail -5)"; fotomobil lihat-toko
tulis "== halaman masuk akun Google bertahan, juga setelah keluar ke beranda dan Play Store ditekan lagi"
akun() { atas | grep -qE "gms|gsf" && echo ya || echo tidak; }
# Catatan tidak dihapus di sini: nomor layar ruang dibaca darinya
TT=$(log | grep -c "Play Store tertutup sendiri"); for k in 1 2 3; do aksi ketuk "640,449" 1; for i in $(seq 15); do sleep 2; atas | grep -q MinuteMaid && break 2; done; tulis "halaman masuk belum tampil: $(atas)"; done
cek "halaman masuk akun Google tampil di ruang" "$(atas | grep -q MinuteMaid && echo ya || echo tidak)" "$(atas) $(log | tail -5)"; sleep 5; fotomobil akun
sleep 25; cek "halaman masuk akun Google tidak tertutup sendiri 30 detik" "$([ "$(akun)" = ya ] && [ "$(log | grep -c "Play Store tertutup sendiri")" -le "$TT" ] && echo ya || echo tidak)" "$(atas) $(log | tail -8)"
aksi beranda "" 4; aksi panel ruang 6; aksi buka com.android.vending 8; cek "masuk akun dilanjutkan setelah keluar sebentar" "$([ "$(akun)" = ya ] && ada 'halaman masuk akun dilanjutkan')" "$(atas) $(log | tail -8)"; fotomobil akun-lanjut
adb shell am force-stop --user "$U" com.google.android.gms; tunggu "RUANG halaman masuk tertutup sebelum selesai" 20; cek "layanan Google mulai ulang saat login: pengguna diberi tahu" "$(ada 'halaman masuk tertutup sebelum selesai')" "$(atas) $(log | tail -8)"; fotomobil akun-tertutup
cek "tombol masuk akun Google tampil selama belum ada akun" "$(grep -q 'RUANG akun Google=false' "$L" && echo ya || echo tidak)" "$(grep 'akun Google' "$L" | tail -2)"
tulis "== siapa yang menangani tautan dan berkas dari ruang (IntentForwarder = dilempar ke HP utama)"
siapa() { local N="$1"; shift; tulis "$N -> $(adb shell cmd package query-activities --brief --user "$U" "$@" 2>&1 | grep / | tr -d '\r ' | sort -u | tr '\n' ' ' | cut -c1-300)"; }
siapa web -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.com; siapa surel -a android.intent.action.SENDTO -d mailto:a; siapa telepon -a android.intent.action.DIAL -d tel:1
siapa bagikan -a android.intent.action.SEND -t text/plain; siapa pilih-berkas -a android.intent.action.GET_CONTENT -c android.intent.category.OPENABLE -t 'image/*'; siapa kamera -a android.media.action.IMAGE_CAPTURE; siapa peta -a android.intent.action.VIEW -d geo:0,0; siapa toko -a android.intent.action.VIEW -d market://details?id=a
tulis "== proses shell membeku sebentar saat aplikasi tampil: ketukan harus jalan lagi tanpa keluar dari ruang"
aksi buka com.android.settings 8; adb logcat -c; BEKU=$(adb shell "ps -A -o PID,ARGS | grep [R]uangServer" | awk '{print $1}' | head -1); adb shell kill -STOP "$BEKU"
aksi ketuk 640,300 12; cek "beku terdeteksi" "$(ada 'RUANG proses shell tidak menjawab')" "$(log | tail -6)"
adb shell kill -CONT "$BEKU"; sleep 6; adb logcat -c; aksi ketuk 640,300 3; cek "ketukan jalan lagi setelah beku sebentar" "$(ada 'RUANG sentuhan diteruskan: OK true')" "$(log | tail -8)"; fotomobil beku-pulih
tulis "== proses shell dibekukan HP: harus ada penjelasan dan tombol, bukan menunggu selamanya"
aksi beranda "" 2; adb logcat -c; BEKU=$(adb shell "ps -A -o PID,ARGS | grep [R]uangServer" | awk '{print $1}' | head -1); adb shell kill -STOP "$BEKU"
aksi panel ruang 5; fotomobil beku-menunggu; tunggu "RUANG gagal" 110; cek "macet berakhir dengan penjelasan" "$(ada 'RUANG gagal')" "$(log | tail -6)"; sleep 2; fotomobil beku-pesan
adb shell kill -CONT "$BEKU"; aksi beranda "" 2; aksi panel ruang 2; tunggu "RUANG beranda [1-9]" 30; cek "menyala lagi setelah HP menjawab" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -6)"
tulis "== pembaruan tanpa Wi-Fi dan tanpa ADB: dipasang lewat proses shell, lalu Ruang Virtual versi baru menyala sendiri"
adb logcat -d | grep -E "RUANG|FATAL|AndroidRuntime" | cut -c1-300 >> "$L"
jalur() { adb shell pm path --user 0 $P | grep /base.apk | head -1 | cut -d: -f2 | tr -d '\r'; }
[ "$(adb logcat -d | grep -cE 'FATAL EXCEPTION')" = 0 ] && R=ya || R=tidak; cek "tidak ada crash sebelum pembaruan" $R ""
JALUR0=$(jalur); adb logcat -c; adb shell svc wifi disable; adb shell rm -f /data/local/tmp/autohub_update.log; aksi perbarui "" 5
for i in $(seq 1 40); do adb shell cat /data/local/tmp/autohub_update.log 2>/dev/null | grep -q selesai && break; sleep 2; done
JALUR1=$(jalur); adb shell cat /data/local/tmp/autohub_update.log | tee -a "$L"
[ -n "$JALUR1" ] && [ "$JALUR1" != "$JALUR0" ] && [ "$(adb logcat -d | grep -c 'dipasang lewat proses shell Ruang')" -ge 1 ] && R=ya || R=tidak; cek "terpasang tanpa Wi-Fi" $R "$JALUR0 $JALUR1 $(adb logcat -d | grep -E 'pembaruan|perbarui' | tail -5)"
SHELLBARU=$(adb shell "ps -A -o PID,ARGS | grep [R]uangServer"); tulis "proses shell: $SHELLBARU"; adb shell cat /data/local/tmp/ruang.log | tail -5 | tee -a "$L"
[ "$(echo "$SHELLBARU" | grep -c RuangServer)" = 1 ] && adb shell cat /data/local/tmp/ruang.log | grep -q '^tersambung' && R=ya || R=tidak; cek "proses shell versi baru menyala sendiri" $R "$SHELLBARU"
adb shell am start -W -n $D --es mode ruang --ez mobil true >/dev/null
tunggu "RUANG beranda [1-9]" 20; cek "Ruang Virtual siap setelah pembaruan" "$(ada 'RUANG beranda [1-9]')" "$(log | tail -6)"
aksi buka com.android.vending 1; tunggu "RUANG terlihat .*vending" 15; case "$(atas)" in *vending*) R=ya;; *) R=tidak;; esac; cek "aplikasi terbuka setelah pembaruan" $R "$(atas) $(log | tail -5)"; fotomobil setelah-pembaruan
adb shell svc wifi enable
adb logcat -d | grep -E "RUANG|FATAL|AndroidRuntime" | cut -c1-300 >> "$L"; adb shell cat /data/local/tmp/ruang.log >> "$L"
[ "$(adb logcat -d | grep -cE 'FATAL EXCEPTION')" = 0 ] && R=ya || R=tidak; cek "tidak ada crash" $R ""
adb shell cat /sdcard/Android/data/$P/files/crash.txt 2>/dev/null | head -40 >> "$L"
case "$(anr)" in *"no ANR"*) tulis "ANR: tidak ada";; *) tulis "ANR:"; anr | tee -a "$L";; esac
[ $GAGAL = 0 ] && tulis "UJI RUANG LULUS" || tulis "UJI RUANG ADA YANG GAGAL"
adb shell am force-stop $P; adb shell wm size reset; adb shell wm density reset
exit $GAGAL
