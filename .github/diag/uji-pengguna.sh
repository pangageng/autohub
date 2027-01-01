# Dipakai oleh uji-nyata.sh. Permintaan pengguna 29 Des: tidak terlempar ke aplikasi HP, login Google mudah, aplikasi lain tidak crash.
idRuang() { adb shell dumpsys display | tr -d '\r' | grep -oE 'mDisplayId=[0-9]+|AutoHubRuang' | grep -B1 AutoHubRuang | grep -oE '[0-9]+' | tail -1; }
atasLayar() { adb shell dumpsys activity activities </dev/null | tr -d '\r' | awk -v d="Display #$1 " 'index($0,d){a=1;next} /^Display #/{a=0} a&&/topResumedActivity/{print;exit}' | grep -oE 'u[0-9]+ [^ ]+' | head -1; }
kirim() { # kirim AKSI NILAI [detik]: menyuruh mobil tiruan, lalu menunggu sampai dikerjakan
  local i; adb shell am broadcast -a $U.AKSI --es a "$1" --es n "$2" >/dev/null </dev/null
  for i in $(seq 1 25); do adb logcat -d -s UjiMobil:V </dev/null | grep -qF "KENDALI-SUDAH $1 $2" && break; sleep 1; done; sleep "${3:-1}"
}
mulaiKendali() { mulai kendali; local i; for i in $(seq 1 40); do adb logcat -d -s UjiMobil:V | grep -q KENDALI-SIAP && return 0; sleep 1; done; }
fotoHp() { adb exec-out screencap -p > "$H/hp-$1.png" </dev/null; }
xmlSemua() { adb shell uiautomator dump --windows /sdcard/w.xml >/dev/null 2>&1; adb shell cat /sdcard/w.xml | tr -d '\r' | tr '>' '\n'; }
tengah() { grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 | tr -c '0-9\n' ' ' | awk '{printf "%d,%d",($1+$3)/2,($2+$4)/2}'; }

# Letak tombol Sign in di Play Store berubah-ubah (tengah layar, atau kanan bawah saat Play Store memperbarui diri), jadi dicari dulu
ketukMasuk() { local t; t=$(xmlSemua | grep -iE 'text="sign in"' | tengah); catat "  tombol Sign in: ${t:-tidak terbaca, dipakai tengah layar}"; kirim ketuk "${t:-640,448}" "${1:-0}"; }

ujiLogin() { # dari layar mobil: Ruang Virtual, Play Store, Sign in, lalu mengetik di kolom email. Tidak mengirim akun apa pun.
  local D A i b hp0 hp1 k s
  catat "== login"; siapkanRuang; mulaiKendali; hp0=$(atasLayar 0)
  kirim buka 9 5; kirim ketuk 523,614 3
  for i in $(seq 1 15); do D=$(idRuang); case "$(atasLayar "$D")" in *vending*) break;; esac; sleep 2; done
  sleep 10; kirim simpan login-playstore
  for k in 1 2 3; do # pengguna akan menekan lagi bila kembali ke Play Store; itu dicatat sebagai gangguan
    ketukMasuk; i=$(date +%s); A=""; b=""
    while [ $(( $(date +%s) - i )) -lt 45 ]; do
      s=$(atasLayar "$D"); [ "$s" != "$A" ] && { A=$s; catat "  tekan $k, detik $(( $(date +%s) - i )): $A"; kirim simpan "login-$k-$(( $(date +%s) - i ))" 0; }
      case "$A" in *MinuteMaid*) xmlSemua > "$H/login.xml"; b=$(grep 'class="android.widget.EditText"' "$H/login.xml" | tengah); [ -n "$b" ] && break
        # Halaman tawaran nomor SIM dari Google ("Sign in with ease") dilewati, seperti yang dilakukan pengguna
        s=$(grep -iE 'text="skip"' "$H/login.xml" | tengah); [ -n "$s" ] && { catat "  halaman nomor SIM dilewati"; kirim ketuk "$s" 2; };; esac; sleep 1
    done
    kirim simpan "login-halaman-$k" 0; [ -n "$b" ] && break
  done
  fotoHp login-halaman
  nilaiBila "[ -n '$b' ]" "kolom email Google tampil di Ruang Virtual" login
  # Play Store di ruang baru kadang ditutup sistem untuk memperbarui diri; ketukan yang hilang karena itu bukan bug AutoHub
  if [ $k = 2 ] && adb logcat -d | grep -qE "Process com.android.vending .*has died|Force stopping com.android.vending"; then catat "  Play Store ditutup sistem saat ketukan pertama"; i=1; else i=$k; fi
  nilaiBila "[ -n '$b' ] && [ $i = 1 ]" "login Google terbuka dengan satu ketukan Sign in" login
  if [ -n "$b" ]; then
    kirim ketuk "$b" 4; kirim simpan login-keyboard; adb shell dumpsys input_method | grep -E "mInputShown|mCurTokenDisplayId" | tee -a "$R"
    nilaiBila 'adb shell dumpsys input_method | grep -q "mInputShown=true"' "keyboard muncul di kolom email" login
    xmlSemua > "$H/login-keyboard.xml"
    for i in u j i; do b=$(grep -E "content-desc=\"$i\"" "$H/login-keyboard.xml" | tengah); [ -n "$b" ] && kirim ketuk "$b" 1; done
    kirim simpan login-ketik; xmlSemua > "$H/login-ketik.xml"
    nilaiBila 'grep "class=\"android.widget.EditText\"" "$H/login-ketik.xml" | grep -q "text=\"uji\""' "huruf dari keyboard masuk ke kolom email" login
  fi
  # Mengetik email dan sandi bisa lama: halamannya tidak boleh ditutup AutoHub
  sleep 40; s=$(atasLayar "$D"); kirim simpan login-40-detik 0
  if adb logcat -d -b events | grep -q "wm_finish_activity.*MinuteMaid.*proc died"; then
    # Layanan Google di ruang yang baru dibuat memulai ulang dirinya sekali sekitar satu menit kemudian; bukan AutoHub
    catat "  layanan Google memulai ulang dirinya, Sign in ditekan lagi"; adb logcat -b events -c
    ketukMasuk 8; sleep 40; s=$(atasLayar "$D"); kirim simpan login-40-detik-lagi 0
  fi
  nilaiBila "grep -q MinuteMaid <<<'$s'" "halaman login tetap terbuka 40 detik kemudian ($s)" login
  # Keluar sebentar di tengah login (melihat sandi, mengganti lagu), lalu kembali
  kirim ketuk 640,701 3; kirim simpan login-beranda-ruang 0; kirim ketuk 523,614 6; s=$(atasLayar "$(idRuang)"); kirim simpan login-kembali-1 0
  nilaiBila "grep -q MinuteMaid <<<'$s'" "login dilanjutkan setelah ke beranda Ruang lalu Play Store ($s)" login
  kirim pulang login 3; kirim buka 9 5; kirim ketuk 523,614 6; s=$(atasLayar "$(idRuang)"); kirim simpan login-kembali-2 0
  nilaiBila "grep -q MinuteMaid <<<'$s'" "login dilanjutkan setelah keluar dari Ruang, masuk lagi, lalu Play Store ($s)" login
  adb logcat -d > "$H/log-login-ruang.txt"
  adb logcat -d -b main,system,events | grep -E "MinuteMaid|AddAccount|dikembalikan dari layar|(Killing|Force stop|am_kill|am_proc_died|am_crash|installPackageLI|Updating).*(gms|gsf|vending)" | cut -c1-260 | tail -60 > "$H/log-login-gms.txt"
  tail -25 "$H/log-login-gms.txt" | cut -c1-200 | tee -a "$R"
  hp1=$(atasLayar 0); nilaiBila "[ '$hp1' = '$hp0' ]" "layar HP tidak ikut berpindah selama login ($hp0 -> $hp1)" login
  kirim selesai x 3; tunggu kendali 30; nilai login
  # Pembanding: Play Store milik HP sendiri, tanpa AutoHub. Bila di sini juga tidak muncul, sebabnya emulator
  adb shell am start -W -n com.android.vending/.AssetBrowserActivity >/dev/null; sleep 12; ketukTeks "[Ss]ign in"; i=$(date +%s); A=""; b=""
  while [ $(( $(date +%s) - i )) -lt 60 ]; do
    s=$(atasLayar 0); [ "$s" != "$A" ] && { A=$s; catat "  pembanding HP, detik $(( $(date +%s) - i )): $A"; }
    b=$(layarHp | grep 'class="android.widget.EditText"' | tengah); [ -n "$b" ] && break; sleep 1
  done
  fotoHp login-pembanding; catat "  pembanding HP: kolom email $([ -n "$b" ] && echo tampil || echo tidak tampil)"
  adb shell input keyevent KEYCODE_HOME
}

cariHp() { # cariHp KATA TEKS-BARIS PAKET
  local D b A
  adb shell am force-stop $P; adb logcat -c; adb shell am start -W -n $P/.setup.MainActivity >/dev/null; sleep 4
  ketukTeks "tonton di HP ini"; sleep 4
  ketukTeks "situs…" || catat "  kolom cari tidak ditemukan"
  sleep 2; adb shell input text "$1"; sleep 3; fotoHp "lempar-cari-$1"
  local i; b=""
  for i in 1 2 3 4 5 6; do # uiautomator kadang gagal membaca layar yang kursornya berkedip
    layarHp > "$H/lempar-$1.xml"; b=$(grep "$2" "$H/lempar-$1.xml" | grep -v EditText | tengah); [ -n "$b" ] && break; sleep 2
  done
  [ -n "$b" ] && adb shell input tap ${b/,/ }
  sleep 15; fotoHp "lempar-hasil-$1"; D=$(idRuang); A=$([ -n "$D" ] && atasLayar "$D")
  catat "  cari $1 (ketuk $b): layar HP $(atasLayar 0), layar Ruang ${D:-tidak ada} $A"
  nilaiBila "atasLayar 0 | grep -q $P/" "mencari $1 di HP tidak keluar dari AutoHub" lempar
  nilaiBila "grep -q $3 <<<'$A'" "hasil mencari $1 dibuka di Ruang Virtual" lempar
}
ujiLempar() {
  local D i t a b s
  catat "== lempar"; siapkanRuang
  # 1. Kolom cari di HP: yang dibuka harus Ruang Virtual, bukan aplikasi HP
  cariHp kalkulator "untuk diunduh" vending
  cariHp Calendar "Buka aplikasi HP\|Buka di Ruang Virtual" calendar
  # 2. Aplikasi di Ruang membuka sesuatu (foto, tautan, peta): tidak boleh muncul sebagai aplikasi HP utama
  adb shell am force-stop $P; mulaiKendali; kirim buka 9 5; kirim ketuk 523,614 12; D=$(idRuang); catat "  layar Ruang $D"
  while IFS='|' read -r a b; do
    adb shell input keyevent KEYCODE_HOME </dev/null; sleep 1; t=$(atasLayar 0)
    adb shell "am start --user $N --display $D -f 0x10000000 $b" </dev/null >/dev/null 2>&1; sleep 5
    i=$(atasLayar "$D"); s=$(atasLayar 0); catat "  $a: layar HP $t -> $s, layar Ruang $i"
    nilaiBila "[ '$s' = '$t' ] && ! grep -q '^u0 ' <<<'$i'" "dari Ruang membuka $a tetap di Ruang" lempar
    kirim simpan "lempar-${a// /-}" 0
  done <<'E'
tautan web|-a android.intent.action.VIEW -d https://example.com
peta|-a android.intent.action.VIEW -d geo:0,0?q=Monas
pilih foto|-a android.intent.action.PICK -t 'image/*'
pilih berkas|-a android.intent.action.GET_CONTENT -c android.intent.category.OPENABLE -t '*/*'
kamera|-a android.media.action.IMAGE_CAPTURE
bagikan teks|-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT uji
halaman Play Store|-a android.intent.action.VIEW -d market://details?id=com.google.android.calculator
E
  kirim selesai x 3; tunggu kendali 30; nilai lempar
}

ujiLain() { # aplikasi yang sedang dipakai di HP harus tetap jalan selama AutoHub dipakai di mobil
  local C=com.android.chrome p0 p1 t k r
  catat "== lain"; siapkanRuang; mulaiKendali
  adb shell am start -W -a android.settings.SETTINGS >/dev/null; sleep 2
  adb shell am start -W -n $C/com.google.android.apps.chrome.Main -a android.intent.action.VIEW -d https://example.com >/dev/null; sleep 6
  t=$(atasLayar 0); p0=$(adb shell pidof -s $C | tr -d '\r'); adb logcat -b events -c; fotoHp lain-awal
  catat "  di HP: $t, proses $p0"
  tetap() { sleep 2; r=$(atasLayar 0); nilaiBila "[ '$r' = '$t' ]" "aplikasi di HP tetap di depan sesudah $1 ($r)" lain; }
  kirim buka 0 8; tetap "YouTube di mobil"; kirim pulang youtube
  kirim buka 6 6; tetap "Chrome komputer di mobil"; kirim pulang chrome
  kirim buka 9 5; kirim ketuk 523,614 10; tetap "Ruang Virtual di mobil"; kirim pulang ruang
  for k in 1 2 3; do kirim mirror "$k" 4; kirim pulang "mirror$k"; tetap "Mirroring $k"; done
  fotoHp lain-akhir; p1=$(adb shell pidof -s $C | tr -d '\r')
  nilaiBila "[ '$p1' = '$p0' ]" "aplikasi di HP tidak ditutup atau dimulai ulang ($p0 -> $p1)" lain
  adb logcat -d -b events | grep -E "wm_relaunch|am_kill|am_proc_died|am_crash|am_anr|am_low_memory" | cut -c1-220 > "$H/log-lain-kejadian.txt"
  nilaiBila '! grep -E "am_crash|am_anr" "$H/log-lain-kejadian.txt" | grep -qv "$P"' "tidak ada aplikasi lain yang crash atau macet" lain
  catat "  layar aplikasi HP dibuat ulang: $(grep wm_relaunch "$H/log-lain-kejadian.txt" | grep -vc "$P") kali, proses ditutup sistem: $(grep -c am_kill "$H/log-lain-kejadian.txt")"
  kirim selesai x 3; tunggu kendali 30; nilai lain
}

# --- Asisten suara: kalimat sehari-hari. Mikrofon emulator mati, jadi kalimatnya diberikan sebagai teks; AI dan mobil asli tidak diuji di sini.
ucapHp() { # ucapHp KALIMAT: seolah diucapkan di layar HP
  adb shell am force-stop $P; adb logcat -c
  adb shell "am start -W -n $P/.hub.PhoneHubActivity --es cmd '$1'" >/dev/null; sleep "${2:-9}"
}
catatan() { adb logcat -d -s AutoHub:V | grep -q "$1"; }
tungguCatatan() { local i; for i in $(seq 1 "$2"); do catatan "$1" && return 0; sleep 1; done; return 1; }
ujiAsisten() {
  catat "== asisten"; local h
  # Mesin suara emulator yang baru pertama dinyalakan bisa lebih dari 15 detik: dipanaskan dulu
  ucapHp "nyalakan ac"; tungguCatatan "MOBIL ucap selesai" 20
  ucapHp "panas nih dinginkan ac"; tungguCatatan "MOBIL ucap selesai" 20; fotoHp asisten-ac
  nilaiBila 'catatan "ASISTEN mobil=LEBIH_DINGIN konfirmasi=false"' "\"panas nih, dinginkan AC\" dipahami" asisten
  nilaiBila 'catatan "MOBIL ucap bagian 1, keluar di 2 "' "\"Hi Geely\" dan perintahnya keluar dari speaker HP" asisten
  adb logcat -d -s AutoHub:V | grep -E "MOBIL ucap" | cut -c1-200 | tee -a "$R"
  ucapHp "tolong bukain sunroof dong"; fotoHp asisten-sunroof
  nilaiBila 'catatan "ASISTEN mobil=SUNROOF_BUKA konfirmasi=true" && ! catatan "MOBIL ucap"' "sunroof menunggu konfirmasi, belum diucapkan" asisten
  ketukTeks "Ya, jalankan"; tungguCatatan "MOBIL ucap bagian 1" 20; fotoHp asisten-sunroof-ya
  nilaiBila 'catatan "MOBIL ucap bagian 1"' "sunroof diucapkan setelah Ya" asisten
  ucapHp "nonton metro tv"; nilaiBila 'catatan "ASISTEN aksi=Tv"' "\"nonton Metro TV\" membuka saluran" asisten
  ucapHp "putar stranger things season 2 episode 3"; nilaiBila 'catatan "ASISTEN aksi=Putar"' "season dan episode dipahami" asisten; fotoHp asisten-netflix
  ucapHp "putar upin ipin di youtube" 5; tungguCatatan "PUTAR YOUTUBE: main" 60; h=$?; fotoHp asisten-youtube
  adb logcat -d -s AutoHub:V | grep "PUTAR " | cut -c1-200 | tee -a "$R"
  nilaiBila "[ $h = 0 ]" "video YouTube terbuka langsung dari perintah" asisten
  ucapHp "buka file"; nilaiBila 'catatan "PERINTAH .*dijalankan=true"' "perintah lama tetap jalan" asisten
  adb shell am force-stop $P
  # Layar mobil: diketik di keyboard AutoHub, kartu konfirmasi harus tampil utuh
  mulaiKendali; kirim ketuk 950,671 2
  local k; for k in 765,650 828,561 1088,605 70,605 640,693 212,605 828,561 892,650 447,561 1082,561 1082,561 495,605; do kirim ketuk $k 0; done
  kirim simpan asisten-mobil-ketik 0; kirim ketuk 1056,693 3; kirim simpan asisten-mobil-sunroof
  nilaiBila 'catatan "ASISTEN mobil=SUNROOF_BUKA"' "layar mobil: kartu konfirmasi sunroof" asisten
  k=$(xmlSemua | grep 'text="Ya, jalankan"' | tengah); catat "  tombol Ya: ${k:-tidak terbaca}"
  if [ -n "$k" ]; then kirim ketuk "$k" 12; kirim simpan asisten-mobil-ya; nilaiBila 'catatan "MOBIL ucap bagian 1"' "layar mobil: diucapkan setelah Ya" asisten; fi
  nilai kendali
}
