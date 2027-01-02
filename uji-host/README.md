# Uji pemakaian nyata

`uji-host` adalah "mobil tiruan": aplikasi uji yang menyambung ke AutoHub lewat Car App Library, jalur yang sama dengan
Android Auto. Ia memberi layar, mengetuk, menggeser, menekan tombol, mengirim kecepatan mobil, lalu membaca gambar yang
dikirim AutoHub. Proyek Gradle terpisah, tidak ikut rilis.

- Jalankan: workflow "Uji pemakaian nyata" (`versi` = tag rilis, `uji` = nama uji, kosong = semua).
- Hasil: `diag-uji-nyata.txt` dan `diag-uji-nyata.zip` di rilis yang diuji. Satu baris GAGAL membuat uji gagal.
- Batas: tampilan harus bereaksi dalam 5 detik, AutoHub tidak boleh membeku 3 detik atau lebih.

| Perjalanan | Diuji oleh |
| --- | --- |
| Menyambung, putus, mobil mati mendadak, ganti ukuran layar | `putus`, `mendadak`, `layar` |
| Layar utama, semua ikon bawaan, pindah cepat | `ikon` |
| Cari: mengetik cepat, Enter, mikrofon tidak menunggu selamanya | `cari` |
| Nama panggilan asisten: dikenali dari rekaman buatan, mikrofon siaga sendiri, jawaban dan keadaan di layar mobil | `panggilan` |
| Asisten suara: kalimat sehari-hari, konfirmasi sunroof, suara ke mobil lewat speaker HP, putar video (tanpa AI, tanpa mikrofon) | `asisten` |
| Mikrofon Android Auto dari YouTube, Netflix, dan Mirroring: kotak suara tampil, lalu kembali ke halaman semula | `suara` |
| Hi Geely: contekan perintah suara, menambah ucapan, tetap tampil saat jalan | `higeely` |
| Mobil jalan: video ditutup, kembali saat berhenti, jalan-berhenti | `jalan` |
| Masukan: mengetik di YouTube dan kolom alamat, menggulir situs dan aplikasi HP, navigasi di layar mobil | `masukan` |
| Login Google di Ruang Virtual sampai kolom email: keyboard, bertahan 40 detik, keluar lalu kembali (tanpa mengirim akun) | `login` |
| Pencarian di HP dan tautan dari dalam Ruang tidak terlempar ke aplikasi HP | `lempar` |
| Aplikasi yang sedang terbuka di HP tetap jalan selama AutoHub dipakai | `lain` |
| HP jadi remote: arah + OK, touchpad, kembali, beranda, jeda/maju video, mengetik dari keyboard HP, terkunci saat mobil jalan | `remote` |
| Mirroring: mulai, berhenti 40 kali, ketuk, layar diambil, ganti ikon | `mirror`, `mirrorulang`, `gantiikon` |
| Android mematikan mesin browser | `renderer` |
| Pemakaian lama (memori), ketukan dan geseran acak | `lama`, `acak1`, `acak2` |
| Chrome komputer, Netflix, login tersimpan, joystick, multi-sentuh | job `diag` di build.yml |
| Ruang Virtual | `ruang.sh`; lewat jalur mobil: `ruang` (buka, tombol tidak menutupi atau mencuri ketukan game, keluar-masuk, putus, mobil jalan, sesudah Mirroring) |
| Perbarui dengan data seluler: pesan jelas bila tidak bisa, dan pemasangan dari layar mobil lewat izin shell Ruang | `perbarui` |
| Dipasang dari berkas APK, lalu didaftarkan lagi dengan sumber Play Store: Debug nirkabel menyala, mati, dan tanpa Wi-Fi | `daftar` |

Tombol saat main game: letak tombol Android Auto di mobil tiruan dianggap 88 titik dari atas; letak di mobil sungguhan dicatat di log
(`TOMBOL daerah tetap`). Game yang dimainkan lewat Mirroring belum tercakup.

Mikrofon mobil: mobil tiruan selalu menolak permintaan mikrofon, jadi rekaman suara yang berhasil belum tercakup.

Tidak bisa diuji di sini: ikon muncul di Android Auto asli, suara dan mikrofon mobil, rasa sentuhan layar mobil,
sambungan nirkabel, perilaku HyperOS, Netflix yang sudah login. Mobil tiruan tidak menyaring aplikasi
menurut sumber pemasangan seperti Android Auto asli; yang diperiksa hanya sumbernya sudah Play Store. Pairing dengan kode 6 angka juga belum punya uji.
