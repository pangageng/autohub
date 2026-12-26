"""Salin APK dengan versionCode lain (tanpa tanda tangan): naikkan-versi.py MASUK KELUAR KODE. Tanpa KODE: cetak versionCode-nya."""
import struct, sys, zipfile

VERSION_CODE = 0x0101021B


def ubah(xml, kode):
    """Cari atribut android:versionCode di AndroidManifest biner; kembalikan (nilai lama, isi baru)."""
    pos, peta = 8, []
    while pos < len(xml):
        jenis, kepala, ukuran = struct.unpack_from("<HHI", xml, pos)
        if jenis == 0x0180:  # daftar id sumber daya atribut
            peta = struct.unpack_from(f"<{(ukuran - kepala) // 4}I", xml, pos + kepala)
        elif jenis == 0x0102:  # awal elemen; yang pertama adalah <manifest>
            awal, lebar, jumlah = struct.unpack_from("<HHH", xml, pos + kepala + 8)
            for i in range(jumlah):
                a = pos + kepala + awal + i * lebar
                nama = struct.unpack_from("<I", xml, a + 4)[0]
                if nama < len(peta) and peta[nama] == VERSION_CODE:
                    lama = struct.unpack_from("<I", xml, a + 16)[0]
                    return lama, xml[:a + 16] + struct.pack("<I", kode) + xml[a + 20:]
        pos += ukuran
    raise SystemExit("versionCode tidak ditemukan")


with zipfile.ZipFile(sys.argv[1]) as z:
    isi = z.read("AndroidManifest.xml")
    if len(sys.argv) < 4:
        print(ubah(isi, 0)[0])
        raise SystemExit
    with zipfile.ZipFile(sys.argv[2], "w") as w:
        for i in z.infolist():
            if i.filename.startswith("META-INF/") and i.filename.endswith((".SF", ".RSA", ".DSA", ".EC", "MANIFEST.MF")):
                continue
            d = z.read(i)
            w.writestr(i, ubah(isi, int(sys.argv[3]))[1] if i.filename == "AndroidManifest.xml" else d, i.compress_type)
