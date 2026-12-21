# AutoHub

Satu aplikasi untuk Android Auto: YouTube, Netflix, browser, mirroring, File Manager, Galeri, dan Pemutar Media.
Tanpa Shizuku dan KingInstaller: AutoHub mendaftarkan dirinya sendiri ke Android Auto lewat Wireless debugging.

## Cara pasang
1. Pasang APK dari halaman Releases, buka AutoHub.
2. Ikuti langkah 1–5 di layar (sekali saja, di rumah dengan Wi-Fi).
3. Sambungkan ke mobil, ikon AutoHub muncul di Android Auto.

Video hanya tampil saat mobil berhenti. Saat berjalan, gambar ditutup dan suara tetap diputar.

## Struktur
- `adb/` pairing Wireless debugging dan pemasangan dengan sumber Play Store
- `car/` layar Android Auto (surface + VirtualDisplay + Presentation)
- `hub/` tampilan utama (browser, keyboard, file, galeri, pemutar)
- `mirror/` mirroring layar ponsel dan sentuhan lewat layanan aksesibilitas
- `setup/` panduan pemasangan

APK dibangun otomatis oleh GitHub Actions setiap push ke `main`.
