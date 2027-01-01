#!/usr/bin/env python3
"""ukur.py KASUS AWALAN [BAGIAN]: membandingkan gambar layar mobil saat parkir dan jalan. Video contoh berwarna ungu polos.
BAGIAN diisi untuk halaman asli: luas pemutar terhadap halaman; hanya dicatat, tidak dinilai."""
import subprocess, sys

def baca(f):
    return subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', f, '-vf', 'scale=640:360:flags=neighbor', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'],
                          capture_output=True).stdout

def titik(d): return [(d[i], d[i + 1], d[i + 2]) for i in range(0, len(d), 3)]
def ungu(p): return p[0] > 150 and p[1] < 110 and p[2] > 150
def gelap(p): return max(p) < 60

k, awal = sys.argv[1], sys.argv[2]
parkir = titik(baca(awal + '-parkir.png'))
if not parkir: print(f'GAGAL [penutup] {k}: tidak ada gambar'); sys.exit()

def luas(nama):
    j = titik(baca(f'{awal}-{nama}.png'))
    if not j: return None
    return sum(map(ungu, j)), sum(gelap(q) and not gelap(p) for p, q in zip(parkir, j))

if len(sys.argv) > 3:
    r = luas('jalan-1')
    print(f'  {k}: bagian layar yang menjadi hitam {r[1] / len(parkir):.0%}, pemutar menurut halaman {float(sys.argv[3]):.0%} halaman' if r else f'  {k}: tidak ada gambar')
    sys.exit()

video = sum(map(ungu, parkir))
if video < len(parkir) * .02: print(f'GAGAL [penutup] {k}: video contoh tidak tampil saat parkir'); sys.exit()
hasil = [luas(f'jalan-{i}') for i in (1, 2, 3)]
if None in hasil: print(f'GAGAL [penutup] {k}: gambar saat jalan tidak lengkap'); sys.exit()
bocor = max(h[0] for h in hasil) / video; tutup = max(h[1] for h in hasil) / video
nilai = lambda ok: 'LULUS' if ok else 'GAGAL'
print(f'{nilai(bocor <= .02)} [penutup] {k}: video tertutup saat jalan (masih terlihat {bocor:.0%})')
if k == 'penuh': # setelah keluar dari layar penuh, halamannya harus terlihat lagi
    gelapnya = max(h[1] for h in hasil) / len(parkir)
    print(f'{nilai(gelapnya < .4)} [penutup] {k}: halaman terlihat lagi, tidak hitam semua ({gelapnya:.0%} layar hitam)')
else:
    print(f'{nilai(tutup <= 1.5)} [penutup] {k}: penutup seluas video ({tutup:.2f} kali)')
b = luas('berhenti')
if k != 'penuh': print(f'{nilai(b and b[0] >= video * .9)} [penutup] {k}: video tampil lagi setelah berhenti')
