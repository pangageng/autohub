#!/usr/bin/env bash
# Pemakaian nyata di "mobil tiruan" (uji-host): menyambung ke AutoHub lewat jalur Android Auto yang sama.
# Berbeda dari uji lain, skrip ini GAGAL (keluar 1) bila ada yang tidak beres.
# Pakai: uji-nyata.sh [nama uji ...]   Butuh emulator google_apis (bisa adb root).
H=${H:-hasil}; mkdir -p "$H"
R="$H/uji-nyata.txt"; : > "$R"
P=id.autohub.app; U=id.autohub.ujihost
APK=${APK:-apk/AutoHub-emulator-x86_64.apk}
catat() { echo "$*" | tee -a "$R"; }
pid() { adb shell pidof $P | tr -d '\r' | awk '{print $1}'; }
memori() { adb shell dumpsys meminfo $P | awk '/TOTAL PSS:/{print int($3/1024); exit}'; }
utas() { adb shell "ls /proc/$(pid)/task 2>/dev/null | wc -l" | tr -d '\r'; }
layarVirtual() { adb shell dumpsys display | grep -cE 'mBaseDisplayInfo=DisplayInfo\{"AutoHub"'; }

# Emulator sendiri bisa macet total (adb tidak menjawab selamanya). Tanpa penjaga, uji menunggu sampai batas job dan tidak
# meninggalkan bukti. Penjaga mencatat memori emulator, lalu merekam keadaannya dan menghentikannya; uji tetap dinyatakan GAGAL.
penjaga() {
  local q="" diam=0
  { uname -r; cat /sys/kernel/mm/transparent_hugepage/enabled; } >> "$H/emulator.txt"
  while sleep 15; do
    # nomor proses dicari sekali saja: membaca /proc/*/cmdline milik proses yang macet ikut macet
    [ -n "$q" ] || q=$(pgrep -f qemu-system | head -1); [ -n "$q" ] || continue
    echo "$(date +%T) bebas $(free -m | awk 'NR==2{print $7}') MB, beban $(cut -d' ' -f1 /proc/loadavg)" >> "$H/emulator.txt"
    if timeout -k 5 60 adb shell true; then diam=0; continue; fi
    diam=$((diam+1)); echo "$(date +%T) adb tidak menjawab ($diam)" >> "$H/emulator.txt"
    [ $diam -ge 2 ] || continue
    { ls -la /tmp/inti.*; sudo dmesg | tail -15; for f in /tmp/inti.*; do
        command -v gdb >/dev/null || sudo apt-get install -y -qq gdb >/dev/null
        sudo timeout 300 gdb -batch -ex "info registers" -ex "x/24i \$pc-40" -ex "bt 30" -ex "x/40gx \$sp" -ex "info sharedlibrary" "$(readlink -f "/proc/$q/exe" || ls /usr/local/lib/android/sdk/emulator/qemu/linux-x86_64/qemu-system-x86_64-headless)" "$f"; sudo rm -f "$f"; done; } > "$H/emulator-macet.txt" 2>&1
    touch "$H/macet"; sudo kill -9 "$q"; pkill -9 -x adb; return
  done
}
periksaMacet() { [ -f "$H/macet" ] || return 0; catat "GAGAL emulator macet total dan dihentikan, uji berikutnya tidak dijalankan (lihat emulator-macet.txt)"; exit 1; }

mulai() { # mulai NAMA [argumen am]
  local n=$1; shift
  adb logcat -c; adb logcat -b events -c   # tanpa ini satu crash dihitung lagi di setiap uji berikutnya
  adb shell am start -S -W -n $U/.UjiActivity --es uji "$n" "$@" >/dev/null
}
tunggu() { # tunggu NAMA DETIK: menunggu selesai sambil menjalankan permintaan dari mobil tiruan
  local n=$1 akhir=$(( $(date +%s) + $2 )) L bunuh=0 b setelan=0 game=0 ukur=""
  while [ "$(date +%s)" -lt "$akhir" ]; do
    L=$(adb logcat -d -s UjiMobil:V); periksaMacet
    b=$(grep -c BUNUH-RENDERER <<<"$L")
    if [ "$b" -gt "$bunuh" ]; then
      bunuh=$b
      adb shell "ps -A -o PID,NAME | grep 'webview.*sandboxed' | awk '{print \$1}' | xargs -r kill -9"
      catat "  mesin browser dimatikan ($b)"
    fi
    if [ $setelan = 0 ] && grep -q BUKA-SETELAN-HP <<<"$L"; then setelan=1; adb shell am start -W -a android.settings.SETTINGS >/dev/null; fi
    b=$(grep -c BUKA-GAME <<<"$L")
    if [ "$b" -gt "$game" ]; then game=$b; bukaGame; fi
    b=$(grep -oE 'UKUR-MEMORI [0-9]+' <<<"$L" | tail -1)
    if [ -n "$b" ] && [ "$b" != "$ukur" ]; then ukur=$b; catat "  $b putaran: $(memori) MB, $(utas) utas"; memori >> "$H/memori-$n.txt"; fi
    grep -q "SELESAI $n" <<<"$L" && return 0
    sleep 1
  done
  catat "GAGAL [$n] tidak selesai dalam $2 detik"
}
nilai() { # nilai NAMA: kumpulkan hasil, crash, dan ANR
  local n=$1
  adb logcat -d -s UjiMobil:V | grep -oE '(LULUS|GAGAL|BEKU|PUTUS |pesan di mobil).*' | sed "s/^\(LULUS\|GAGAL\)/\1 [$n]/" | tee -a "$R"
  adb logcat -d > "$H/log-$n.txt"
  adb logcat -d -b events | grep -E "am_crash|am_anr" | grep "$P" | sed "s/^/GAGAL [$n] AutoHub berhenti: /" | cut -c1-400 | tee -a "$R"
  adb logcat -d -b events | grep -E "am_crash|am_anr" | grep -v "$P" | sed "s/^/  aplikasi lain berhenti saat [$n]: /" | cut -c1-300 | tee -a "$R"
  adb shell screencap -p /data/local/tmp/hp.png && adb pull /data/local/tmp/hp.png "$H/hp-$n.png" >/dev/null 2>&1
}
# --- Ruang Virtual: dibuat sekali lewat izin shell dari adb (di HP lewat Debug nirkabel)
logRuang() { adb logcat -d | grep RUANG; }
siapkanRuang() {
  [ -n "$N" ] && return 0
  adb logcat -G 8M; adb logcat -c
  adb shell am start -W -n $P/.diag.DiagnosticActivity --es mode ruang >/dev/null
  local i C B
  for i in $(seq 1 15); do C=$(adb logcat -d | grep -o 'RUANG MULAI .*' | head -1 | sed 's/RUANG MULAI //' | tr -d '\r'); [ -n "$C" ] && break; sleep 1; done
  adb shell "$C"; sleep 6
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  B=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | tr '>' '\n' | grep 'text="Buat Ruang Virtual"' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  set -- $(tr -c '0-9' ' ' <<<"$B"); [ -n "$4" ] && adb shell input tap $((($1+$3)/2)) $((($2+$4)/2))
  for i in $(seq 1 60); do logRuang | grep -qE 'RUANG beranda [1-9]' && break; sleep 2; done
  N=$(adb shell pm list users | grep RuangAutoHub | grep -oE '\{[0-9]+' | tr -d '{')
  for i in $P com.google.android.apps.maps com.android.chrome; do adb shell pm install-existing --user "$N" $i >/dev/null; done
  if [ -n "$N" ] && logRuang | grep -qE 'RUANG beranda [1-9]'; then catat "LULUS [ruang] Ruang Virtual dibuat"; else catat "GAGAL [ruang] Ruang Virtual tidak bisa dibuat"; logRuang | tail -20 | cut -c1-250 | tee -a "$R"; fi
  # Emulator baru (gambar Play Store = build user) memperbarui Play Store sendiri di menit pertama. Di tengah uji, sistem mematikannya
  # dan AutoHub membukanya lagi, sehingga langkah berikutnya gagal. Ditunggu paling lama 2 menit; hasilnya dicatat.
  if [ "$(adb shell getprop ro.build.type | tr -d '\r')" = user ]; then
    # Layanan Google menyusul diperbarui sesudah Play Store dan saat itu semua aplikasi Google dimatikan, jadi keduanya ditunggu
    for i in $(seq 1 30); do adb shell pm path com.android.vending | grep -q /data/app && adb shell pm path com.google.android.gms | grep -q /data/app && break; sleep 5; done
    catat "  Play Store: $(adb shell pm path com.android.vending | head -1 | tr -d '\r') sesudah $i kali tunggu"; catat "  layanan Google: $(adb shell pm path com.google.android.gms | head -1 | tr -d '\r')"; sleep 5
  fi
  adb exec-out screencap -p > "$H/hp-ruang-siap.png"
  adb shell input keyevent KEYCODE_HOME; sleep 2
}
bukaGame() {
  local D; D=$(adb logcat -d | grep -oE 'RUANG layar .* id=[0-9]+' | tail -1 | grep -oE '[0-9]+$')
  [ -z "$D" ] && D=$(adb shell dumpsys display | grep -oE 'mDisplayId=[0-9]+|AutoHubRuang' | grep -B1 AutoHubRuang | grep -oE '[0-9]+' | tail -1)
  catat "  membuka game uji di layar $D"
  adb shell am start --user "$N" --display "$D" -f 0x10000000 -n $P/.diag.UjiKunciActivity 2>&1 | grep -iE 'error|exception' | tee -a "$R"
}
# Ketukan pada ikon Play Store tidak mengubah layar. Benar hanya bila Play Store sudah di depan: layanan Google di emulator
# memperbarui diri, sistem menutup Play Store, dan AutoHub membukanya lagi. Selain itu ikonnya memang tidak bereaksi.
nilaiToko() { # nilaiToko LOG
  awk '/BUKA-GAME/ {lagi=0} /RUANG Play Store tertutup sendiri, dibuka lagi/ {lagi=1}
    /RUANG terlihat/ {depan = ($0 ~ /terlihat \[com\.android\.vending/)}
    /TOKO-DIAM/ {saat=$0; sub(/.*TOKO-DIAM /, "", saat); sub(/\r$/, "", saat)
      if (lagi && depan) print "LULUS [ruang] Play Store di Ruang sudah dibuka lagi oleh AutoHub, " saat
      else print "GAGAL [ruang] Play Store di Ruang bereaksi, " saat}' "$1" | tee -a "$R"
}
nilaiKetuk() { # ketukan yang diharapkan sampai, dibandingkan dengan yang dicatat game uji
  adb logcat -d | grep -E 'UjiMobil.*KETUK-|RUANG TITIK' | awk '
    /KETUK-MULAI/ { sub(/.*KETUK-MULAI /,""); mau=$1; sub(/^[0-9]+ /,""); nama=$0; n=0; di=1; next }
    /RUANG TITIK/ { if (di) n++ }
    /KETUK-SELESAI/ { di=0; printf "%s [ruang] ketukan sampai ke game, %s: %d dari %d\n", (n==mau ? "LULUS" : "GAGAL"), nama, n, mau }' | tee -a "$R"
}
# --- Tombol Perbarui: versi yang diuji memperbarui diri ke salinannya yang bernomor lebih tinggi
versi() { adb shell dumpsys package $P | grep -oE 'versionCode=[0-9]+' | head -1 | cut -d= -f2; }
nilaiBila() { if eval "$1"; then catat "LULUS [${3:-perbarui}] $2"; else catat "GAGAL [${3:-perbarui}] $2"; fi; } # nilaiBila SYARAT KETERANGAN [NAMA UJI]
layarHp() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr -d '\r' | tr '>' '\n'; }
ketukTeks() { # ketuk tombol di layar HP yang teksnya mengandung $1
  local i b
  for i in 1 2 3 4 5 6; do
    b=$(layarHp | grep "text=\"[^\"]*$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
    if [ -n "$b" ]; then set -- $(tr -c '0-9' ' ' <<<"$b"); adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); return 0; fi
    sleep 1
  done
  return 1
}
siapkanPerbarui() {
  local BT K=/tmp/uji.jks W=/tmp/perbarui a k=$LAMA info
  adb shell cat /sdcard/Android/data/$P/files/crash.txt > "$H/crash-sebelum-perbarui.txt" 2>/dev/null
  BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
  mkdir -p $W
  # Kunci tanda tangan rilis tidak ada di sini, jadi kedua versi ditandatangani dengan kunci sekali pakai
  [ -f $K ] || keytool -genkeypair -keystore $K -storepass android -keypass android -alias uji -keyalg RSA -validity 100 -dname CN=uji >/dev/null 2>&1
  for a in lama baru; do
    python3 .github/diag/naikkan-versi.py "$APK" $W/$a-mentah.apk $k || return 1
    "$BT/zipalign" -f -p 4 $W/$a-mentah.apk $W/$a-rata.apk && "$BT/apksigner" sign --ks $K --ks-pass pass:android --out $W/$a.apk $W/$a-rata.apk || return 1
    k=$((k+1))
  done
  (cd $W && exec python3 -m http.server 8099 >/tmp/unduhan.log 2>&1) & SERVER=$!
  adb uninstall $P >/dev/null; adb install -r -g $W/lama.apk >/dev/null || return 1
  adb shell appops set $P SYSTEM_ALERT_WINDOW allow
  adb shell am start -W -n $P/.setup.MainActivity >/dev/null; sleep 4; adb shell am force-stop $P
  # Hasil pemeriksaan versi baru ditulis langsung, supaya uji tidak bergantung pada rilis yang sebenarnya
  info="{\"versionCode\":$((LAMA+1)),\"versionName\":\"uji\",\"notes\":\"Uji pembaruan\",\"apk\":\"http://10.0.2.2:8099/baru.apk\",\"sha256\":\"$(sha256sum $W/baru.apk | cut -d' ' -f1)\",\"size\":$(stat -c %s $W/baru.apk)}"
  printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="info">%s</string><long name="checked" value="%s000" /></map>\n' \
    "$(sed 's/"/\&quot;/g' <<<"$info")" "$(adb shell date +%s | tr -d '\r')" > $W/update.xml
  adb push $W/update.xml /data/local/tmp/update.xml >/dev/null
  adb shell "D=/data/data/$P; mkdir -p \$D/shared_prefs; cp /data/local/tmp/update.xml \$D/shared_prefs/; chown -R \$(stat -c %u:%g \$D) \$D/shared_prefs; restorecon -R \$D/shared_prefs; rm -f /data/local/tmp/update.xml /data/local/tmp/hp.png"
}
tanpaWifi() { # hanya data seluler, seperti di jalan
  adb shell svc data enable; adb shell svc wifi disable
  local i; for i in $(seq 1 15); do adb shell ping -c1 -W1 10.0.2.2 >/dev/null 2>&1 && return 0; sleep 1; done
}
nyalakanShell() { # nyalakanShell NAMA: izin shell Ruang dari adb biasa (bukan root), pengganti Debug nirkabel
  local C i
  adb logcat -c
  adb shell am start -W -n $P/.diag.DiagnosticActivity --es mode ruang >/dev/null
  for i in $(seq 1 15); do C=$(logRuang | grep -o 'RUANG MULAI .*' | head -1 | sed 's/RUANG MULAI //' | tr -d '\r'); [ -n "$C" ] && break; sleep 1; done
  adb shell "$C"
  for i in $(seq 1 20); do logRuang | grep -q 'RUANG tersambung=true' && break; sleep 1; done
  nilaiBila 'logRuang | grep -q "RUANG tersambung=true"' "izin shell Ruang menyala" $1
  sleep 2; adb shell input keyevent KEYCODE_HOME; sleep 1
}
ujiPerbarui() {
  local i ms t0 LAMA; LAMA=$(python3 .github/diag/naikkan-versi.py "$APK")
  catat "== perbarui (versi $LAMA ke $((LAMA+1)))"
  siapkanPerbarui || { catat "GAGAL [perbarui] persiapan uji"; return; }
  tanpaWifi
  # 1. Tanpa Wi-Fi dan tanpa izin shell: pesan jelas dalam 5 detik, tidak mengunduh
  adb shell am start -W -n $P/.hub.PhoneHubActivity >/dev/null; sleep 3
  nilaiBila 'ketukTeks "Versi baru" && ketukTeks Perbarui' "tombol Perbarui ada di layar HP"
  t0=$(date +%s%N); ms=-1
  while [ $((($(date +%s%N)-t0)/1000000)) -lt 12000 ]; do
    i=$((($(date +%s%N)-t0)/1000000)); layarHp | grep -q "Sambungkan HP ke Wi-Fi" && { ms=$i; break; }
  done
  adb exec-out screencap -p > "$H/hp-perbarui-tanpa-wifi.png"
  nilaiBila "[ $ms -ge 0 ] && [ $ms -le 5000 ]" "tanpa Wi-Fi dan tanpa izin shell: pesan muncul dalam 5 detik ($ms ms)"
  nilaiBila '! grep -q baru.apk /tmp/unduhan.log' "tidak mengunduh bila pasti gagal"
  # 2. Tanpa Wi-Fi, izin shell Ruang menyala: diperbarui dari layar mobil. adb harus shell biasa, bukan root, seperti di HP
  adb shell am force-stop $P; adb unroot >/dev/null; sleep 4; adb wait-for-device
  nyalakanShell perbarui
  mulai perbarui; tunggu perbarui 220; nilai perbarui
  nilaiBila 'adb logcat -d | grep -q "pembaruan: dipasang lewat proses shell Ruang"' "dipasang lewat izin shell, tanpa Wi-Fi"
  nilaiBila "[ \"$(versi)\" = $((LAMA+1)) ]" "versi terpasang $(versi)"
  nilaiBila 'adb logcat -d -b events | grep -E "wm_(create|new_intent|resume|on_resume_called).*setup.MainActivity" | grep -q .' "AutoHub terbuka lagi di HP"
  nilaiBila 'adb shell ps -A -o ARGS | grep -q "ruang.[R]uangServer"' "izin shell Ruang tetap menyala setelah pembaruan"
  adb shell cat /data/local/tmp/autohub_update.log /data/local/tmp/ruang.log > "$H/log-pemasangan.txt" 2>&1
  adb shell svc wifi enable; kill $SERVER
}
# --- Daftar ulang: AutoHub dipasang dari berkas APK, jadi sumbernya bukan Play Store dan Android Auto menyembunyikannya
sumber() { adb shell pm list packages -i $P | tr -d '\r' | grep "package:$P " | grep -oE 'installer=.*' | cut -d= -f2; }
pasangDariBerkas() { # seperti mengetuk APK di pengelola berkas HP
  adb shell pm install -r -i com.google.android.packageinstaller /data/local/tmp/berkas.apk >/dev/null; sleep 2; adb logcat -c
}
terdaftar() { # terdaftar KETERANGAN: sumber harus menjadi Play Store dan AutoHub terbuka lagi
  local i t0=$(date +%s)
  for i in $(seq 1 45); do [ "$(sumber)" = com.android.vending ] && break; sleep 2; done
  nilaiBila "[ \"$(sumber)\" = com.android.vending ]" "$1: sumber menjadi Play Store ($(( $(date +%s) - t0 )) detik)" daftar
  sleep 8
  nilaiBila "adb shell dumpsys activity activities | grep -E 'topResumedActivity' | grep -q $P/" "$1: AutoHub terbuka lagi" daftar
  adb exec-out screencap -p > "$H/hp-daftar-$2-sesudah.png"
  adb logcat -d > "$H/log-daftar-$2.txt"
  adb shell cat /data/local/tmp/autohub_update.log /data/local/tmp/autohub_$P.log > "$H/log-daftar-$2-pasang.txt" 2>&1
}
lewatDialog() { # buka AutoHub dari ikonnya, masuk ke layar utama, lalu ketuk Daftarkan
  adb shell am start -W -n $P/.setup.MainActivity >/dev/null; sleep 2
  adb exec-out screencap -p > "$H/hp-daftar-$1-awal.png"
  ketukTeks "tonton di HP ini"; sleep 2
  adb exec-out screencap -p > "$H/hp-daftar-$1-dialog.png"
  # Boleh juga sudah terdaftar sendiri: AutoHub bisa menyalakan Debug nirkabel tanpa ditanya
  nilaiBila '[ "$(sumber)" = com.android.vending ] || ketukTeks "[Dd][Aa][Ff][Tt][Aa][Rr][Kk][Aa][Nn]" || [ "$(sumber)" = com.android.vending ]' "$2: terdaftar sendiri atau dialog Daftarkan muncul" daftar
}
ujiDaftar() {
  local K=/tmp/kunci-adb S=$P/$P.mirror.TouchService
  catat "== daftar"
  adb root >/dev/null; sleep 3; adb wait-for-device
  adb shell svc wifi enable; adb shell settings put global development_settings_enabled 1
  adb uninstall $P >/dev/null; adb install -r -g "$APK" >/dev/null; adb push "$APK" /data/local/tmp/berkas.apk >/dev/null
  # Sudah dipasangkan: kunci AutoHub dititipkan ke daftar kunci adb HP, sama dengan hasil kode pairing
  rm -f $K*; adb keygen $K; openssl req -x509 -new -key $K -subj /CN=AutoHub -days 3650 -sha512 -out $K.pem 2>/dev/null
  openssl pkcs8 -topk8 -nocrypt -in $K -outform DER -out $K.der
  echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="paired" value="true" /></map>' > $K.xml
  adb push $K.der /data/local/tmp/k.der >/dev/null; adb push $K.pem /data/local/tmp/k.pem >/dev/null; adb push $K.xml /data/local/tmp/k.xml >/dev/null; adb push $K.pub /data/local/tmp/k.pub >/dev/null
  adb shell "D=/data/data/$P; mkdir -p \$D/files \$D/shared_prefs; cp /data/local/tmp/k.der \$D/files/adb_private.key; cp /data/local/tmp/k.pem \$D/files/adb_cert.pem; cp /data/local/tmp/k.xml \$D/shared_prefs/adb.xml
    chown -R \$(stat -c %u:%g \$D) \$D/files \$D/shared_prefs; restorecon -R \$D
    mkdir -p /data/misc/adb; cat /data/local/tmp/k.pub >> /data/misc/adb/adb_keys; chown system:shell /data/misc/adb/adb_keys; chmod 640 /data/misc/adb/adb_keys; restorecon /data/misc/adb/adb_keys
    rm -f /data/local/tmp/k.* /data/local/tmp/hp.png /data/local/tmp/*.log /data/local/tmp/*.sh"
  adb shell appops set $P SYSTEM_ALERT_WINDOW allow; adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
  adb shell settings put secure enabled_accessibility_services $S; adb shell settings put secure accessibility_enabled 1
  adb unroot >/dev/null; sleep 4; adb wait-for-device
  # Jaringan ini dipercaya untuk Debug nirkabel, seperti Wi-Fi rumah
  adb shell settings put global adb_wifi_enabled 1; sleep 3
  adb exec-out screencap -p > "$H/hp-daftar-izin-jaringan.png"
  ketukTeks "[Aa]lways allow on this network"; ketukTeks "[Aa][Ll][Ll][Oo][Ww]"; sleep 3
  nilaiBila '[ "$(adb shell settings get global adb_wifi_enabled | tr -d "\r")" = 1 ]' "Debug nirkabel menyala di emulator" daftar

  # 1. Wi-Fi dan Debug nirkabel menyala: cukup membuka AutoHub. Diulang, karena sambungan ADB pernah menggantung kadang-kadang
  local i t w lama="" lambat=0
  for i in 1 2 3 4 5; do
    pasangDariBerkas
    [ $i = 1 ] && nilaiBila '[ "$(sumber)" != com.android.vending ]' "setelah dipasang dari berkas, sumbernya bukan Play Store" daftar
    adb shell am start -W -n $P/.setup.MainActivity >/dev/null; t=$(date +%s)
    while w=$(( $(date +%s) - t )); [ $w -lt 60 ] && [ "$(sumber)" != com.android.vending ]; do sleep 1; done
    lama="$lama $w"; [ $w -gt 30 ] && { lambat=$((lambat+1)); adb logcat -d > "$H/log-daftar-lambat-$i.txt"
      { adb shell "ls -l /data/local/tmp; cat /data/local/tmp/autohub_update.log; ps -A -o PID,PPID,USER,ARGS | grep -E 'autohub|pm install'"; } > "$H/log-daftar-lambat-$i-pasang.txt" 2>&1; }
    sleep 6
  done
  nilaiBila "[ $lambat = 0 ]" "lewat Debug nirkabel, 5 kali, paling lama 30 detik (detik:$lama)" daftar
  terdaftar "Debug nirkabel menyala, sendiri saat dibuka" 1
  # 2. Wi-Fi ada, Debug nirkabel mati
  pasangDariBerkas; adb shell settings put global adb_wifi_enabled 0; sleep 2
  lewatDialog 2 "Debug nirkabel mati"; terdaftar "Debug nirkabel mati, lewat dialog" 2
  # 3. Tanpa Wi-Fi, izin shell Ruang menyala
  adb shell settings put global adb_wifi_enabled 0; pasangDariBerkas; tanpaWifi; nyalakanShell daftar
  adb shell am force-stop $P; sleep 1
  lewatDialog 3 "tanpa Wi-Fi"; terdaftar "tanpa Wi-Fi, lewat dialog dan izin shell" 3
  nilaiBila 'adb shell ps -A -o ARGS | grep -q "ruang.[R]uangServer"' "izin shell Ruang tetap menyala setelah daftar ulang" daftar
  mulai sambung; tunggu sambung 60; nilai sambung; adb shell am force-stop $U
  adb shell svc wifi enable
}
. "$(dirname "$0")/uji-pengguna.sh"
. "$(dirname "$0")/penutup/uji-penutup.sh"
. "$(dirname "$0")/bingkai/uji-bingkai.sh"
jalankan() { local n=$1 d=$2; shift 2; catat "== $n"; mulai "$n" "$@"; tunggu "$n" "$d"; nilai "$n"; }

adb root >/dev/null; sleep 3; adb wait-for-device
rm -f "$H/macet"; penjaga >/dev/null 2>&1 & PENJAGA=$!; trap 'kill $PENJAGA 2>/dev/null' EXIT
# Jam tetap siang: tema layar utama berganti pukul 18 dan membuat perbandingan gambar keliru
adb shell settings put global auto_time 0; adb shell "date $(date +%m%d)1000 >/dev/null"
# Mobil tiruan tidak boleh dibekukan Android saat aplikasi lain di depan
adb shell settings put global cached_apps_freezer disabled
# Ukuran layar seperti HP sungguhan (bawaan emulator 320x640)
adb shell wm size 1080x2400; adb shell wm density 420
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb shell appops set $P PROJECT_MEDIA allow
adb shell settings put secure enabled_accessibility_services $P/$P.mirror.TouchService
adb shell settings put secure accessibility_enabled 1
# Dibuka sekali seperti pengguna baru, supaya ikon Mirroring aktif
adb shell am start -W -n $P/.setup.MainActivity >/dev/null; sleep 6
adb shell input keyevent KEYCODE_HOME
# Satu video terang di Galeri HP untuk uji kunci saat jalan
command -v ffmpeg >/dev/null || (sudo apt-get update -qq && sudo apt-get install -y -qq ffmpeg) >/dev/null 2>&1
ffmpeg -y -loglevel error -f lavfi -i "color=c=orange:size=1280x720:rate=25:duration=40,drawbox=x=100:y=100:w=500:h=300:color=white:t=fill" -c:v libx264 -pix_fmt yuv420p /tmp/VID_uji.mp4
adb shell mkdir -p /sdcard/DCIM/Camera; adb push /tmp/VID_uji.mp4 /sdcard/DCIM/Camera/VID_uji.mp4 >/dev/null
adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null; sleep 4

for u in ${*:-ikon cari suara asisten panggilan higeely masukan layar jalan penutup mobil3d gms putus mendadak renderer mirror mirrorulang gantiikon remote bingkai pindahsitus lama acak1 acak2 perbarui daftar}; do
  case $u in
    ikon) jalankan ikon 200 ;;
    layar) jalankan layar 150 ;;
    ruang) siapkanRuang; jalankan ruang 330; nilaiKetuk; nilaiToko "$H/log-ruang.txt"; logRuang | cut -c1-300 > "$H/log-ruang-saja.txt" ;;
    cari) jalankan cari 120 ;;
    higeely) jalankan higeely 120 ;;
    suara) jalankan suara 240 ;;
    masukan) jalankan masukan 150 ;;
    login) ujiLogin ;;
    lempar) ujiLempar ;;
    lain) ujiLain ;;
    asisten) ujiAsisten ;;
    panggilan) ujiPanggilan ;;
    remote) ujiRemote ;;
    bingkai) ujiBingkai ;;
    pindahsitus) ujiPindahSitus ;;
    remoteruang) ujiRemoteRuang ;;
    jalan) jalankan jalan 120 ;;
    mobil3d) # OpenGL dengan GPU tiruan: dinyalakan hanya untuk uji ini
      adb shell setprop log.tag.Mobil3D DEBUG; jalankan mobil3d 1300; adb shell setprop log.tag.Mobil3D INFO ;;
    penutup) ujiPenutup ;;
    gms) ujiGms; ujiGmsBaru ;;
    renderer) jalankan renderer 120 ;;
    mirror) jalankan mirror 200 ;;
    mirrorulang) jalankan mirrorulang 300 --ei n 40 ;;
    gantiikon) jalankan gantiikon 90 ;;
    putus)
      jalankan putus 200; sleep 3
      v=$(layarVirtual); if [ "$v" = 0 ]; then catat "LULUS [putus] layar mobil dilepas setelah putus"; else catat "GAGAL [putus] $v layar mobil tertinggal setelah putus"; fi ;;
    mendadak) # Mobil dimatikan: Android Auto hilang tanpa pamit, AutoHub harus tetap hidup dan bisa disambung lagi
      catat "== mendadak"; mulai sambung; tunggu sambung 60; nilai sambung; a=$(pid)
      adb shell am force-stop $U; sleep 4
      if [ "$(pid)" = "$a" ]; then catat "LULUS [mendadak] AutoHub tetap hidup"; else catat "GAGAL [mendadak] AutoHub ikut mati saat mobil hilang"; fi
      v=$(layarVirtual); if [ "$v" = 0 ]; then catat "LULUS [mendadak] layar mobil dilepas"; else catat "GAGAL [mendadak] $v layar mobil tertinggal"; fi
      mulai sambung; tunggu sambung 60; nilai sambung; adb shell am force-stop $U; sleep 2 ;;
    lama)
      jalankan lama 330 --ei n 40
      a=$(head -1 "$H/memori-lama.txt" 2>/dev/null); b=$(tail -1 "$H/memori-lama.txt" 2>/dev/null)
      if [ -n "$a" ] && [ $((b - a)) -lt 200 ]; then catat "LULUS [lama] memori ${a} -> ${b} MB"; else catat "GAGAL [lama] memori ${a:-?} -> ${b:-?} MB"; fi ;;
    acak*) jalankan acak 360 --el benih "${u#acak}" --ei n 250 ;;
    daftar) ujiDaftar ;;
    perbarui) ujiPerbarui ;; # sesudah uji lain: AutoHub dipasang ulang dan adb tidak lagi root
  esac
done

adb pull /sdcard/Android/data/$U/files "$H/gambar" >/dev/null 2>&1
adb shell cat /sdcard/Android/data/$P/files/crash.txt > "$H/crash.txt" 2>/dev/null
G=$(grep -c '^GAGAL' "$R"); L=$(grep -c '^LULUS' "$R")
catat "RINGKAS lulus=$L gagal=$G"
[ "$G" = 0 ] && [ "$L" -gt 0 ]
