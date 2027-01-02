#!/usr/bin/env python3
"""ukur.py bingkai GAMBAR [merah]: bingkai biru remote harus pas mengelilingi benda uji (ungu, atau tombol merah).
ukur.py penunjuk GAMBAR X,Y: titik yang diterima halaman (terhadap sudut benda) harus sama dengan penunjuk yang terlihat."""
import subprocess, sys
L, T = 1280, 720
d = subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', sys.argv[2], '-vf', f'scale={L}:{T}:flags=neighbor', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], capture_output=True).stdout
d = bytearray(d)
if len(d) != L * T * 3: print('tidak ada gambar'); sys.exit(1)

def kotak(cocok, n):  # batas baris dan kolom yang berisi sedikitnya n titik berwarna itu
    b, k = [0] * T, [0] * L
    for i in range(0, len(d), 3):
        if cocok(d[i], d[i + 1], d[i + 2]): b[i // 3 // L] += 1; k[i // 3 % L] += 1
    y = [i for i, v in enumerate(b) if v >= n]; x = [i for i, v in enumerate(k) if v >= n]
    return (x[0], y[0], x[-1] + 1, y[-1] + 1) if x and y else None

ungu = lambda r, g, b: r > 220 and g < 50 and b > 220
merah = lambda r, g, b: r > 200 and g < 50 and b < 60
biru = lambda r, g, b: abs(r - 0x4D) < 16 and abs(g - 0xA3) < 16 and b > 235
if sys.argv[1] == 'bingkai':
    garis = kotak(biru, 30)
    if 'merah' in sys.argv:  # tombol lebar: baris yang isinya sedikit, seperti logo merah Netflix, tidak ikut
        baris = [y for y in range(T) if sum(merah(*d[i:i + 3]) for i in range(y * L * 3, (y + 1) * L * 3, 3)) >= 250]
        for y in set(range(T)) - set(baris): d[y * L * 3:(y + 1) * L * 3] = bytes(L * 3)
    benda = kotak(merah if 'merah' in sys.argv else ungu, 30)
    if not benda or not garis: print(f'benda {benda}, bingkai {garis}'); sys.exit(1)
    luar = (benda[0] - 4, benda[1] - 4, benda[2] + 4, benda[3] + 4)  # garis 4 px digambar 2 px di luar benda
    beda = [g - l for g, l in zip(garis, luar)]
    print(f'benda {benda}, bingkai {garis}, selisih kiri/atas/kanan/bawah {beda}'); sys.exit(max(map(abs, beda)) > 8)
# Penunjuk bulat bergaris tepi gelap, tembus pandang 90% di atas benda ungu
bulat = kotak(lambda r, g, b: 0x40 < r < 0x70 and 0x80 < g < 0xB0 and b > 225, 5); benda = kotak(ungu, 30)
if not bulat or not benda: print(f'penunjuk {bulat}, benda {benda}'); sys.exit(1)
x, y = map(float, sys.argv[3].split(',')); p = ((bulat[0] + bulat[2]) / 2, (bulat[1] + bulat[3]) / 2); k = (benda[0] + x, benda[1] + y)
print(f'penunjuk terlihat di {p}, yang tertekan {k}'); sys.exit(max(abs(p[0] - k[0]), abs(p[1] - k[1])) > 8)
