package id.autohub.ujihost;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.location.Location;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import androidx.car.app.HandshakeInfo;
import androidx.car.app.IAppHost;
import androidx.car.app.IAppManager;
import androidx.car.app.ICarApp;
import androidx.car.app.ICarHost;
import androidx.car.app.IOnDoneCallback;
import androidx.car.app.ISurfaceCallback;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.constraints.IConstraintHost;
import androidx.car.app.hardware.ICarHardwareHost;
import androidx.car.app.hardware.ICarHardwareResult;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.info.Speed;
import androidx.car.app.model.Action;
import androidx.car.app.model.TemplateWrapper;
import androidx.car.app.navigation.INavigationHost;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.serialization.Bundleable;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pengganti Android Auto untuk uji: menyambung ke layanan mobil AutoHub lewat jalur Car App Library yang sama
 * (jabat tangan, surface, ketuk, geser, tombol, kecepatan), lalu membaca gambar yang dikirim AutoHub.
 */
final class Mobil implements ServiceConnection {
    static final String TAG = "UjiMobil";
    static final String PAKET = "id.autohub.app";
    private static final int TIPE_KECEPATAN = 5; // ICarHardwareResultTypes.TYPE_INFO_SPEED
    static final int GX = 160, GY = 90;
    static final int TOMBOL_AA = 88; // tinggi tombol Android Auto di tepi atas

    private final Context ctx;
    private final String layanan;
    private final HandlerThread gambarThread = new HandlerThread("gambar");
    private final Handler gambarHandler;
    private final CountDownLatch tersambung = new CountDownLatch(1);
    private final CountDownLatch adaSurface = new CountDownLatch(1);

    private volatile ICarApp app;
    private volatile IAppManager manager;
    private volatile ISurfaceCallback surface;
    private volatile ICarHardwareResult pendengarKecepatan;
    volatile boolean putusSendiri;

    private ImageReader reader;
    private Image terakhir;
    private final Object kunci = new Object();
    volatile long jumlahGambar;
    int lebar, tinggi, dpi;

    // Penjaga utas utama AutoHub
    private volatile boolean jaga;
    volatile long macetTerlama;
    volatile String macetSaat = "";
    volatile String langkah = "";

    Mobil(Context ctx, String layanan) {
        this.ctx = ctx;
        this.layanan = layanan;
        gambarThread.start();
        gambarHandler = new Handler(gambarThread.getLooper());
    }

    // ---------------- sambung dan putus ----------------

    /** Menyambung sampai surface diberikan. false bila salah satu langkah tidak dijawab dalam batas waktu. */
    boolean sambung(int w, int h, int d) throws Exception {
        Intent i = new Intent("androidx.car.app.CarAppService").setComponent(new ComponentName(PAKET, PAKET + ".car." + layanan));
        if (!ctx.bindService(i, this, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT)) return false;
        if (!tersambung.await(10, TimeUnit.SECONDS)) return false;
        if (panggil(cb -> app.getAppInfo(cb), 5000) == null) return false;
        if (panggil(cb -> app.onHandshakeCompleted(Bundleable.create(new HandshakeInfo(ctx.getPackageName(), 6)), cb), 5000) == null) return false;
        if (panggil(cb -> app.onAppCreate(host, i, ctx.getResources().getConfiguration(), cb), 10000) == null) return false;
        if (panggil(cb -> app.onAppStart(cb), 5000) == null) return false;
        if (panggil(cb -> app.onAppResume(cb), 5000) == null) return false;
        AtomicReference<IAppManager> b = new AtomicReference<>();
        CountDownLatch l = new CountDownLatch(1);
        app.getManager("app", new IOnDoneCallback.Stub() {
            @Override public void onSuccess(Bundleable r) {
                try { b.set((IAppManager) r.get()); } catch (Exception e) { Log.w(TAG, "manager", e); }
                l.countDown();
            }
            @Override public void onFailure(Bundleable r) { l.countDown(); }
        });
        if (!l.await(5, TimeUnit.SECONDS) || b.get() == null) return false;
        manager = b.get();
        if (!adaSurface.await(5, TimeUnit.SECONDS)) return false;
        beriLayar(w, h, d);
        mulaiJaga();
        return true;
    }

    /** Putus baik-baik, seperti pindah dari Android Auto. */
    void putus() {
        jaga = false;
        try { if (app != null) panggil(cb -> app.onAppPause(cb), 3000); } catch (Exception ignored) {}
        try { ambilLayar(); } catch (Exception ignored) {}
        try { if (app != null) panggil(cb -> app.onAppStop(cb), 3000); } catch (Exception ignored) {}
        cabut();
    }

    /** Putus mendadak, seperti kabel dicabut: tanpa pemberitahuan apa pun. */
    void cabut() {
        jaga = false;
        try { ctx.unbindService(this); } catch (Exception ignored) {}
        gambarHandler.post(this::tutupReader);
        gambarThread.quitSafely();
    }

    @Override public void onServiceConnected(ComponentName n, IBinder s) { app = ICarApp.Stub.asInterface(s); tersambung.countDown(); }
    @Override public void onServiceDisconnected(ComponentName n) { putusSendiri = true; Log.e(TAG, "PUTUS proses AutoHub mati saat: " + langkah); }

    // ---------------- layar ----------------

    void beriLayar(int w, int h, int d) throws Exception {
        lebar = w; tinggi = h; dpi = d;
        synchronized (kunci) {
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 4);
            reader.setOnImageAvailableListener(r -> {
                synchronized (kunci) {
                    if (r != reader) return;
                    Image im = r.acquireLatestImage();
                    if (im == null) return;
                    if (terakhir != null) terakhir.close();
                    terakhir = im;
                    jumlahGambar++;
                }
            }, gambarHandler);
        }
        surface.onSurfaceAvailable(Bundleable.create(new SurfaceContainer(reader.getSurface(), w, h, d)), diam);
        Rect semua = new Rect(0, 0, w, h);
        surface.onVisibleAreaChanged(semua, diam);
        // Seperti mobil sungguhan: tombol Android Auto menempati tepi atas (terlihat hanya sesekali)
        surface.onStableAreaChanged(new Rect(0, TOMBOL_AA, w, h), diam);
    }

    /** Batas aman seperti di Geely: bilah Android Auto menempati tepi layar, isi aplikasi harus menyingkir. */
    void daerahTerlihat(int kiri, int atas, int kanan, int bawah) throws RemoteException {
        surface.onVisibleAreaChanged(new Rect(kiri, atas, lebar - kanan, tinggi - bawah), diam);
    }

    void ambilLayar() throws Exception {
        panggil(cb -> surface.onSurfaceDestroyed(Bundleable.create(new SurfaceContainer(reader.getSurface(), lebar, tinggi, dpi)), cb), 3000);
        tutupReader();
    }

    private void tutupReader() {
        synchronized (kunci) {
            if (terakhir != null) { terakhir.close(); terakhir = null; }
            if (reader != null) { reader.close(); reader = null; }
        }
    }

    /** Contoh warna 160x90 dari gambar terakhir; null bila belum ada gambar. */
    int[] contoh() {
        synchronized (kunci) {
            if (terakhir == null) return null;
            Image.Plane p = terakhir.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            int w = terakhir.getWidth(), h = terakhir.getHeight();
            int[] out = new int[GX * GY];
            for (int y = 0; y < GY; y++) for (int x = 0; x < GX; x++) {
                int off = ((y * 2 + 1) * h / (GY * 2)) * p.getRowStride() + ((x * 2 + 1) * w / (GX * 2)) * p.getPixelStride();
                out[y * GX + x] = ((b.get(off) & 255) << 16) | ((b.get(off + 1) & 255) << 8) | (b.get(off + 2) & 255);
            }
            return out;
        }
    }

    /** Warna satu titik layar mobil (0xRRGGBB), letaknya memakai satuan yang sama dengan ketuk(). */
    int warna(int x, int y) {
        synchronized (kunci) {
            if (terakhir == null) return 0;
            Image.Plane p = terakhir.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            int off = Math.min(y, terakhir.getHeight() - 1) * p.getRowStride() + Math.min(x, terakhir.getWidth() - 1) * p.getPixelStride();
            return ((b.get(off) & 255) << 16) | ((b.get(off + 1) & 255) << 8) | (b.get(off + 2) & 255);
        }
    }

    void simpan(String nama) {
        Bitmap bm;
        synchronized (kunci) {
            if (terakhir == null) { Log.w(TAG, "tidak ada gambar untuk " + nama); return; }
            Image.Plane p = terakhir.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            b.rewind();
            bm = Bitmap.createBitmap(p.getRowStride() / p.getPixelStride(), terakhir.getHeight(), Bitmap.Config.ARGB_8888);
            // Baris terakhir ImageReader bisa lebih pendek dari rowStride
            ByteBuffer penuh = ByteBuffer.allocate(p.getRowStride() * terakhir.getHeight());
            penuh.put(b);
            penuh.rewind();
            bm.copyPixelsFromBuffer(penuh);
        }
        try (FileOutputStream f = new FileOutputStream(new File(ctx.getExternalFilesDir(null), nama + ".png"))) {
            bm.compress(Bitmap.CompressFormat.PNG, 100, f);
        } catch (Exception e) { Log.w(TAG, "simpan " + nama, e); }
    }

    // ---------------- sentuhan, tombol, kecepatan ----------------

    void ketuk(float x, float y) throws RemoteException { surface.onClick(x, y); }

    /** Geseran seperti Android Auto: jarak saja, tanpa titik awal, banyak langkah kecil lalu lemparan. */
    void geser(float dx, float dy) throws Exception {
        for (int i = 0; i < 8; i++) { surface.onScroll(dx / 8, dy / 8); Thread.sleep(16); }
        surface.onFling(-dx * 3, -dy * 3);
    }

    /** Menekan tombol kecil Android Auto (0 = beranda/stop, 1 = kembali). false bila tidak dijawab dalam 5 detik. */
    boolean tombol(int nomor) throws Exception {
        // Saat main game hanya ada satu tombol; ketukan pertama memunculkan yang lain
        if (jumlahTombol() == 1 && !(tekan(0) && jumlahTombol() > nomor)) return false;
        return tekan(nomor);
    }

    int jumlahTombol() throws Exception { List<Action> a = aksi(); return a == null ? 0 : a.size(); }

    private List<Action> aksi() throws Exception {
        AtomicReference<TemplateWrapper> t = new AtomicReference<>();
        CountDownLatch l = new CountDownLatch(1);
        manager.getTemplate(new IOnDoneCallback.Stub() {
            @Override public void onSuccess(Bundleable r) {
                try { t.set((TemplateWrapper) r.get()); } catch (Exception e) { Log.w(TAG, "template", e); }
                l.countDown();
            }
            @Override public void onFailure(Bundleable r) { l.countDown(); }
        });
        if (!l.await(5, TimeUnit.SECONDS) || t.get() == null) return null;
        return ((NavigationTemplate) t.get().getTemplate()).getActionStrip().getActions();
    }

    /** Menekan tombol bilah apa adanya. */
    boolean tekan(int nomor) throws Exception {
        List<Action> a = aksi();
        if (a == null || nomor >= a.size()) return false;
        CountDownLatch k = new CountDownLatch(1);
        a.get(nomor).getOnClickDelegate().sendClick(new OnDoneCallback() {
            @Override public void onSuccess(Bundleable r) { k.countDown(); }
            @Override public void onFailure(Bundleable r) { k.countDown(); }
        });
        return k.await(5, TimeUnit.SECONDS);
    }

    /** Aplikasi Android Auto yang diminta AutoHub dibuka di layar mobil (mis. navigasi). */
    volatile String bukaMobil = "";

    boolean kecepatanDidengar() { return pendengarKecepatan != null; }

    void kecepatan(float kmh) throws Exception {
        ICarHardwareResult r = pendengarKecepatan;
        if (r == null) return;
        float ms = kmh / 3.6f;
        Speed s = new Speed.Builder()
                .setRawSpeedMetersPerSecond(new CarValue<>(ms, SystemClock.elapsedRealtime(), CarValue.STATUS_SUCCESS))
                .setDisplaySpeedMetersPerSecond(new CarValue<>(ms, SystemClock.elapsedRealtime(), CarValue.STATUS_SUCCESS))
                .build();
        r.onCarHardwareResult(TIPE_KECEPATAN, true, Bundleable.create(s), diam);
    }

    // ---------------- penjaga utas utama ----------------

    /** Menanyakan template tiap 200 ms. Jawabannya lewat utas utama AutoHub, jadi lamanya = lama AutoHub membeku. */
    private void mulaiJaga() {
        jaga = true;
        new Thread(() -> {
            while (jaga) {
                long t0 = SystemClock.elapsedRealtime();
                String saat = langkah;
                CountDownLatch l = new CountDownLatch(1);
                try {
                    manager.getTemplate(new IOnDoneCallback.Stub() {
                        @Override public void onSuccess(Bundleable r) { l.countDown(); }
                        @Override public void onFailure(Bundleable r) { l.countDown(); }
                    });
                    boolean ok = l.await(20, TimeUnit.SECONDS);
                    if (!jaga) return;
                    long ms = SystemClock.elapsedRealtime() - t0;
                    if (ms >= 700) Log.w(TAG, "BEKU " + ms + " ms" + (ok ? "" : " (belum menjawab)") + " saat: " + saat);
                    if (ms > macetTerlama) { macetTerlama = ms; macetSaat = saat; }
                    Thread.sleep(200);
                } catch (Exception e) { return; }
            }
        }, "jaga").start();
    }

    // ---------------- sisi host ----------------

    interface Kirim { void ke(IOnDoneCallback cb) throws Exception; }

    /** Menunggu jawaban; null bila gagal atau lewat batas waktu. */
    private Boolean panggil(Kirim k, long batas) throws Exception {
        CountDownLatch l = new CountDownLatch(1);
        AtomicReference<Boolean> ok = new AtomicReference<>();
        k.ke(new IOnDoneCallback.Stub() {
            @Override public void onSuccess(Bundleable r) { ok.set(true); l.countDown(); }
            @Override public void onFailure(Bundleable r) {
                try { Log.w(TAG, "AutoHub menjawab gagal saat " + langkah + ": " + (r == null ? "" : r.get())); } catch (Exception ignored) {}
                l.countDown();
            }
        });
        l.await(batas, TimeUnit.MILLISECONDS);
        return ok.get();
    }

    private final IOnDoneCallback.Stub diam = new IOnDoneCallback.Stub() {
        @Override public void onSuccess(Bundleable r) {}
        @Override public void onFailure(Bundleable r) {
            try { Log.w(TAG, "AutoHub gagal saat " + langkah + ": " + (r == null ? "" : r.get())); } catch (Exception ignored) {}
        }
    };

    private final IAppHost.Stub appHost = new IAppHost.Stub() {
        @Override public void invalidate() {}
        @Override public void showToast(CharSequence s, int d) { Log.i(TAG, "pesan di mobil: " + s); }
        @Override public void setSurfaceCallback(ISurfaceCallback c) { if (c != null) { surface = c; adaSurface.countDown(); } }
        @Override public void sendLocation(Location l) {}
        @Override public void showAlert(Bundleable a) {}
        @Override public void dismissAlert(int id) {}
        @Override public Bundleable openMicrophone(Bundleable r) { return null; }
    };

    private final INavigationHost.Stub navHost = new INavigationHost.Stub() {
        @Override public void navigationStarted() {}
        @Override public void navigationEnded() {}
        @Override public void updateTrip(Bundleable t) {}
    };

    private final IConstraintHost.Stub batasHost = new IConstraintHost.Stub() {
        @Override public int getContentLimit(int t) { return 6; }
        @Override public boolean isAppDrivenRefreshEnabled() { return true; }
    };

    private final ICarHardwareHost.Stub hwHost = new ICarHardwareHost.Stub() {
        @Override public void getCarHardwareResult(int t, Bundleable b, ICarHardwareResult r) {}
        @Override public void subscribeCarHardwareResult(int t, Bundleable b, ICarHardwareResult r) { if (t == TIPE_KECEPATAN) pendengarKecepatan = r; }
        @Override public void unsubscribeCarHardwareResult(int t, Bundleable b) { if (t == TIPE_KECEPATAN) pendengarKecepatan = null; }
    };

    private final ICarHost.Stub host = new ICarHost.Stub() {
        @Override public void startCarApp(Intent i) { bukaMobil = i.getAction() + " " + i.getDataString(); Log.i(TAG, "MOBIL-BUKA " + bukaMobil); }
        @Override public void finish() {}
        @Override public IBinder getHost(String t) {
            switch (t) {
                case "app": return appHost;
                case "navigation": return navHost;
                case "constraints": return batasHost;
                case "hardware": return hwHost;
                default: return null;
            }
        }
    };
}
