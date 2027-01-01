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

XD, XB, RZ, R = 1.378, -1.372, 0.350, 0.352      # sumbu depan, belakang, tinggi sumbu, jari-jari ban (225/55 R18)
HID, BUR = 2.308, -2.372                          # ujung hidung dan buritan

def kurva(*t):
    a = np.array(sorted(t), float); f = P(a[:, 0], a[:, 1])
    lo, hi = a[0, 0], a[-1, 0]
    return lambda v: f(np.clip(v, lo, hi))

atap = kurva((2.325,.80),(2.275,.870),(2.18,.935),(2.05,.985),(1.88,1.030),(1.5,1.082),(1.2,1.108),(1.10,1.125),(1.0,1.187),(.82,1.302),
             (.61,1.428),(.42,1.524),(.28,1.582),(.12,1.622),(-.1,1.642),(-.4,1.652),(-.9,1.646),(-1.43,1.620),(-1.70,1.592),(-1.84,1.556),
             (-1.90,1.505),(-2.02,1.365),(-2.13,1.240),(-2.22,1.150),(-2.30,1.05),(-2.34,.95))
belok_atap = kurva((2.3,.06),(1.8,.085),(1.2,.085),(.4,.055),(-1.7,.055),(-2.3,.07))
sisi = kurva((.15,.855),(.24,.905),(.33,.922),(.47,.931),(.65,.932),(.80,.924),(.92,.907),(1.00,.886),(1.06,.862),(1.12,.838),(1.2,.812),
             (1.4,.740),(1.55,.680),(1.7,.60))
muka_z = kurva((.15,-.26),(.21,-.09),(.25,-.01),(.28,.012),(.33,.006),(.41,-.014),(.445,-.002),(.49,-.010),(.54,-.026),(.62,-.022),(.74,-.003),(.775,0),(.81,-.010),(.85,-.035),(.95,-.14),(1.1,-.36))
blkg_z = kurva((.15,.60),(.22,.42),(.28,.20),(.33,.085),(.40,.022),(.50,.002),(.60,0),(.70,.010),(.745,.028),(.79,.062),(.85,.072),(.95,.064),
               (1.05,.058),(1.10,.066),(1.16,.10),(1.3,.20),(1.7,.5))
ramping = kurva((2.31,.90),(2.1,.945),(1.8,.978),(1.4,.998),(1.0,1),(-1.0,1),(-1.5,.995),(-1.9,.975),(-2.33,.93))
rumah = kurva((2.3,1),(.6,1),(0,1),(-.8,.980),(-1.4,.910),(-1.8,.835),(-2.2,.80))   # kabin menyempit ke belakang
bawah = kurva((2.31,.255),(2.0,.20),(1.6,.190),(-1.6,.190),(-2.0,.235),(-2.31,.31))
sabuk = lambda x: 1.045 - .028 * x
halus = lambda t: (lambda u: u * u * (3 - 2 * u))(np.clip(t, 0, 1))
sig = lambda t: 1 / (1 + np.exp(-np.clip(t, -40, 40)))
# lekuk pintu: garis bawah naik ke roda belakang, sudut tegas di pintu depan, memudar ke atas dan ke belakang
lekuk_b = kurva((.95,.465),(.80,.476),(.14,.512),(-.17,.535),(-.65,.627),(-.95,.725),(-1.2,.83))
lekuk_a = kurva((.9,.60),(.77,.66),(.66,.765),(.52,.79),(.08,.81),(-.5,.86),(-1.0,.90))
def lis_roda(x, z):
    """Jarak bertanda ke tepi luar over fender (positif di dalam); bentuknya membulat agak persegi."""
    d = -9 * np.ones(np.broadcast(x, z).shape)
    for ax in (XD, XB):
        u, w = np.abs(x - ax) / .462, np.maximum(z - .36, 0) / .505
        d = np.maximum(d, (1 - (u ** 2.5 + w ** 2.5) ** (1 / 2.5)) * .47)
    return d
def lubang_roda(x, z):
    d = -9 * np.ones(np.broadcast(x, z).shape)
    for ax in (XD, XB):
        u, w = np.abs(x - ax) / .394, np.maximum(z - .36, 0) / .424
        d = np.maximum(d, (1 - (u ** 2.3 + w ** 2.3) ** (1 / 2.3)) * .40)
    return d

def lebar(x, z):
    zz = z - (sabuk(x) - 1.045)
    s = sisi(zz)
    w = s * ramping(x) * np.where(zz > 1.04, 1 + (rumah(x) - 1) * halus((zz - 1.04) / .30), 1)
    for ax, k in ((XD, .016), (XB, .020)):        # bahu roda mengembung
        d2 = ((x - ax) / .50) ** 2 + ((z - .60) / .30) ** 2
        w = w + k * np.exp(-d2 ** 1.3)
    w = w + .011 * sig(lis_roda(x, z) / .0035)            # over fender menonjol sedikit
    a, b = lekuk_a(x), lekuk_b(x)
    u = np.clip((z - b) / (a - b), 0, 1)
    d = sig((z - b) / .016) * (1 - u ** 1.5 * np.clip(.55 + (.6 - x) * .9, .55, 1)) * sig((a - z) / .012)
    d = d * sig((.80 - .12 * (z - .476) - x) / .012) * np.clip((x + 1.02) / .75, 0, 1) ** .7
    w = w - .030 * d
    w = w + .007 * sig((.368 + .011 * (x / .9) - z) / .004) * (np.abs(x) < 1.1)   # undakan di bawah pintu
    return w

def smax(a, b, k):
    h = np.clip(.5 + .5 * (a - b) / k, 0, 1)
    return b + (a - b) * h + k * h * (1 - h)

def medan(x, y, z):
    ay = np.abs(y); e = 1e-3
    a = (ay - lebar(x, z)) / np.sqrt(1 + ((lebar(x, z + e) - lebar(x, z - e)) / (2 * e)) ** 2)
    t = atap(x) - belok_atap(x) * (ay / .8) ** 2.4
    t = t + .012 * np.exp(-((ay - .50 - .06 * (1.9 - x)) / .05) ** 2) * np.clip((x - 1.05) / .2, 0, 1) * np.clip((2.15 - x) / .3, 0, 1)   # dua lekuk kap mesin
    dt = (atap(x + 4e-3) - atap(x - 4e-3)) / 8e-3
    b = (z - t) / np.sqrt(1 + dt ** 2)
    # hidung dan buritan melengkung bila dilihat dari atas
    h = HID + muka_z(z) - .30 * (ay / .92) ** 3.4 - .035 * (ay / .92) ** 2
    h = h - .035 * np.exp(-((ay - .735) / .06) ** 2 - np.abs((z - .575) / .11) ** 3)             # cekungan saku udara
    h = h - .020 * sig((.43 - z) / .006) * sig((z - .315) / .006) * sig((.52 - ay + .9 * (.43 - z)) / .01)  # mulut bawah
    c = (x - h) / np.sqrt(1 + (1.1 * (ay / .92) ** 2.4) ** 2)
    k = BUR + blkg_z(z) + .33 * (ay / .92) ** 3.6 + .04 * (ay / .92) ** 2
    d = (k - x) / np.sqrt(1 + (.9 * (ay / .92) ** 2.8) ** 2)
    g = bawah(x) - z
    kab = .055 + .03 * np.clip((1.2 - x) / .4, 0, 1)
    f = smax(a, b, kab)
    f = smax(f, smax(c, d, .05), .07)
    f = smax(f, g, .04)
    return f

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

def bidang(c, w, h, rot):
    """Persegi datar menghadap ke belakang (-x), dimiringkan pada sumbu y seperti kotak()."""
    v = np.array([[0, y, z] for y in (-w / 2, w / 2) for z in (-h / 2, h / 2)], float); n = np.tile([-1., 0, 0], (4, 1)); k, q = np.cos(rot), np.sin(rot)
    R = np.array([[k, 0, q], [0, 1, 0], [-q, 0, k]]); return v @ R.T + c, n @ R.T, np.array([[0, 1, 2], [1, 3, 2]])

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
    """Roda kiri dilihat dari luar (y+), sumbu di titik nol. Kedua sisi mobil memakai velg yang sama arah putarnya."""
    b = []; K = .229 / 80                                # satuan gambar velg: 80 = tepi velg
    q = lambda l: [(-u * K, v * K) for u, v in l]; busur = lambda a0, a1, r, n=7: [(r * np.cos(np.radians(t)), r * np.sin(np.radians(t))) for t in np.linspace(a0, a1, n)]
    ban = [(.236,-.10),(.295,-.114),(.334,-.110),(.349,-.090),(.352,-.05),(.352,.05),(.349,.090),(.334,.110),(.295,.114),(.240,.104)]
    b.append((putar(ban, 56), 2)); b.append((putar([(.300,.1142),(.297,.1155),(.262,.1120)], 48), 2))
    b.append((putar([(.240,.104),(.241,.108),(.229,.106),(.222,.085),(.205,.02),(.198,-.09)], 56), 7))
    b.append((putar([(.2300,.1055),(.2285,.1078),(.2235,.1055)], 56), 3))              # bibir velg mengilap
    b.append((putar([(.150,-.005),(.148,.0),(.085,.0),(.06,.03),(.001,.03)], 36), 10)); b.append((putar([(.20,-.05),(.001,-.05)], 24), 1))
    b.append((kotak((-.118, .0, .03), (.06, .05, .13), .5), 3))                      # kaliper rem
    b.append((putar([(.056,.02),(.054,.066),(.046,.072),(.026,.072),(.024,.078),(.001,.080)], 28), 1))
    b.append((kotak((0, .080, 0), (.036, .004, .022), .2, nu=6, nv=4), 3))
    for i in range(5):
        r = i * 2 * np.pi / 5
        bilah = q([(-25, 69)] + busur(108, 153, 78.5) + [(-69, 35), (-43, 33)])
        b.append((prisma(bilah, .045, .099, .02), 9, r))
        b.append((prisma(q([(-12.5, 12), (-20, 14), (-26, 77), (-18.5, 78)]), .03, .093, .02), 9, r))
        b.append((prisma(q([(-16.0, 20), (-17.6, 20), (-22.9, 70), (-21.4, 70)]), .03, .0945, .0), 1, r))
        b.append((prisma(q([(-2, 10), (-20, 8), (-43, 30), (-46, 40), (-26, 72), (-21, 72)]), .01, .074, .03), 1, r))
        b.append((prisma(q(busur(106, 78, 78) + [(13, 54), (-20, 52)]), .01, .070, .03), 1, r))
        c = (-np.cos(r + .45) * .049, .070, np.sin(r + .45) * .049); b.append((kotak(c, (.014, .018, .014), .8, nu=5, nv=4), 7))
    return b

def susun(l):
    V, N, F, M = [], [], [], []; o = 0
    for it in l:
        (v, n, f), m = it[0], it[1]
        if len(it) > 2:
            c, s = np.cos(it[2]), np.sin(it[2]); A = np.array([[c, 0, -s], [0, 1, 0], [s, 0, c]]); v, n = v @ A.T, n @ A.T
        V.append(v); N.append(n); F.append(f + o); M.append(np.full(len(v), m)); o += len(v)
    return np.concatenate(V), np.concatenate(N), np.concatenate(F), np.concatenate(M)

# bahan tambahan: 9 velg putih mengilap, 10 cakram rem, 11 sein spion, 12 ambient, 13 lampu kabin, 14 baju (uCat), 15 kulit,
# 16 celana, 17 sabuk pengaman, 18 logam soket, 19 kabel
def kabin():
    l = []
    l.append((kotak((-.83, 0, .55), (.54, 1.28, .18), .4, .07), 4))                                                               # dudukan baris kedua
    l.append((kotak((-.15, 0, .285), (2.5, 1.52, .07), .15), 6)); l.append((kotak((-1.72, 0, .62), (.80, 1.12, .05), .15), 6))   # lantai
    l.append((kotak((.86, 0, .95), (.40, 1.50, .24), .45), 6)); l.append((kotak((.72, 0, .86), (.22, 1.46, .12), .5), 4))         # dasbor
    l += [(kotak((.34, 0, .715), (1.02, .27, .055), .35), 6), (kotak((.40, 0, .745), (.66, .215, .012), .3), 29), (kotak((.70, 0, .775), (.24, .27, .10), .45, -.35), 6)]   # konsol tengah, naik sampai dasbor
    l += [(kotak((.30, y, .52), (.94, .022, .36), .3), 6) for y in (.118, -.118)] + [(kotak((.30, 0, .375), (.94, .24, .05), .3), 6), (kotak((-.10, 0, .56), (.16, .23, .30), .4), 6)]
    l += [(kotak((-.07, 0, .775), (.30, .235, .075), .5), 4), (kotak((.145, .052, .752), (.085, .085, .006), .9), 21), (kotak((.145, -.052, .752), (.085, .085, .006), .9), 21)]   # sandaran tangan, tempat gelas
    v, n, f = putar([(.0, .030), (.026, .030), (.033, .026), (.036, .018), (.036, .0)], 24); v = v[:, [0, 2, 1]] + [.40, -.055, .750]; n = n[:, [0, 2, 1]]; l.append(((v, n, f[:, ::-1]), 3))   # kenop
    l.append((kotak((.40, -.055, .7815), (.040, .040, .004), .9), 1)); l.append((kotak((.30, -.055, .753), (.030, .085, .005), .4), 1))
    l += [(kotak((.56, y, .775), (.10, .010, .05), .3), 1) for y in (.088, .008)]                                                            # tempat HP
    l += [(kotak((-1.72, y, .80), (.70, .03, .34), .25), 6) for y in (.60, -.60)] + [(kotak((-1.80, .582, .90), (.085, .012, .035), .3), 31)]  # dinding bagasi; lampunya di kiri
    l.append((kotak((.60, 0, 1.115), (.022, .365, .245), .18, -.16), 1)); l.append((bidang((.586, 0, 1.115), .345, .225, -.16), 5))
    l.append((kotak((.668, -.40, 1.085), (.02, .31, .115), .2, -.2), 1)); l.append((bidang((.655, -.40, 1.085), .29, .095, -.2), 5))
    l.append((kotak((.27, 0, 1.532), (.07, .22, .022), .5), 1))                                                              # konsol atap
    l += [(kotak((.385, 0, 1.425), (.028, .25, .065), .4, -.2), 1), (kotak((.370, 0, 1.425), (.006, .235, .052), .3, -.2), 8)]                       # spion tengah
    v, n, f = prisma([(.258, -.014), (.258, .014), (.284, 0)], 1.522, 1.515); l.append(((v[:, [0, 2, 1]], n[:, [0, 2, 1]], f), 32))                                                # tombol hazard
    for c in ((.27, .075, 1.520), (.27, -.075, 1.520), (-.95, .45, 1.545), (-.95, -.45, 1.545)): l.append((kotak(c, (.06, .05, .012), .5), 13))
    # ambient: garis di dasbor, konsol, dan kaki
    l.append((kotak((.606, 0, .895), (.012, 1.40, .014), .4), 12)); l.append((kotak((.34, .136, .700), (.90, .006, .010), .4), 12)); l.append((kotak((.34, -.136, .700), (.90, .006, .010), .4), 12))
    return susun(l)

def jok():
    """Jok bergerak: dudukan depan (titik nol di lantai bawah dudukan), sandaran depan, dan sandaran baris kedua kiri dan kanan (titik nol di engselnya)."""
    dudukan = susun([(kotak((0, 0, .53), (.54, .50, .17), .45, .07), 4), (kotak((0, 0, .38), (.44, .35, .18), .3), 1)])
    sandar = susun([(kotak((-.14, 0, .26), (.15, .48, .66), .45, -.26), 4), (kotak((-.255, 0, .65), (.09, .26, .17), .6, -.2), 4)])
    def baris2(y0, y1, kepala):
        m, w = (y0 + y1) / 2, y1 - y0
        return susun([(kotak((-.09, m, .22), (.15, w, .62), .35, -.26), 4)] + [(kotak((-.20, y, .56), (.08, .25, .15), .6, -.2), 4) for y in kepala])
    return dudukan, sandar, baris2(-.205, .64, (.42, 0)), baris2(-.64, -.215, (-.42,))

def setir():
    """Setir di titik nol, sumbu putar = x."""
    l = []; t = np.linspace(0, 2 * np.pi, 33); u = np.linspace(0, 2 * np.pi, 9); T, U = np.meshgrid(t, u, indexing="ij")
    n = np.stack([np.sin(U), np.cos(U) * np.cos(T), np.cos(U) * np.sin(T)], -1).reshape(-1, 3)
    q = (np.abs(np.cos(T)) ** 2.7 + np.abs(np.sin(T)) ** 2.7) ** (-1 / 2.7)                                             # lingkar kotak membulat
    v = np.stack([.016 * np.sin(U), (.183 * q + .016 * np.cos(U)) * np.cos(T), (.163 * q + .016 * np.cos(U)) * np.sin(T)], -1).reshape(-1, 3)
    l.append(((v, n, kisi(32, 8)), 1)); l.append((kotak((.005, 0, -.008), (.030, .34, .070), .5), 1)); l.append((kotak((.0, 0, -.012), (.06, .19, .115), .5), 30))
    for y in (.118, -.118): l.append((kotak((-.012, y, -.006), (.012, .074, .078), .35), 3)); l.append((kotak((-.0165, y, -.006), (.010, .064, .068), .35), 1))
    l.append((kotak((-.033, 0, -.004), (.006, .046, .024), .25, nu=6, nv=4), 3))
    return susun(l)

def ruas_bulat(bagian, h=.018, k=.03):
    """Gabungan kapsul yang menyatu halus: [(titik a, titik b, jari a, jari b)]."""
    a = np.array([np.minimum(p, q) - max(r, s) for p, q, r, s in bagian]).min(0) - h * 2; b = np.array([np.maximum(p, q) + max(r, s) for p, q, r, s in bagian]).max(0) + h * 2
    def F(P_):
        f = None
        for p, q, r, s_ in bagian:
            p, q = np.array(p, float), np.array(q, float); d = q - p; t = np.clip(((P_ - p) @ d) / max(d @ d, 1e-9), 0, 1)
            g = np.linalg.norm(P_ - p - t[..., None] * d, axis=-1) - (r + (s_ - r) * t); f = g if f is None else -smax(-f, -g, k)
        return f
    g = np.stack(np.meshgrid(*[np.arange(a[i], b[i] + h, h) for i in range(3)], indexing="ij"), -1)
    v, f, _, _ = marching_cubes(F(g), 0); v = v * h + a; e = 1e-3
    n = np.stack([F(v + e * np.eye(3)[i]) - F(v - e * np.eye(3)[i]) for i in range(3)], 1); n /= np.linalg.norm(n, axis=1)[:, None] + 1e-9
    c = np.cross(v[f[:,1]]-v[f[:,0]], v[f[:,2]]-v[f[:,0]]); m = (c * n[f[:,0]]).sum(1) < 0; f[m] = f[m][:, ::-1]
    return v, n, f

def orang():
    """Orang duduk; titik nol di tengah dudukan jok (x, y) dan lantai z = 0. Lengan digambar terpisah."""
    atas = [(ruas_bulat([((-.10, -.09, .72), (-.10, .09, .72), .115, .115), ((-.10, 0, .74), (-.17, 0, .95), .125, .125), ((-.17, -.06, .95), (-.215, -.11, 1.11), .11, .085), ((-.17, .06, .95), (-.215, .11, 1.11), .11, .085),
                      ((-.215, -.15, 1.13), (-.215, .15, 1.13), .07, .07)], .022), 14)]
    paha, betis = [], []                                                                                  # betis: titik nol di lutut
    for y in (-.10, .10):
        paha.append((ruas_bulat([((-.06, y, .71), (.33, y * 1.25, .73), .085, .062)], .022), 16))
        betis.append((ruas_bulat([((0, y * 1.25, 0), (.17, y * 1.1, -.31), .061, .042)], .022), 16))
        betis.append((ruas_bulat([((.16, y * 1.1, -.345), (.29, y * 1.15, -.355), .040, .032)], .02), 1))
    return susun(atas), susun(paha), susun(betis)

def legrest():
    """Penyangga kaki jok samping pengemudi; titik nol di engselnya, menggantung ke bawah."""
    return susun([(kotak((.012, 0, -.085), (.055, .44, .17), .45), 4)])

def visor():
    """Penghalau matahari; titik nol di engsel, terlipat ke belakang. Lampu rias di sisi yang menghadap penumpang saat diturunkan."""
    return susun([(kotak((-.085, 0, 0), (.17, .36, .018), .35), 23), (kotak((-.085, -.02, .0095), (.075, .17, .003), .2, nu=6, nv=4), 1), (kotak((-.085, .10, .0105), (.060, .045, .004), .3, nu=6, nv=4), 33)])

def koper():
    """Muatan bagasi untuk memperagakan beban; berdiri di lantai bagasi."""
    return susun([(kotak((-1.70, .24, .815), (.42, .46, .34), .25), 16), (kotak((-1.62, -.26, .775), (.30, .44, .26), .25), 24), (kotak((-1.68, -.24, .96), (.36, .34, .10), .5), 4)])

def speaker():
    """Speaker jari-jari 1 menghadap +z."""
    v, n, f = putar([(1.0, 0), (1.0, .18), (.86, .22), (.80, .10), (.30, -.10), (.28, .06), (0, .10)], 20); v = v[:, [0, 2, 1]]; n = n[:, [0, 2, 1]]
    return v, n, f[:, ::-1], np.where(np.hypot(v[:, 0], v[:, 1]) > .83, 3, 22)

def garis_ambien():
    """Cahaya suasana di panel pintu depan kiri (ikut pintunya)."""
    return susun([(kotak((.34, .800, .80), (.78, .010, .014), .4), 12), (kotak((.30, .812, .62), (.52, .008, .10), .4), 12)])

def kepala():
    """Kepala, titik nol di pangkal leher."""
    return susun([(ruas_bulat([((0, 0, -.02), (.01, 0, .07), .052, .050), ((.022, 0, .135), (.030, 0, .175), .070, .082)], .018), 15),
                  (ruas_bulat([((.0, 0, .170), (-.005, 0, .205), .088, .084)], .018), 1)])

def lengan():
    """Lengan penumpang yang istirahat di paha (dua sisi)."""
    l = []
    for s in (1, -1):
        l.append((ruas_bulat([((-.215, s * .215, 1.12), (-.13, s * .255, .87), .056, .046), ((-.13, s * .255, .87), (.02, s * .20, .815), .044, .036)], .02), 14))
        l.append((ruas_bulat([((.03, s * .195, .815), (.11, s * .165, .815), .036, .030)], .018), 15))
    return susun(l)

def ruas():
    """Satu ruas lengan sepanjang x = 0..1, direntangkan saat digambar (jari-jari dalam meter)."""
    v, n, f = putar([(.050, 0), (.046, .5), (.040, 1)], 12); v, n = v[:, [1, 0, 2]], n[:, [1, 0, 2]]
    return susun([((v, n * [0, 1, 1] / (np.linalg.norm(n * [0, 1, 1], axis=1)[:, None] + 1e-9) * np.sign((n * v * [0, 1, 1]).sum(1))[:, None], f), 14)])

def sendi(): return susun([(ruas_bulat([((0, 0, 0), (0, 0, .0), .050, .050)], .016), 14)])
def tangan(): return susun([(ruas_bulat([((-.015, 0, 0), (.055, 0, .008), .037, .030)], .014), 15)])

def sabuk_orang():
    """Sabuk pengaman untuk orang(); bahu ke pinggul. Sisi bahu di +y."""
    a = [(-.27, .25, 1.20), (-.175, .135, 1.205), (-.105, .07, 1.08), (-.045, .0, .95), (.010, -.08, .83), (.0, -.17, .76), (-.06, -.235, .70)]
    c = [(-.06, -.235, .70), (.02, -.14, .80), (.035, 0, .815), (.02, .14, .80), (-.06, .235, .70)]
    l = []
    for q, w in ((a, .024), (c, .022)):
        q = np.array(q); t = np.arange(len(q)); tt = np.linspace(0, len(q) - 1, 28); r = np.stack([P(t, q[:, i])(tt) for i in range(3)], 1)
        d = np.gradient(r, axis=0); d /= np.linalg.norm(d, axis=1)[:, None]; pusat = np.array([-.17, 0, .80]); o = r - pusat; o -= (o * d).sum(1)[:, None] * d; o /= np.linalg.norm(o, axis=1)[:, None]
        g = np.cross(d, o); r = r + o * .012
        l.append(((np.stack([r - g * w, r + g * w], 1).reshape(-1, 3), np.repeat(o, 2, 0), kisi(len(tt) - 1, 1)), 17))
    l.append((kotak((-.055, -.235, .70), (.05, .03, .07), .4, nu=6, nv=4), 1))
    return susun(l)

def gagang_pintu():
    """Gagang pintu kiri depan dan belakang; rata dengan bodi, didorong keluar saat kunci terbuka."""
    l = []
    for x, z in ((.010, .960), (-1.038, .994)):
        y = float(cari_y(np.array([x]), np.array([z]))[0])
        l.append(susun([(kotak((x, y - .010, z), (.208, .022, .040), .35, nu=10, nv=6), 0), (kotak((x, y - .035, z), (.15, .05, .022), .4, nu=8, nv=6), 1)]))
    return l

def mesin():
    """Ruang mesin EX5 bertenaga listrik: motor di depan, kotak daya di atasnya, aki 12 V, tabung air, menara suspensi. Susunannya perkiraan."""
    b = lambda c, s, m, r=.35: (kotak(c, s, r), m)
    l = [b((1.62, 0, .30), (1.15, 1.10, .05), 21), b((1.10, 0, .74), (.05, 1.30, .62), 6), b((1.22, 0, 1.035), (.16, 1.25, .035), 1),      # alas, sekat, talang kaca
         b((2.10, 0, .845), (.16, 1.00, .045), 1), b((2.12, 0, .60), (.05, .95, .42), 1, .2),                                                # penutup depan dan radiator
         b((1.62, .53, .78), (1.0, .10, .10), 6), b((1.62, -.53, .78), (1.0, .10, .10), 6),                                                  # rangka memanjang
         b((1.66, 0, .56), (.42, .62, .34), 3, .45), b((1.66, .0, .755), (.44, .56, .11), 7, .25), b((1.66, 0, .822), (.40, .50, .05), 3, .22),   # motor dan kotak daya
         b((1.66, 0, .850), (.24, .30, .012), 1, .25), b((1.90, -.10, .80), (.16, .46, .05), 7, .3),
         b((1.38, .32, .80), (.24, .19, .20), 1, .2), b((1.38, .32, .905), (.245, .195, .02), 6, .2), b((1.31, .27, .925), (.03, .03, .035), 27, .8), b((1.45, .27, .925), (.03, .03, .03), 7, .8),   # aki 12 V
         b((1.33, -.34, .82), (.26, .17, .12), 7, .5), b((1.28, -.34, .925), (.13, .09, .09), 26, .5), b((1.28, -.34, .978), (.06, .06, .025), 1, .8),                              # rem
         b((1.92, .40, .78), (.17, .15, .17), 26, .5), b((1.92, .40, .880), (.065, .065, .03), 1, .8), b((1.98, -.42, .86), (.07, .07, .04), 25, .8), b((1.98, -.42, .74), (.05, .05, .24), 6, .8)]   # tabung pendingin, air wiper
    for y in (.56, -.56): l += [b((1.378, y, .885), (.24, .20, .05), 7, .8), b((1.378, y, .915), (.10, .10, .03), 1, .8)]
    for i in range(7): l.append(b((1.66, -.18 + .06 * i, .860), (.20, .010, .012), 7, .4))
    for t, r, m in (([(1.50, .16, .83), (1.36, .12, .88), (1.20, .06, .80), (1.13, .05, .62)], .017, 24), ([(1.50, .08, .83), (1.38, .03, .87), (1.22, -.03, .80), (1.13, -.04, .62)], .017, 24),
                    ([(1.82, .18, .80), (1.96, .22, .78), (2.02, .18, .66), (2.05, .10, .52)], .014, 24), ([(1.92, .33, .74), (1.98, .24, .70), (2.06, .10, .70)], .018, 1),
                    ([(1.38, -.26, .80), (1.50, -.30, .72), (1.62, -.30, .62)], .013, 1), ([(1.31, .27, .935), (1.28, .10, .90), (1.40, -.06, .86)], .010, 1)):
        l.append((pipa(t, r, 24), m))
    return susun(l)

def suspensi():
    """Batang (sepanjang 1 m, direntangkan) dan pegas ulir (tinggi .30 m, ditekan) untuk memperlihatkan gerak suspensi."""
    v, n, f = putar([(.017, 0), (.017, 1)], 12); batang = (v[:, [1, 0, 2]], n[:, [1, 0, 2]], f)
    t = np.linspace(0, 1, 110); a = t * 2 * np.pi * 5.5; c = np.stack([.062 * np.cos(a), .062 * np.sin(a), t * .30], 1)
    d = np.gradient(c, axis=0); d /= np.linalg.norm(d, axis=1)[:, None]; r = np.stack([np.cos(a), np.sin(a), 0 * a], 1); q = np.cross(d, r); u = np.linspace(0, 2 * np.pi, 7)
    N = r[:, None] * np.cos(u)[None, :, None] + q[:, None] * np.sin(u)[None, :, None]; V = c[:, None] + N * .0095
    return susun([(batang, 3)]), susun([((V.reshape(-1, 3), N.reshape(-1, 3), kisi(109, 6)), 27)])

def bilah():
    """Karet wiper, sepanjang 1 m di sumbu x, direntangkan."""
    return susun([(kotak((.5, 0, 0), (1.02, .016, .014), .4, nu=5, nv=4), 1)])

def lubang():
    """Lubang jalan untuk memperagakan suspensi; tepinya dibuat shader."""
    u = np.linspace(-1, 1, 9); U, W = np.meshgrid(u, u, indexing="ij"); v = np.stack([U * .38, W * .29, 0 * U + .003], -1).reshape(-1, 3)
    return susun([((v, np.tile([0., 0, 1], (len(v), 1)), kisi(8, 8)), 28)])

def tirai():
    """Tirai (sunshade) di bawah kaca atap, sepanjang x = 0..1; direntangkan dari belakang saat digambar."""
    u = np.linspace(0, 1, 2); w = np.linspace(-.52, .52, 9); U, W = np.meshgrid(u, w, indexing="ij")
    v = np.stack([U, W, 1.572 - .05 * (W / .52) ** 2], -1).reshape(-1, 3); n = np.tile([0, 0, 1.], (len(v), 1))
    b = kotak((0, 0, 1.560), (.03, 1.04, .02), .5, nu=8, nv=4)
    return susun([((v, n, kisi(1, 8)), 23)]), susun([(b, 1)])

def garis_pintu():
    """Garis ambient di pintu kiri depan (bahan 12) dan belakang; digambar mengikuti pintunya."""
    dpn = susun([(kotak((.30, .838, .90), (.86, .008, .014), .4), 12), (kotak((.20, .80, .80), (.50, .07, .05), .5), 6)])
    blk = susun([(kotak((-.66, .838, .92), (.72, .008, .014), .4), 12), (kotak((-.70, .80, .82), (.42, .07, .05), .5), 6)])
    return dpn, blk

# ---------- pengisian daya: soket di fender kanan depan (y negatif); digambar di titik PORT menghadap -y ----------
def port():
    l = [(kotak((0, .050, 0), (.25, .012, .17), .25), 1), (kotak((0, .030, .018), (.085, .04, .085), .6), 18), (kotak((0, .030, -.050), (.085, .04, .040), .5), 18)]
    for x, z, r in ((0, .020, .006), (-.018, .034, .005), (.018, .034, .005), (-.022, .010, .005), (.022, .010, .005), (-.010, -.002, .004), (.010, -.002, .004), (-.020, -.050, .010), (.020, -.050, .010)):
        l.append((kotak((x, .008, z), (r * 2, .006, r * 2), .9, nu=5, nv=4), 7))
    return susun(l)

def colok(v2l):
    """Colokan CCS2 dengan gagang dan kabel; v2l = adaptor stopkontak."""
    l = [(kotak((0, -.02, .018), (.080, .09, .080), .6), 1), (kotak((0, -.02, -.050), (.080, .09, .036), .5), 1)]
    if v2l:
        l.append((kotak((0, -.10, -.005), (.10, .12, .15), .35), 0)); l.append((kotak((0, -.165, .0), (.070, .012, .075), .5), 1))
        for x in (-.014, .014): l.append((kotak((x, -.172, 0), (.010, .006, .010), .9, nu=5, nv=4), 18))
        k = [((0, -.17, 0), (0, -.24, -.01)), ((0, -.24, -.01), (0, -.33, -.20)), ((0, -.33, -.20), (.03, -.40, -.55)), ((.03, -.40, -.55), (.02, -.55, -.755)), ((.02, -.55, -.755), (-.20, -.95, -.765))]
        l.append((kotak((0, -.195, 0), (.045, .05, .045), .6), 1)); l.append((kotak((-.24, -1.02, -.735), (.22, .12, .07), .3), 0))
        for x in (-.30, -.24, -.18): l.append((kotak((x, -1.02, -.698), (.036, .036, .004), .8, nu=6, nv=4), 1))
        r = .009
    else:
        l.append((kotak((0, -.10, -.010), (.088, .12, .135), .5), 0)); l.append((kotak((0, -.19, -.045), (.045, .15, .055), .6, nu=10, nv=8), 0)); l.append((kotak((0, -.085, .066), (.05, .06, .012), .5), 3))
        k = [((0, -.24, -.06), (0, -.32, -.14)), ((0, -.32, -.14), (.02, -.38, -.42)), ((.02, -.38, -.42), (.06, -.46, -.70)), ((.06, -.46, -.70), (.25, -.70, -.755)), ((.25, -.70, -.755), (.75, -1.15, -.76)), ((.75, -1.15, -.76), (1.5, -1.45, -.76))]
        r = .016
    l.append((ruas_bulat([(a, b, r, r) for a, b in k], .012, .004) if 0 else pipa([k[0][0]] + [b for _, b in k], r), 19))
    return susun(l)

def pipa(titik, r, m=40):
    q = np.array(titik, float); t = np.arange(len(q)); tt = np.linspace(0, len(q) - 1, m); c = np.stack([P(t, q[:, i])(tt) for i in range(3)], 1)
    d = np.gradient(c, axis=0); d /= np.linalg.norm(d, axis=1)[:, None]; a = np.cross(d, [1., .01, 0]); a /= np.linalg.norm(a, axis=1)[:, None]; b = np.cross(d, a); u = np.linspace(0, 2 * np.pi, 9)
    N = a[:, None] * np.cos(u)[None, :, None] + b[:, None] * np.sin(u)[None, :, None]; V = c[:, None] + N * r
    return V.reshape(-1, 3), N.reshape(-1, 3), kisi(m - 1, 8)

def polisi():
    """Polisi tidur untuk memperagakan suspensi."""
    return susun([(kotak((0, 0, 0), (.42, 3.4, .11), .8, nu=10, nv=8), 20)])

def ceruk():
    """Rongga roda: silinder gelap di balik lubang bodi."""
    l = []
    for ax in (XD, XB):
        v, n, f = putar([(.455, .90), (.455, .50), (.001, .50)], 40, -.35, np.pi + .35)
        for s in (1, -1):
            l.append(((v * [1, s, 1] + [ax, 0, RZ], -n * [1, s, 1], f), 21))
    return susun(l)

def spion():
    """Spion kiri (y+), ikut pintu depan. Bahan 11 = lampu sein di spion."""
    l = [(kotak((.655, .995, 1.190), (.175, .215, .135), .62), 0), (kotak((.66, .985, 1.132), (.165, .22, .036), .6), 1),
         (kotak((.70, .915, 1.118), (.11, .14, .030), .5), 1), (kotak((.578, 1.0, 1.190), (.03, .185, .105), .5), 8)]
    t = np.linspace(-.25, 1.75, 14); V = []; N = []
    for k in t:                                       # pita menyusuri muka depan sampai ke ujung luar
        n = np.array([np.cos(k), np.sin(k), 0]); e = .62; pw = lambda c: np.sign(c) * abs(c) ** e
        r = np.array([.655 + .0895 * pw(n[0]), .995 + .1095 * pw(n[1]), 0])
        for z in (1.1545, 1.1655): V.append(r + [0, 0, z + .012 * np.clip((k - .2) / 1.5, -.3, 1)]); N.append(n)
    l.append(((np.array(V), np.array(N), kisi(len(t) - 1, 1)), 11))
    return susun(l)

def sirip():
    """Sirip atap belakang, ikut pintu bagasi."""
    u = np.linspace(-1, 1, 25); xs = np.linspace(0, 1, 9); U, T = np.meshgrid(u, xs, indexing="ij"); ay = np.abs(U) * .60
    x = -1.66 - T * (.275 - .05 * np.abs(U) ** 3); tebal = .050 * (1 - T) + .010
    z = atap(np.full_like(x, -1.66)) - belok_atap(x) * (ay / .8) ** 2.4 - .135 * (-1.66 - x) - .10 * (-1.66 - x) ** 2 + .006
    l = []
    for b, zz in ((1, z), (-1, z - tebal)):
        v = np.stack([x, U * .60, zz], -1); n = np.cross(np.gradient(v, axis=0), np.gradient(v, axis=1)); n *= np.sign(n[..., 2:3]) * b; n /= np.linalg.norm(n, axis=-1, keepdims=True)
        l.append(((v.reshape(-1, 3), n.reshape(-1, 3), kisi(24, 8)), 0 if b > 0 else 22))
    for w, n0 in ((lambda M: M[:, -1], [-1, 0, .1]), (lambda M: M[0], [0, -1, 0]), (lambda M: M[-1], [0, 1, 0])):
        at = np.stack([w(x), w(U * .60), w(z)], -1); bw = at - np.stack([0 * w(x), 0 * w(x), w(tebal)], -1); v = np.stack([at, bw], 1).reshape(-1, 3)
        l.append(((v, np.tile(np.array(n0, float), (len(v), 1)), kisi(len(at) - 1, 1)), 0))
    return susun(l)

def rel():
    l = []
    for s in (1, -1):
        xs = np.linspace(.20, -1.60, 24); c = []
        for i, x in enumerate(xs):
            y = .635 * (rumah(x)) ** .9; zt = atap(x) - belok_atap(x) * (y / .8) ** 2.4
            # kaki di kedua ujung menempel ke atap
            e = min(i, 23 - i) / 3; c.append((x, s * y, zt - .030 + .038 * min(1, e)))
        c = np.array(c); u = np.linspace(0, 2 * np.pi, 9)
        V = np.stack([c[:, None, 0].repeat(9, 1), c[:, None, 1] + .014 * np.cos(u), c[:, None, 2] + .015 * np.sin(u)], -1).reshape(-1, 3)
        N = np.stack([np.zeros((24, 9)), np.tile(np.cos(u), (24, 1)), np.tile(np.sin(u), (24, 1))], -1).reshape(-1, 3)
        l.append(((V, N, kisi(23, 8)), 3))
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
    c = [np.zeros_like(c[0]) - 1. if k is None else k for k in c]
    return (np.clip(np.stack(c, -1) / .2 + .5, 0, 1) * 255).round().astype(np.uint8)

# Muka depan dan belakang dipetakan menyudut: s = |y| + 2.3 - x (depan), s = |y| + x + 2.36 (belakang),
# jadi lampu dan bumper yang membelok ke samping tetap satu gambar tanpa sambungan.
S0, S1 = -.05, 1.95
def cari_y(x, z, lo=.25, hi=1.02, n=22):
    """Setengah lebar bodi di (x, z)."""
    lo = np.full(np.shape(x), lo); hi = np.full(np.shape(x), hi)
    for _ in range(n):
        m = (lo + hi) / 2; d = medan(x, m, z) < 0; lo = np.where(d, m, lo); hi = np.where(d, hi, m)
    return lo
def cari_ujung(s, z, arah, n=22):
    """Titik permukaan pada garis menyudut s; kembalikan x, |y|."""
    lo = np.full(s.shape, -.9); hi = np.full(s.shape, .9)      # jarak keluar
    f = (lambda t: (2.3 - s / 2 + t, s / 2 + t)) if arah > 0 else (lambda t: (-2.36 + s / 2 - t, s / 2 + t))
    for _ in range(n):
        m = (lo + hi) / 2; x, y = f(m); d = medan(x, np.maximum(y, 0), z) < 0; lo = np.where(d, m, lo); hi = np.where(d, hi, m)
    return f(lo)

def peta():
    L = {}
    # --- sisi (x, z) ---
    k = Kanvas(-2.4, 2.4, .1, 1.7); X, Z = k.titik()
    lis_l = k.poli([(.845,1.094),(.728,1.217),(.587,1.321),(.459,1.409),(.331,1.479),(.138,1.546),(-.089,1.583),(-.317,1.598),(-.60,1.603),(-.839,1.600),(-1.117,1.585),
                    (-1.325,1.533),(-1.486,1.448),(-1.575,1.372),(-1.598,1.325),(-1.526,1.284),(-1.274,1.233),(-.818,1.186),(-.242,1.150),(.457,1.118)], bulat=.012)
    utuh = k.poli([(.770,1.113),(.586,1.291),(.459,1.381),(.331,1.452),(.138,1.517),(-.088,1.555),(-.315,1.575),(-.60,1.583),(-.836,1.581),(-1.113,1.562),
                   (-1.323,1.495),(-1.467,1.405),(-1.536,1.333),(-1.477,1.300),(-1.243,1.249),(-.819,1.202),(-.243,1.166),(.457,1.134)], bulat=.012)
    grs_b = lambda z: -.172 - .15 * np.clip((z - .87) / .72, 0, 1) ** 1.0          # celah pintu depan/belakang
    tiang = np.maximum(grs_b(Z) + .075 - X, 0) * 0 + np.minimum(X - (grs_b(Z) + .080), 9)
    tiang = np.maximum(tiang, (grs_b(Z) - .052) - X)                                # kaca di luar tiang B
    tiang = np.minimum(tiang, np.abs(X + .965 + .10 * (Z - 1.2)) - .012)             # sekat kaca belakang
    grs_c = lambda z: -1.26 + .352 * (z - 1.239) / .90
    tiang = np.minimum(tiang, np.abs(X - grs_c(Z)) - .013)
    kaca = np.minimum(utuh - .004, tiang)
    lubang = lubang_roda(X, Z)
    sill = k.poli([(.870,.226),(.628,.288),(-.775,.290),(-.850,.240),(-.9,.1),(.9,.1)], bulat=.0)
    hitam = np.maximum(np.maximum(lis_roda(X, Z), sill), np.where(np.abs(X) < 1.0, .222 - Z, -1))
    hitam = np.maximum(hitam, np.where(X < -1.5, .345 - .12 * (X + 2.0) - Z - .045, -1))
    pd = [(.873,.275),(.888,.464),(.904,.684),(.899,.872),(.885,1.0),(.850,1.09),(.728,1.222),(.587,1.326),(.459,1.414),(.331,1.484),(.138,1.551),(-.089,1.588),(-.317,1.603),
          (-.306,1.486),(-.236,1.150),(-.184,.873),(-.172,.557),(-.172,.275)]
    pb = [(-.172,.275),(-.172,.557),(-.184,.873),(-.236,1.150),(-.306,1.486),(-.317,1.603),(-.60,1.608),(-.839,1.605),(-1.117,1.590),(-1.258,1.239),(-1.314,1.144),(-1.321,1.063),(-1.281,.873),(-1.264,.784),(-1.2,.3),(-1.0,.275)]
    roda_luar = -np.maximum(lis_roda(X, Z), lubang) - .0
    dpn, blk = k.poli(pd, bulat=.012), np.minimum(k.poli(pb, bulat=.012), roda_luar)
    def bulat(x0, z0, m, a=.106, b=.0215):
        u, w = np.abs(X - x0) - a + b * .8, np.abs(Z - z0 - m * (X - x0)) - b * .2
        return b * .8 - np.hypot(np.maximum(u, 0), np.maximum(w, 0)) - np.minimum(np.maximum(u, w), 0)
    gagang = np.maximum(bulat(.010, .960, -.03), bulat(-1.038, .994, -.03))
    lis = np.minimum(lis_l, -utuh)
    celah = k.garis([(1.777,.932),(1.683,.869),(1.584,.832),(1.40,.80)],
                    [(.872,.376),(-.95,.356)], [(-1.40,.80),(-1.579,.860),(-1.70,.888),(-1.794,.925),(-1.927,1.006)])
    tutup = np.minimum(k.poli([(1.012,.60),(1.006,.80),(.999,.90),(1.008,.938),(1.035,.958),(1.11,.967),(1.172,.963),(1.226,.930),(1.262,.890),(1.306,.840),(1.33,.60)], bulat=.008), -lis_roda(X, Z) - .004)
    L["sisi1"] = paket(kaca, hitam, celah, utuh); L["sisi2"] = paket(dpn, blk, tutup, lis); L["sisi3"] = paket(lubang, gagang, lis_l, None)
    # --- depan (s, z) ---
    k = Kanvas(S0, S1, .1, 1.7); S, Z = k.titik()
    lampu = k.poli([(1.413,.940),(1.357,.957),(1.28,.953),(1.204,.940),(1.108,.919),(.891,.897),(.605,.870),(.410,.852),(.55,.834),(.61,.829),(.819,.826),(.941,.818),(1.137,.822),(1.214,.833)], bulat=.005)
    drl = k.poli([(1.27,.925),(1.189,.918),(1.110,.908),(.894,.882),(.691,.859),(.530,.847),(.577,.836),(.694,.841),(.897,.862),(1.094,.888),(1.20,.892)], bulat=.002)
    alis = k.poli([(1.195,.842),(1.098,.833),(.960,.833),(.859,.840),(.900,.827),(1.137,.829)])
    dekat = np.maximum(.030 - np.maximum(np.abs(S - 1.150), np.abs(Z - .860) * 1.9), -1); jauh = .030 - np.maximum(np.abs(S - 1.072), np.abs(Z - .858) * 1.9)
    bing = k.poli([(1.005,.731),(1.069,.731),(1.118,.710),(1.214,.477),(1.154,.384),(1.081,.337),(.737,.335),(.655,.356),(.500,.437),(.540,.437),(.715,.372),(.773,.360),(1.061,.361),(1.111,.394),(1.169,.478),(1.084,.698),(1.061,.713),(1.005,.713)])
    saku = k.poli([(.992,.664),(1.020,.656),(1.062,.500),(1.028,.505),(.978,.542),(.968,.567)])
    mulut = k.poli([(-.1,.434),(.452,.434),(.578,.312),(-.1,.318)], bulat=.006)
    bawah_d = np.minimum(.252 + .038 * np.clip((1.215 - S) / .12, 0, 1) - Z, 1.34 - S)
    celah = k.garis([(-.05,.863),(.344,.866),(.420,.856)])
    logo = np.minimum(.0615 - np.abs(S - .0), .0285 - np.abs(Z - .7425)); logo = np.where(S > -.04, logo, -1)
    logo = np.minimum(logo, np.minimum(np.abs(np.abs(S) - .0205) - .0022, np.abs(Z - .7425) - .0018))
    L["depan1"] = paket(lampu, np.maximum(np.maximum(mulut, saku), bawah_d), celah, drl); L["depan2"] = paket(bing, dekat, jauh, logo)
    L["depan3"] = paket(alis, k.poli([(-.1,.614),(.209,.614),(.209,.437),(-.1,.437)], bulat=.004), saku, None)
    # --- belakang (s, z) ---
    lb = k.poli([(1.455,1.062),(1.43,1.082),(1.397,1.092),(1.208,1.102),(.947,1.111),(.512,1.112),(-.1,1.115),(-.1,1.049),(.386,1.045),(.522,1.032),(.693,.988),(.78,.982),(.944,.979),(1.250,.977),(1.325,.994)], bulat=.008)
    merah = k.garis([(1.375,1.062),(1.322,1.071),(.976,1.078),(.936,1.078),(.10,1.090)])
    merah2 = k.garis([(1.35,1.050),(1.278,1.02),(1.20,1.001),(.984,1.000),(.755,1.008),(.64,1.032),(.519,1.056),(.383,1.063),(-.1,1.070)])
    putih = k.garis([(1.153,1.046),(1.126,1.036),(.976,1.040),(.929,1.038),(.726,1.041),(.697,1.053)])
    gate = k.poli([(-.1,1.62),(.55,1.60),(1.00,1.52),(1.10,1.45),(1.095,1.35),(1.065,1.235),(1.03,1.17),(.974,1.119),(.944,.979),(.943,.840),(.925,.785),(.877,.737),(.859,.687),(.577,.692),(-.1,.699)], bulat=.008)
    refl = k.poli([(.990,.671),(.903,.682),(.590,.689),(.620,.667),(.702,.662),(1.021,.649)], bulat=.002)
    diff = k.poli([(-.1,.487),(.536,.482),(.965,.471),(1.00,.44),(1.095,.353),(1.364,.340),(1.364,.1),(-.1,.1)])
    kaki = k.poli([(.985,.418),(.526,.431),(.504,.422),(.555,.340),(1.101,.330)], bulat=.006)
    pnl = k.garis([(.965,.471),(.915,.499),(.85,.506),(.445,.514),(.407,.500),(.385,.484)])
    kaca_b = k.poli([(-.1,1.525),(.52,1.520),(.93,1.500),(1.02,1.440),(1.01,1.36),(.955,1.25),(.865,1.168),(.70,1.158),(-.1,1.150)], bulat=.02)
    bingkai_b = k.poli([(-.1,1.60),(1.05,1.515),(1.33,1.480),(1.36,1.452),(1.26,1.36),(1.13,1.24),(1.035,1.175),(.92,1.150),(-.1,1.136)], bulat=.008)
    L["blkg1"] = paket(kaca_b, lb, diff, gate); L["blkg2"] = paket(merah, merah2, putih, refl)
    L["blkg3"] = paket(kaki, bingkai_b, pnl, k.poli([(-.1,.651),(.196,.651),(.196,.492),(-.1,.492)], bulat=.004))
    # --- atas (x, |y|) ---
    k = Kanvas(-2.4, 2.4, 0, 1.0); X, Y = k.titik()
    kd = k.poli([(1.245,-.1),(1.205,.25),(1.090,.45),(1.000,.700),(.965,.800),(.86,.772),(.628,.722),(.440,.672),(.31,.636),(.262,.57),(.325,.30),(.345,-.1)], bulat=.012)
    surya = k.poli([(.20,-.1),(.19,.50),(-1.28,.47),(-1.28,-.1)], bulat=.04)
    panel = k.poli([(.165,-.1),(.155,.480),(-.50,.47),(-.50,-.1)], bulat=.02)
    gx = np.array([1.005, 1.20, 1.40, 1.581, 1.716, 1.777]); gz = np.array([1.098, 1.088, 1.045, .992, .970, .957]); gy = cari_y(gx, gz)
    kap = k.garis([(x, y) for x, y in zip(gx, gy)], [(1.285, 0), (1.245, .25), (1.13, .45), (1.04, .70), (1.005, float(gy[0]))])
    L["atas1"] = paket(kd, surya, kap, panel)
    # bidang kap mesin: dari celah belakang, menyusuri sisi dan tepi atas lampu, sampai melewati hidung (tepi depannya dipotong pada z = .863)
    ls = np.array([1.28, 1.108, .891, .605, .430]); lz = np.array([.953, .919, .897, .870, .855]); lx, ly = cari_ujung(ls, lz, 1)
    L["atas2"] = paket(k.poli([(1.285, -.1), (1.285, 0), (1.245, .25), (1.13, .45), (1.04, .70)] + [(x, float(y)) for x, y in zip(gx, gy)] + list(zip(lx, ly)) + [(2.4, .40), (2.4, -.1)]), None, None, None)
    return L

def peta_normal():
    """Arah permukaan halus dari rumus: lekuk tajam tetap terlihat walau jalanya ringan. Dua angka 16 bit per titik."""
    L = {}; e = 3e-3
    def n_(x, y, z):
        g = np.stack([medan(x + e, y, z) - medan(x - e, y, z), medan(x, y + e, z) - medan(x, y - e, z), medan(x, y, z + e) - medan(x, y, z - e)], -1)
        return g / np.linalg.norm(g, axis=-1, keepdims=True)
    X, Z = np.meshgrid(np.linspace(-2.4, 2.4, 1200, endpoint=False) + .002, np.linspace(.1, 1.7, 400, endpoint=False) + .002)
    L["nsisi"] = n_(X, cari_y(X, Z, .2), Z)[..., [0, 2]]
    S, Z = np.meshgrid(np.linspace(S0, S1, 500, endpoint=False) + .002, np.linspace(.1, 1.7, 400, endpoint=False) + .002)
    for nm, a in (("ndepan", 1), ("nblkg", -1)):
        x, y = cari_ujung(S, Z, a); L[nm] = n_(x, np.maximum(y, e), Z)[..., [1, 2]]
    return {k: v.astype("<f2") for k, v in L.items()}

def tulis(nama, v, n, f, m=None):
    m = np.zeros(len(v)) if m is None else m; assert len(v) < 65536, (nama, len(v))
    a = np.zeros(len(v), dtype=[("p", "<i2", 3), ("m", "<i2"), ("n", "i1", 3), ("z", "i1")])
    a["p"] = np.round(v * 10000); a["m"] = m; a["n"] = np.round(n * 127)
    i = f.astype("<u2").tobytes(); i += b"\0" * (-len(i) % 4)
    print(f"{nama:8} {len(v):6} titik {len(f):6} segitiga")
    return struct.pack("<8sII", nama.encode(), len(v), f.size) + a.tobytes() + i

if __name__ == "__main__":
    b = [tulis("kulit", *kulit()), tulis("roda", *susun(roda())), tulis("kabin", *kabin()), tulis("ceruk", *ceruk()),
         tulis("spion", *spion()), tulis("rel", *rel()), tulis("sirip", *sirip()), tulis("setir", *setir()), tulis("orang", *orang()[0]), tulis("paha", *orang()[1]), tulis("betis", *orang()[2]), tulis("legrest", *legrest()), tulis("visor", *visor()), tulis("speaker", *speaker()), tulis("koper", *koper()), tulis("ambpintu", *garis_ambien()), *[tulis(n, *j) for n, j in zip(("jok", "sandar", "sandar2l", "sandar2r"), jok())], tulis("kepala", *kepala()),
         tulis("lengan", *lengan()), tulis("ruas", *ruas()), tulis("sendi", *sendi()), tulis("tangan", *tangan()), tulis("sabuk", *sabuk_orang()),
         tulis("lisd", *garis_pintu()[0]), tulis("lisb", *garis_pintu()[1]), tulis("port", *port()), tulis("tirai", *tirai()[0]), tulis("tiraib", *tirai()[1]), tulis("gagangd", *gagang_pintu()[0]), tulis("gagangb", *gagang_pintu()[1]), tulis("ccs2", *colok(False)), tulis("v2l", *colok(True)), tulis("polisi", *polisi()), tulis("lubang", *lubang()), tulis("mesin", *mesin()), tulis("batang", *suspensi()[0]), tulis("pegas", *suspensi()[1]), tulis("bilah", *bilah())]
    p = {**peta(), **peta_normal()}           # nama berawalan "n" = RG16F, lainnya RGBA8; sama-sama 4 bait per titik
    with open(sys.argv[1], "wb") as o:
        o.write(b"EX5B" + struct.pack("<I", len(b)) + b"".join(b) + struct.pack("<I", len(p)))
        for n, a in p.items(): o.write(struct.pack("<8sII", n.encode(), a.shape[1], a.shape[0]) + a.tobytes())
