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

export const keadaan = () => ({ pintu: [0, 0, 0, 0], bagasi: 0, sunroof: 0, drl: 0, utama: 0, rem: 0, belakang: 0, seinKiri: 0, seinKanan: 0, putaran: 0, belok: 0, jalan: 0, geser: 0, angguk: 0, malam: 0, cat: [.60, .62, .64], yaw: 38, pitch: 14, jarak: 1 })

export async function buat(gl, ambil) {
  const [buf, vs, fs] = await Promise.all([ambil('ex5.bin'), ambil('mobil.vert'), ambil('mobil.frag')])
  const teks = b => new TextDecoder().decode(b), pr = gl.createProgram()
  for (const [t, s] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) { const h = gl.createShader(t); gl.shaderSource(h, teks(s)); gl.compileShader(h); if (!gl.getShaderParameter(h, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(h)); gl.attachShader(pr, h) }
  gl.linkProgram(pr); if (!gl.getProgramParameter(pr, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(pr)); gl.useProgram(pr)
  const u = n => gl.getUniformLocation(pr, n), U = {}; for (const n of ['uVP', 'uModel', 'uMode', 'uMasuk', 'uCermin', 'uTitik', 'uKanan', 'uAtas', 'uBagian', 'uBuka', 'uJalan', 'uGeser', 'uMalam', 'uLampu', 'uSein', 'uCat', 'uMata', 'uCahaya']) U[n] = u(n)
  const d = new DataView(buf); let p = 4; const u32 = () => (p += 4, d.getUint32(p - 4, true)), nama = () => { let s = teks(new Uint8Array(buf, p, 8)).replace(/\0+$/, ''); p += 8; return s }
  const jala = {}
  for (let n = u32(); n--;) { const k = nama(), nv = u32(), ni = u32(), va = gl.createVertexArray(); gl.bindVertexArray(va)
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(buf, p, nv * 12), gl.STATIC_DRAW); p += nv * 12
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint8Array(buf, p, ni * 2), gl.STATIC_DRAW); p += ni * 2; p = (p + 3) & ~3
    gl.vertexAttribPointer(0, 3, gl.SHORT, false, 12, 0); gl.vertexAttribPointer(1, 1, gl.SHORT, false, 12, 6); gl.vertexAttribPointer(2, 3, gl.BYTE, true, 12, 8); for (let i = 0; i < 3; i++) gl.enableVertexAttribArray(i); jala[k] = [va, ni] }
  for (let n = u32(), i = 0; i < n; i++) { const k = nama(), w = u32(), h = u32(); gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(buf, p, w * h * 4)); p += w * h * 4
    for (const [a, b] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, a, b)
    gl.uniform1i(u('u' + k[0].toUpperCase() + k.slice(1)), i) }
  const kosong = gl.createVertexArray(), I = m4.satu()
  const gbr = (k, m) => { gl.uniformMatrix4fv(U.uModel, false, m); gl.bindVertexArray(jala[k][0]); gl.drawElements(gl.TRIANGLES, jala[k][1], gl.UNSIGNED_SHORT, 0) }

  return function gambar(s, W, H) {
    gl.viewport(0, 0, W, H); gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT)
    const as = W / H, ya = s.yaw * Math.PI / 180, pi = s.pitch * Math.PI / 180, fov = 26 * Math.PI / 180
    // jarak supaya lebar mobil pas pada layar tegak maupun mendatar
    const lebar = .92 * (Math.abs(Math.sin(ya)) * 2.45 + Math.abs(Math.cos(ya)) * 1.1) + .25, jr = Math.max(lebar / as, 1.18) / Math.tan(fov / 2) * s.jarak + 1.2
    const t = [0, 0, .62], e = [t[0] + jr * Math.cos(pi) * Math.cos(ya), t[1] + jr * Math.cos(pi) * Math.sin(ya), t[2] + jr * Math.sin(pi)]
    const k = m4.lihat(e, t); gl.uniformMatrix4fv(U.uVP, false, m4.kali(m4.proyeksi(fov, as, 1, 60), k.v))
    gl.uniform3fv(U.uMata, e); gl.uniform3fv(U.uCahaya, nor([.35, e[1] > 0 ? .45 : -.45, .85])); gl.uniform3fv(U.uKanan, k.s); gl.uniform3fv(U.uAtas, k.u)
    gl.uniform1f(U.uJalan, s.jalan); gl.uniform1f(U.uGeser, s.geser); gl.uniform1f(U.uMalam, s.malam);
    gl.uniform4f(U.uLampu, s.drl, s.utama, s.rem, s.belakang); gl.uniform2f(U.uSein, s.seinKiri, s.seinKanan); gl.uniform3fv(U.uCat, s.cat)
    gl.uniform1fv(U.uBuka, [0, ...s.pintu, s.bagasi, s.sunroof])

    // badan mengangguk saat melambat atau dipercepat
    const badan = m4.rantai(m4.geser(0, 0, .35), m4.putar(s.angguk, 0, 1, 0), m4.geser(0, 0, -.35))
    const engsel = (x, y, a) => m4.rantai(badan, m4.geser(x, y, 0), m4.putar(a, 0, 0, 1), m4.geser(-x, -y, 0))
    const mp = [engsel(.95, .90, -s.pintu[0] * 1.1), engsel(.95, -.90, s.pintu[1] * 1.1), engsel(-.085, .92, -s.pintu[2] * 1.15), engsel(-.085, -.92, s.pintu[3] * 1.15)]
    const bagian = [[0, badan]]
    s.pintu.forEach((b, i) => { if (b > 0) bagian.push([i + 1, mp[i]]) })
    if (s.bagasi > 0) bagian.push([5, m4.rantai(badan, m4.geser(-1.80, 0, 1.505), m4.putar(s.bagasi * 1.35, 0, 1, 0), m4.geser(1.80, 0, -1.505))])
    if (s.sunroof > 0) { const b = s.sunroof, n = Math.min(1, b * 4); bagian.push([6, m4.rantai(badan, m4.geser(-.60 * Math.max(0, (b - .15) / .85), 0, .030 * n), m4.geser(-.05, 0, 1.6), m4.putar(.010 * n, 0, 1, 0), m4.geser(.05, 0, -1.6))]) }

    const benda = () => {
      gl.uniform1i(U.uMode, 2); gl.uniform1f(U.uMasuk, 0)
      gbr('kabin', badan); gbr('ceruk', badan); gbr('rel', badan)
      gbr('spion', mp[0]); gbr('spion', m4.kali(mp[1], m4.skala(1, -1, 1)))
      for (const [x, y] of [[1.378, .815], [1.378, -.815], [-1.372, .81], [-1.372, -.81]]) {
        const st = x > 0 ? s.belok : 0
        gbr('roda', m4.rantai(m4.geser(x, y, .364), m4.putar(st, 0, 0, 1), m4.putar(s.putaran, 0, 1, 0), m4.skala(1, Math.sign(y), 1)))
      }
      gl.uniform1i(U.uMode, 0)
      for (const [b, m] of bagian) { gl.uniform1i(U.uBagian, b)
        const lapis = b == 6 ? [0] : (b > 0 || bagian.length > 1) ? [0, .008, .018, .030, .045] : [0, .03]
        for (const l of lapis) { gl.uniform1f(U.uMasuk, l); gbr('kulit', m) } }
      gl.uniform1f(U.uMasuk, 0)
    }
    const kaca = () => { gl.uniform1i(U.uMode, 1); for (const [b, m] of bagian) { gl.uniform1i(U.uBagian, b); gbr('kulit', m) } }

    gl.enable(gl.DEPTH_TEST); gl.disable(gl.BLEND); gl.depthMask(true); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
    gl.uniform1f(U.uCermin, 1); benda(); gl.enable(gl.BLEND); gl.depthMask(false); kaca(); gl.depthMask(true); gl.clear(gl.DEPTH_BUFFER_BIT); gl.uniform1f(U.uCermin, 0)
    gl.enable(gl.BLEND); gl.depthMask(false); gl.uniform1i(U.uMode, 3); gl.bindVertexArray(kosong); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
    gl.depthMask(true); gl.disable(gl.BLEND); benda()
    gl.enable(gl.BLEND); gl.depthMask(false); kaca()
    // pendar lampu
    gl.uniform1i(U.uMode, 4); gl.bindVertexArray(kosong)
    const pendar = (x, y, z, r, c, k) => { if (k <= .01) return; const q = [badan[0] * x + badan[8] * z + badan[12], y, badan[2] * x + badan[10] * z + badan[14]]; const h = nor([e[0] - q[0], e[1] - q[1], e[2] - q[2]]); const a = Math.max(0, h[0] * Math.sign(x)) ; if (a < .02) return
      gl.uniform4f(U.uTitik, q[0] + h[0] * .12, q[1] + h[1] * .12, q[2] + h[2] * .12, r); gl.uniform3f(U.uCat, c[0] * k * a, c[1] * k * a, c[2] * k * a); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4) }
    for (const y of [.74, -.74]) { pendar(2.15, y, .81, .34, [1, .96, .88], s.utama * .6); pendar(2.13, y, .84, .30, [.8, .9, 1], s.drl * .25)
      pendar(-2.20, y, .99, .36, [1, .05, .05], s.rem * .55 * (s.bagasi ? .3 : 1)); pendar(2.08, y * 1.1, .84, .30, [1, .45, .03], (y > 0 ? s.seinKiri : s.seinKanan) * .7); pendar(-2.16, y * 1.1, .99, .30, [1, .45, .03], (y > 0 ? s.seinKiri : s.seinKanan) * .7) }
    gl.depthMask(true); gl.disable(gl.BLEND)
  }
}
