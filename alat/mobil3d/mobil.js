// Kembaran Mobil3D.kt untuk pratinjau di browser: urutan gambar dan rumusnya harus sama.
const m4 = {
  kali(a, b) { const o = new Float32Array(16); for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) { let s = 0; for (let k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k]; o[c * 4 + r] = s } return o },
  satu() { return new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]) },
  geser(x, y, z) { const m = m4.satu(); m[12] = x; m[13] = y; m[14] = z; return m },
  skala(x, y, z) { const m = m4.satu(); m[0] = x; m[5] = y; m[10] = z; return m },
  putar(a, x, y, z) { const c = Math.cos(a), s = Math.sin(a), t = 1 - c; return new Float32Array([t * x * x + c, t * x * y + s * z, t * x * z - s * y, 0, t * x * y - s * z, t * y * y + c, t * y * z + s * x, 0, t * x * z + s * y, t * y * z - s * x, t * z * z + c, 0, 0, 0, 0, 1]) },
  rantai(...l) { return l.reduce((a, b) => m4.kali(a, b)) },
  lihat(e, t) { let f = nor([t[0] - e[0], t[1] - e[1], t[2] - e[2]]), s = nor(sil(f, [0, 0, 1])), u = sil(s, f); return { v: new Float32Array([s[0], u[0], -f[0], 0, s[1], u[1], -f[1], 0, s[2], u[2], -f[2], 0, -dot(s, e), -dot(u, e), dot(f, e), 1]), s, u } },
  proyeksi(f, as, n, j) { const t = 1 / Math.tan(f / 2); return new Float32Array([t / as, 0, 0, 0, 0, t, 0, 0, 0, 0, (j + n) / (n - j), -1, 0, 0, 2 * j * n / (n - j), 0]) }
}
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2], sil = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]], nor = a => { const l = Math.hypot(...a); return a.map(x => x / l) }

// orang dan sabuk: pengemudi (kanan depan), penumpang depan, belakang kiri, tengah, kanan. raih: 0 tangan di setir, 1 tangan menyentuh titikRaih.
export const keadaan = () => ({ pintu: [0, 0, 0, 0], jendela: [0, 0, 0, 0], bagasi: 0, sunroof: 0, jokMaju: [.5, .5], jokSandar: [0, 0], lipat2: [0, 0], tirai: 0, gagang: 0, lipat: 0, kisi: .6, tutup: 0, ccs2: 0, v2l: 0, drl: 0, dekat: 0, jauh: 0, rem: 0, belakang: 0, mundur: 0, kabut: 0, seinKiri: 0, seinKanan: 0,
  kabin: 0, ambien: [0, 0, 0], tembus: 0, orang: [0, 0, 0, 0, 0], sabuk: [0, 0, 0, 0, 0], raih: 0, tanganRaih: 1, raihPintu: 0, titikRaih: [.585, -.06, 1.10], setir: 0, toleh: 0, putaran: 0, belok: 0, jalan: 0, geser: 0, angguk: 0, guling: 0, naik: 0, ayun: [0, 0, 0, 0], polisi: 99, lubang: 99, angin: 0, kap: 0, sapu: 0, semprot: 0, tembusRoda: 0, denyut: 0, hazard: 0, alir: 1, visor: 0, legrest: 0, suara: 0, laju: 0,
  // udara: AC ke wajah, kaki, baris kedua, kaca depan; tanjak dan miring dalam radian (hidung naik, kanan turun = positif); slip roda depan kiri, kanan
  udara: [0, 0, 0, 0], defog: 0, ventilasi: [0, 0], pijat: [0, 0], tanjak: 0, miring: 0, slip: [0, 0], putaranSlip: [0, 0], koper: 0, ukur: 0,
  malam: 0, cat: [.60, .62, .64], yaw: 38, pitch: 14, jarak: 1, pusat: [0, 0], fokus: [0, 0, .66] })

export async function buat(gl, ambil) {
  const [buf, vs, fs] = await Promise.all([ambil('ex5.bin'), ambil('mobil.vert'), ambil('mobil.frag')])
  const teks = b => new TextDecoder().decode(b)
  // Satu program tiap MODE. Nilai uniform disimpan di sini dan baru dikirim ke program yang sedang dipakai, hanya bila berubah
  const PR = [0, 1, 2, 3, 4].map(k => { const pr = gl.createProgram()
    for (const [t, s] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) { const h = gl.createShader(t); gl.shaderSource(h, teks(s).replace('\n', `\n#define MODE ${k}\n`)); gl.compileShader(h); if (!gl.getShaderParameter(h, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(h)); gl.attachShader(pr, h) }
    gl.linkProgram(pr); if (!gl.getProgramParameter(pr, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(pr)); return pr })
  const nilai = {}; let kini = 0
  const kirim = (n, q) => { if (q.lok[kini] === undefined) q.lok[kini] = gl.getUniformLocation(PR[kini], n); const l = q.lok[kini]; if (l && q.ada[kini] !== q.versi) { q.f == 'uniformMatrix4fv' ? gl[q.f](l, false, q.a[0]) : gl[q.f](l, ...q.a); q.ada[kini] = q.versi } }
  const G = {}; for (const f of ['uniform1i', 'uniform1f', 'uniform2f', 'uniform3f', 'uniform4f', 'uniform1fv', 'uniform3fv']) G[f] = (n, ...a) => { const q = nilai[n] ??= { lok: [], ada: [], versi: 0 }; q.f = f; q.a = a; q.versi++; kirim(n, q) }
  G.uniformMatrix4fv = (n, _, m) => { const q = nilai[n] ??= { lok: [], ada: [], versi: 0, f: 'uniformMatrix4fv' }; q.a = [m]; q.versi++; kirim(n, q) }
  const mode = k => { if (k != kini) { kini = k; gl.useProgram(PR[k]); for (const n in nilai) kirim(n, nilai[n]) } }; gl.useProgram(PR[0])
  const d = new DataView(buf); let p = 4; const u32 = () => (p += 4, d.getUint32(p - 4, true)), nama = () => { let s = teks(new Uint8Array(buf, p, 8)).replace(/\0+$/, ''); p += 8; return s }
  const jala = {}
  for (let n = u32(); n--;) { const k = nama(), nv = u32(), ni = u32(), va = gl.createVertexArray(); gl.bindVertexArray(va)
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(buf, p, nv * 12), gl.STATIC_DRAW); p += nv * 12
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint8Array(buf, p, ni * 2), gl.STATIC_DRAW); p += ni * 2; p = (p + 3) & ~3
    gl.vertexAttribPointer(0, 3, gl.SHORT, false, 12, 0); gl.vertexAttribPointer(1, 1, gl.SHORT, false, 12, 6); gl.vertexAttribPointer(2, 3, gl.BYTE, true, 12, 8); for (let i = 0; i < 3; i++) gl.enableVertexAttribArray(i); jala[k] = [va, ni] }
  for (let n = u32(), i = 0; i < n; i++) { const k = nama(), w = u32(), h = u32(); gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
    if (k[0] == 'n') gl.texImage2D(gl.TEXTURE_2D, 0, gl.RG16F, w, h, 0, gl.RG, gl.HALF_FLOAT, new Uint16Array(buf.slice(p, p + w * h * 4))); else gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(buf, p, w * h * 4)); p += w * h * 4
    for (const [a, b] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, a, b)
    G.uniform1i('u' + k[0].toUpperCase() + k.slice(1), i) }
  // gambar mobil untuk kedua layar dasbor: kiri 640x448 layar tengah, kanan 384x448 layar spedometer
  const LY = { w: 1024, h: 448 }, SATUAN = gl.TEXTURE15, pasang = t => { gl.activeTexture(SATUAN); gl.bindTexture(gl.TEXTURE_2D, t) }, buram = gl.createTexture(), tLayar = gl.createTexture(), fbo = gl.createFramebuffer(), dalam = gl.createRenderbuffer()
  for (const [t, w, h] of [[buram, 1, 1], [tLayar, LY.w, LY.h]]) { pasang(t); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, null)
    for (const [a, b] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, a, b) }
  G.uniform1i('uLayar', 15); gl.bindRenderbuffer(gl.RENDERBUFFER, dalam); gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, LY.w, LY.h)
  gl.bindFramebuffer(gl.FRAMEBUFFER, fbo); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tLayar, 0); gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, dalam); gl.bindFramebuffer(gl.FRAMEBUFFER, null)
  let giliran = 0, catLayar = ''
  const KN = m4.skala(1, -1, 1), LUBANG = [[0, .80], [1.7, -.80], [3.1, .80]]
  // wiper mobil setir kanan: poros kanan (pengemudi) dan tengah; x, y, panjang, sudut parkir, sudut terjauh
  const WIPER = [[1.03, -.60, .64, -.20, 1.45], [1.19, .08, .46, .26, 1.70]], KACA = [[.28, 1.582], [.42, 1.524], [.61, 1.428], [.82, 1.302], [1, 1.187], [1.1, 1.125], [1.2, 1.108], [1.5, 1.082]]
  const kacaDepan = (x, y, naik) => { let i = 0; while (i < KACA.length - 2 && x > KACA[i + 1][0]) i++; const [a, b] = [KACA[i], KACA[i + 1]], t = (x - a[0]) / (b[0] - a[0]); return [x + naik * .5, y, a[1] + (b[1] - a[1]) * t - (.055 + .0375 * Math.max(0, x - .4)) * (Math.abs(y) / .8) ** 2.4 + naik * .85] }
  const kosong = gl.createVertexArray(), BAJU = [[.16, .30, .52], [.55, .24, .22], [.22, .42, .33], [.58, .46, .20], [.40, .30, .50]], KURSI = [[.10, -.40, 0], [.10, .40, 0], [-.83, .42, .025], [-.83, 0, .025], [-.83, -.42, .025]]
  const gbr = (k, m) => { G.uniformMatrix4fv('uModel', false, m); gl.bindVertexArray(jala[k][0]); gl.drawElements(gl.TRIANGLES, jala[k][1], gl.UNSIGNED_SHORT, 0) }
  const titik = (m, x, y, z) => [m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]]
  const kali = (a, k) => a.map(x => x * k), tambah = (a, b) => a.map((x, i) => x + b[i]), kurang = (a, b) => a.map((x, i) => x - b[i]), campur = (a, b, t) => a.map((x, i) => x + (b[i] - x) * t)
  // lengan dua ruas dari bahu ke tangan; siku ditarik ke arah "siku"
  const LENGAN = .30, rentang = (a, b, nama = 'ruas') => { const d = kurang(b, a), l = Math.hypot(...d), x = kali(d, 1 / l), y = nor(sil([.01, .02, 1], x)), z = sil(x, y); G.uniform3f('uUkur', l, 1, 1); gbr(nama, new Float32Array([...x, 0, ...y, 0, ...z, 0, ...a, 1])); G.uniform3f('uUkur', 1, 1, 1) }
  const lengan = (bahu, tuju, siku) => {
    let d = kurang(tuju, bahu), l = Math.hypot(...d); const x = kali(d, 1 / l); if (l > LENGAN * 1.98) { l = LENGAN * 1.98; tuju = tambah(bahu, kali(x, l)) }
    let t = kurang(siku, kali(x, dot(siku, x))); t = nor(t); const e = tambah(tambah(bahu, kali(x, l / 2)), kali(t, Math.sqrt(Math.max(0, LENGAN * LENGAN - l * l / 4))))
    rentang(bahu, e); rentang(e, tuju); gbr('sendi', m4.geser(...bahu)); gbr('sendi', m4.rantai(m4.geser(...e), m4.skala(.92, .92, .92)))
    const h = nor(kurang(tuju, e)), y = nor(sil([.01, .02, 1], h)), z = sil(h, y); gbr('tangan', new Float32Array([...h, 0, ...y, 0, ...z, 0, ...tuju, 1]))
  }

  // Speaker Flyme Sound: 4 woofer, 4 tweeter, 5 mid-range, 1 subwoofer, 2 di sandaran kepala pengemudi. Letaknya perkiraan.
  // [x, y, z, jari-jari, arah x, y, z, ikut: 0 bodi, 1..4 pintu, 5 sandaran pengemudi]
  const SPEAKER = [[.52, .815, .50, .082, 0, -1, 0, 1], [.52, -.815, .50, .082, 0, 1, 0, 2], [-.62, .815, .52, .075, 0, -1, 0, 3], [-.62, -.815, .52, .075, 0, 1, 0, 4],
    [.84, .64, 1.10, .026, -.7, -.6, .4, 0], [.84, -.64, 1.10, .026, -.7, .6, .4, 0], [-.30, .80, 1.00, .024, 0, -1, 0, 3], [-.30, -.80, 1.00, .024, 0, 1, 0, 4],
    [.84, 0, 1.085, .045, -.5, 0, .87, 0], [.66, .81, .80, .042, -.3, -1, 0, 1], [.66, -.81, .80, .042, -.3, 1, 0, 2], [-1.62, .60, 1.08, .045, .6, -.8, 0, 0], [-1.62, -.60, 1.08, .045, .6, .8, 0, 0],
    [-1.72, -.575, .80, .11, 0, 1, 0, 0], [-.20, .10, .655, .028, 1, .25, 0, 5], [-.20, -.10, .655, .028, 1, -.25, 0, 5]]

  const gambar = (s, W, H) => {
    // layar dasbor digambar bergantian, hanya saat isi kabin terlihat (atau warna bodi berubah)
    const baru = catLayar !== String(s.cat), perlu = s.tembus > .01 || s.pintu.some(x => x > 0) || s.sunroof > 0
    if (baru || perlu) { catLayar = String(s.cat); pasang(buram); gl.bindFramebuffer(gl.FRAMEBUFFER, fbo); giliran ^= 1
      const isi = { ...s, tembus: 0, tembusRoda: 0, jarak: 1, pusat: [0, 0], fokus: [0, 0, .66], orang: [0, 0, 0, 0, 0], angin: 0, malam: 0, vp: null, polisi: 99, lubang: 99, tanjak: 0, miring: 0 }
      if (baru || giliran) lukis({ ...isi, yaw: 146, pitch: 24 }, 640, 448, 0); if (baru || !giliran) lukis({ ...isi, yaw: 40, pitch: 22 }, 384, 448, 640)
      gl.bindFramebuffer(gl.FRAMEBUFFER, null) }
    pasang(tLayar); lukis(s, W, H, -1)
  }
  // kiri < 0: gambar utama. Selain itu: gambar kecil untuk layar dasbor, mulai dari titik itu
  const lukis = (s, W, H, kiri) => {
    const kecil = kiri >= 0; gl.depthMask(true); gl.viewport(Math.max(0, kiri), 0, W, H); if (kecil) { gl.enable(gl.SCISSOR_TEST); gl.scissor(kiri, 0, W, H) } 
    gl.clearColor(...(kecil ? [.15, .19, .29, 1] : [0, 0, 0, 0])); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT); gl.disable(gl.SCISSOR_TEST)
    const as = W / H, ya = s.yaw * Math.PI / 180, pi = s.pitch * Math.PI / 180, fov = 26 * Math.PI / 180
    // jarak supaya lebar mobil pas pada layar tegak maupun mendatar; dari dekat (jarak < .5) yang dilihat hanya satu bagian
    const lebar = .92 * (Math.abs(Math.sin(ya)) * 2.45 + Math.abs(Math.cos(ya)) * 1.1) + .25, tinggi = .92 * (Math.sin(pi) * (Math.abs(Math.cos(ya)) * (2.45 + s.bagasi * .5) + Math.abs(Math.sin(ya)) * 1.1) + Math.cos(pi) * .85), jr = Math.max(lebar / as ** Math.min(1, Math.max(0, (s.jarak - .2) / .3)), 1.18, tinggi) / Math.tan(fov / 2) * s.jarak + 1.2
    const t = s.fokus; let e = [t[0] + jr * Math.cos(pi) * Math.cos(ya), t[1] + jr * Math.cos(pi) * Math.sin(ya), t[2] + jr * Math.sin(pi)]
    const k = m4.lihat(e, t), miring = m4.kali(m4.putar(-s.tanjak, 0, 1, 0), m4.putar(s.miring, 1, 0, 0)), P = m4.proyeksi(fov, as, .4, 60); P[8] = -s.pusat[0]; P[9] = -s.pusat[1]; let vp = m4.rantai(P, k.v, miring)
    // tanjakan: jalan dan mobil dimiringkan bersama, jadi arah kamera diubah ke ruang yang miring itu
    const balik = a => [0, 1, 2].map(i => miring[i * 4] * a[0] + miring[i * 4 + 1] * a[1] + miring[i * 4 + 2] * a[2]); e = balik(e); k.s = balik(k.s); k.u = balik(k.u)
    if (s.vp) { vp = new Float32Array(s.vp); e = s.mata }                        // hanya untuk dibandingkan dengan foto
    G.uniformMatrix4fv('uVP', false, vp)
    G.uniform3fv('uMata', e); G.uniform3fv('uCahaya', nor([.35, e[1] > 0 ? .45 : -.45, .85])); G.uniform3fv('uKanan', k.s); G.uniform3fv('uAtas', k.u); G.uniform3f('uUkur', 1, 1, 1)
    G.uniform1f('uJalan', s.jalan); G.uniform1f('uGeser', s.geser); G.uniform1f('uMalam', s.malam); G.uniform1f('uTembus', s.tembus); G.uniform1f('uTirai', s.tirai); G.uniform1f('uKisi', s.kisi)
    G.uniform4f('uLampu', s.drl, s.dekat, s.rem, s.belakang); G.uniform4f('uLampu2', s.jauh, s.mundur, s.kabut, s.kabin); G.uniform3fv('uAmbien', s.ambien)
    G.uniform2f('uSein', s.seinKiri, s.seinKanan); G.uniform3fv('uCat', s.cat)
    G.uniform1f('uTembusRoda', s.tembusRoda); G.uniform4f('uLampu3', s.visor, Math.min(1, s.bagasi * 6), s.hazard, s.suara); G.uniform1f('uAlir', s.alir); G.uniform1f('uLaju', s.laju); G.uniform1f('uDefog', s.defog)

    // badan mengangguk saat melambat atau dipercepat, naik dan miring mengikuti jalan
    const badan = m4.rantai(m4.geser(0, 0, .35 + s.naik), m4.putar(s.angguk, 0, 1, 0), m4.putar(s.guling, 1, 0, 0), m4.geser(0, 0, -.35))
    const engsel = (x, y, a) => m4.rantai(badan, m4.geser(x, y, 0), m4.putar(a, 0, 0, 1), m4.geser(-x, -y, 0))
    const mp = [engsel(.87, .90, -s.pintu[0] * 1.1), engsel(.87, -.90, s.pintu[1] * 1.1), engsel(-.172, .91, -s.pintu[2] * 1.15), engsel(-.172, -.91, s.pintu[3] * 1.15)]
    // [bagian, letak, sisi]: sisi 1 kiri, -1 kanan, 0 keduanya
    const bagian = [[0, badan, 0]], ada = s.tembus > .01 || s.tembusRoda > .01
    s.pintu.forEach((b, i) => { if (b > 0) bagian.push([i < 2 ? 1 : 2, mp[i], i % 2 ? -1 : 1]) })
    const belakang = m4.rantai(badan, m4.geser(-1.68, 0, 1.56), m4.putar(s.bagasi * 1.30, 0, 1, 0), m4.geser(1.68, 0, -1.56)); if (s.bagasi > 0) bagian.push([5, belakang, 0])
    if (s.sunroof > 0) { const b = s.sunroof, n = Math.min(1, b * 4); bagian.push([6, m4.rantai(badan, m4.geser(-.62 * Math.max(0, (b - .15) / .85), 0, .034 * n), m4.geser(.16, 0, 1.6), m4.putar(.010 * n, 0, 1, 0), m4.geser(-.16, 0, -1.6)), 0]) }
    if (s.tutup > 0) bagian.push([7, engsel(1.315, -.925, s.tutup * 1.6), -1])
    if (s.kap > 0) bagian.push([8, m4.rantai(badan, m4.geser(1.04, 0, 1.07), m4.putar(-s.kap * .88, 0, 1, 0), m4.geser(-1.04, 0, -1.07)), 0])

    const setir = m4.rantai(badan, m4.geser(.50, -.40, .965), m4.putar(-.42, 0, 1, 0), m4.putar(s.setir, 1, 0, 0))
    const jok = i => m4.kali(badan, m4.geser(.10 + (s.jokMaju[i] - .5) * .28, i ? .40 : -.40, 0))
    const sandar = i => m4.rantai(jok(i), m4.geser(-.17, 0, .60), m4.putar(-s.jokSandar[i] * .95, 0, 1, 0))
    const tempat = n => n == 5 ? sandar(0) : n ? mp[n - 1] : badan
    // kulit hanya separuh kiri; sisi kanan = jala yang sama dicerminkan, dengan keadaan sisi itu
    const kulitDua = (m, sisi) => { for (const t of [1, -1]) if (!sisi || sisi == t) { const k = t < 0 ? 1 : 0
      G.uniform1fv('uBuka', [0, s.pintu[k], s.pintu[2 + k], 0, 0, s.bagasi, s.sunroof, k * s.tutup, s.kap]); G.uniform2f('uJendela', s.jendela[k], s.jendela[2 + k])
      G.uniform1f('uKanan1', k); G.uniform1f('uSeinSisi', k ? s.seinKanan : s.seinKiri); gbr('kulit', k ? m4.kali(m, KN) : m) } }
    const benda = () => {
      mode(2); G.uniform1f('uMasuk', 0)
      gbr('kabin', badan); if (s.tembusRoda < .5) gbr('ceruk', badan); gbr('rel', badan); gbr('sirip', belakang); if (s.koper > 0) gbr('koper', m4.rantai(badan, m4.geser(-1.68, 0, .645), m4.skala(s.koper, s.koper, s.koper), m4.geser(1.68, 0, -.645))); if (s.kap > 0) gbr('mesin', badan); if (s.tembus < .6) {
        const pj = .06 + 1.42 * (1 - Math.max(s.tirai, s.sunroof * .48)), dasar = m4.kali(badan, m4.geser(-1.29, 0, 0)); G.uniform3f('uUkur', pj, 1, 1); gbr('tirai', dasar); G.uniform3f('uUkur', 1, 1, 1); gbr('tiraib', m4.kali(dasar, m4.geser(pj, 0, 0))) } gbr('setir', setir)
      for (const i of [0, 1]) { gbr('jok', jok(i)); gbr('sandar', sandar(i)); gbr('visor', m4.rantai(badan, m4.geser(.33, i ? .38 : -.38, 1.512), m4.putar(-s.visor * 1.75, 0, 1, 0))) }
      G.uniform3f('uUkur', 1, 1, 1 + .75 * s.legrest); gbr('legrest', m4.rantai(jok(1), m4.geser(.25, 0, .485), m4.putar(-s.legrest * 1.22, 0, 1, 0))); G.uniform3f('uUkur', 1, 1, 1)
      gbr('ambpintu', mp[0]); gbr('ambpintu', m4.kali(mp[1], KN))
      if (s.tembus > .01 || s.suara > .01) for (const p of SPEAKER) { const z = nor(p.slice(4, 7)), x = nor(sil([.01, .02, 1], z)), y = sil(z, x), r = p[3]; gbr('speaker', m4.kali(tempat(p[7]), new Float32Array([...kali(x, r), 0, ...kali(y, r), 0, ...kali(z, r), 0, p[0], p[1], p[2], 1]))) }
      gbr('sandar2l', m4.rantai(badan, m4.geser(-1.05, 0, .66), m4.putar(s.lipat2[0] * 1.72, 0, 1, 0))); gbr('sandar2r', m4.rantai(badan, m4.geser(-1.05, 0, .66), m4.putar(s.lipat2[1] * 1.72, 0, 1, 0)))
      const kn = m4.skala(1, -1, 1), lp = m4.rantai(m4.geser(.70, .885, 0), m4.putar(s.lipat * 1.15, 0, 0, 1), m4.geser(-.70, -.885, 0)); gbr('spion', m4.kali(mp[0], lp)); gbr('spion', m4.rantai(mp[1], kn, lp));
      if (s.gagang > 0) { const g = m4.geser(0, .034 * s.gagang, 0); gbr('gagangd', m4.kali(mp[0], g)); gbr('gagangd', m4.rantai(mp[1], kn, g)); gbr('gagangb', m4.kali(mp[2], g)); gbr('gagangb', m4.rantai(mp[3], kn, g)) } gbr('lisd', mp[0]); gbr('lisd', m4.kali(mp[1], kn)); gbr('lisb', mp[2]); gbr('lisb', m4.kali(mp[3], kn))
      const roda = [[1.378, .815], [1.378, -.815], [-1.372, .81], [-1.372, -.81]]
      roda.forEach(([x, y], i) => { const pr = s.putaran + (i < 2 ? s.putaranSlip[i] : 0), r = y > 0 ? pr : -pr; gbr('roda', m4.rantai(m4.geser(x, y, .350 + s.ayun[i]), m4.putar((x > 0 ? s.belok : 0) + (y > 0 ? 0 : Math.PI), 0, 0, 1), m4.putar(r, 0, 1, 0))) })
      // suspensi: peredam, pegas, dan lengan bawah; ujung bawah ikut roda, ujung atas ikut bodi
      if (s.tembusRoda > .01) roda.forEach(([x, y], i) => { const t = Math.sign(y), a = [x, t * .60, .40 + s.ayun[i]], b = titik(badan, x, t * .56, .90), p = .66 * (b[2] - a[2])
        rentang(a, b, 'batang'); rentang([x, t * .68, .27 + s.ayun[i]], titik(badan, x - .10, t * .28, .27), 'batang'); rentang([x, t * .68, .27 + s.ayun[i]], titik(badan, x + .14, t * .28, .27), 'batang')
        G.uniform3f('uUkur', 1, 1, p / .30); gbr('pegas', m4.geser(x, t * .575, b[2] - p)); G.uniform3f('uUkur', 1, 1, 1) })
      // wiper: dua bilah menyusuri lengkung kaca depan
      for (const [x, y, l, a0, a1] of WIPER) { const a = a0 + (a1 - a0) * s.sapu, q = (r, n) => titik(badan, ...kacaDepan(x - .85 * r * Math.sin(a), y + r * Math.cos(a), n))
        rentang(q(0, .025), q(l * .55, .045), 'bilah'); for (let i = 0; i < 4; i++) rentang(q(l * (.14 + .215 * i), .012), q(l * (.14 + .215 * (i + 1)), .012), 'bilah') }
      if (s.lubang < 50) for (const [d, y] of LUBANG) if (Math.abs(s.lubang + d) < 7) gbr('lubang', m4.geser(s.lubang + d, y, 0))
      if (Math.abs(s.polisi) < 7) gbr('polisi', m4.geser(s.polisi, 0, 0))
      if (s.tutup > 0) { gbr('port', m4.kali(badan, m4.geser(1.145, -.845, .868)))
        G.uniform3fv('uCat', s.v2l > 0 ? [.07, .28, .55] : [.70, .72, .74]); if (s.ccs2 > 0) gbr('ccs2', m4.kali(badan, m4.geser(1.145, -.845 - (1 - s.ccs2) * .45, .868))); if (s.v2l > 0) gbr('v2l', m4.kali(badan, m4.geser(1.145, -.845 - (1 - s.v2l) * .45, .868))) }
      s.orang.forEach((o, i) => { if (o < .01) return
        const [x, y, z] = KURSI[i], dasar = m4.kali(i < 2 ? jok(i) : m4.kali(badan, m4.geser(x, y, z)), m4.skala(o, o, o)), m = m4.rantai(dasar, m4.geser(-.10, 0, .70), m4.putar(i < 2 ? -s.jokSandar[i] * .95 : 0, 0, 1, 0), m4.geser(.10, 0, -.70), m4.putar(-s.guling * .8 + (i ? 0 : s.setir * .03), 1, 0, 0)); G.uniform3fv('uCat', BAJU[i])
        gbr('orang', m); gbr('paha', dasar); gbr('betis', m4.rantai(dasar, m4.geser(.33, 0, .73), m4.putar(i == 1 ? -s.legrest * .78 : 0, 0, 1, 0))); gbr('kepala', m4.rantai(m, m4.geser(-.205, 0, 1.17), m4.putar(i ? 0 : s.toleh, 0, 0, 1)))
        if (i) gbr('lengan', m); else if (o > .99) for (const sisi of [1, -1]) {
          const a = .28, pegang = titik(setir, -.02, sisi * .180 * Math.cos(a), .165 * Math.sin(a)), r = s.tanganRaih * sisi > 0 ? s.raih : 0
          lengan(titik(m, -.205, sisi * .20, 1.125), r ? campur(pegang, titik(s.raihPintu ? mp[s.raihPintu - 1] : badan, ...s.titikRaih), r) : pegang, [-.1, sisi * .55, -1]) }
        if (s.sabuk[i] > .01) { G.uniform3fv('uCat', [.06, .62, .34]); gbr('sabuk', m4.kali(m, m4.skala(1, y < 0 ? -1 : 1, 1))) } })
      G.uniform3fv('uCat', s.cat); mode(0)
      const kulit = luar => { for (const [b, m, sisi] of bagian) { G.uniform1i('uBagian', b)
        const lapis = luar || b == 6 ? [0] : b == 7 || b == 8 ? [0, .008] : !kecil && nilai.uCermin.a[0] == 0 && bagian.length > 1 ? [0, .008, .018, .030, .045] : [0, .03]
        for (const l of lapis) { G.uniform1f('uMasuk', l); kulitDua(m, sisi) } } G.uniform1f('uMasuk', 0) }
      if (!ada) kulit(false); else {                                            // tembus pandang: hanya lapisan terdepan yang terlihat
        gl.colorMask(false, false, false, false); kulit(true); gl.colorMask(true, true, true, true); gl.depthFunc(gl.LEQUAL); gl.enable(gl.BLEND); kulit(true); gl.disable(gl.BLEND); gl.depthFunc(gl.LESS) }
    }
    const kaca = () => { mode(1); for (const [b, m, sisi] of bagian) if (b < 7) { G.uniform1i('uBagian', b); kulitDua(m, sisi) } }

    gl.enable(gl.DEPTH_TEST); gl.disable(gl.BLEND); gl.depthMask(true); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
    if (kecil) G.uniform1f('uCermin', 0); else { G.uniform1f('uCermin', 1); benda(); gl.enable(gl.BLEND); gl.depthMask(false); kaca(); gl.depthMask(true); gl.clear(gl.DEPTH_BUFFER_BIT); G.uniform1f('uCermin', 0) }
    gl.enable(gl.BLEND); gl.depthMask(false); mode(3); gl.bindVertexArray(kosong); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
    gl.depthMask(true); gl.disable(gl.BLEND); benda()
    gl.enable(gl.BLEND); gl.depthMask(false); kaca()
    // pendar lampu: arah (ax, ay) menentukan dari sisi mana cahayanya terlihat
    mode(4); G.uniform1f('uMasuk', 0); gl.bindVertexArray(kosong)
    const pendar = (x, y, z, r, c, k, ax, ay) => { if (k <= .01) return; const q = titik(badan, x, y, z), h = nor(kurang(e, q)), a = ax || ay ? Math.max(0, h[0] * ax + h[1] * ay) : 1; if (a < .02) return
      G.uniform4f('uTitik', q[0] + h[0] * .12, q[1] + h[1] * .12, q[2] + h[2] * .12, r); G.uniform3f('uCat', c[0] * k * a, c[1] * k * a, c[2] * k * a); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4) }
    const cincin = (q, r, c, k) => { const h = nor(kurang(e, q)); G.uniform4f('uTitik', q[0] + h[0] * .05, q[1] + h[1] * .05, q[2] + h[2] * .05, r); G.uniform3f('uCat', c[0] * k, c[1] * k, c[2] * k); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4) }
    const MERAH = [1, .05, .05], ORANYE = [1, .45, .03], PUTIH = [1, .97, .9], BIRU = [.8, .9, 1]
    for (const y of [1, -1]) { const sn = y > 0 ? s.seinKiri : s.seinKanan
      pendar(1.994, y * .844, .86, .30, PUTIH, s.dekat * .6, .9, y * .4); pendar(2.04, y * .809, .858, .48, BIRU, s.jauh * .95, .95, y * .3); pendar(2.02, y * .74, .89, .30, BIRU, s.drl * .2 * (1 - sn), .9, y * .4)
      pendar(-2.02, y * .84, 1.03, .34, MERAH, s.rem * .55 * (s.bagasi ? .3 : 1), -.9, y * .4); pendar(-2.143, y * .70, 1.04, .30, BIRU, s.mundur * .6 * (s.bagasi ? .2 : 1), -1, 0); pendar(-2.236, y * .68, .675, .32, MERAH, s.kabut * .6, -1, 0)
      pendar(2.05, y * .78, .50, .36, ORANYE, sn * .55 * s.alir, .8, y * .5); pendar(2.05, y * .78, .50, .30, BIRU, s.drl * .16 * (1 - sn), .9, y * .4); pendar(1.95, y * .84, .91, .28, ORANYE, sn * .6, .8, y * .5); pendar(-1.97, y * .87, 1.05, .28, ORANYE, sn * .6, -.8, y * .5); if (!s.pintu[y > 0 ? 0 : 1] && s.lipat < .1) pendar(.70, y * 1.09, 1.165, .14, ORANYE, sn * .6, .5, y * .7) }
    // aliran udara di depan grille: masuk ke radiator saat kisi terbuka, dibelokkan ke atas kap saat tertutup
    if (s.angin > .01) for (let j = -3; j <= 3; j++) for (let i = 0; i < 7; i++) { const d = (s.denyut + i / 7 + Math.abs(j) * .13) % 1, y = j * .13, t = Math.min(1, d / .55), n = Math.max(0, (d - .55) / .45)
      const a = [3.15 - .95 * t, y, .40], b = [2.20 - .10 * n, y, .385], c = [2.36 - .9 * n * n, y * (1 + n), .40 + .80 * Math.sqrt(n)]; pendar(...(n > 0 ? campur(c, b, s.kisi) : a), .035 + .02 * (1 - n), [.35, .75, 1], .7 * s.angin * Math.sin(Math.PI * Math.min(1, d * 1.02)) * (1 - n * s.kisi), 0, 0) }
    // air dari dua nosel menuju kaca depan
    if (s.semprot > .01) for (const y of [-.34, .30]) for (let j = 0; j < 3; j++) for (let i = 0; i < 6; i++) { const d = (s.denyut * 2.5 + i / 6) % 1, a = kacaDepan(1.20, y, .01), b = kacaDepan(.74 - .05 * j, y + (j - 1) * .17, .01)
      pendar(a[0] + (b[0] - a[0]) * d, a[1] + (b[1] - a[1]) * d, a[2] + (b[2] - a[2]) * d + .16 * d * (1 - d) * 2, .045 + .07 * d, [.55, .78, 1], .75 * s.semprot * (1 - d * .5), 0, 0) }
    if (s.ccs2 == 1 || s.v2l == 1) { const c = s.ccs2 == 1 ? [.1, 1, .45] : [.15, .6, 1], J = s.ccs2 == 1 ? [[1.145, -1.09, .81], [1.165, -1.225, .45], [1.205, -1.305, .17], [1.395, -1.545, .11]] : [[1.145, -1.085, .858], [1.145, -1.175, .668], [1.175, -1.245, .318], [1.165, -1.395, .113]]
      for (let i = 0; i < 3; i++) { let d = (s.denyut + i / 3) % 1; if (s.ccs2 == 1) d = 1 - d; const q = d * 3, n = Math.min(2, Math.floor(q)); pendar(...campur(J[n], J[n + 1], q - n), .11, c, .8 * Math.sin(Math.PI * d) ** .5, 0, 0) } }
    if (s.tembus > .5) s.orang.forEach((o, i) => { if (o > .9 && s.sabuk[i] < .01) pendar(KURSI[i][0] + .03, KURSI[i][1], .98, .16, MERAH, (.35 + .25 * Math.sin(s.denyut * 6.283 * 2)) * s.tembus, 0, 0) })
    // gelombang suara keluar dari tiap speaker; lampu visor dan lampu bagasi
    if (s.suara * s.tembus > .01) { G.uniform1f('uMasuk', 1); gl.disable(gl.DEPTH_TEST); SPEAKER.forEach((p, i) => { const m = tempat(p[7]), q = titik(m, p[0], p[1], p[2]); for (let j = 0; j < 2; j++) { const d = (s.denyut * 2 + j / 2 + i * .13) % 1; cincin(q, p[3] * (1 + 2.2 * d) + .03 * d, [.30, .80, 1], 2.2 * s.suara * s.tembus * (1 - d)) } }); G.uniform1f('uMasuk', 0); gl.enable(gl.DEPTH_TEST) }
    for (const y of [.38, -.38]) pendar(.34, y + .05 * Math.sign(y), 1.40, .16, PUTIH, s.visor * .9 * Math.max(s.tembus, .25), 0, 0)
    pendar(-1.80, .57, .90, .30, PUTIH, Math.min(1, s.bagasi * 6) * .7, -.9, -.5)
    // semburan AC, asap, dan garis ukur: butir yang menutupi benda di belakangnya, terlihat menembus bodi
    const DINGIN = [.16, .55, 1], HANGAT = [1, .55, .22], HIJAU = [.25, 1, .62], KUNING = [1, .78, .22], sisi = e[1] > 0 ? 1 : -1
    const biji = (q, r, c, k) => { if (k <= .01) return; G.uniform4f('uTitik', q[0], q[1], q[2], r); G.uniform3f('uCat', c[0] * k, c[1] * k, c[2] * k); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4) }
    const alur = (a, b, n, c, kuat, naik) => { if (kuat > .01) for (let i = 0; i < n; i++) { const d = (s.denyut * 2 + i / n + a[1] * 1.7 + 2) % 1, q = campur(a, b, d); biji(titik(badan, q[0], q[1], q[2] + naik * 4 * d * (1 - d)), .016 + .030 * d, c, kuat * Math.sin(Math.PI * Math.min(1, d * 1.02))) } }
    G.uniform1f('uMasuk', 2); gl.disable(gl.DEPTH_TEST)
    for (const y of [-1, 1]) {
      for (const g of [.10, .60]) alur([.66, y * g, .95], [.0, y * (.40 + (g - .35) * .3), 1.12], 9, DINGIN, .8 * s.udara[0], .03)
      for (const g of [-.09, .09]) alur([.64, y * .40 + g, .66], [.40, y * .40 + g, .24], 7, DINGIN, .8 * s.udara[1], .04)
      alur([-.18, y * .07, .58], [-.74, y * .36, .98], 10, DINGIN, .8 * s.udara[2], .03)
      for (const g of [.12, .34, .56]) alur(kacaDepan(1.0, y * g, -.05), kacaDepan(.40, y * g * .88, -.05), 9, DINGIN, .8 * s.udara[3], 0)
    }
    // jok: udara keluar dari dudukan dan sandaran (ventilasi), titik pijat di sandaran menekan bergantian
    for (const i of [0, 1]) { const g = jok(i), h = sandar(i)
      if (s.ventilasi[i] > .01) for (const y of [-.14, 0, .14]) for (let j = 0; j < 3; j++) for (const l of [0, .5]) { const d = (s.denyut * 1.5 + l + j * .31 + (y + .14) * 2.1) % 1, k = .85 * s.ventilasi[i] * Math.sin(Math.PI * d), r = .014 + .018 * d, z = .10 + j * .18, x = -.055 - (z - .26) * .26
        biji(titik(g, -.08 + j * .13, y, .61 + .22 * d), r, DINGIN, k); biji(titik(h, x + .20 * d, y, z + .05 * d), r, DINGIN, k) }
      if (s.pijat[i] > .01) { G.uniform1f('uMasuk', 1); for (let j = 0; j < 4; j++) for (const y of [-.09, .09]) { const z = .04 + j * .145, t = (s.denyut * 2 + 1 - j * .22) % 1, k = Math.max(0, 1 - t * 1.4); cincin(titik(h, -.05 - (z - .26) * .26, y, z), .05 + .07 * t, HANGAT, 2.4 * s.pijat[i] * k) } G.uniform1f('uMasuk', 2) }
    }
    // tidak ikut badan mobil: asap ban slip, garis ukur jarak ke tanah, dan garis mendatar pembanding tanjakan
    for (const i of [0, 1]) if (s.slip[i] > .01) { const y = i ? -.815 : .815
      G.uniform1f('uMasuk', 1); biji([1.378, y * 1.22, .35], .50 + .03 * Math.sin(s.denyut * 25), ORANYE, 1.3 * s.slip[i]); G.uniform1f('uMasuk', 2); gl.enable(gl.DEPTH_TEST)
      for (let j = 0; j < 14; j++) { const d = (s.denyut * 2 + j / 14) % 1, g = Math.sin(j * 7.3); biji([1.12 - 1.10 * d, y * 1.15 + g * (.05 + .20 * d), .07 + .40 * d * d + .06 * Math.abs(g)], .10 + .24 * d, [.62, .65, .70], .42 * s.slip[i] * (1 - d)) }
      gl.disable(gl.DEPTH_TEST) }
    if (s.ukur > .01) { const z = .172 + s.naik; for (let j = 0; j <= 8; j++) biji([0, sisi * 1.06, z * j / 8], .014, HIJAU, s.ukur); for (let j = -12; j <= 12; j++) for (const h of [.004, z]) biji([j * .03, sisi * 1.06, h], .014, HIJAU, s.ukur) }
    if (Math.abs(s.tanjak) > .02) { const a = Math.sign(s.tanjak), r = balik([a, 0, 0]), k = Math.min(1, Math.abs(s.tanjak) * 20); for (let j = 0; j < 48; j++) biji([-a * 2.35 + r[0] * j * .1, sisi * 1.05 + r[1] * j * .1, r[2] * j * .1 + .01], .020, KUNING, k) }
    G.uniform1f('uMasuk', 0); gl.enable(gl.DEPTH_TEST)
    gl.depthMask(true); gl.disable(gl.BLEND)
  }
  return gambar
}
