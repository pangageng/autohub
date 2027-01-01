"""Membuat app/src/main/assets/mobil3d/ex5.bin: model 3D bergaya Geely EX5 (ukuran resmi 4615 x 1901 x 1670 mm,
jarak sumbu 2750 mm). Semua dibuat dari rumus di berkas ini, tanpa model atau foto pihak lain.

Jalankan: pip install numpy scipy scikit-image pillow && python buat_model.py <berkas keluaran>

Koordinat (meter): x ke depan, y ke kiri, z ke atas, tanah z = 0.
Kulit bodi satu jala saja; kaca, lampu, garis pintu, dan bagian yang bisa dibuka dipilih oleh shader dari
peta jarak (SDF), jadi tepinya tetap tajam walau jalanya ringan.

Isi berkas (little endian): "EX5B", u32 jumlah bagian; tiap bagian: char[8] nama, u32 nVert, u32 nIdx,
lalu nVert x 12 bait (i16 x,y,z dalam 1/10 mm, i16 bahan, i8 nx,ny,nz, 0) dan nIdx x u16 (diratakan ke 4 bait);
lalu u32 jumlah peta; tiap peta: char[8] nama, u32 lebar, u32 tinggi, RGBA mentah.
"""
import struct, sys
import numpy as np
from PIL import Image, ImageDraw
from scipy.interpolate import PchipInterpolator as P
from scipy.ndimage import distance_transform_edt as edt
from skimage.measure import marching_cubes

XD, XB, RZ, R = 1.378, -1.372, 0.364, 0.364      # sumbu depan, belakang, tinggi sumbu, jari-jari ban

def kurva(*t):
    a = np.array(sorted(t), float); f = P(a[:, 0], a[:, 1])
    lo, hi = a[0, 0], a[-1, 0]
    return lambda v: f(np.clip(v, lo, hi))

atap = kurva((2.31,.80),(2.25,.89),(2.10,.965),(1.85,1.02),(1.5,1.066),(1.22,1.10),(1.06,1.155),(.8,1.30),(.5,1.455),
             (.25,1.56),(.02,1.618),(-.3,1.648),(-.7,1.645),(-1.1,1.615),(-1.5,1.558),(-1.80,1.505),(-1.92,1.45),(-2.02,1.33),
             (-2.14,1.18),(-2.21,1.10),(-2.28,1.0),(-2.31,.9))
belok_atap = kurva((2.3,.10),(1.2,.07),(.4,.05),(-1.7,.05),(-2.3,.07))
sisi = kurva((.15,.865),(.3,.905),(.42,.925),(.56,.938),(.72,.950),(.88,.946),(.98,.930),(1.04,.902),(1.09,.872),(1.2,.832),
             (1.4,.742),(1.55,.672),(1.7,.59))
muka_z = kurva((.15,-.16),(.28,-.06),(.42,-.01),(.55,0),(.70,-.008),(.84,-.05),(.95,-.13),(1.1,-.34))
blkg_z = kurva((.15,.20),(.28,.09),(.45,.015),(.6,0),(.76,.008),(.90,.03),(1.0,.045),(1.1,.09),(1.3,.16),(1.7,.3))
ramping = kurva((2.31,.885),(2.1,.935),(1.8,.972),(1.4,.995),(1.0,1),(-1.0,1),(-1.5,.992),(-1.9,.965),(-2.31,.91))
rumah = kurva((2.3,1),(.6,1),(0,1),(-1.0,.985),(-1.7,.93),(-2.2,.86))   # kabin menyempit ke belakang
bawah = kurva((2.31,.24),(2.0,.19),(1.6,.185),(-1.6,.185),(-2.0,.23),(-2.31,.30))
sabuk = lambda x: 1.045 - .012 * x

def lebar(x, z):
    zz = z - (sabuk(x) - 1.045)
    s = sisi(zz)
    w = s * ramping(x) * np.where(zz > 1.04, 1 + (rumah(x) - 1) * np.clip((zz - 1.04) / .2, 0, 1), 1)
    for ax in (XD, XB):        # bahu roda sedikit mengembung
        d2 = ((x - ax) / .42) ** 2 + ((z - .62) / .26) ** 2
        w = w + .014 * np.exp(-d2)
    # cekungan halus di pintu, memberi garis cahaya
    w = w - .016 * np.exp(-((z - (.50 - .02 * x)) / .085) ** 2) * np.clip(1 - (np.abs(x) / 1.05) ** 4, 0, 1)
    return w

def smax(a, b, k):
    h = np.clip(.5 + .5 * (a - b) / k, 0, 1)
    return b + (a - b) * h + k * h * (1 - h)

def medan(x, y, z):
    ay = np.abs(y); e = 1e-3
    a = (ay - lebar(x, z)) / np.sqrt(1 + ((lebar(x, z + e) - lebar(x, z - e)) / (2 * e)) ** 2)
    t = atap(x) - belok_atap(x) * (ay / .8) ** 2.4
    dt = (atap(x + 4e-3) - atap(x - 4e-3)) / 8e-3
    b = (z - t) / np.sqrt(1 + dt ** 2)
    # hidung dan buritan melengkung bila dilihat dari atas
    c = x - (2.3075 + muka_z(z) - .30 * (ay / .92) ** 3.2)
    d = (-2.3075 + blkg_z(z) + .20 * (ay / .92) ** 3.6) - x
    g = bawah(x) - z
    kab = .055 + .03 * np.clip((1.2 - x) / .4, 0, 1)
    f = smax(a, b, kab)
    f = smax(f, smax(c, d, .05), .10)
    return smax(f, g, .05)

def normal(p, e=2e-3):
    g = np.stack([medan(p[:,0]+e,p[:,1],p[:,2])-medan(p[:,0]-e,p[:,1],p[:,2]),
                  medan(p[:,0],p[:,1]+e,p[:,2])-medan(p[:,0],p[:,1]-e,p[:,2]),
                  medan(p[:,0],p[:,1],p[:,2]+e)-medan(p[:,0],p[:,1],p[:,2]-e)], 1) / (2 * e)
    return g

def kulit(h=.034):
    xs = np.arange(-2.38, 2.38 + h, h); ys = np.arange(-h * .5, 1.02 + h, h); zs = np.arange(.10, 1.72 + h, h)
    F = medan(*np.meshgrid(xs, ys, zs, indexing="ij"))
    v, f, _, _ = marching_cubes(F, 0)
    v = v * h + [xs[0], ys[0], zs[0]]
    for _ in range(4):
        g = normal(v); l = (g ** 2).sum(1).clip(.2)
        v = v - g * (medan(*v.T) / l)[:, None]
    # jalinan setengah badan dijahit di y = 0
    keep = (v[f][:, :, 1] > -1e-4).any(1); f = f[keep]
    v[:, 1] = np.where(v[:, 1] < h * .25, 0, v[:, 1])
    n = normal(v); n /= np.linalg.norm(n, axis=1)[:, None]
    n[v[:, 1] == 0, 1] = 0
    luas = np.linalg.norm(np.cross(v[f[:,1]]-v[f[:,0]], v[f[:,2]]-v[f[:,0]]), axis=1); f = f[luas > 1e-8]
    c = np.cross(v[f[:,1]]-v[f[:,0]], v[f[:,2]]-v[f[:,0]]); balik = (c * n[f[:,0]]).sum(1) < 0
    f[balik] = f[balik][:, ::-1]
    return rapikan(v, n, f)

def rapikan(v, n, f):
    u, inv = np.unique(f, return_inverse=True)
    return v[u], n[u], inv.reshape(-1, 3)

def cermin(b):
    v, n, f = b
    return gabung([b, (v * [1, -1, 1], n * [1, -1, 1], f[:, ::-1])])

def gabung(l):
    o = 0; V, N, F = [], [], []
    for v, n, f in l: V.append(v); N.append(n); F.append(f + o); o += len(v)
    return np.concatenate(V), np.concatenate(N), np.concatenate(F)

# ---------- bentuk sederhana ----------
def kotak(c, s, r=.3, rot=0, nu=14, nv=10):
    """Kotak membulat (superelipsoid); r = pangkat kebulatan, rot = miring pada sumbu y (radian)."""
    u = np.linspace(-np.pi, np.pi, nu * 2 + 1); w = np.linspace(-np.pi / 2, np.pi / 2, nv + 1)
    U, W = np.meshgrid(u, w, indexing="ij"); q = lambda a, e: np.sign(a) * np.abs(a) ** e
    p = np.stack([q(np.cos(W), r) * q(np.cos(U), r), q(np.cos(W), r) * q(np.sin(U), r), q(np.sin(W), r)], -1).reshape(-1, 3)
    n = np.stack([q(np.cos(W), 2 - r) * q(np.cos(U), 2 - r), q(np.cos(W), 2 - r) * q(np.sin(U), 2 - r), q(np.sin(W), 2 - r)], -1).reshape(-1, 3)
    s = np.array(s) / 2; p = p * s; n = n / s; n /= np.linalg.norm(n, axis=1)[:, None] + 1e-9
    k, m = np.cos(rot), np.sin(rot); A = np.array([[k, 0, m], [0, 1, 0], [-m, 0, k]])
    return p @ A.T + c, n @ A.T, kisi(nu * 2, nv)

def kisi(a, b):
    i, j = np.meshgrid(np.arange(a), np.arange(b), indexing="ij"); q = (i * (b + 1) + j).ravel()
    return np.concatenate([np.stack([q, q + b + 1, q + b + 2], 1), np.stack([q, q + b + 2, q + 1], 1)])

def putar(profil, n=48, a0=0, a1=2 * np.pi):
    """Benda putar pada sumbu y dari profil [(jari-jari, y)]; tiap ruas punya normal sendiri bila sudutnya tajam."""
    V, N, F = [], [], []; o = 0; t = np.linspace(a0, a1, n + 1); pr = np.array(profil, float)
    for (r0, y0), (r1, y1) in zip(pr[:-1], pr[1:]):
        d = np.array([r1 - r0, y1 - y0]); m = np.array([-d[1], d[0]]); m /= np.linalg.norm(m) + 1e-9
        v = np.stack([np.stack([r * np.cos(t), np.full_like(t, y), r * np.sin(t)], 1) for r, y in ((r0, y0), (r1, y1))], 1).reshape(-1, 3)
        nn = np.stack([np.stack([-m[0] * np.cos(t), np.full_like(t, -m[1]), -m[0] * np.sin(t)], 1)] * 2, 1).reshape(-1, 3)
        V.append(v); N.append(nn); F.append(kisi(n, 1) + o); o += len(v)
    return np.concatenate(V), np.concatenate(N), np.concatenate(F)

def prisma(poli, y0, y1, susut=.0):
    """Poligon (x, z) diberi tebal; muka luar y1 sedikit mengecil."""
    p = np.array(poli, float); c = p.mean(0); q = c + (p - c) * (1 - susut); n = len(p)
    V, N, F = [], [], []
    luar = np.stack([q[:, 0], np.full(n, y1), q[:, 1]], 1)
    V.append(luar); N.append(np.tile([0, 1., 0], (n, 1))); F.append(np.array([[0, i, i + 1] for i in range(1, n - 1)])); o = n
    for i in range(n):
        j = (i + 1) % n; a = np.array([p[i, 0], y0, p[i, 1]]); b = np.array([p[j, 0], y0, p[j, 1]])
        k = np.cross(b - a, luar[i] - a); k /= np.linalg.norm(k) + 1e-9
        if np.dot(k, [p[i, 0] - c[0], 0, p[i, 1] - c[1]]) < 0: k = -k
        V.append(np.array([a, b, luar[j], luar[i]])); N.append(np.tile(k, (4, 1))); F.append(np.array([[0, 1, 2], [0, 2, 3]]) + o); o += 4
    return np.concatenate(V), np.concatenate(N), np.concatenate(F)

# bahan: 0 cat, 1 plastik hitam, 2 karet, 3 logam velg, 4 kain jok, 5 layar, 6 kulit gelap, 7 logam gelap, 8 kaca spion
def roda():
    """Roda menghadap y+, sumbu di titik nol."""
    b = []
    ban = [(.245,-.10),(.31,-.114),(.347,-.110),(.362,-.090),(.364,-.05),(.364,.05),(.362,.090),(.347,.110),(.31,.114),(.246,.102)]
    b.append((putar(ban, 56), 2))
    velg = [(.246,.102),(.251,.108),(.241,.110),(.232,.096),(.214,.05),(.205,-.09)]
    b.append((putar(velg, 56), 3))
    b.append((putar([(.205,-.02),(.001,-.02)], 32), 7))                              # cakram
    b.append((putar([(.062,.02),(.062,.074),(.05,.082),(.001,.084)], 28), 3))
    for i in range(5):                                                               # lima jari-jari lebar bercabang
        a = i * 2 * np.pi / 5 + np.pi / 2
        for s in (-1, 1):
            t = [(.045, s * .012), (.045, s * .040), (.150, s * .070), (.236, s * .098), (.236, s * .046), (.150, s * .030)]
            v, n, f = prisma(t, .03, .088, .03); b.append(((v, n, f), 3 if True else 7, a))
        t = [(.13, -.016), (.13, .016), (.236, .030), (.236, -.030)]
        b.append((prisma(t, .03, .070, .05), 7, a))
    return b

def susun(l):
    V, N, F, M = [], [], [], []; o = 0
    for it in l:
        (v, n, f), m = it[0], it[1]
        if len(it) > 2:
            c, s = np.cos(it[2]), np.sin(it[2]); A = np.array([[c, 0, -s], [0, 1, 0], [s, 0, c]]); v, n = v @ A.T, n @ A.T
        V.append(v); N.append(n); F.append(f + o); M.append(np.full(len(v), m)); o += len(v)
    return np.concatenate(V), np.concatenate(N), np.concatenate(F), np.concatenate(M)

def kabin():
    l = []
    def jok(x, y, w=.50):
        l.extend([(kotak((x, y, .50), (.54, w, .17), .45, .07), 4), (kotak((x - .33, y, .80), (.17, w * .96, .66), .45, -.28), 4),
                  (kotak((x - .47, y, 1.18), (.10, .26, .17), .6, -.2), 4), (kotak((x, y, .36), (.44, w * .7, .16), .3), 1)])
    jok(.17, .40); jok(.17, -.40)
    l.extend([(kotak((-.80, 0, .50), (.54, 1.28, .18), .4, .07), 4), (kotak((-1.13, 0, .82), (.17, 1.28, .64), .4, -.3), 4)])
    for y in (.42, 0, -.42): l.append((kotak((-1.27, y, 1.17), (.09, .25, .15), .6, -.2), 4))
    l.append((kotak((0, 0, .27), (2.5, 1.52, .07), .15), 6))                       # lantai
    l.append((kotak((-1.68, 0, .58), (.84, 1.16, .05), .15), 6))                   # lantai bagasi
    l.append((kotak((.90, 0, .86), (.42, 1.50, .24), .45), 6)); l.append((kotak((.78, 0, .76), (.26, 1.46, .10), .5), 4))
    l.append((kotak((.36, 0, .52), (.86, .24, .22), .4), 6))
    l.append((kotak((.67, 0, 1.03), (.022, .36, .21), .18, -.16), 1)); l.append((kotak((.658, 0, 1.03), (.012, .34, .19), .15, -.16), 5))
    l.append((kotak((.70, -.40, 1.00), (.02, .24, .09), .2, -.2), 5))
    # setir di kanan (Indonesia): y negatif
    t = np.linspace(0, 2 * np.pi, 33); u = np.linspace(0, 2 * np.pi, 9); T, U = np.meshgrid(t, u, indexing="ij")
    n = np.stack([np.sin(U), np.cos(U) * np.cos(T), np.cos(U) * np.sin(T)], -1).reshape(-1, 3)
    v = np.stack([.016 * np.sin(U), (.175 + .016 * np.cos(U)) * np.cos(T), (.175 + .016 * np.cos(U)) * np.sin(T)], -1).reshape(-1, 3)
    a = -.42; A = np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])
    l.append(((v @ A.T + [.53, -.40, .93], n @ A.T, kisi(32, 8)), 1)); l.append((kotak((.535, -.40, .93), (.05, .30, .06), .5, a), 1))
    l.append((kotak((.53, -.40, .92), (.06, .11, .12), .5, a), 1))
    return susun(l)

def ceruk():
    """Rongga roda: silinder gelap di balik lubang bodi."""
    l = []
    for ax in (XD, XB):
        v, n, f = putar([(.435, .93), (.435, .50), (.001, .50)], 40, -.35, np.pi + .35)
        for s in (1, -1):
            l.append(((v * [1, s, 1] + [ax, 0, RZ], -n * [1, s, 1], f), 1))
    return susun(l)

def spion():
    """Spion kiri (y+), ikut pintu depan."""
    return susun([(kotak((.72, 1.015, 1.105), (.155, .215, .135), .62), 0), (kotak((.70, .935, 1.055), (.09, .15, .035), .5), 1),
                  (kotak((.655, 1.017, 1.108), (.045, .185, .105), .5), 8)])

def rel():
    l = []
    for s in (1, -1):
        xs = np.linspace(.0, -1.55, 24); c = []
        for i, x in enumerate(xs):
            y = .655 * (rumah(x)) ** .9; zt = atap(x) - belok_atap(x) * (y / .8) ** 2.4
            # kaki di kedua ujung menempel ke atap
            e = min(i, 23 - i) / 3; c.append((x, s * y, zt - .030 + .038 * min(1, e)))
        c = np.array(c); u = np.linspace(0, 2 * np.pi, 9)
        V = np.stack([c[:, None, 0].repeat(9, 1), c[:, None, 1] + .014 * np.cos(u), c[:, None, 2] + .015 * np.sin(u)], -1).reshape(-1, 3)
        N = np.stack([np.zeros((24, 9)), np.tile(np.cos(u), (24, 1)), np.tile(np.sin(u), (24, 1))], -1).reshape(-1, 3)
        l.append(((V, N, kisi(23, 8)), 7))
    return susun(l)

# ---------- peta jarak ----------
SK = 250                       # titik per meter
def sdf(gambar):               # positif di dalam
    d = (edt(gambar) - edt(~gambar)) / SS / SK
    return d
SS = 3
class Kanvas:
    def __init__(s, x0, x1, z0, z1): s.o = (x0, z0); s.u = (round((x1 - x0) * SK), round((z1 - z0) * SK))
    def poli(s, *ps, bulat=0.0):
        im = Image.new("1", (s.u[0] * SS, s.u[1] * SS)); g = ImageDraw.Draw(im)
        for p in ps: g.polygon([((x - s.o[0]) * SK * SS, (z - s.o[1]) * SK * SS) for x, z in p], fill=1)
        a = np.array(im); d = sdf(a)
        if bulat: d = sdf(d > bulat) + bulat; d = np.minimum(d, 9)
        if bulat: d = -sdf(~(d > 0)) if False else d
        return d[SS // 2::SS, SS // 2::SS]
    def garis(s, *ls):
        im = Image.new("1", (s.u[0] * SS, s.u[1] * SS)); g = ImageDraw.Draw(im)
        for p in ls: g.line([((x - s.o[0]) * SK * SS, (z - s.o[1]) * SK * SS) for x, z in p], fill=1, width=1)
        return (-edt(~np.array(im)) / SS / SK)[SS // 2::SS, SS // 2::SS]
    def titik(s):
        i, j = np.meshgrid(np.arange(s.u[0]), np.arange(s.u[1])); return s.o[0] + (i + .5) / SK, s.o[1] + (j + .5) / SK
def lengkung(f, a, b, n=40): return [(x, float(f(x))) for x in np.linspace(a, b, n)]
def paket(*c):
    c = [np.zeros_like(c[0]) - 1 if k is None else k for k in c]
    return (np.clip(np.stack(c, -1) / .2 + .5, 0, 1) * 255).round().astype(np.uint8)

def peta():
    L = {}
    # --- sisi (x, z) ---
    k = Kanvas(-2.4, 2.4, .1, 1.7)
    sb = lambda x: float(sabuk(x)) + .045
    tepi = lambda x: float(atap(x) - belok_atap(x)) - .068            # tepi atas bingkai jendela
    kaca_atas = lengkung(tepi, .78, -1.45)
    jendela = lengkung(sb, -1.62, .86, 12) + kaca_atas + [(-1.68, 1.31), (-1.80, 1.17), (-1.78, 1.115)]
    utuh = k.poli(jendela, bulat=.03)
    X, Z = k.titik()
    tiang = np.minimum(np.abs(X + .085 + .03 * (Z - 1.2)) - .045, np.abs(X + 1.02 + .18 * (Z - 1.2)) - .035)
    tiang = np.minimum(tiang, np.abs(X - .60) - .016)
    kaca = np.minimum(utuh - .012, tiang)
    lubang = np.maximum(.412 - np.hypot(X - XD, Z - RZ), .412 - np.hypot(X - XB, Z - RZ))
    hitam = np.maximum(.345 + .01 * np.abs(X) - Z, lubang + .042)                 # pelindung bawah dan lis roda
    pd = [(.945, .36), (.985, .70), (.965, .99), (.90, 1.12)] + lengkung(lambda x: tepi(x) + .03, .80, -.085) + [(-.085, .36)]
    pb = [(-.085, .36)] + lengkung(lambda x: tepi(x) + .03, -.085, -1.15) + [(-1.235, 1.30), (-1.235, 1.10), (-1.16, .94), (-1.03, .76), (-.955, .62), (-.925, .50), (-.90, .36)]
    dpn, blk = k.poli(pd, bulat=.02), k.poli(pb, bulat=.02)
    gagang = np.maximum(.083 - np.hypot(np.maximum(np.abs(X - .07) - .0, 0), (Z - .925) * 5), .083 - np.hypot(X + .87, (Z - .940) * 5)) 
    lis = .0055 - np.abs(utuh - .002)
    lampu_d = k.poli([(1.76, .935), (1.95, .928), (2.33, .845), (2.33, .765), (2.14, .775), (1.92, .865)], bulat=.008)
    lampu_b = k.poli([(-1.86, 1.035), (-2.4, 1.030), (-2.4, .945), (-2.02, .945)], bulat=.008)
    bumper = k.garis([(1.76, .87), (1.765, .62)], [(-1.745, .66), (-1.92, .80), (-1.94, .95)], [(1.0, 1.045), (1.5, 1.0), (1.76, .94)])
    celah_isi = k.poli([(-.18, .96), (-.18, .96)], bulat=0) if False else bumper
    L["sisi1"] = paket(kaca, hitam, celah_isi, utuh)
    L["sisi2"] = paket(dpn, blk, lampu_d, lampu_b)
    L["sisi3"] = paket(lubang, gagang, lis, None)
    # --- depan & belakang (|y|, z) ---
    k = Kanvas(0, 1.0, .1, 1.7); Y, Z = k.titik()
    lampu = k.poli([(.50, .812), (.70, .862), (1.0, .94), (1.0, .765), (.80, .760), (.54, .757)], bulat=.008)
    drl = k.poli([(.515, .803), (.70, .850), (1.0, .928), (1.0, .906), (.72, .832), (.53, .788)])
    mulut = k.poli([(-.1, .43), (.54, .43), (.62, .385), (.57, .285), (-.1, .285)], bulat=.02)
    saku = k.poli([(.735, .60), (.83, .63), (.84, .38), (.77, .34), (.725, .40)], bulat=.02)
    bawah_d = .262 - Z
    celah = k.garis([(0, .862), (.42, .852), (.52, .83)])
    L["depan1"] = paket(lampu, np.maximum(np.maximum(mulut, saku), bawah_d), celah, drl)
    plat_d = k.poli([(-.1, .625), (.235, .625), (.235, .515), (-.1, .515)], bulat=.006)
    plat_b = k.poli([(-.1, .835), (.235, .835), (.235, .725), (-.1, .725)], bulat=.006)
    kaca_b = k.poli([(-.1, 1.43), (.50, 1.412), (.60, 1.37), (.68, 1.15), (.58, 1.115), (-.1, 1.115)], bulat=.03)
    bar = k.poli([(-.1, 1.015), (1.0, 1.030), (1.0, .945), (.62, .955), (-.1, .975)], bulat=.004)
    diff = k.poli([(-.1, .44), (.60, .44), (.74, .50), (1.0, .50), (1.0, .0), (-.1, .0)], bulat=.0)
    gate = k.poli([(-.1, 1.66), (.60, 1.66), (.70, 1.40), (.735, 1.10), (.735, .97), (.63, .84), (.57, .64), (-.1, .615)], bulat=.02)
    L["blkg1"] = paket(kaca_b, bar, diff, gate)
    L["ujung"] = paket(plat_d, plat_b, None, None)
    # --- atas (x, |y|) ---
    k = Kanvas(-2.4, 2.4, 0, 1.0); X, Y = k.titik()
    kd = k.poli([(1.145, -.1), (1.12, .30), (1.03, .60), (.945, .765), (.60, .72), (.20, .63), (.12, .55), (.085, .30), (.075, -.1)], bulat=.03)
    surya = k.poli([(-.03, -.1), (-.03, .50), (-1.32, .47), (-1.32, -.1)], bulat=.04)
    panel = k.poli([(-.05, -.1), (-.05, .485), (-.66, .47), (-.66, -.1)], bulat=.02)
    kap = k.garis([(2.19, 0), (2.16, .30), (2.07, .56), (1.95, .70), (1.6, .80), (1.15, .835), (1.0, .84)], [(1.19, 0), (1.165, .30), (1.07, .62), (.99, .80)])
    kaca_sayap = k.poli([(-1.82, -.1), (-1.82, .1), (-1.84, .1), (-1.84, -.1)])
    L["atas1"] = paket(kd, surya, kap, panel)
    return L

def tulis(nama, v, n, f, m=None):
    m = np.zeros(len(v)) if m is None else m; assert len(v) < 65536, (nama, len(v))
    a = np.zeros(len(v), dtype=[("p", "<i2", 3), ("m", "<i2"), ("n", "i1", 3), ("z", "i1")])
    a["p"] = np.round(v * 10000); a["m"] = m; a["n"] = np.round(n * 127)
    i = f.astype("<u2").tobytes(); i += b"\0" * (-len(i) % 4)
    print(f"{nama:8} {len(v):6} titik {len(f):6} segitiga")
    return struct.pack("<8sII", nama.encode(), len(v), f.size) + a.tobytes() + i

if __name__ == "__main__":
    b = [tulis("kulit", *cermin(kulit())), tulis("roda", *susun(roda())), tulis("kabin", *kabin()), tulis("ceruk", *ceruk()),
         tulis("spion", *spion()), tulis("rel", *rel())]
    p = peta()
    with open(sys.argv[1], "wb") as o:
        o.write(b"EX5B" + struct.pack("<I", len(b)) + b"".join(b) + struct.pack("<I", len(p)))
        for n, a in p.items(): o.write(struct.pack("<8sII", n.encode(), a.shape[1], a.shape[0]) + a.tobytes()); print(n, a.shape)
