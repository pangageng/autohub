package id.autohub.ujihost;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Random;

/**
 * Menjalankan satu perjalanan pemakaian di mobil tiruan: am start ... --es uji NAMA.
 * Hasil di logcat (tag UjiMobil): "LULUS ...", "GAGAL ...", lalu "SELESAI NAMA".
 */
public final class UjiActivity extends Activity {
    /** Patokan pengguna: menunggu paling lama 5 detik. */
    private static final long BATAS = 5000;
    /** AutoHub membeku selama ini terasa macet di mobil. */
    private static final long BATAS_BEKU = 3000;
    private static final String[] IKON = {"YouTube", "Netflix", "TV", "Musik", "Karaoke", "Galeri", "Chrome", "Mirroring", "File", "Ruang Virtual"};
    private static final int GALERI = 5, MIRRORING = 7, FILE = 8, RUANG = 9;

    private Mobil mobil;
    private int[] beranda;
    private volatile float laju = -1;
    private volatile boolean kendaliJalan = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView t = new TextView(this);
        String uji = String.valueOf(getIntent().getStringExtra("uji"));
        t.setText("Mobil uji: " + uji);
        setContentView(t);
        long benih = getIntent().getLongExtra("benih", 1);
        int n = getIntent().getIntExtra("n", 0);
        new Thread(() -> {
            try {
                switch (uji) {
                    case "ikon": ikon(); break;
                    case "layar": layar(); break;
                    case "putus": putus(n > 0 ? n : 6); break;
                    case "sambung": sambungSaja(); break;
                    case "jalan": jalan(); break;
                    case "mobil3d": mobil3d(); break;
                    case "renderer": renderer(); break;
                    case "mirror": mirror(); break;
                    case "mirrorulang": mirrorUlang(n > 0 ? n : 40); break;
                    case "gantiikon": gantiIkon(); break;
                    case "lama": lama(n > 0 ? n : 40); break;
                    case "ruang": ruang(); break;
                    case "cari": cari(); break;
                    case "higeely": hiGeely(); break;
                    case "suara": suara(); break;
                    case "perbarui": perbarui(); break;
                    case "masukan": masukan(); break;
                    case "kendali": kendali(); break;
                    case "acak": acak(benih, n > 0 ? n : 300); break;
                    default: gagal("uji tidak dikenal: " + uji);
                }
                if (mobil != null) {
                    if (!"mobil3d".equals(uji)) hasil(mobil.macetTerlama < BATAS_BEKU, "AutoHub tidak membeku (terlama " + mobil.macetTerlama + " ms saat: " + mobil.macetSaat + ")");
                    hasil(!mobil.putusSendiri, "proses AutoHub tetap hidup");
                }
            } catch (Throwable e) {
                Log.e(Mobil.TAG, "GAGAL " + uji + " berhenti saat " + (mobil == null ? "" : mobil.langkah), e);
            }
            // "sambung" sengaja dibiarkan tersambung: skrip mematikan proses ini, seperti mobil dimatikan mendadak
            if (mobil != null && !uji.equals("sambung")) mobil.putus();
            Log.i(Mobil.TAG, "SELESAI " + uji);
        }, "uji").start();
    }

    /** Saat Mirroring, ketukan acak dan tombol kembali sampai ke HP: jangan sampai mobil tiruannya yang tertutup. */
    @Override public void onBackPressed() {}

    // ---------------- perjalanan ----------------

    private void ikon() throws Exception {
        sambung();
        for (int i = 0; i <= FILE; i++) {
            if (i == MIRRORING) continue;
            buka(i);
            Thread.sleep(6000);
            mobil.simpan("ikon-" + IKON[i]);
            hasil(!kosong(), "isi " + IKON[i] + " tampil (tidak kosong) setelah 6 detik");
            pulang(IKON[i]);
        }
        // Pindah cepat: tidak menunggu halaman selesai
        mobil.langkah = "pindah cepat";
        for (int k = 0; k < 12; k++) {
            int i = new int[]{0, 5, 1, 8, 3, 2}[k % 6];
            ketukIkon(i);
            Thread.sleep(350);
            mobil.tombol(0);
            Thread.sleep(150);
        }
        hasil(tungguBeranda(BATAS) >= 0, "kembali ke Beranda setelah pindah cepat 12 kali");
        mobil.simpan("pindah-cepat");
    }

    /** Android Auto mengambil dan memberi layar lagi (Maps dibuka, layar dibagi dua), termasuk ukuran berbeda. */
    private void layar() throws Exception {
        sambung();
        int[][] ukuran = {{1280, 720, 160}, {800, 480, 160}, {1920, 1080, 160}, {720, 1280, 160}, {1280, 720, 160}};
        for (String tempat : new String[]{"Beranda", "YouTube"}) {
            if (tempat.equals("YouTube")) { buka(0); Thread.sleep(4000); }
            for (int[] u : ukuran) {
                String s = tempat + " " + u[0] + "x" + u[1];
                mobil.langkah = "layar " + s;
                mobil.ambilLayar();
                Thread.sleep(700);
                mobil.beriLayar(u[0], u[1], u[2]);
                long t0 = now(), ms = -1;
                while (now() - t0 < BATAS) { if (mobil.contoh() != null && !kosong()) { ms = now() - t0; break; } Thread.sleep(50); }
                hasil(ms >= 0, "gambar kembali setelah layar diambil: " + s + " (" + ms + " ms)");
                Thread.sleep(1200);
                mobil.simpan("layar-" + tempat + "-" + u[0] + "x" + u[1]);
            }
        }
        pulang("ganti ukuran layar");
    }

    private void putus(int n) throws Exception {
        for (int i = 1; i <= n; i++) {
            sambung();
            if (i % 2 == 0) { buka(0); Thread.sleep(2500); }
            Log.i(Mobil.TAG, "PUTUS-SAMBUNG " + i + "/" + n);
            long beku = mobil.macetTerlama;
            hasil(beku < BATAS_BEKU, "sambungan ke-" + i + " tidak membeku (" + beku + " ms saat: " + mobil.macetSaat + ")");
            if (i == n) return;
            if (i % 3 == 0) mobil.cabut(); else mobil.putus();
            Thread.sleep(i % 2 == 0 ? 300 : 2000);
        }
    }

    private void sambungSaja() throws Exception { sambung(); buka(0); Thread.sleep(3000); }

    /**
     * Model 3D penuh (OpenGL) dengan GPU tiruan, hanya untuk memastikan gambarnya benar: pintu dan sunroof terbuka, lalu
     * menutup sendiri saat melaju. GPU tiruan sangat lambat, jadi lamanya membeku tidak dinilai di sini.
     */
    private void mobil3d() throws Exception {
        sambung();
        int[] a = mobil.contoh();
        mobil.langkah = "mobil 3D";
        mobil.ketuk(175, 430);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "layar Mobil terbuka");
        Thread.sleep(25000);
        mobil.simpan("mobil3d-diam");
        int[] tertutup = mobil.contoh();
        // Tombolnya hilang sendiri setelah 8 detik; ketukan pertama di mobil memunculkannya lagi. Baris tombol: 7 kolom, 2 baris
        ketukMobil(103, 611, 998, 611);
        long buka = tungguBeda(tertutup, 0.02, 30000); Thread.sleep(8000);
        mobil.simpan("mobil3d-terbuka");
        int[] terbuka = mobil.contoh();
        hasil(buka >= 0 && beda(tertutup, terbuka, 0, 75) > 0.02, "pintu dan sunroof mobil 3D terbuka saat diketuk");
        // Kelompok lain hanya punya satu baris tombol, jadi baris kelompok turun ke 613
        // Kabin, lampu, AC, jalan, dan pintu punya dua baris tombol (kelompok di 559), lainnya satu baris (613)
        boolean menyala = peragakan(405, 559, 327, 611, 118, 665);
        Thread.sleep(16000);
        mobil.simpan("mobil3d-kabin");
        hasil(menyala && beda(terbuka, mobil.contoh(), 0, 75) > 0.02, "kabin, penumpang, dan ambient light tampil");
        hasil(peragakan(405, 559, 536, 611, 953, 611, 744, 611), "lampu visor, speaker, dan layar mobil diperagakan");
        Thread.sleep(16000);
        mobil.simpan("mobil3d-layar");
        hasil(peragakan(249, 559, 890, 665), "hazard menyala");
        Thread.sleep(12000);
        mobil.simpan("mobil3d-hazard");
        hasil(peragakan(562, 559, 390, 665, 640, 665, 890, 665), "jok dan leg rest digerakkan");
        Thread.sleep(16000);
        mobil.simpan("mobil3d-jok");
        hasil(peragakan(718, 613, 139, 611, 1141, 611, 390, 665, 640, 665), "AC, defogger, ventilasi, dan pijat jok diperagakan");
        Thread.sleep(16000);
        mobil.simpan("mobil3d-ac");
        hasil(peragakan(875, 559, 640, 665), "charger dicolok");
        Thread.sleep(16000);
        mobil.simpan("mobil3d-charger");
        hasil(peragakan(1031, 613, 170, 665), "kap mesin dibuka");
        Thread.sleep(16000);
        mobil.simpan("mobil3d-kap");
        hasil(peragakan(1188, 613, 1141, 611), "peragaan belok berjalan");
        Thread.sleep(3000);
        mobil.simpan("mobil3d-belok");
        Thread.sleep(16000);
        hasil(peragakan(1188, 559, 640, 665), "peragaan jalan berlubang berjalan");
        Thread.sleep(3000);
        mobil.simpan("mobil3d-lubang");
        Thread.sleep(10000);
        hasil(peragakan(1188, 559, 890, 665), "peragaan menanjak berjalan");
        Thread.sleep(3000);
        mobil.simpan("mobil3d-tanjak");
        Thread.sleep(10000);
        hasil(peragakan(1188, 559, 139, 611, 890, 611), "roda slip dan beban diperagakan");
        Thread.sleep(8000);
        mobil.simpan("mobil3d-beban");
        Thread.sleep(10000);
        for (int i = 0; i < 40; i++) { mobil.kecepatan(60); Thread.sleep(500); }
        mobil.simpan("mobil3d-melaju");
    }

    /** Memunculkan tombol layar Mobil, lalu menekan letak-letak ini (x, y bergantian). */
    private void ketukMobil(int... letak) throws Exception {
        mobil.ketuk(640, 300);
        for (int i = 0; i < letak.length; i += 2) { Thread.sleep(1200); mobil.ketuk(letak[i], letak[i + 1]); }
    }

    /**
     * Memilih kelompok di layar Mobil lalu menekan tombol-tombolnya (x, y bergantian). Benar bila tiap tombol menjadi biru.
     * Emulator tanpa GPU lambat menata tombol baru, jadi tombol ditekan setelah jeda; kalau tidak, ketukannya tidak kena apa pun.
     */
    private boolean peragakan(int kelompokX, int kelompokY, int... tombol) throws Exception {
        ketukMobil(kelompokX, kelompokY);
        boolean semua = true;
        for (int i = 0; i < tombol.length; i += 2) {
            int x = tombol[i], y = tombol[i + 1];
            Thread.sleep(4000);
            mobil.ketuk(x, y);
            // Yang diperiksa akibat ketukannya, bukan kecepatannya: tanpa GPU, gambar 3D pertama tiap keadaan bisa
            // menahan seluruh emulator (System UI ikut berhenti) sampai setengah menit
            boolean biru = tungguBiru(x, y - 16, 25000);
            // Selama tertahan, tombol hilang sendiri (8 detik): ketukan tadi hanya memunculkannya, atau bagiannya sudah
            // menyala tetapi tombol birunya hilang sebelum sempat tergambar. Ketukan pertama memunculkan tombol (yang sudah
            // menyala langsung terlihat biru), ketukan kedua menekannya bila belum. Gagal bila tidak pernah biru.
            for (int ulang = 0; !biru && ulang < 4; ulang++) {
                mobil.ketuk(x, y);
                if (!(biru = tungguBiru(x, y - 16, 6000))) { mobil.ketuk(x, y); biru = tungguBiru(x, y - 16, 25000); }
            }
            if (!biru) Log.w(Mobil.TAG, "tombol " + x + "," + y + " tidak menjadi biru");
            semua &= biru;
        }
        return semua;
    }

    private boolean tungguBiru(int x, int y, long ms) throws Exception {
        for (long t0 = now(); now() - t0 < ms; Thread.sleep(40)) {
            int w = mobil.warna(x, y);
            if ((w & 255) > 140 && (w & 255) - (w >> 16) > 70) return true;
        }
        return false;
    }

    /** Kunci saat jalan lewat kecepatan mobil: menyala setelah 3 bacaan, mati saat berhenti. */
    private void jalan() throws Exception {
        sambung();
        hasil(mobil.kecepatanDidengar(), "AutoHub mendengarkan kecepatan mobil");
        // Spedometer di Beranda mengikuti kecepatan mobil, naik dan kembali ke nol
        int[] diam = mobil.contoh();
        mobil.langkah = "spedometer";
        for (int i = 0; i < 6; i++) { mobil.kecepatan(72); Thread.sleep(500); }
        mobil.simpan("jalan-spedometer-72");
        int[] laju = mobil.contoh();
        hasil(bedaSpedometer(diam, laju) > 0.02, "spedometer berubah saat mobil melaju");
        for (int i = 0; i < 4; i++) { mobil.kecepatan(0); Thread.sleep(500); }
        mobil.simpan("jalan-spedometer-0");
        hasil(bedaSpedometer(laju, mobil.contoh()) > 0.02, "spedometer kembali saat mobil berhenti");
        // Layar Mobil dari kartu di kiri; emulator tanpa GPU memakai gambar jadi, model penuhnya diuji di "mobil3d"
        int[] beranda = mobil.contoh();
        mobil.langkah = "layar Mobil";
        mobil.ketuk(175, 430);
        hasil(tungguBeda(beranda, 0.05, BATAS) >= 0, "layar Mobil terbuka dari layar utama");
        for (int i = 0; i < 6; i++) { mobil.kecepatan(60); Thread.sleep(500); }
        mobil.simpan("jalan-layar-mobil");
        for (int i = 0; i < 4; i++) { mobil.kecepatan(0); Thread.sleep(500); }
        pulang("layar Mobil");
        // Video di Galeri (dibuat skrip), jadi hasilnya tidak bergantung pada YouTube
        buka(GALERI);
        Thread.sleep(3000);
        mobil.simpan("jalan-galeri");
        mobil.ketuk(120, 200);
        Thread.sleep(8000); // tombol pemutar sudah hilang
        mobil.simpan("jalan-parkir");
        int[] parkir = mobil.contoh();
        mobil.langkah = "mobil jalan";
        for (int i = 0; i < 8; i++) { mobil.kecepatan(40); Thread.sleep(500); }
        mobil.simpan("jalan-40kmj");
        hasil(beda(parkir, mobil.contoh(), 0, Mobil.GY) > 0.5, "video ditutup saat mobil jalan");
        for (int i = 0; i < 4; i++) { mobil.kecepatan(0); Thread.sleep(500); }
        mobil.simpan("jalan-berhenti-video");
        hasil(beda(parkir, mobil.contoh(), 0, Mobil.GY) < 0.3, "video tampil lagi setelah mobil berhenti");
        for (int i = 0; i < 8; i++) { mobil.kecepatan(40); Thread.sleep(300); }
        hasil(mobil.tombol(1), "tombol kembali menjawab saat jalan");
        for (int i = 0; i < 4; i++) { mobil.kecepatan(40); Thread.sleep(300); }
        pulang("saat jalan");
        // Macet di jalan: berhenti dan jalan berkali-kali
        for (int k = 0; k < 6; k++) { for (int i = 0; i < 4; i++) { mobil.kecepatan(k % 2 == 0 ? 0 : 20); Thread.sleep(150); } }
        for (int i = 0; i < 3; i++) { mobil.kecepatan(0); Thread.sleep(300); }
        mobil.langkah = "mobil berhenti";
        buka(0);
        Thread.sleep(4000);
        mobil.simpan("jalan-berhenti");
    }

    /** HP mematikan mesin browser saat pengguna sedang di tempat lain: ia tidak boleh terlempar dari sana. */
    private void renderer() throws Exception {
        sambung();
        buka(0);
        Thread.sleep(5000);
        mobil.langkah = "Kembali ke Beranda";
        mobil.tombol(0);
        Thread.sleep(1500);
        buka(FILE);
        Thread.sleep(3000);
        int[] file = mobil.contoh();
        mobil.simpan("renderer-sebelum");
        mobil.langkah = "mesin browser dimatikan";
        Log.i(Mobil.TAG, "BUNUH-RENDERER");
        Thread.sleep(9000);
        mobil.simpan("renderer-sesudah");
        hasil(beda(file, mobil.contoh(), 0, GRY) < 0.2, "tetap di File setelah mesin browser dimatikan HP");
        pulang("mesin browser mati");
        buka(0);
        Thread.sleep(6000);
        mobil.simpan("renderer-youtube-lagi");
        hasil(!kosong(), "YouTube tampil lagi setelah mesin browser mati");
        Log.i(Mobil.TAG, "BUNUH-RENDERER");
        Thread.sleep(9000);
        mobil.simpan("renderer-di-youtube");
        hasil(!kosong(), "YouTube pulih sendiri bila mesinnya mati saat ditonton");
    }

    private void mirror() throws Exception {
        sambung();
        // Mulai dan berhenti berulang: kegagalan yang hanya kadang muncul harus tetap ketahuan
        for (int i = 1; i <= 8; i++) {
            mirrorDari("Dashboard " + i);
            pulang("Mirroring " + i);
            Thread.sleep(i % 2 == 0 ? 300 : 1500);
        }
        if (!mirrorDari("Dashboard")) return;
        // Skrip membuka Setelan HP: mobil harus mengikuti
        int[] sebelum = mobil.contoh();
        Log.i(Mobil.TAG, "BUKA-SETELAN-HP");
        hasil(tungguBeda(sebelum, 0.15, 8000) >= 0, "layar mobil mengikuti HP saat Mirroring");
        Thread.sleep(2500);
        mobil.simpan("mirror-setelan");
        int[] setelan = mobil.contoh();
        mobil.langkah = "ketuk saat Mirroring";
        mobil.ketuk(640, 400);
        hasil(tungguBeda(setelan, 0.01, BATAS) >= 0, "ketukan dari mobil sampai ke HP saat Mirroring");
        Thread.sleep(1500);
        mobil.simpan("mirror-ketuk");
        mobil.langkah = "layar diambil saat Mirroring";
        mobil.ambilLayar();
        Thread.sleep(800);
        mobil.beriLayar(1280, 720, 160);
        long t0 = now(), ms = -1;
        // HP diam tidak mengirim gambar baru; pengguna akan mengetuk
        while (now() - t0 < BATAS) { if (mobil.contoh() != null && !kosong()) { ms = now() - t0; break; } Thread.sleep(50); }
        hasil(ms >= 0, "Mirroring kembali setelah layar diambil (" + ms + " ms)");
        mobil.simpan("mirror-layar-kembali");
        pulang("Mirroring dihentikan");
    }

    /**
     * Ruang Virtual lewat layar mobil. Skrip membuka game uji (latar kuning, tiap ketukan dicatat) saat diminta "BUKA-GAME",
     * dan menilai apakah ketukan di antara "KETUK-MULAI" dan "KETUK-SELESAI" sampai ke game.
     */
    private void ruang() throws Exception {
        sambung();
        buka(RUANG);
        Thread.sleep(5000);
        mobil.simpan("ruang-masuk");
        hasil(!kosong(), "Ruang Virtual tampil dalam 5 detik");
        gameTampil("pertama dibuka");
        ketukGame("pertama dibuka", 1);
        ketukGame("ketuk cepat", 10);
        tombolSaatGame();
        for (int i = 1; i <= 3; i++) {
            pulang("Ruang Virtual " + i);
            buka(RUANG);
            gameTampil("keluar masuk " + i);
            ketukGame("keluar masuk " + i, 1);
        }
        mobil.langkah = "layar diambil di Ruang";
        mobil.ambilLayar();
        Thread.sleep(800);
        mobil.beriLayar(1280, 720, 160);
        gameTampil("layar diambil");
        ketukGame("layar diambil", 1);
        for (int i = 1; i <= 2; i++) {
            String cara = i == 1 ? "putus" : "kabel dicabut";
            if (i == 1) mobil.putus(); else mobil.cabut();
            Thread.sleep(2000);
            sambung();
            buka(RUANG);
            gameTampil(cara);
            ketukGame(cara, 1);
        }
        mobil.langkah = "Ruang saat mobil jalan";
        for (int i = 0; i < 8; i++) { mobil.kecepatan(40); Thread.sleep(400); }
        mobil.simpan("ruang-jalan");
        hasil(!kuning(), "game ditutup saat mobil jalan");
        Log.i(Mobil.TAG, "KETUK-MULAI 0 saat mobil jalan");
        mobil.ketuk(640, 300);
        Thread.sleep(1500);
        Log.i(Mobil.TAG, "KETUK-SELESAI");
        for (int i = 0; i < 4; i++) { mobil.kecepatan(0); Thread.sleep(400); }
        gameTampil("mobil berhenti");
        ketukGame("mobil berhenti", 1);
        pulang("Ruang sebelum Mirroring");
        mirrorDari("Dashboard sesudah Ruang");
        pulang("Mirroring sesudah Ruang");
        buka(RUANG);
        gameTampil("sesudah Mirroring");
        ketukGame("sesudah Mirroring", 1);
        pulang("Ruang selesai");
    }

    /** Selama game: tidak ada tombol yang menutupi game, dan satu tekan yang meleset tidak keluar dari game. */
    private void tombolSaatGame() throws Exception {
        mobil.langkah = "tombol saat game";
        long t0 = now();
        while (now() - t0 < 3000 && mobil.jumlahTombol() != 1) Thread.sleep(100);
        hasil(mobil.jumlahTombol() == 1, "hanya satu tombol Android Auto saat main game");
        int[] a = mobil.contoh();
        int n = 0;
        for (int y = 0; y < Mobil.TOMBOL_AA * Mobil.GY / 720; y++) for (int x = 0; x < Mobil.GX; x++) {
            int p = a[y * Mobil.GX + x];
            if ((p & 0xFFFFFF) != 0 && (p >> 16 & 255) + (p >> 8 & 255) + (p & 255) > 60) n++;
        }
        hasil(n == 0, "gambar game tidak berada di balik tombol Android Auto (" + n + " titik)");
        mobil.tekan(0);
        Thread.sleep(500);
        hasil(kuning() && mobil.jumlahTombol() == 4, "satu tekan memunculkan tombol lain, game tetap tampil (" + mobil.jumlahTombol() + ")");
        mobil.simpan("game-tombol-muncul");
        mobil.tekan(3);
        Thread.sleep(300);
        hasil(mobil.jumlahTombol() == 1, "tekan lagi di tempat yang sama menyembunyikannya");
        mobil.tekan(0);
        Thread.sleep(7000);
        hasil(mobil.jumlahTombol() == 1, "tombol tersembunyi lagi sendiri");
        // Titik Beranda di baris bawah: ketukan pertama hanya menyalakan baris itu
        mobil.ketuk(640, 701);
        Thread.sleep(1200);
        hasil(kuning(), "ketukan meleset ke baris bawah tidak keluar dari game");
        mobil.simpan("game-baris-bawah");
        ketukGame("sesudah tombol dimunculkan", 1);
        mobil.ketuk(640, 701);
        Thread.sleep(1500);
        hasil(!kuning(), "ketukan kedua di baris bawah menekan Beranda ruang");
        pulang("Beranda ruang");
        buka(RUANG);
        gameTampil("sesudah Beranda ruang");
    }

    /** Game harus tampil dalam 5 detik; bila Ruang kembali ke daftar aplikasi, game dibuka lagi dari sana. */
    private void gameTampil(String saat) throws Exception {
        mobil.langkah = "game di Ruang, " + saat;
        long t0 = now();
        while (now() - t0 < BATAS && !kuning()) Thread.sleep(50);
        if (!kuning()) {
            hasil(mobil.contoh() != null && !kosong(), "Ruang tidak kosong, " + saat);
            // Layar virtual baru ada setelah satu aplikasi dibuka, jadi Play Store dulu seperti pengguna
            int[] daftar = mobil.contoh();
            mobil.ketuk(523, 614);
            // Tidak berubah = ikonnya tidak bereaksi, atau Play Store memang sudah di depan. Yang mana, skrip memeriksanya di log.
            if (tungguBeda(daftar, 0.05, BATAS) >= 0) hasil(true, "Play Store di Ruang bereaksi, " + saat);
            else Log.i(Mobil.TAG, "TOKO-DIAM " + saat);
            Thread.sleep(4000);
            mobil.simpan("ruang-playstore-" + saat.replace(' ', '-'));
            Log.i(Mobil.TAG, "BUKA-GAME " + saat);
            t0 = now();
            while (now() - t0 < 12000 && !kuning()) Thread.sleep(50);
        }
        long ms = now() - t0;
        mobil.simpan("ruang-game-" + saat.replace(' ', '-'));
        hasil(kuning(), "game tampil di layar mobil, " + saat + " (" + ms + " ms)");
        Thread.sleep(700);
    }

    private void ketukGame(String saat, int n) throws Exception {
        mobil.langkah = "ketuk game, " + saat;
        Log.i(Mobil.TAG, "KETUK-MULAI " + n + " " + saat);
        for (int i = 0; i < n; i++) { mobil.ketuk(560 + i * 15, 300); Thread.sleep(250); }
        Thread.sleep(1500);
        Log.i(Mobil.TAG, "KETUK-SELESAI");
    }

    private boolean kuning() {
        int[] a = mobil.contoh();
        if (a == null) return false;
        int p = a[35 * Mobil.GX + 80];
        return Math.abs((p >> 16 & 255) - 0xFF) < 30 && Math.abs((p >> 8 & 255) - 0xC2) < 30 && Math.abs((p & 255) - 0x3C) < 40;
    }

    /** Mulai dan berhenti berkali-kali: layar mobil tidak boleh sekali pun membeku pada gambar lama. */
    private void mirrorUlang(int n) throws Exception {
        sambung();
        int mulai = 0, beku = 0;
        for (int i = 1; i <= n; i++) {
            int[] a = mobil.contoh();
            mobil.langkah = "Mirroring ulang " + i;
            ketukIkon(MIRRORING);
            if (tungguBeda(a, 0.4, BATAS) < 0) { mulai++; mobil.simpan("ulang-gagal-mulai-" + i); continue; }
            Thread.sleep(200 + 150 * (i % 5));
            mobil.tombol(0);
            if (tungguBeranda(BATAS) < 0) {
                beku++;
                mobil.simpan("ulang-beku-" + i);
                Log.w(Mobil.TAG, "layar membeku setelah berhenti ke-" + i);
                mobil.ambilLayar();
                mobil.beriLayar(1280, 720, 160);
                Thread.sleep(1500);
            }
            Thread.sleep(300);
        }
        hasil(mulai == 0, "Mirroring selalu mulai (" + mulai + " gagal dari " + n + ")");
        hasil(beku == 0, "layar mobil tidak membeku setelah Mirroring berhenti (" + beku + " dari " + n + ")");
    }

    /** Dashboard, lalu ikon AutoHub Mirroring, lalu kembali ke Dashboard dan mulai Mirroring dari sana. */
    private void gantiIkon() throws Exception {
        sambung();
        Mobil dash = mobil;
        dash.ambilLayar();
        Mobil m = new Mobil(getApplicationContext(), "MirrorCarAppService");
        m.langkah = "ikon AutoHub Mirroring";
        long t0 = now();
        if (!m.sambung(1280, 720, 160)) { gagal("ikon AutoHub Mirroring tidak menyambung"); m.cabut(); return; }
        mobil = m;
        long ms = -1;
        while (now() - t0 < BATAS) { if (mobil.contoh() != null && !kosong()) { ms = now() - t0; break; } Thread.sleep(50); }
        hasil(ms >= 0, "ikon AutoHub Mirroring menampilkan gambar (" + ms + " ms)");
        Thread.sleep(4000);
        m.simpan("ikon-mirroring");
        m.putus();
        mobil = dash;
        dash.beriLayar(1280, 720, 160);
        hasil(tungguBeranda(BATAS) >= 0, "Dashboard tampil lagi setelah ikon Mirroring ditutup");
        Thread.sleep(1000);
        mirrorDari("Dashboard sesudah ganti ikon");
        pulang("Mirroring sesudah ganti ikon");
    }

    /** Contekan perintah suara mobil: terbuka, bisa ditambah lewat keyboard, tetap tampil saat mobil jalan. */
    private void hiGeely() throws Exception {
        sambung();
        int[] a = mobil.contoh();
        mobil.langkah = "buka Hi Geely";
        ketukIkon(9); // sesudah File, selama Ruang Virtual belum dinyalakan
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "ikon Hi Geely bereaksi");
        Thread.sleep(1500);
        mobil.simpan("higeely");
        hasil(!kosong(), "isi Hi Geely tampil");
        a = mobil.contoh();
        mobil.langkah = "tambah ucapan";
        mobil.ketuk(1210, 75);
        tungguBeda(a, 0.05, BATAS);
        Thread.sleep(800);
        mobil.simpan("higeely-keyboard");
        hasil(bedaBawah(a, mobil.contoh()) > 0.6, "keyboard muncul untuk menambah ucapan");
        ketik("open the sunshade");
        mobil.simpan("higeely-diketik");
        mobil.ketuk(1056, 693); // Enter
        Thread.sleep(3500);
        double tambahan = bedaBawah(a, mobil.contoh());
        mobil.simpan("higeely-ditambah");
        hasil(tambahan > 0.002 && tambahan < 0.5, "ucapan yang ditambah tampil dan keyboard tertutup (" + tambahan + ")");
        for (int i = 0; i < 6; i++) { mobil.kecepatan(40); Thread.sleep(500); }
        mobil.simpan("higeely-jalan");
        hasil(!kosong(), "Hi Geely tetap tampil saat mobil jalan");
        mobil.kecepatan(0);
        pulang("Hi Geely");
    }

    /** Kolom cari dan mikrofonnya: harus terbuka cepat dan tidak menunggu selamanya. */
    private void cari() throws Exception {
        sambung();
        for (int[] titik : new int[][]{CARI, MIKROFON}) {
            int x = titik[0];
            String apa = titik == CARI ? "kolom cari" : "mikrofon cari";
            int[] a = mobil.contoh();
            mobil.langkah = "buka " + apa;
            mobil.ketuk(x, titik[1]);
            long ms = tungguBeda(a, 0.05, BATAS);
            hasil(ms >= 0, apa + " bereaksi (" + ms + " ms)");
            Thread.sleep(3000);
            mobil.simpan("cari-" + x + "-3dtk");
            Thread.sleep(17000);
            mobil.simpan("cari-" + x + "-20dtk");
            pulang(apa);
        }
        // Mengetik cepat "netflix" di keyboard layar mobil lalu Enter
        mobil.ketuk(CARI[0], CARI[1]);
        Thread.sleep(1500);
        mobil.langkah = "mengetik netflix";
        int[][] huruf = {{892, 650}, {320, 561}, {574, 561}, {495, 605}, {1203, 605}, {955, 561}, {382, 650}};
        for (int[] h : huruf) { mobil.ketuk(h[0], h[1]); Thread.sleep(70); }
        Thread.sleep(1500);
        mobil.simpan("cari-ketik");
        int[] ketik = mobil.contoh();
        mobil.ketuk(1056, 693);
        hasil(tungguBeda(ketik, 0.3, BATAS) >= 0, "Enter membuka hasil pencarian netflix");
        Thread.sleep(1500);
        mobil.simpan("cari-enter");
        pulang("hasil pencarian");
    }

    /** Tombol mikrofon Android Auto dari dalam halaman dan Mirroring: kotak suara tampil, lalu kembali ke tempat semula. */
    private void suara() throws Exception {
        sambung();
        suaraDari("Beranda", 2);
        ketukIkon(0);
        Thread.sleep(9000);
        suaraDari("YouTube", 2);
        pulang("YouTube sesudah suara");
        ketukIkon(1);
        Thread.sleep(20000);
        suaraDari("Netflix", 2);
        pulang("Netflix sesudah suara");
        if (mirrorDari("Beranda sebelum suara")) suaraDari("Mirroring", 3);
        pulang("Mirroring sesudah suara");
    }

    private void suaraDari(String dari, int tombolMik) throws Exception {
        int[] asal = mobil.contoh();
        mobil.simpan("suara-sebelum-" + dari);
        mobil.langkah = "mikrofon dari " + dari;
        boolean jawab = mobil.tombol(tombolMik);
        // Kotak suara dan YouTube sama-sama hampir hitam, jadi beda warna yang kecil pun dihitung
        long t0 = now(), ms = -1;
        while (ms < 0 && now() - t0 < BATAS) { if (beda(asal, mobil.contoh(), 0, Mobil.GY, 6) >= 0.5) ms = now() - t0; else Thread.sleep(40); }
        hasil(jawab && ms >= 0, "mikrofon Android Auto dari " + dari + " menampilkan kotak suara (" + ms + " ms)");
        Thread.sleep(1500);
        mobil.simpan("suara-kotak-" + dari);
        int[] kotak = mobil.contoh();
        mobil.tombol(1); // satu kali Kembali harus cukup
        tungguBeda(kotak, 0.08, BATAS);
        Thread.sleep(1500);
        mobil.simpan("suara-sesudah-" + dari);
        double d = beda(asal, mobil.contoh(), 0, Mobil.GY, 6);
        // Halaman Netflix bisa selesai dimuat selama kotak suara terbuka; yang pasti, kotaknya harus hilang
        boolean berubah = "Netflix".equals(dari) && beda(kotak, mobil.contoh(), 0, Mobil.GY) >= 0.08;
        hasil(d < 0.1 || berubah, "sesudah kotak suara ditutup kembali ke " + dari + " (beda " + Math.round(d * 100) + "%)");
    }

    /** Perbarui dari layar mobil: AutoHub tertutup saat dipasang, lalu harus bisa disambung lagi. */
    private void perbarui() throws Exception {
        sambung();
        mobil.simpan("perbarui-beranda");
        mobil.langkah = "membuka kartu Versi baru";
        int[] a = mobil.contoh();
        mobil.ketuk(1172, 20);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "kartu Versi baru terbuka");
        Thread.sleep(700);
        mobil.simpan("perbarui-kartu");
        mobil.langkah = "Perbarui ditekan";
        mobil.ketuk(1193, 164);
        long t0 = now();
        Thread.sleep(1500);
        mobil.simpan("perbarui-berjalan");
        while (now() - t0 < 90000 && !mobil.putusSendiri) Thread.sleep(200);
        hasil(mobil.putusSendiri, "AutoHub ditutup untuk dipasang (" + (now() - t0) + " ms)");
        if (!mobil.putusSendiri) mobil.simpan("perbarui-macet");
        mobil.cabut();
        Thread.sleep(15000);
        sambung();
        mobil.simpan("perbarui-sesudah");
    }

    /** Berbagai masukan dari layar mobil: mengetik di situs dan kolom alamat, menggulir situs dan aplikasi HP. */
    private void masukan() throws Exception {
        sambung();
        buka(0);
        Thread.sleep(9000);
        mobil.langkah = "mengetik di YouTube";
        int[] a = mobil.contoh();
        mobil.ketuk(640, 266);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "kolom cari YouTube bereaksi");
        Thread.sleep(2500);
        mobil.simpan("masukan-youtube-keyboard");
        boolean keyboard = bedaBawah(a, mobil.contoh()) > 0.6;
        hasil(keyboard, "keyboard muncul sendiri saat kolom cari YouTube disentuh");
        if (!keyboard) { mobil.ketuk(1160, 26); Thread.sleep(1200); mobil.simpan("masukan-youtube-tombol-keyboard"); }
        ketik("kucing lucu");
        Thread.sleep(1500);
        mobil.simpan("masukan-youtube-ketik");
        a = mobil.contoh();
        mobil.ketuk(1056, 693);
        hasil(tungguBeda(a, 0.15, BATAS) >= 0, "Enter di YouTube membuka hasil pencarian");
        Thread.sleep(5000);
        mobil.simpan("masukan-youtube-hasil");
        a = mobil.contoh();
        mobil.geser(0, 300);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "halaman YouTube bisa digulir");
        Thread.sleep(1500);
        mobil.simpan("masukan-youtube-gulir");
        mobil.langkah = "mengetik di kolom alamat";
        a = mobil.contoh();
        mobil.ketuk(540, 26);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "kolom alamat bereaksi");
        Thread.sleep(1200);
        ketik("example");
        mobil.ketuk(230, 693); // .com
        Thread.sleep(1000);
        mobil.simpan("masukan-alamat-ketik");
        a = mobil.contoh();
        mobil.ketuk(1056, 693);
        hasil(tungguBeda(a, 0.3, BATAS) >= 0, "alamat yang diketik terbuka");
        Thread.sleep(3000);
        mobil.simpan("masukan-alamat-hasil");
        pulang("situs");
        if (!mirrorDari("masukan")) return;
        a = mobil.contoh();
        Log.i(Mobil.TAG, "BUKA-SETELAN-HP");
        tungguBeda(a, 0.15, 8000);
        Thread.sleep(3000);
        mobil.simpan("masukan-mirror-setelan");
        a = mobil.contoh();
        mobil.langkah = "menggulir saat Mirroring";
        mobil.geser(0, 300);
        hasil(tungguBeda(a, 0.008, BATAS) >= 0, "aplikasi HP bisa digulir dari mobil saat Mirroring");
        Thread.sleep(1500);
        mobil.simpan("masukan-mirror-gulir");
        pulang("Mirroring masukan");
        // Navigasi harus terbuka di layar mobil, bukan sebagai aplikasi HP
        a = mobil.contoh();
        mobil.langkah = "navigasi dari kolom cari";
        mobil.ketuk(CARI[0], CARI[1]);
        tungguBeda(a, 0.05, BATAS);
        Thread.sleep(1200);
        ketik("navigasi ke monas");
        Thread.sleep(1000);
        mobil.ketuk(1056, 693);
        long t0 = now();
        while (now() - t0 < BATAS && mobil.bukaMobil.isEmpty()) Thread.sleep(50);
        mobil.simpan("masukan-navigasi");
        hasil(mobil.bukaMobil.contains("NAVIGATE"), "navigasi dibuka di layar mobil (" + mobil.bukaMobil + ")");
    }

    /** Mengetik di keyboard AutoHub di layar 1280x720. */
    private void ketik(String s) throws Exception {
        for (char c : s.toCharArray()) {
            int i;
            if (c == ' ') mobil.ketuk(536, 693);
            else if ((i = "qwertyuiop".indexOf(c)) >= 0) mobil.ketuk(66 + 127.3f * i, 561);
            else if ((i = "asdfghjkl".indexOf(c)) >= 0) mobil.ketuk(74 + 141.4f * i, 605);
            else mobil.ketuk(256 + 127.5f * "zxcvbnm".indexOf(c), 650);
            Thread.sleep(150);
        }
    }

    /** Skrip yang mengemudikan mobil tiruan: am broadcast -a id.autohub.ujihost.AKSI --es a ketuk --es n 640,360. */
    private void kendali() throws Exception {
        java.util.concurrent.LinkedBlockingQueue<String[]> antre = new java.util.concurrent.LinkedBlockingQueue<>();
        android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                antre.add(new String[]{String.valueOf(i.getStringExtra("a")), String.valueOf(i.getStringExtra("n"))});
            }
        };
        registerReceiver(r, new android.content.IntentFilter("id.autohub.ujihost.AKSI"), RECEIVER_EXPORTED);
        try {
            sambung();
            // Mobil sungguhan terus mengirim kecepatan. Bila berhenti lebih dari 5 detik, AutoHub memakai GPS (di emulator: diam)
            Thread t = new Thread(() -> {
                try { while (kendaliJalan) { if (laju >= 0) mobil.kecepatan(laju); Thread.sleep(250); } } catch (Exception e) { Log.w(Mobil.TAG, "kecepatan berhenti dikirim", e); }
            });
            t.setDaemon(true); t.start();
            Log.i(Mobil.TAG, "KENDALI-SIAP");
            while (true) {
                String[] k = antre.poll(180, java.util.concurrent.TimeUnit.SECONDS);
                if (k == null || k[0].equals("selesai")) return;
                mobil.langkah = "kendali " + k[0] + " " + k[1];
                String[] x = k[1].split(",");
                switch (k[0]) {
                    case "ketuk": mobil.ketuk(Float.parseFloat(x[0]), Float.parseFloat(x[1])); break;
                    case "geser": mobil.geser(Float.parseFloat(x[0]), Float.parseFloat(x[1])); break;
                    case "daerah": mobil.daerahTerlihat(Integer.parseInt(x[0]), Integer.parseInt(x[1]), Integer.parseInt(x[2]), Integer.parseInt(x[3])); break;
                    case "buka": buka(Integer.parseInt(k[1])); break;
                    case "mirror": mirrorDari(k[1]); break;
                    case "pulang": pulang(k[1]); break;
                    case "simpan": mobil.simpan(k[1]); break;
                    case "kecepatan": laju = Float.parseFloat(k[1]); Thread.sleep(1000); break;
                }
                Log.i(Mobil.TAG, "KENDALI-SUDAH " + k[0] + " " + k[1]);
            }
        } finally { kendaliJalan = false; unregisterReceiver(r); }
    }

    private void lama(int n) throws Exception {
        sambung();
        int[] urut = {0, 8, 3, 5, 1, 2};
        for (int i = 0; i < n; i++) {
            int k = urut[i % urut.length];
            mobil.langkah = "pemakaian lama ke-" + i + " " + IKON[k];
            ketukIkon(k);
            Thread.sleep(2500);
            if (i % 3 == 0) mobil.geser(0, 300);
            Thread.sleep(500);
            mobil.tombol(0);
            if (tungguBeranda(BATAS) < 0) { mobil.simpan("lama-gagal-" + i); gagal("tidak kembali ke Beranda, putaran " + i + " " + IKON[k]); return; }
            if (i % 10 == 9) { Log.i(Mobil.TAG, "UKUR-MEMORI " + (i + 1)); Thread.sleep(1500); }
        }
        hasil(true, "pemakaian lama " + n + " putaran");
    }

    private void acak(long benih, int n) throws Exception {
        sambung();
        Random r = new Random(benih);
        Log.i(Mobil.TAG, "ACAK benih=" + benih + " n=" + n);
        for (int i = 0; i < n && !mobil.putusSendiri; i++) {
            int p = r.nextInt(100);
            String apa;
            if (p < 62) {
                float x = r.nextInt(mobil.lebar), y = r.nextInt(mobil.tinggi);
                apa = "ketuk " + x + "," + y; mobil.langkah = "acak " + i + " " + apa; mobil.ketuk(x, y);
            } else if (p < 82) {
                float dx = r.nextInt(601) - 300, dy = r.nextInt(601) - 300;
                apa = "geser " + dx + "," + dy; mobil.langkah = "acak " + i + " " + apa; mobil.geser(dx, dy);
            } else if (p < 90) { apa = "kembali"; mobil.langkah = "acak " + i + " " + apa; mobil.tombol(1);
            } else if (p < 96) { apa = "beranda"; mobil.langkah = "acak " + i + " " + apa; mobil.tombol(0);
            } else if (p < 98) { apa = "kecepatan"; mobil.langkah = "acak " + i + " " + apa; float v = r.nextInt(3) * 20; for (int k = 0; k < 3; k++) mobil.kecepatan(v);
            } else { apa = "layar"; mobil.langkah = "acak " + i + " " + apa; mobil.ambilLayar(); Thread.sleep(200); mobil.beriLayar(1280, 720, 160); }
            Log.i(Mobil.TAG, "acak " + i + " " + apa);
            Thread.sleep(80 + r.nextInt(500));
            if (i % 50 == 49) mobil.simpan("acak-" + benih + "-" + (i + 1));
        }
        for (int k = 0; k < 3; k++) mobil.kecepatan(0);
        mobil.langkah = "sesudah acak";
        hasil(mobil.tombol(0), "tombol beranda menjawab setelah " + n + " gerakan acak");
        Thread.sleep(2000);
        mobil.simpan("acak-" + benih + "-akhir");
        hasil(mobil.contoh() != null && !kosong(), "layar tidak kosong setelah gerakan acak");
        // Setelan bisa berubah oleh ketukan acak, jadi yang diperiksa hanya bahwa ikon pertama masih bereaksi
        int[] a = mobil.contoh();
        ketukIkon(0);
        hasil(tungguBeda(a, 0.05, BATAS) >= 0, "layar masih bereaksi terhadap ketukan setelah gerakan acak");
    }

    // ---------------- langkah bersama ----------------

    private void sambung() throws Exception {
        mobil = new Mobil(getApplicationContext(), "HubCarAppService");
        mobil.langkah = "menyambung";
        long t0 = now();
        if (!mobil.sambung(1280, 720, 160)) { gagal("menyambung ke AutoHub"); throw new IllegalStateException("tidak tersambung"); }
        long ms = -1;
        while (now() - t0 < 15000) { if (mobil.contoh() != null && !kosong()) { ms = now() - t0; break; } Thread.sleep(50); }
        hasil(ms >= 0 && ms <= BATAS, "Beranda tampil setelah menyambung (" + ms + " ms)");
        // Tunggu ikon selesai dimuat dan gambar tenang
        tenang(700, 6000);
        beranda = mobil.contoh();
        mobil.simpan("beranda");
    }

    private boolean mirrorDari(String dari) throws Exception {
        int[] a = mobil.contoh();
        mobil.langkah = "mulai Mirroring dari " + dari;
        ketukIkon(MIRRORING);
        long ms = tungguBeda(a, 0.4, BATAS);
        mobil.simpan("mirror-" + dari.replace(' ', '-'));
        hasil(ms >= 0, "Mirroring dari " + dari + " tampil di mobil (" + ms + " ms)");
        Thread.sleep(1500);
        mobil.simpan("mirror-" + dari.replace(' ', '-') + "-tenang");
        return ms >= 0;
    }

    private void buka(int i) throws Exception {
        int[] a = mobil.contoh();
        mobil.langkah = "buka " + IKON[i];
        ketukIkon(i);
        long ms = tungguBeda(a, 0.05, BATAS);
        if (ms < 0) mobil.simpan("gagal-buka-" + IKON[i]);
        hasil(ms >= 0, "ikon " + IKON[i] + " bereaksi (" + ms + " ms)");
    }

    private void pulang(String dari) throws Exception {
        mobil.langkah = "Beranda dari " + dari;
        boolean jawab = mobil.tombol(0);
        long ms = tungguBeranda(BATAS);
        if (ms < 0) mobil.simpan("gagal-pulang-" + dari.replace(' ', '-'));
        hasil(jawab && ms >= 0, "tombol Beranda dari " + dari + " (" + ms + " ms)");
        Thread.sleep(600);
    }

    /** Kotak tiap ikon (urutan IKON) gaya Dinamis di layar 1280x720 kepadatan 160; di bawahnya masih ada satu baris pintasan. */
    private static final int[][] LETAK = {{436, 180}, {627, 180}, {818, 180}, {1009, 105}, {1175, 105}, {1009, 253}, {1175, 253}, {457, 406}, {689, 406}, {921, 406}};
    private static final int[] CARI = {950, 671}, MIKROFON = {1236, 671};
    private void ketukIkon(int i) throws Exception { mobil.ketuk(LETAK[i][0], LETAK[i][1]); }

    // ---------------- membandingkan gambar ----------------

    /** Bagian atas saja: dok aplikasi terakhir di bawah memang berubah. */
    private static final int GRY = 36;

    private long tungguBeda(int[] a, double batas, long ms) throws Exception {
        long t0 = now();
        while (now() - t0 < ms) { if (beda(a, mobil.contoh(), 0, Mobil.GY) >= batas) return now() - t0; Thread.sleep(40); }
        return -1;
    }

    private long tungguBeranda(long ms) throws Exception {
        long t0 = now();
        while (now() - t0 < ms) {
            // Hanya daerah ikon (kanan atas); jam dan widget musik di kiri boleh berubah
            if (beda(beranda, mobil.contoh(), 66, GRY) < 0.12) return now() - t0;
            Thread.sleep(40);
        }
        return -1;
    }

    private void tenang(long diam, long batas) throws Exception {
        long t0 = now(), sejak = now(), n = mobil.jumlahGambar;
        while (now() - t0 < batas) {
            if (mobil.jumlahGambar != n) { n = mobil.jumlahGambar; sejak = now(); }
            if (now() - sejak >= diam) return;
            Thread.sleep(50);
        }
    }

    private static double beda(int[] a, int[] b, int x0, int y1) { return beda(a, b, x0, y1, 20); }

    private static double beda(int[] a, int[] b, int x0, int y1, int warna) {
        if (a == null || b == null) return a == b ? 0 : 1;
        int n = 0, s = 0;
        for (int y = 6; y < y1; y++) for (int x = x0; x < Mobil.GX; x++) {
            int p = a[y * Mobil.GX + x], q = b[y * Mobil.GX + x];
            n++;
            if (Math.abs((p >> 16 & 255) - (q >> 16 & 255)) > warna || Math.abs((p >> 8 & 255) - (q >> 8 & 255)) > warna || Math.abs((p & 255) - (q & 255)) > warna) s++;
        }
        return (double) s / n;
    }

    /** Seberapa banyak daerah spedometer (kiri atas layar utama) berubah. */
    private static double bedaSpedometer(int[] a, int[] b) {
        if (a == null || b == null) return 0;
        int n = 0, s = 0;
        for (int y = 12; y < 42; y++) for (int x = 3; x < 41; x++) {
            int p = a[y * Mobil.GX + x], q = b[y * Mobil.GX + x];
            n++;
            if (Math.abs((p >> 16 & 255) - (q >> 16 & 255)) + Math.abs((p >> 8 & 255) - (q >> 8 & 255)) + Math.abs((p & 255) - (q & 255)) > 60) s++;
        }
        return (double) s / n;
    }

    /** Seberapa banyak daerah keyboard (sepertiga bawah layar) berubah. */
    private static double bedaBawah(int[] a, int[] b) {
        if (a == null || b == null) return 0;
        int n = 0, s = 0;
        for (int i = a.length * 3 / 4; i < a.length; i++) {
            n++;
            if (Math.abs((a[i] >> 16 & 255) - (b[i] >> 16 & 255)) + Math.abs((a[i] >> 8 & 255) - (b[i] >> 8 & 255)) + Math.abs((a[i] & 255) - (b[i] & 255)) > 24) s++;
        }
        return (double) s / n;
    }

    /** Hampir semua titik berwarna sama: layar hitam atau putih polos. */
    private boolean kosong() {
        int[] a = mobil.contoh();
        if (a == null) return true;
        int acuan = a[(Mobil.GY / 2) * Mobil.GX + Mobil.GX / 2], beda = 0;
        for (int p : a)
            if (Math.abs((p >> 16 & 255) - (acuan >> 16 & 255)) + Math.abs((p >> 8 & 255) - (acuan >> 8 & 255)) + Math.abs((p & 255) - (acuan & 255)) > 24) beda++;
        return beda < a.length / 150;
    }

    private static long now() { return SystemClock.elapsedRealtime(); }
    private static void hasil(boolean ok, String s) { if (ok) Log.i(Mobil.TAG, "LULUS " + s); else gagal(s); }
    private static void gagal(String s) { Log.e(Mobil.TAG, "GAGAL " + s); }
}
