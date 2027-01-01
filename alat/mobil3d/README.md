# Mobil 3D

- `buat_model.py` membuat `app/src/main/assets/mobil3d/ex5.bin` dari rumus (tanpa model atau foto pihak lain).
- `buat_kartu.js` (Playwright) membuat gambar jadi di `assets/mobil3d/kartu` untuk kartu layar utama (`MobilGambar.kt`); jalankan ulang setiap model atau shader berubah.
- `mobil.vert` / `mobil.frag` di folder aset yang sama dipakai AutoHub (`Mobil3D.kt`) dan pratinjau browser (`mobil.js`).
  Urutan gambar di `Mobil3D.kt` dan `mobil.js` harus tetap sama.
- Lihat cepat tanpa HP: salin isi folder ini dan folder aset ke satu folder, jalankan `python3 -m http.server`, lalu panggil `buat()` dari `mobil.js`.
- Data nyata yang dipakai hanya kecepatan (mobil atau GPS) dan arah GPS. Pintu, bagasi, sunroof, dan lampu hanya peragaan,
  karena Android Auto tidak memberikan keadaannya ke aplikasi HP.
