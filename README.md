# AutoHub

Satu aplikasi untuk Android Auto: YouTube, Netflix, browser, mirroring, File Manager, Galeri, dan Pemutar Media.
Tanpa Shizuku dan KingInstaller: AutoHub mendaftarkan dirinya sendiri ke Android Auto lewat Wireless debugging.

## Cara pasang
1. Pasang APK dari halaman Releases, buka AutoHub.
2. Ikuti langkah 1–5 di layar (sekali saja, di rumah dengan Wi-Fi).
3. Sambungkan ke mobil, ikon AutoHub muncul di Android Auto.

Video hanya tampil saat mobil berhenti. Saat berjalan, gambar ditutup dan suara tetap diputar.

## Layar utama
Gaya Dinamis (bawaan) menampilkan spedometer dan catatan perjalanan (data mobil, atau GPS HP), serta cuaca dan PM2.5 dari
[Open-Meteo](https://open-meteo.com) (gratis untuk pemakaian nonkomersial). Tema (lima warna Dinamis, Tablet, AI Box) dipilih lewat ⋮ → Tema tampilan, di mobil
atau di HP; keduanya ikut berubah.

**Data OBD**: baterai, daya, tegangan, kesehatan baterai, selisih sel, aki 12 volt, dan odometer dari alat OBD Bluetooth ELM327 yang sudah dipasangkan di HP. Hanya membaca. Kode Geely EX5 dari [aciseau/geely-ex5-obd-mqtt-gateway](https://github.com/aciseau/geely-ex5-obd-mqtt-gateway) (MIT, © 2026 aciseau). Tombol **Cari data bodi** (saat parkir saja) mencoba kode pintu, kunci, kaca, dan lampu dari [kylegordon/polestar4-doip](https://github.com/kylegordon/polestar4-doip) (MIT, © 2026 Kyle Gordon); belum terbukti di EX5.

## Struktur
- `adb/` pairing Wireless debugging dan pemasangan dengan sumber Play Store
- `car/` layar Android Auto (surface + VirtualDisplay + Presentation)
- `hub/` tampilan utama (browser, keyboard, file, galeri, pemutar)
- `mirror/` mirroring layar ponsel dan sentuhan lewat layanan aksesibilitas
- `setup/` panduan pemasangan

APK dibangun otomatis oleh GitHub Actions setiap push ke `main`.
