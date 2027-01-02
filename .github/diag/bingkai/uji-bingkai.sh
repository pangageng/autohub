# Dipakai oleh uji-nyata.sh. Bingkai biru dan penunjuk remote harus pas dengan benda di layar mobil, dan OK mengenainya.
# "batas" = bilah Android Auto menempati tepi layar seperti di Geely, sehingga AutoHub menyingkir dari tepi.
BD=$(dirname "${BASH_SOURCE[0]}")
halamanBingkai() { # dari Beranda, supaya pilihan remote lama terlupakan
  tekanR "⌂  Beranda" 2; kirim daerah "$1" 1; kirim ketuk "$2" 5
  webview buka "http://10.0.2.2:8096/bingkai.html?$RANDOM" >/dev/null || catat "GAGAL [bingkai] halaman uji tidak terbuka"; sleep 3
}
ukurBingkai() { # ukurBingkai NAMA KETERANGAN [merah]
  local u; kirim simpan "bingkai-$1" 0; gambarMobil "bingkai-$1"; u=$(python3 "$BD/ukur.py" bingkai "$H/bingkai-$1.png" $3) && catat "LULUS [bingkai] $2 ($u)" || catat "GAGAL [bingkai] $2 ($u)"
}
ujiBingkai() {
  local S a n ikon k b
  catat "== bingkai"; (cd "$BD" && exec python3 -m http.server 8096 >/dev/null 2>&1) & S=$!
  mulaiKendali; kirim kecepatan 0 0; adb shell am start -W -n $P/.hub.RemoteActivity >/dev/null; sleep 2; bacaR
  for n in penuh batas; do
    [ $n = penuh ] && { a=0,0,0,0; ikon=436,180; } || { a=40,60,0,0; ikon=460,220; }
    halamanBingkai $a $ikon; tandai; tekanR Kanan 4; ukurBingkai "$n-diam" "$n: benda diam"
    halamanBingkai $a $ikon; webview js "animasi()" >/dev/null; tekanR Kanan 5
    ukurBingkai "$n-animasi" "$n: benda bergerak masuk saat dipilih"
    webview js "pindah()" >/dev/null; sleep 1; tekanR OK 2; ukurBingkai "$n-pindah" "$n: benda pindah lama sesudah dipilih, lalu OK"
    k=$(webview js "kena"); nilaiBila "[ '$k' = 1 ]" "$n: OK mengenai benda yang sudah pindah ($k kali)" bingkai
    # Touchpad: yang tertekan harus titik yang ditunjuk
    halamanBingkai $a $ikon; tekanR Touchpad; bacaR; b=$(grep 'content-desc="Touchpad"' "$H/remote.xml" | tengah); set -- ${b/,/ }
    adb shell input swipe $1 $2 $(($1+40)) $2 300; sleep 1; kirim simpan "bingkai-$n-penunjuk" 0; gambarMobil "bingkai-$n-penunjuk"; adb shell input tap $1 $2; sleep 2
    k=$(webview js "klik?klik.join():''"); b=$(python3 "$BD/ukur.py" penunjuk "$H/bingkai-$n-penunjuk.png" "${k:-9999,9999}"); nilaiBila "[ $? = 0 ]" "$n: touchpad menekan titik yang ditunjuk ($b)" bingkai
    tekanR "Tombol arah"; bacaR
  done
  # Tombol + di bilah browser memperbesar halaman
  halamanBingkai 0,0,0,0 436,180; kirim ketuk 1116,22 1; kirim ketuk 1116,22 2; tekanR Kanan 4
  # Masalah yang sudah ada sejak remote dibuat: WEB_JS tidak memperhitungkan pembesaran (visualViewport). Sesudah diperbaiki, ganti menjadi ukurBingkai
  kirim simpan bingkai-besar 0; gambarMobil bingkai-besar; k=$(python3 "$BD/ukur.py" bingkai "$H/bingkai-besar.png") && catat "  BAIK [bingkai] halaman diperbesar dengan tombol + ($k)" || catat "  MASALAH DIKENAL [bingkai] halaman diperbesar dengan tombol + ($k)"
  tekanR OK 2; k=$(webview js "kena"); nilaiBila "[ '$k' = 1 ]" "halaman diperbesar: OK mengenai benda ($k kali)" bingkai
  # Chrome komputer, seperti foto pengguna. Halaman login Netflix milik situs itu, jadi hanya dinilai bila tombol merahnya yang terpilih
  tekanR "⌂  Beranda" 2; kirim daerah 40,60,0,0 1; kirim ketuk 645,220 40; tandai; tekanR Kanan 4; kirim simpan bingkai-netflix 0
  catat "  Netflix: $(logRemote | tail -1 | cut -c1-160)"
  if logRemote | grep -qE "sasaran: (Continue|Lanjutkan)"; then ukurBingkai netflix "batas: tombol di Netflix, Chrome komputer" merah; else catat "  Netflix: tombol merah tidak terpilih, lihat bingkai-netflix.png"; fi
  logRemote > "$H/bingkai-remote.txt"; tekanR "⌂  Beranda" 2; kirim daerah 0,0,0,0
  kirim selesai x 3; tunggu kendali 30; nilai kendali; mv "$H/log-kendali.txt" "$H/log-bingkai.txt"; kill $S; adb forward --remove tcp:9223 >/dev/null 2>&1; adb shell input keyevent KEYCODE_HOME
}

ujiPindahSitus() { # Chrome komputer masih memuat satu situs; situs lain dipilih dari Beranda tanpa menutup tab
  catat "== pindahsitus"; local f=/data/data/$P/shared_prefs/home.xml
  # Tombol musik di Beranda diatur ke Spotify, seperti bila dipilih pengguna
  adb shell am force-stop $P; adb shell "grep -q '</map>' $f || echo '<map></map>' > $f; sed -i 's#<map */>#<map></map>#; s#</map>#<string name=\"player\">spotify</string></map>#' $f; chown \$(stat -c %u:%g /data/data/$P) $f; restorecon $f"; sleep 1
  mulaiKendali; adb shell am start -W -n $P/.hub.RemoteActivity >/dev/null; sleep 2; bacaR
  situs() { # situs NAMA POLA: ditunggu paling lama 20 detik, dibaca dari remote ("Layar mobil: netflix.com")
    local i; for i in $(seq 1 8); do layarHp > "$H/remote.xml"; grep -qE "Layar mobil[^\"]*$2" "$H/remote.xml" && break; sleep 2; done
    kirim simpan "pindah-$1" 0; nilaiBila "grep -qE 'Layar mobil[^\"]*$2' '$H/remote.xml'" "$1 tampil ($(grep -oE 'Layar mobil[^"]*' "$H/remote.xml" | head -1))" pindahsitus
  }
  kirim buka 6 60; # mesin Chrome dinyalakan dari awal
  situs 1-Chrome "google"
  tekanR "⌂  Beranda" 2; kirim buka 1 8; situs 2-Netflix "netflix"
  tekanR "⌂  Beranda" 2; kirim simpan pindah-beranda 0; kirim ketuk 600,671 10; situs 3-Spotify "spotify"
  tekanR "⌂  Beranda" 2; kirim buka 1 8; situs 4-Netflix-dari-Spotify "netflix"
  tekanR "⌂  Beranda" 2; kirim buka 0 8; situs 5-YouTube "youtube"
  tekanR "⌂  Beranda" 2; kirim buka 1 8; situs 6-Netflix-dari-YouTube "netflix"
  tekanR "⌂  Beranda" 2; kirim ketuk 1154,406 8; situs 7-WeTV-dari-Netflix "wetv"
  adb logcat -d -s AutoHub:I | grep "CHROME pindah" | cut -c1-160 | sed 's/^/  /' | tee -a "$R"
  kirim selesai x 3; tunggu kendali 30; nilai kendali; mv "$H/log-kendali.txt" "$H/log-pindah.txt"; adb shell input keyevent KEYCODE_HOME
}
