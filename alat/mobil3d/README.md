# Mobil 3D

- `buat_model.py` membuat `app/src/main/assets/mobil3d/ex5.bin` dari rumus (tanpa model atau foto pihak lain).
- Shader disusun menjadi lima program lewat `#define MODE` (kulit, kaca, benda, lantai, cahaya), sama di `Mobil3D.kt` dan `mobil.js`, supaya tiap benda hanya menjalankan hitungan yang dipakainya.
- `buat_kartu.js` (Playwright) membuat gambar jadi di `assets/mobil3d/kartu` untuk kartu layar utama (`MobilGambar.kt`); jalankan ulang setiap model atau shader berubah.
- `mobil.vert` / `mobil.frag` di folder aset yang sama dipakai AutoHub (`Mobil3D.kt`) dan pratinjau browser (`mobil.js`).
  Urutan gambar di `Mobil3D.kt` dan `mobil.js` harus tetap sama.
- Lihat cepat tanpa HP: salin isi folder ini dan folder aset ke satu folder, jalankan `python3 -m http.server`, lalu panggil `buat()` dari `mobil.js`.
- Jala `kulit` hanya separuh kiri dan digambar dua kali (kanan dicerminkan). Jangan kembalikan ke satu jala utuh dengan cabang kiri/kanan
  di shader: di HP pengguna (Adreno) separuh kanan bodi pernah hilang, sedangkan di browser komputer tampak normal.
- Ruang mesin dan susunan suspensi adalah perkiraan; belum ada foto resmi sebagai acuan. Sunshade mengikuti bukaan sunroof.
- Bentuk dan letak bagian diukur dari foto resmi EX5 di geely.com. Fotonya hanya acuan ukur dan tidak disimpan di sini.
- Data nyata: kecepatan (mobil atau GPS), arah belok (GPS), guncangan (sensor gerak HP), dan mundur bila mobil mengirim kecepatan negatif.
  Bagian lain adalah peragaan dan diberi tulisan "PERAGAAN", karena Android Auto tidak memberikan keadaannya ke aplikasi HP.
- Sumber lain (misalnya OBD) mengisi `StatusMobil.catat(Bagian, aktif)`, atau `catatPosisi(Bagian, 0..1)` untuk jok. Isi hanya dengan yang benar-benar terbaca.
