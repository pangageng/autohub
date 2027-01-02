# Dipakai oleh uji-nyata.sh. Penutup saat mobil jalan: video tertutup penuh, tetapi bagian halaman lain tetap terlihat.
# Halaman contoh dibuka di browser AutoHub di layar mobil lewat sambungan pemeriksa WebView (hanya ada di emulator).
PD=$(dirname "${BASH_SOURCE[0]}")
webview() { # webview PERINTAH...: js KODE | buka ALAMAT. Diulang karena sambungannya kadang belum siap; sebabnya dicatat
  local s i p k
  for i in 1 2 3 4; do
    p=$(pid); s=$(adb shell cat /proc/net/unix </dev/null | tr -d '\r' | grep -oE "webview_devtools_remote_[0-9]+" | sort -u | tr '\n' ' ')
    case " $s" in *"remote_$p "*) adb forward tcp:9223 "localabstract:webview_devtools_remote_$p" >/dev/null 2>>"$H/webview.log" && python3 "$PD/webview.py" "$@" 2>>"$H/webview.log" && return 0; k=$?;; *) k=tanpa-soket;; esac
    echo "$(date +%T) $1 ${2:0:80} gagal ($k), pid=$p, soket=$s" >> "$H/webview.log"; sleep 2
  done
  tail -2 "$H/webview.log" >&2; return 1
}
gambarMobil() { adb pull /sdcard/Android/data/$U/files/$1.png "$H/$1.png" >/dev/null 2>&1; }
ujiPenutup() {
  local k i buruk A S W=/tmp/penutup
  catat "== penutup"; mkdir -p $W; cp "$PD/mobil.html" $W/
  ffmpeg -y -loglevel error -f lavfi -i "color=c=magenta:size=480x270:rate=25:duration=20" -c:v libx264 -pix_fmt yuv420p -movflags +faststart $W/video.mp4
  (cd $W && exec python3 -m http.server 8098 >/tmp/penutup.log 2>&1) & S=$!
  (cd $W && exec python3 -m http.server 8097 >/dev/null 2>&1) & S="$S $!"
  mulaiKendali; kirim kecepatan 0 0; kirim buka 0 6
  for k in kecil potong iklan sematan asing gulir melayang komponen penuh; do
    webview buka "http://10.0.2.2:8098/mobil.html?$k#$k" >/dev/null || { catat "GAGAL [penutup] halaman $k tidak bisa dibuka"; continue; }
    sleep 4
    # Pemutar tiruan emulator (c2.goldfish) kadang gagal dinyalakan: dimuat ulang sekali dan dicatat, yang diuji penutupnya
    if webview js "(document.querySelector('video')||{}).error?.message||''" | grep "DECODER_ERROR" | sed "s/^/  $k: pemutar video emulator gagal, dimuat ulang: /" | tee -a "$R" | grep -q .; then webview js "location.reload()" >/dev/null; sleep 5; fi
    [ $k = penuh ] && { webview js "document.querySelector('video').requestFullscreen().then(()=>'penuh',e=>''+e)" | sed 's/^/  layar penuh: /' | tee -a "$R"; sleep 3; }
    kirim simpan "penutup-$k-parkir" 0
    # Keluhan pengguna hanya kadang muncul, jadi diambil beberapa kali selama jalan
    kirim kecepatan 40 2; for i in 1 2 3; do kirim simpan "penutup-$k-jalan-$i" 1; done
    kirim kecepatan 0 2; kirim simpan "penutup-$k-berhenti" 0
    for i in parkir jalan-1 jalan-2 jalan-3 berhenti; do gambarMobil "penutup-$k-$i"; done
    python3 "$PD/ukur.py" "$k" "$H/penutup-$k" > /tmp/ukur.txt; tee -a "$R" < /tmp/ukur.txt
    if grep -q "tidak tampil saat parkir" /tmp/ukur.txt; then # halaman tampil tanpa videonya: catat keadaan videonya
      webview js "JSON.stringify([...document.querySelectorAll('video')].map(v=>({siap:v.readyState,jaringan:v.networkState,jeda:v.paused,detik:v.currentTime,lebar:v.videoWidth,galat:v.error&&v.error.message})))" | sed 's/^/  keadaan video: /' | tee -a "$R"
      tail -5 /tmp/penutup.log | sed 's/^/  server: /' | tee -a "$R"
      adb logcat -d | grep -E "cr_Media|MediaCodec|CCodec|chromium:|GC-HURUF" | tail -40 | cut -c1-220 >> "$H/penutup-tanpa-video.txt"
    fi
  done
  # Halaman YouTube sungguhan: di CI videonya bisa ditolak, tetapi letak pemutarnya tetap ada
  webview buka "https://m.youtube.com/watch?v=aqz-KE-bpKQ" >/dev/null; sleep 12; kirim simpan penutup-youtube-parkir 0
  A=$(webview js "(()=>{const v=document.querySelector('#movie_player,#player,video');if(!v)return '';const r=v.getBoundingClientRect();return [r.width*r.height/innerWidth/innerHeight].join()})()")
  kirim kecepatan 40 2; kirim simpan penutup-youtube-jalan-1 0; kirim kecepatan 0 1
  gambarMobil penutup-youtube-parkir; gambarMobil penutup-youtube-jalan-1
  python3 "$PD/ukur.py" youtube "$H/penutup-youtube" "${A:-0}" | tee -a "$R"
  kirim selesai x 3; tunggu kendali 30; nilai kendali; mv "$H/log-kendali.txt" "$H/log-penutup.txt"; kill $S; adb forward --remove tcp:9223 >/dev/null 2>&1
}
