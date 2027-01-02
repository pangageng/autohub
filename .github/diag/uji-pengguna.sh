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
  # Halaman masuk pembanding ini kedaluwarsa beberapa menit kemudian dan muncul sendiri di atas aplikasi lain di HP
  # ("Something went wrong"), sehingga uji berikutnya gagal. Hanya milik HP (uid 5 angka), bukan yang di Ruang
  for i in $(adb shell dumpsys activity activities </dev/null | tr -d '\r' | grep -oE '#[0-9]+ type=standard A=[0-9]{5}:com\.(google\.android\.gms|android\.vending)' | grep -oE '^#[0-9]+' | tr -d '#' | sort -u); do adb shell am stack remove "$i" </dev/null; done
  sleep 1; nilaiBila "! adb shell dumpsys activity activities | grep -qE 'u0 com.google.android.gms/[^ ]*(MinuteMaid|AddAccount)'" "halaman masuk pembanding di HP sudah ditutup" login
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
  ucapHp "nyalakan pijat jok depan"; tungguCatatan "MOBIL ucap selesai" 20; fotoHp asisten-pijat
  nilaiBila 'catatan "ASISTEN mobil=PIJAT_DEPAN_NYALA konfirmasi=false" && catatan "MOBIL ucap selesai"' "pijat jok depan dipahami dan diucapkan" asisten
  ucapHp "kaca belakang berembun" 4; nilaiBila 'catatan "ASISTEN mobil=DEFOG_BELAKANG_NYALA"' "\"kaca belakang berembun\" menyalakan defogger belakang" asisten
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
  # Layar virtual mobil sering tidak terbaca uiautomator: dipakai letak tombolnya di layar 1280x720, jangan dilewati diam-diam
  k=$(xmlSemua | grep 'text="Ya, jalankan"' | tengah); catat "  tombol Ya: ${k:-tidak terbaca, dipakai 574,342}"; k=${k:-574,342}
  nilaiBila '! catatan "MOBIL ucap"' "layar mobil: sunroof belum diucapkan sebelum Ya" asisten
  kirim ketuk "$k" 0; tungguCatatan "MOBIL ucap bagian 1" 20; kirim simpan asisten-mobil-ya
  nilaiBila 'catatan "MOBIL ucap bagian 1"' "layar mobil: diucapkan setelah Ya" asisten
  nilai kendali
}

# --- Nama panggilan: rekaman dicocokkan di HP, mikrofon menyala dari mobil tanpa menyentuh HP, kotak suara dan balasannya
diagP() { adb shell am start -W -n $P/.diag.DiagnosticActivity --es mode panggilan "$@" >/dev/null </dev/null; }
logP() { adb logcat -d </dev/null | grep -E "AutoHub.*(PANGGILAN|SUARA|NADA|BALASAN|UCAPKAN)"; }
tungguP() { local i; for i in $(seq 1 "$2"); do logP | grep -qE "$1" && return 0; sleep 1; done; return 1; }
ujiPanggilan() {
  catat "== panggilan"; local f n D=/data/local/tmp
  adb shell am force-stop $P; adb logcat -c
  for f in hai-auto obrolan; do adb push ".github/diag/panggilan/$f.wav" $D/$f.wav >/dev/null; adb shell chmod 644 $D/$f.wav; diagP --es wav $D/$f.wav; tungguP "PANGGILAN $f.wav (terdengar|gagal)" 60; done
  logP | grep -E "terdengar=|gagal" | cut -c1-200 | tee -a "$R"
  n=$(logP | grep -oE "hai-auto.wav terdengar=[0-9]+" | grep -oE "[0-9]+$"); nilaiBila "[ ${n:-0} -ge 3 ]" "nama panggilan dikenali (${n:-0} dari 4 rekaman)" panggilan
  nilaiBila 'logP | grep -q "obrolan.wav terdengar=0"' "obrolan biasa tidak dianggap panggilan" panggilan
  # Diaktifkan, lalu AutoHub ditutup: mobil yang menyambung, HP tidak disentuh
  diagP --es nyala ya; sleep 2; adb shell am force-stop $P; adb shell input keyevent KEYCODE_HOME; mulaiKendali
  tungguP "PANGGILAN (SIAGA|DIBISUKAN|mikrofon ditolak|tidak boleh)" 25
  logP | grep PANGGILAN | cut -c1-200 | tee -a "$R"; adb shell dumpsys activity services $P | grep -E "PanggilanService|types=|isForeground|allowWhileInUse" | head -8 | tee -a "$R"
  # Tanpa izin shell Android 14 menolak mikrofon dari latar belakang: harus ada notifikasi, dan jalan shell yang dipakai aplikasi harus berhasil
  nilaiBila 'logP | grep -qE "PANGGILAN SIAGA" || adb shell dumpsys notification | grep -q "panggilan_ajak"' "bila ditolak Android, ada notifikasi untuk menyalakannya" panggilan
  logP | grep -qE "PANGGILAN SIAGA" || adb shell am start-foreground-service --user 0 -n $P/.asisten.PanggilanService 2>&1 | tee -a "$R"
  tungguP "PANGGILAN (SIAGA|DIBISUKAN)" 25
  nilaiBila 'logP | grep -qE "PANGGILAN (SIAGA|DIBISUKAN)"' "mikrofon siaga lewat izin shell, HP tidak disentuh" panggilan
  nilaiBila '! adb shell dumpsys notification | grep -q "NotificationRecord.*panggilan_ajak"' "notifikasi ajakan hilang setelah siaga" panggilan
  kirim simpan panggilan-beranda 0
  diagP --es panggil ya; sleep 1; kirim simpan panggilan-ya 0; tungguP "SUARA keadaan=(MENDENGARKAN|GAGAL)" 12; kirim simpan panggilan-dengar 0
  nilaiBila 'logP | grep -q "SUARA dipanggil"' "panggilan membuka kotak suara di layar mobil" panggilan
  nilaiBila 'logP | grep -q "NADA PANGGIL"' "panggilan dijawab dengan nada" panggilan
  tungguP "SUARA keadaan=GAGAL" 25; sleep 1; kirim simpan panggilan-gagal 0
  nilaiBila 'logP | grep -q "NADA GAGAL"' "tidak terdengar: nada dan kartu yang berbeda" panggilan
  sleep 14; kirim simpan panggilan-sesudah 0
  logP | cut -c1-180 | tail -30 | tee -a "$R"
  nilai kendali
  adb logcat -c; diagP --es nama "'halo mobil'"; tungguP "PANGGILAN ganti=" 60; logP | grep "PANGGILAN" | cut -c1-300 | tee -a "$R"
  nilaiBila 'logP | grep -q "PANGGILAN ganti="' "ganti nama memberi jawaban" panggilan
  if logP | grep -q "ganti=true"; then
    adb push .github/diag/panggilan/halo-mobil.wav $D/halo-mobil.wav >/dev/null; adb shell chmod 644 $D/halo-mobil.wav; diagP --es wav $D/halo-mobil.wav; tungguP "halo-mobil.wav terdengar" 60
    logP | grep "terdengar=" | cut -c1-200 | tee -a "$R"; nilaiBila 'logP | grep -qE "halo-mobil.wav terdengar=[1-9]"' "nama baru dikenali" panggilan
  fi
  diagP --es nyala tidak --es nama "'hai auto'"; adb shell am force-stop $P
}

# --- HP jadi remote: tombol ditekan di layar HP sungguhan, hasilnya dilihat di mobil tiruan dan log
T="01-01 00:00:00.000"
tandai() { T=$(adb shell "date '+%m-%d %H:%M:%S.000'" </dev/null | tr -d '\r'); } # yang dinilai hanya log sesudah ini; log lama tetap ada untuk nilai()
logRemote() { adb logcat -d -T "$T" -s AutoHub:I </dev/null | grep -E "REMOTE|CARI hasil"; }
tekanR() { # tekanR NAMA-TOMBOL [detik]
  local b; b=$(grep -E "(text|content-desc)=\"$1\"" "$H/remote.xml" | tengah)
  [ -n "$b" ] || { catat "  tombol $1 tidak ditemukan"; return 1; }
  adb shell input tap ${b/,/ } </dev/null; sleep "${2:-1}"
}
bacaR() { local i; for i in 1 2 3 4; do layarHp > "$H/remote.xml"; grep -q "Putar / Jeda" "$H/remote.xml" && return 0; sleep 1; done; return 1; }
ketikR() { tekanR "Ketik untuk layar mobil" 1 || return 1; adb shell input text "$1"; sleep 1; bacaR; fotoHp "remote-ketik-$1"; }
adaR() { local i; for i in 1 2 3 4 5; do logRemote | grep -qE "$1" && return 0; sleep 1; done; return 1; }
ujiRemote() {
  local b n
  catat "== remote"; adb shell am force-stop $P
  adb shell am start -W -n $P/.hub.RemoteActivity >/dev/null; sleep 2; bacaR; fotoHp remote-belum
  nilaiBila 'grep -q "belum tersambung" "$H/remote.xml"' "tanpa mobil: remote memberi tahu belum tersambung" remote
  mulaiKendali; tandai; adb shell am start -W -n $P/.hub.RemoteActivity >/dev/null; sleep 2; bacaR; fotoHp remote-arah
  nilaiBila 'grep -q "Layar mobil.*Beranda" "$H/remote.xml"' "remote tersambung ke layar mobil" remote
  # Arah memilih, OK membuka, Beranda kembali
  tekanR Kanan; nilaiBila 'adaR "REMOTE arah KANAN dari [1-9][0-9]* sasaran: ."' "arah memilih ikon di layar mobil" remote
  kirim simpan remote-pilih 0
  tekanR Kiri; tekanR Atas; tekanR Bawah; kirim simpan remote-pilih2 0; tekanR OK 4; kirim simpan remote-ok 0
  nilaiBila 'adaR "REMOTE tekan"' "OK menekan pilihan" remote
  bacaR; nilaiBila '! grep -q "Layar mobil.*Beranda" "$H/remote.xml"' "OK membuka yang dipilih ($(grep -oE 'Layar mobil[^"]*' "$H/remote.xml" | head -1))" remote
  tekanR "⌂  Beranda" 2; bacaR; nilaiBila 'grep -q "Layar mobil.*Beranda" "$H/remote.xml"' "tombol Beranda" remote
  # Mengetik dari Beranda: kolom cari AutoHub terbuka dan terisi
  tekanR "Tekan Enter sesudah dikirim"; ketikR kucing; sleep 1; tandai; tekanR Kirim 3
  nilaiBila 'adaR "REMOTE tanpa kolom aktif, 6 huruf" && adaR "CARI hasil"' "teks dari Beranda masuk ke kolom cari" remote
  kirim simpan remote-cari 0; bacaR
  nilaiBila '! grep -q "text=\"kucing\"" "$H/remote.xml"' "kolom di HP dikosongkan sesudah terkirim" remote
  sleep 1; tandai; tekanR "Hapus satu huruf di layar mobil"; nilaiBila 'adaR "REMOTE teks 0 huruf hapus=true"' "hapus satu huruf" remote
  adb shell input keyevent KEYCODE_BACK; sleep 1; bacaR; tekanR "Tekan Enter sesudah dikirim"
  tekanR "←  Kembali"; tekanR "⌂  Beranda" 2
  # Kolom cari YouTube di mobil: keyboard HP terbuka sendiri, teks + Enter membuka hasil
  kirim buka 0 9; bacaR; tekanR Bawah 2; kirim simpan remote-youtube-pilih 0
  nilaiBila 'logRemote | tail -1 | grep -qE "arah BAWAH dari ([2-9]|[1-9][0-9]+) sasaran: ."' "arah memilih isi halaman YouTube" remote
  kirim ketuk 640,266 4; fotoHp remote-keyboard-sendiri
  nilaiBila 'adb shell dumpsys input_method | grep -q "mInputShown=true"' "kolom disentuh di mobil: keyboard HP terbuka sendiri" remote
  adb shell input text jazz; sleep 1; bacaR; sleep 1; tandai; tekanR Kirim 7; kirim simpan remote-youtube-hasil 0
  nilaiBila 'adaR "REMOTE teks 4 huruf hapus=false enter=true"' "teks HP masuk ke kolom cari YouTube di mobil" remote
  bacaR; nilaiBila 'grep -q "content-desc=\"Atas\"" "$H/remote.xml"' "sesudah Enter keyboard HP tertutup, tombol arah tampil lagi" remote
  tekanR "⌂  Beranda" 2
  # Video di Galeri: jeda, maju, mundur
  kirim buka 5 3; kirim ketuk 120,200 4; bacaR; sleep 1; tandai; fotoHp remote-video
  tekanR "Putar / Jeda" 2; kirim simpan remote-jeda-1 2; kirim simpan remote-jeda-2 0; tekanR "Maju 10 detik"; tekanR "Mundur 10 detik"
  nilaiBila '[ $(logRemote | grep -c "REMOTE media .* di galeri") = 3 ]' "jeda, maju, dan mundur sampai ke video" remote
  tekanR "⌂  Beranda" 2
  # Touchpad
  tekanR Touchpad; bacaR; fotoHp remote-touchpad; b=$(grep 'content-desc="Touchpad"' "$H/remote.xml" | tengah); set -- ${b/,/ }; sleep 1; tandai
  adb shell input swipe $1 $2 $(($1-250)) $(($2-32)) 400; sleep 1; kirim simpan remote-penunjuk 0; adb shell input tap $1 $2; sleep 3; kirim simpan remote-penunjuk-tekan 0
  nilaiBila 'adaR "REMOTE tekan"' "touchpad menggerakkan penunjuk dan menekan" remote
  tekanR "Tombol arah"; bacaR; tekanR "⌂  Beranda" 2
  # Mobil berjalan: mengetik terkunci, tulisan tidak hilang
  # Ditekan segera: tanpa kabar baru dari mobil tiruan, GPS emulator (diam) dianggap berhenti sesudah 5 detik
  bacaR; ketikR nanti; tandai; kirim kecepatan 40 0; tekanR Kirim 0; bacaR; fotoHp remote-jalan
  nilaiBila 'grep -q "Mengetik tersedia saat mobil berhenti" "$H/remote.xml" && grep -q "text=\"nanti\"" "$H/remote.xml"' "mobil jalan: mengetik terkunci dan tulisan tetap ada" remote
  nilaiBila '! logRemote | grep -q "REMOTE t"' "mobil jalan: tidak ada teks yang sampai" remote
  kirim kecepatan 0; bacaR; tandai; tekanR Kirim 2; nilaiBila 'adaR "REMOTE tanpa kolom aktif, 5 huruf"' "mobil berhenti: bisa mengetik lagi" remote
  kirim selesai x 3; tunggu kendali 30; nilai remote; adb shell input keyevent KEYCODE_HOME
}
ujiRemoteRuang() { # mengetik, menghapus, dan kembali di aplikasi Ruang Virtual lewat remote
  local D i; catat "== remote ruang"; siapkanRuang; mulaiKendali
  # Ikon AutoHub di ruang, bukan Play Store atau Maps: di emulator baru keduanya bisa ditutup sistem saat Google memperbarui diri
  kirim buka 9 5; kirim ketuk 62,302 8; kirim simpan remote-ruang-awal 0
  for i in $(seq 1 10); do D=$(idRuang); [ -n "$D" ] && break; sleep 2; done
  catat "  terbuka di Ruang: $(atasLayar "$D")"
  adb shell am start --user "$N" --display "$D" -f 0x10000000 -n $P/.diag.UjiKetikActivity </dev/null >/dev/null 2>&1; sleep 4; kirim ketuk 640,40 3
  # Dari tombolnya, seperti pengguna (emulator Play Store tidak punya root). HP disentuh dulu: uiautomator membaca layar yang terakhir dipakai
  adb shell am start -W --display 0 -n $P/.setup.MainActivity >/dev/null; sleep 3; adb shell input -d 0 tap 540 180; sleep 1
  ketukTeks "Remote layar mobil"; sleep 2; bacaR; fotoHp remote-ruang
  nilaiBila 'grep -q "Layar mobil.*Ruang Virtual" "$H/remote.xml"' "remote mengenali Ruang Virtual" remoteruang
  panjang() { adb logcat -d | grep -oE "RUANG KETIK panjang=[0-9]+" | tail -1 | grep -oE '[0-9]+$'; }
  tekanR "Ketik untuk layar mobil" 1; adb shell "input -d 0 text \"it's%sa@b.id\""; sleep 1; bacaR; tandai; tekanR Kirim 4; kirim simpan remote-ruang-ketik 0
  # 12 = 11 huruf + Enter sesudah kirim, yang di kolom banyak baris ini menjadi baris baru
  nilaiBila 'adaR "REMOTE teks ke aplikasi Ruang: 11 huruf ok=true" && [ "$(panjang)" = 12 ]' "teks dengan spasi, petik, dan @ masuk utuh ke aplikasi, lalu Enter ($(panjang) dari 12)" remoteruang
  bacaR; tekanR "Hapus satu huruf di layar mobil" 2
  nilaiBila '[ "$(panjang)" = 11 ]' "hapus satu huruf di aplikasi ($(panjang))" remoteruang
  bacaR; tekanR Kiri 1; tekanR "Hapus satu huruf di layar mobil" 2
  nilaiBila '[ "$(panjang)" = 10 ]' "tombol arah lalu hapus di aplikasi ($(panjang))" remoteruang
  tekanR "←  Kembali" 2; tekanR "←  Kembali" 3; i=$(atasLayar "$D"); nilaiBila "! grep -q UjiKetik <<<'$i'" "Kembali menutup aplikasi ($i)" remoteruang
  tekanR "⌂  Beranda" 2; bacaR; nilaiBila 'grep -q "Layar mobil.*Beranda" "$H/remote.xml"' "Beranda dari Ruang Virtual" remoteruang
  kirim selesai x 3; tunggu kendali 30; nilai remoteruang; adb shell input keyevent KEYCODE_HOME
}

ujiGms() { # layanan Google di HP kadang dimulai ulang sendiri: AutoHub yang sedang tampil di mobil tidak boleh ikut mati
  local a g i k mati=0
  catat "== gms"; mulaiKendali; kirim buka 0 6; a=$(pid)
  adb shell dumpsys activity providers > "$H/gms-providers.txt" </dev/null
  adb shell dumpsys activity processes $P > "$H/gms-proses.txt" </dev/null
  nilaiBila "grep -q 'ProcessRecord' '$H/gms-proses.txt' && ! grep -qE 'FontsProvider->[0-9]+:$P[^ ]* s[1-9]' '$H/gms-proses.txt'" "AutoHub tidak memegang rujukan stabil ke FontsProvider (s0 tidak berbahaya: terbukti selamat)" gms
  for k in 1 2 3; do
    g=$(adb shell pidof com.google.android.gms.persistent </dev/null | tr -d '\r'); [ -z "$g" ] && break
    adb shell kill -9 $g </dev/null; mati=$((mati+1)); sleep 6
  done
  nilaiBila "[ $mati = 3 ]" "layanan Google dimatikan $mati kali" gms
  adb logcat -d | grep -E "depends on provider|Killing .*$P" | cut -c1-260 | tee "$H/gms-mati.txt" | sed 's/^/  /' | tee -a "$R"
  nilaiBila "! grep -q '$P' '$H/gms-mati.txt'" "Android tidak menutup AutoHub karena layanan Google" gms
  i=$(pid); nilaiBila "[ -n '$a' ] && [ '$a' = '$i' ]" "proses AutoHub tetap sama ($a -> $i)" gms
  kirim simpan gms-sesudah 0; kirim pulang gms 1; kirim selesai x 3; tunggu kendali 30; nilai kendali
}
ujiGmsBaru() { # seperti di mobil: AutoHub baru dinyalakan Android Auto, YouTube dibuka, lalu layanan Google diperbarui
  # Masalah yang sudah dikenal di semua versi terbit, jadi dicatat apa adanya dan belum menjadi syarat rilis.
  # Sesudah diperbaiki, ganti catatMasalah menjadi nilaiBila.
  local a i g k t r gagal=0
  catatMasalah() { if eval "$1"; then catat "  BAIK [gmsbaru] $2"; else catat "  MASALAH DIKENAL [gmsbaru] $2"; gagal=1; fi; }
  catat "== gmsbaru"
  for k in 1 2 3; do # putaran 1: dimatikan begitu rujukan stabil muncul; 2 dan 3: diamati penuh dulu
    adb shell am force-stop $U; adb shell am force-stop $P; sleep 2
    mulaiKendali; a=$(pid); adb shell am broadcast -a $U.AKSI --es a buka --es n 0 >/dev/null </dev/null
    # Hanya rujukan stabil (s1 atau lebih) yang membuat Android ikut mematikan AutoHub. Ditunggu sampai ada, paling lama 25 detik
    t=""; i=$(date +%s)
    while [ $(( $(date +%s) - i )) -lt 25 ]; do
      adb shell dumpsys activity processes $P > "$H/gmsbaru-proses-$k.txt" </dev/null
      r=$(grep -oE "FontsProvider->[0-9]+:$P[^ ]* s[0-9]+/[0-9]+ u[0-9]+/[0-9]+" "$H/gmsbaru-proses-$k.txt" | head -1 | cut -d' ' -f2-)
      t="$t $(( $(date +%s) - i ))=${r:-tidak-ada}"
      case "$r" in s0*|"") ;; *) [ $k = 1 ] && break;; esac; sleep 1
    done
    catat "  rujukan FontsProvider per detik (putaran $k):$t"
    adb logcat -d -v time | grep -E "GC-HURUF|KENDALI-SUDAH buka" | cut -c1-120 | sed 's/^/  /' | tee -a "$R"
    [ $k -gt 1 ] && nilaiBila "! tr ' ' '\n' <<<'$t' | grep -E '^([7-9]|[12][0-9])=s[1-9]' | grep -q ." "rujukan stabil sudah lepas 7 detik sesudah YouTube dibuka, putaran $k" gmsbaru
    g=$(adb shell pidof com.google.android.gms.persistent </dev/null | tr -d '\r')
    [ -n "$a" ] && [ -n "$g" ] || { catat "GAGAL [gmsbaru] persiapan uji (AutoHub $a, layanan Google $g)"; continue; }
    adb shell kill -9 $g </dev/null; sleep 6; i=$(pid)
    catatMasalah "[ '$a' = '$i' ]" "AutoHub yang baru dinyalakan tetap hidup saat layanan Google mati, putaran $k ($a -> $i)"
    adb logcat -d | grep -E "depends on provider|Killing .*$P" | cut -c1-260 | sed 's/^/  /' | tee -a "$R"
    adb logcat -d > "$H/log-gmsbaru-$k.txt"
  done
  adb shell am force-stop $U; adb shell am force-stop $P; sleep 2
}
