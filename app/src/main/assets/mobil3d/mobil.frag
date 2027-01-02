#version 300 es
precision highp float;
precision highp int;
in vec3 vObj, vN, vNo, vW;
in vec2 vUV;
flat in float vBahan;
// MODE: lihat mobil.vert. Satu program tiap jenis, supaya tiap benda hanya menjalankan hitungan yang dipakainya
uniform int uBagian;                  // 0 bodi, 1 pintu depan, 2 pintu belakang, 5 bagasi, 6 panel sunroof, 7 tutup soket daya, 8 kap mesin
uniform float uBuka[9];               // indeks sama dengan uBagian, untuk sisi yang sedang digambar; >0 = digambar terpisah
uniform float uMasuk, uCermin, uJalan, uGeser, uMalam;
uniform float uKisi;                  // kisi udara depan: 0 tertutup, 1 terbuka
uniform float uTirai;                 // tirai atap: 0 tertutup, 1 terbuka
uniform float uTembus;                // 0 bodi biasa, 1 tembus pandang
uniform vec4 uLampu;                  // x DRL, y lampu dekat, z rem, w lampu belakang
uniform vec4 uLampu2;                 // x lampu jauh, y mundur, z kabut belakang, w lampu kabin
uniform vec4 uLampu3;                 // x lampu sun visor, y lampu bagasi, z tombol hazard, w speaker berbunyi
uniform float uAlir;                  // sein berurutan di DRL bawah: 0..1 sejauh mana lampunya sudah menyala
uniform float uDefog;                 // kawat pemanas kaca belakang
uniform float uLaju;                  // km/jam untuk layar spedometer, negatif = tidak diketahui
uniform sampler2D uLayar;             // gambar mobil untuk kedua layar dasbor
uniform vec3 uAmbien;                 // warna cahaya suasana kabin
uniform vec2 uSein;                   // kiri, kanan
uniform vec2 uJendela;                // kaca turun di sisi yang sedang digambar: depan, belakang
uniform float uKanan1;                // 1 = sisi kanan (hanya untuk garis tutup soket daya)
uniform float uSeinSisi;              // sein di sisi yang sedang digambar
uniform float uTembusRoda;            // spatbor tembus pandang supaya suspensi terlihat
uniform vec3 uCat, uMata, uCahaya;
uniform mat4 uModel;
uniform sampler2D uSisi1, uSisi2, uSisi3, uDepan1, uDepan2, uDepan3, uBlkg1, uBlkg2, uBlkg3, uAtas1, uAtas2;
uniform sampler2D uNsisi, uNdepan, uNblkg;
out vec4 keluar;

float ambil(float v) { return (v - .5) * .2; }
vec4 ambil(vec4 v) { return (v - .5) * .2; }
// 1 di dalam bentuk, tepi sehalus satu titik layar
float isi(float d) { float w = clamp(fwidth(d), 6e-4, .012); return clamp(d / w + .5, 0., 1.); }

// Ruang studio tiruan untuk pantulan di cat dan kaca
vec3 studio(vec3 r, float kasar) {
  float s = mix(.06, .5, kasar);
  float atas = smoothstep(-.15, 1., r.z);
  vec3 c = mix(vec3(.10, .115, .14), vec3(.42, .47, .55), atas);
  c = mix(c, vec3(.035, .04, .05), smoothstep(.06 + s * .4, -.12 - s * .4, r.z));
  // dua lampu kotak panjang di atas, satu di tiap sisi
  float a = abs(r.y) - .42;
  c += vec3(1.25, 1.22, 1.18) * smoothstep(.16 + s, .02, abs(a)) * smoothstep(.30 - s * .4, .62 + s * .3, r.z) * (1. - kasar * .55);
  c += vec3(.55, .62, .75) * smoothstep(.10 + s, .0, abs(r.z - .20)) * smoothstep(.2, .9, abs(r.y)) * (1. - kasar * .6) * .55;
  return c * mix(1., .42, uMalam);
}
vec3 terang(vec3 alb, vec3 n, vec3 v, float kasar, float logam) {
  float ndl = max(dot(n, uCahaya), 0.);
  vec3 amb = mix(vec3(.045, .05, .062), vec3(.47, .50, .54), smoothstep(-.35, .85, n.z));
  float malam = mix(1., .42, uMalam);
  vec3 dif = alb * (amb + vec3(.95, .92, .88) * ndl) * malam * (1. - logam * .7);
  vec3 f0 = mix(vec3(.04), alb, logam);
  vec3 F = f0 + (1. - f0) * pow(1. - max(dot(n, v), 0.), 5.) * (1. - kasar * .7);
  return dif + studio(reflect(-v, n), kasar) * F;
}
void tulisP(vec3 c, float a, vec3 pijar) {          // pijar = cahaya lampu, tetap terang walau bodi tembus pandang
  if (uCermin > .5) a *= exp(-vW.z * 1.5) * .9;            // pantulan memudar makin tinggi
  c = c * (1. + c * .12) / (1. + c * .55) * 1.28;
  c = pow(max(c, 0.), vec3(1. / 2.2));
  pijar = pijar * (1. + pijar * .12) / (1. + pijar * .55) * 1.28;
  vec3 p = a > .999 ? vec3(0.) : pow(max(pijar, 0.), vec3(1. / 2.2)) * (1. - a) * (uCermin > .5 ? .3 : 1.);
  keluar = vec4(c * a + p, clamp(a + max(p.r, max(p.g, p.b)) * .6, 0., 1.));
}
void tulis(vec3 c, float a) { tulisP(c, a, vec3(0.)); }

// angka tujuh ruas di kotak 0..1
float angka(vec2 p, int n) {
  if (p.x < 0. || p.x > 1. || p.y < 0. || p.y > 1. || n < 0) return 0.;
  // Ruas tiap angka dipadatkan 7 bit per angka. Jangan pakai larik dengan nomor yang dihitung (R[n]): di GPU tiruan, titik yang tidak
  // aktif memakai nomor sembarang, membaca di luar larik, dan menjatuhkan seluruh emulator
  int r = ((n < 4 ? 230118007 : n < 8 ? 79623598 : 14335) >> ((n & 3) * 7)) & 127; float t = .0;
  vec2 q = abs(p - vec2(.5, 1.)); if ((r & 1) != 0) t = max(t, step(q.y, .16) * step(q.x, .5));
  q = abs(p - vec2(.5, .5)); if ((r & 8) != 0) t = max(t, step(q.y, .08) * step(q.x, .5));
  q = abs(p - vec2(.5, 0.)); if ((r & 64) != 0) t = max(t, step(q.y, .16) * step(q.x, .5));
  if ((r & 2) != 0) t = max(t, step(p.x, .2) * step(.5, p.y));
  if ((r & 4) != 0) t = max(t, step(.8, p.x) * step(.5, p.y));
  if ((r & 16) != 0) t = max(t, step(p.x, .2) * step(p.y, .5));
  if ((r & 32) != 0) t = max(t, step(.8, p.x) * step(p.y, .5));
  return t;
}
// layar tengah (kiri gambar) dan layar spedometer (kanan gambar); isinya mobil ini juga, dengan keadaan yang sama
vec3 layar(vec3 p) {
  vec3 dasar = vec3(.15, .19, .29);
  if (p.y > -.2) {
    vec2 u = vec2(.5 - p.y / .345, (p.z - 1.115) / .222 + .5); if (u.x < 0. || u.x > 1. || u.y < 0. || u.y > 1.) return vec3(.01);
    vec3 c = texture(uLayar, vec2(clamp(u.x + .10, 0., 1.) * .625, .03 + u.y * .94)).rgb;
    if (u.x > .76 && u.y > .16) { float b = fract((u.y - .16) * 9.3); c = mix(c, vec3(.72, .78, .88), step(.80, u.x) * step(u.x, .80 + .05 * (3. + floor(mod((u.y - .16) * 9.3 * 2.3, 2.)) * .5)) * step(abs(b - .5), .11)); c = mix(c, vec3(.15, .55, .95), step(.985, u.x) * step(.88, u.y)); }
    if (u.y < .10) { float b = fract(u.x * 11.); c = mix(vec3(.05, .06, .09), vec3(.75, .80, .88), step(abs(b - .5), .13) * step(abs(u.y - .05), .018)); }
    return c;
  }
  vec2 u = vec2(.5 - (p.y + .40) / .285, (p.z - 1.085) / .092 + .5); if (u.x < 0. || u.x > 1. || u.y < 0. || u.y > 1.) return vec3(.01);
  vec3 c = u.x > .30 && u.x < .84 ? texture(uLayar, vec2(.63 + (u.x - .30) / .54 * .365, .01 + u.y * .98)).rgb : dasar;
  c = mix(c, dasar, smoothstep(.36, .30, u.x) + smoothstep(.78, .84, u.x));
  int v = int(uLaju + .5); float t = 0.; vec2 q = vec2((u.x - .06) / .055, (u.y - .42) / .30);
  if (uLaju < 0.) t = step(abs(q.y - .5), .08) * step(abs(fract(q.x / 1.3) - .5), .3) * step(0., q.x) * step(q.x, 2.6);
  else { if (v > 99) t = angka(q, v / 100); if (v > 9) t = max(t, angka(q - vec2(1.35, 0.), v / 10 % 10)); t = max(t, angka(q - vec2(2.7, 0.), v % 10)); }
  c = mix(c, vec3(.95, .97, 1.), t);
  c = mix(c, vec3(.55, .62, .75), step(abs(u.y - .30), .012) * step(.06, u.x) * step(u.x, .27));
  // panah sein hijau di atas
  float ki = (u.x - .355) * 3.1, ka = (.785 - u.x) * 3.1, ty = abs(u.y - .87);
  c = mix(c, vec3(.05, .95, .30), max(uSein.x * step(0., ki) * step(ki, .09) * step(ty, ki), uSein.y * step(0., ka) * step(ka, .09) * step(ty, ka)));
  return c;
}

void lantai() {
  vec2 p = vUV; float r = length(p * vec2(.82, 1.));
  float pudar = smoothstep(5.2, 1.6, r); pudar = max(pudar, smoothstep(9., 5., r) * smoothstep(1., 3., p.x) * smoothstep(1.6, .3, abs(p.y)) * uLampu2.x * .8);
  vec2 q = abs(p) - vec2(2.02, .66);
  float bayang = smoothstep(.55, -.55, length(max(q, 0.)) + min(max(q.x, q.y), 0.));
  float gelap = mix(.62, .90, bayang);
  vec3 c = vec3(.018, .022, .03) * (1. - bayang * .7) * (1. - uMalam * .4);
  // garis jalan, hanya saat melaju
  float lajur = 0.;
  if (uJalan > .01) {
    float px = p.x + uGeser, w = fwidth(p.y) + .004;
    float putus = smoothstep(.02, .06, abs(fract(px / 3.) - .5) - .14);
    lajur = smoothstep(.055 + w, .055, abs(abs(p.y) - 1.75)) * putus * uJalan;
    c += vec3(.5, .55, .62) * lajur;
  }
  // cahaya lampu utama di jalan, dan merah di belakang
  float dx = p.x - 2.2;
  float kerucut = smoothstep(.0, .5, dx) * exp(-dx * .42) * (exp(-pow((abs(p.y) - .55 - dx * .07) / (.34 + dx * .20), 2.)));
  c += vec3(1., .95, .84) * kerucut * .55 * uLampu.y;
  float sorot = smoothstep(.2, 1.6, dx) * exp(-dx * .13) * exp(-pow(p.y / (.55 + dx * .10), 2.));
  c += vec3(.92, .96, 1.) * sorot * .95 * uLampu2.x;
  float bx = -p.x - 2.25;
  float merah = smoothstep(-.1, .2, bx) * exp(-bx * 1.5) * exp(-p.y * p.y * .8);
  c += vec3(1., .05, .03) * merah * (.10 * uLampu.w + .32 * uLampu.z + .30 * uLampu2.z);
  c += vec3(.95, .97, 1.) * smoothstep(-.1, .3, bx) * exp(-bx * .9) * exp(-pow(abs(p.y) - .6, 2.) * 2.2) * .5 * uLampu2.y;
  c += vec3(1., .97, .9) * uLampu3.y * .25 * exp(-dot(p - vec2(-2.7, 0.), p - vec2(-2.7, 0.)) * 2.);
  for (int i = 0; i < 2; i++) {
    float sy = i == 0 ? 1. : -1.;
    c += vec3(1., .45, .04) * (i == 0 ? uSein.x : uSein.y) * .30 * (exp(-dot(p - vec2(2.35, sy * .9), p - vec2(2.35, sy * .9)) * 3.) + exp(-dot(p - vec2(-2.35, sy * .9), p - vec2(-2.35, sy * .9)) * 3.));
  }
  float a = clamp(pudar * gelap + max(c.r, c.b) * pudar * .8, 0., 1.);
  tulis(c * pudar / max(a, .2), a);
}

void main() {
#if MODE == 3
  lantai();
#elif MODE == 4
  if (uMasuk > 1.5) { float d = length(vUV), g = smoothstep(1., .25, d); keluar = vec4(uCat * g, g * max(uCat.r, max(uCat.g, uCat.b)) * .9); return; }   // butir udara dan asap: menutupi yang di belakangnya
  { float d = length(vUV); float g = uMasuk > .5 ? exp(-pow((d - .78) * 9., 2.)) : exp(-d * d * 7.) * .55 + exp(-d * d * 60.); keluar = vec4(uCat * g * smoothstep(1., .7, d), 0.); }
#else
  if (uCermin > .5 && vW.z < .005) discard;
  vec3 v = normalize(uMata - vW), n = normalize(vN);
#if MODE == 2
  {
    if (dot(n, v) < 0.) n = -n;
    int b = int(vBahan + .5);
    if (b == 5) { if (uCermin > .5) discard; keluar = vec4(layar(vObj), 1.); return; }
    vec3 alb = vec3(.03); float k = .6, m = 0.; vec3 pijar = vec3(0.);
    // if terpisah, bukan rantai else if: penyusun shader di sebagian perangkat kehabisan tumpukan pada rantai sepanjang ini
    if (b == 0) { alb = uCat; k = .1; m = .12; }
    if (b == 2) { alb = vec3(.012); k = .9; }
    if (b == 3) { alb = vec3(.62, .64, .67); k = .28; m = .8; }
    if (b == 4) { alb = vec3(.34, .33, .32); k = .95; }
    if (b == 6) { alb = vec3(.035, .036, .04); k = .9; }
    if (b == 7) { alb = vec3(.085, .088, .095); k = .35; m = .6; }
    if (b == 8) { alb = vec3(.05); k = .0; m = .9; }
    if (b == 9) { alb = vec3(.88, .89, .90); k = .22; m = .25; }
    if (b == 10) { alb = vec3(.26, .26, .27); k = .5; m = .7; }
    if (b == 11) { float kn = uModel[1][1] > 0. ? uSein.x : uSein.y; alb = mix(vec3(.6), vec3(.9, .4, .05), kn); k = .15; pijar = vec3(1., .27, .01) * 3.4 * kn; }
    if (b == 12) { alb = vec3(.08); pijar = uAmbien * 3.; }
    if (b == 13) { alb = vec3(.55); pijar = vec3(1., .90, .72) * 4. * uLampu2.w; }
    if (b == 14) { alb = uCat; k = .95; }
    if (b == 15) { alb = vec3(.50, .32, .23); k = .7; }
    if (b == 16) { alb = vec3(.055, .065, .095); k = .95; }
    if (b == 17) { alb = uCat; k = .8; }
    if (b == 18) { alb = vec3(.035); k = .25; }
    if (b == 19) { alb = vec3(.02); k = .5; }
    if (b == 20) { alb = fract(vObj.y * 1.6 + vObj.x * .8) < .5 ? vec3(.75, .52, .03) : vec3(.03); k = .8; }
    if (b == 23) { alb = vec3(.30, .30, .31); k = .95; }
    if (b == 21) { alb = vec3(.004); k = 1.; }
    if (b == 24) { alb = vec3(.85, .24, .02); k = .5; }                    // kabel tegangan tinggi
    if (b == 25) { alb = vec3(.03, .16, .55); k = .4; }                    // tutup air wiper
    if (b == 26) { alb = vec3(.62, .60, .55); k = .5; }                    // tabung bening
    if (b == 27) { alb = vec3(.70, .04, .03); k = .4; }                    // kutub aki
    if (b == 28) { float q = length(vObj.xy / vec2(.33, .24)); q += .10 * sin(atan(vObj.y, vObj.x) * 7.) + .05 * sin(atan(vObj.y, vObj.x) * 13. + 1.); if (q > 1.) discard; alb = mix(vec3(.006), vec3(.11, .105, .10), smoothstep(.62, .98, q)); k = 1.; }
    if (b == 22) { alb = vec3(.018); k = .3; }
    if (b == 29) { alb = vec3(.040, .036, .034) * (.8 + .35 * sin(vObj.y * 900. + sin(vObj.x * 30.) * 2.)); k = .45; }   // serat kayu gelap
    if (b == 30) { alb = vec3(.075, .088, .100); k = .8; }                 // bantalan setir
    if (b == 31) { alb = vec3(.6); pijar = vec3(1., .97, .90) * 5. * uLampu3.y; }
    if (b == 32) { alb = vec3(.4, .02, .02); pijar = vec3(1., .05, .03) * (.5 + 4. * uLampu3.z); }
    if (b == 33) { alb = vec3(.55); pijar = vec3(1., .96, .88) * 5. * uLampu3.x; }
    vec3 c = b == 2 || b == 21 ? alb * (.35 + max(dot(n, uCahaya), 0.)) * mix(1., .5, uMalam) + (b == 2 ? .010 * pow(1. - max(dot(n, v), 0.), 3.) : 0.) : terang(alb, n, v, k, m);
    // dalam kabin: lebih teduh, diterangi lampu kabin dan cahaya suasana
    float dalam = step(abs(vW.y), .86) * step(.24, vW.z) * smoothstep(-1.64, -1.55, vW.x) * step(vW.z, 1.60) * smoothstep(1.15, 1.0, vW.x) * (b == 2 || b == 3 || b == 9 || b == 10 || b == 21 ? 0. : 1.);
    c *= mix(1., mix(.72, 1., uTembus), dalam);
    c += dalam * alb * (vec3(1., .88, .68) * uLampu2.w * (.45 + 1.0 * max(n.z, 0.)) + uAmbien * (.35 + .5 * exp(-abs(vW.z - .85) * 3.)) * 1.5);
    c += alb * vec3(1., .96, .88) * uLampu3.y * 4. * exp(-1.7 * length(vW - vec3(-1.80, .50, .88))) * step(vW.x, -1.0);
    c += dalam * alb * vec3(1., .96, .88) * uLampu3.x * 3.2 * exp(-2.4 * length(vec3(vW.x - .15, abs(vW.y) - .40, vW.z - 1.25)));
    tulis(c + pijar, 1.);
  }
#else

  // ---------- kulit bodi ----------
  float ay = abs(vObj.y); vec3 no = normalize(vNo); 
  vec2 us = vec2((vObj.x + 2.4) / 4.8, (vObj.z - .1) / 1.6);
  vec4 s1 = ambil(texture(uSisi1, us)), s2 = ambil(texture(uSisi2, us)), s3 = ambil(texture(uSisi3, us));
  vec4 a1 = ambil(texture(uAtas1, vec2((vObj.x + 2.4) / 4.8, ay)));
  // muka depan dan belakang: gambar menyudut yang membungkus sampai ke samping
  bool dpn = vObj.x > 1.25 && vObj.z < 1.02, blkg = vObj.x < -1.25;
  vec2 ud = vec2((ay + 2.3 - vObj.x + .05) * .5, us.y), ub = vec2((ay + vObj.x + 2.36 + .05) * .5, us.y);
  const vec4 L = vec4(-1.);
  vec4 f1 = ambil(texture(uDepan1, ud)), f2 = ambil(texture(uDepan2, ud)), f3 = ambil(texture(uDepan3, ud));
  vec4 b1 = ambil(texture(uBlkg1, ub)), b2 = ambil(texture(uBlkg2, ub)), b3 = ambil(texture(uBlkg3, ub));
  // arah permukaan halus
  vec2 ns = texture(uNsisi, us).xy, nd = texture(uNdepan, ud).xy, nb = texture(uNblkg, ub).xy;
  float ws = smoothstep(.35, .6, abs(no.y)) * step(.5, ay) * smoothstep(1.95, 1.75, abs(vObj.x));
  float wd = smoothstep(.35, .6, no.x * .707 + abs(no.y) * .707) * smoothstep(1.55, 1.75, vObj.x), wb = smoothstep(.35, .6, -no.x * .707 + abs(no.y) * .707) * smoothstep(-1.55, -1.75, vObj.x) * smoothstep(1.50, 1.42, vObj.z);
  if (!dpn) { f1 = f2 = f3 = L; }
  if (!blkg) { b1 = b2 = b3 = L; }

  bool depanK = a1.x > -.03 && vObj.x > .1 && vObj.z > 1.08 && (no.y * no.y < .72 || ay < .6);   // kaca depan dan lis hitamnya
  bool sisi = ay > .5 && !depanK && (abs(no.y) > .60 || (vObj.z > 1.0 && abs(no.y) > .42 && vObj.x < 1.0 && vObj.x > -1.75));
  bool atas = !sisi && vObj.z > .85 && vObj.x < 2.2;
  if (!sisi) { s1 = vec4(-1., -1., s1.z, -1.); s2 = L; if (abs(no.y) < .45) s1.z = -1.; }

  if (ay > .52 && s3.x > 0. && vObj.z < .84) discard;              // lubang roda

  // bagian yang bisa dibuka. Jala kulit hanya separuh (kiri) dan digambar dua kali, yang kanan dicerminkan lewat uModel:
  // kedua sisi menjalankan perhitungan yang persis sama, tidak ada cabang kiri/kanan di sini
  float pd = ay > .5 && no.z < .8 ? ambil(texture(uSisi2, us).x) : -1., pb = ay > .5 && no.z < .8 ? ambil(texture(uSisi2, us).y) : -1.;
  float bg = vObj.x < -1.60 ? b1.w : -1.;
  float pn = vObj.z > 1.4 ? a1.w : -1.;
  float pt = sisi ? s2.z : -1.;
  float kp = vObj.x > .95 && vObj.z > .84 && f1.x < 0. ? min(ambil(texture(uAtas2, vec2((vObj.x + 2.4) / 4.8, ay))).x, vObj.z - .863) : -1.;
  if (uBagian == 0) {
    if (pd > 0. && uBuka[1] > 0.) discard;
    if (pb > 0. && uBuka[2] > 0.) discard;
    if (bg > 0. && uBuka[5] > 0.) discard;
    if (pn > 0. && uBuka[6] > 0.) discard;
    if (pt > 0. && uBuka[7] > 0.) discard;
    if (kp > 0. && uBuka[8] > 0.) discard;
  } else if (uBagian == 1) { if (pd < 0.) discard; }
  else if (uBagian == 2) { if (pb < 0.) discard; }
  else if (uBagian == 5) { if (bg < 0.) discard; }
  else if (uBagian == 6) { if (pn < 0.) discard; }
  else if (uBagian == 7) { if (pt < 0.) discard; }
  else if (uBagian == 8) { if (kp < 0.) discard; }

  // kaca
  float kc = -1.;
  if (sisi) kc = s1.x; else if (atas) kc = max(a1.x, vObj.z > 1.4 ? a1.y : -1.);
  kc = max(kc, b1.x);
#if MODE == 1
  {
    if (kc < 0.) discard;
    if (sisi && s1.x > 0.) {                                       // kaca pintu turun ke dalam pintu
      float j = pd > 0. ? uJendela.x : pb > 0. && vObj.x > -.955 ? uJendela.y : 0.;
      if (j > 0.) { kc = min(kc, ambil(texture(uSisi1, us + vec2(0., j * .46 / 1.6)).w)); if (kc < 0.) discard; }
    }
    bool depanKaca = atas && a1.x > 0.;
    float gelap = depanKaca ? .22 : (sisi && vObj.x > -.25 ? .40 : sisi ? .70 : vObj.z > 1.52 && vObj.x > -1.45 ? mix(.55, .22, uTirai) : .80);
    gelap *= 1. - uTembus * .8;
    if (dot(n, v) < 0.) n = -n;
    float F = (.05 + .95 * pow(1. - max(dot(n, v), 0.), 4.)) * (1. - uTembus * .6);
    vec3 c = studio(reflect(-v, n), .0) * F * 1.5;
    float a = clamp(gelap + F * .6, 0., .96);
    a = mix(mix(1., a, uTembus), a, isi(kc));
    c = mix(vec3(.006), c + vec3(.006, .008, .010) * gelap, isi(kc - .004));
    vec3 kawat = vec3(0.);
    if (uDefog > .01 && b1.x > .01) { float q = fwidth(vObj.z); kawat = vec3(1., .42, .10) * 1.6 * uDefog * (smoothstep(.0035 + q, .0015, abs(fract(vObj.z * 22.) - .5) / 22.) + .10); }
    tulisP(c / max(a, .3), a, kawat);
  }
#else
  // lapisan dalam (tebal pintu, kusen, langit-langit)
  if (uMasuk > 0. || dot(n, v) < 0.) {
    if (kc > -.012) discard;
    if (dot(n, v) < 0.) n = -n;
    vec3 c = terang(uMasuk > 0. && uMasuk < .015 ? uCat * .7 : vec3(.045, .046, .05), n, v, .85, 0.);
    c += vec3(.20, .19, .18) * (vec3(1., .88, .68) * uLampu2.w * .5 + uAmbien * .35) * step(vObj.x, 1.0);   // kap mesin tidak terkena cahaya kabin
    c += vec3(.20, .19, .18) * uLampu3.y * 1.6 * step(vObj.x, -1.45);
    tulis(c, 1.); return;
  }
  if (kc > 0.) discard;
  {                                                                // pakai arah permukaan halus
    vec3 m = no;
    if (ws > 0.) m = mix(m, vec3(ns.x, sqrt(max(0., 1. - dot(ns, ns))), ns.y), ws);
    if (wd > 0.) m = mix(m, vec3(sqrt(max(0., 1. - dot(nd, nd))), nd.x, nd.y), wd);
    if (wb > 0.) m = mix(m, vec3(-sqrt(max(0., 1. - dot(nb, nb))), nb.x, nb.y), wb);
    n = normalize(mat3(uModel) * m); if (dot(n, v) < .02) n = normalize(n + v * (.02 - dot(n, v)));
  }

  // cat
  vec3 alb = uCat; float k = .05, logam = .10; vec3 pijar = vec3(0.);
  float hitam = 0., kusam = .55, garis = 1e3;
  if (sisi) {
    hitam = isi(s1.y); float bingkai = isi(s1.w + .003); hitam = max(hitam, bingkai); kusam = mix(.6, .12, bingkai);
    garis = min(abs(s2.x), abs(s2.y)); if (s1.y > -.002) garis = min(abs(s2.y) + step(.9, vObj.x), 1e3);
    garis = min(garis, abs(s3.y)); alb = mix(alb, alb * .9, isi(s3.y));
    if (uKanan1 > .5) garis = min(garis, abs(s2.z));
  }
  if (hitam < .5) garis = min(garis, abs(s1.z));
  if (vObj.x > .97 && vObj.z > .93) garis = min(garis, abs(a1.z));
  if (atas) {
    float h = vObj.z > 1.4 ? max(isi(a1.y + .035), isi(a1.x + .02)) : isi(a1.x + .02);
    hitam = max(hitam, h); kusam = mix(kusam, .12, h);
    if (vObj.z > 1.4) garis = min(garis, abs(a1.w));
  }
  vec3 hit = vec3(.020, .021, .024);
  if (dpn) {
    float h = isi(f1.y); hitam = max(hitam, h); garis = min(garis, abs(f1.z));
    if (f1.y > 0. && vObj.z > .305 && ay < .62) {   // bilah kisi udara: rapat saat tertutup, tipis dengan celah gelap saat terbuka
      float f = abs(fract((vObj.z - .318) * 43.) - .5), tb = mix(.475, .10, uKisi), h = clamp(fwidth(vObj.z) * 43., .02, .5);
      hit = mix(vec3(.0015), mix(vec3(.050, .053, .060), vec3(.11, .115, .13), uKisi), 1. - smoothstep(tb - h * .5, tb + h * .5, f)); kusam = mix(.35, .6, uKisi);
      hit = mix(hit, vec3(.02), step(ay, .055));
    }
    if (f3.z > 0.) hit *= .3;
    float bk = isi(f2.x); hitam = max(hitam, bk); kusam = mix(kusam, .08, bk);
  }
  float perak = sisi ? isi(s2.w) : 0.;
  if (blkg) {
    float bk = isi(b3.y); hitam = max(hitam, max(isi(b1.z), bk)); kusam = mix(kusam, .10, bk);
    garis = min(garis, min(abs(b1.w), abs(b3.z)));
    float kk = isi(b3.x); hit = mix(hit, vec3(.10, .105, .12) * (.8 + .4 * step(.5, fract(vObj.z * 60.)) * step(.395, vObj.z)), kk); kusam = mix(kusam, .3, kk);
    garis = min(garis, abs(b3.x) + .001);
  }
  float logo = dpn ? isi(f2.w) : 0.; perak = max(perak, logo);
  alb = mix(alb, hit, hitam); k = mix(k, kusam, hitam); logam *= 1. - hitam;
  alb = mix(alb, vec3(.78, .79, .80), perak); logam = mix(logam, .85, perak); k = mix(k, .18, perak); hitam *= 1. - perak;
  float w = clamp((fwidth(vObj.x) + fwidth(vObj.y) + fwidth(vObj.z)) * .6, 6e-4, .012);
  float celah = (1. - smoothstep(.0024, .0024 + w, garis)) * min(1., .0034 / w + .12);
  alb *= 1. - celah * .9; float pantul = 1. - celah * .85;

  // pelat nomor polos
  float plat = dpn ? isi(f3.y) : blkg ? isi(b3.w) : 0.;
  alb = mix(alb, vec3(.012), plat); k = mix(k, .5, plat);

  float ks = uSeinSisi;
  vec3 oranye = vec3(1., .25, .01);
  // lampu depan: pita DRL (juga sein), lampu dekat di sudut luar, lampu jauh di sebelahnya
  float il = isi(f1.x);
  if (il > 0.) {
    float pita = isi(f1.w), alis = isi(f3.x), ld = isi(f2.y), lj = isi(f2.z);
    float kotakL = max(ld, lj) * step(.15, fract(vObj.z * 42.));
    alb = mix(alb, vec3(.012, .012, .016) + pita * vec3(.35) + alis * vec3(.22) + kotakL * vec3(.10), il); k = mix(k, .03, il);
    vec3 drl = mix(vec3(.92, .97, 1.) * 2.8 * uLampu.x, oranye * 3.4, ks);
    pijar += il * (pita * (drl + vec3(.10)) + alis * (drl * .8 + vec3(.05)) + ld * vec3(1., .97, .90) * 6. * uLampu.y + lj * vec3(.93, .97, 1.) * 9. * uLampu2.x + vec3(.10, .10, .11) * (uLampu.y + uLampu2.x));
  }
  // DRL bawah: pita bumerang di sudut bumper. Saat sein atau hazard, menyala jingga berurutan dari dalam ke luar lalu ke atas
  float db = dpn ? smoothstep(.0015, .0055, f2.x) : 0.;
  if (db > 0.) {
    float s_ = ay + 2.3 - vObj.x, jalur = clamp(.58 * (s_ - .50) / .61 + .42 * (vObj.z - .385) / .34 * step(1.0, s_), 0., 1.);
    alb = mix(alb, vec3(.16), db);
    pijar += db * mix(vec3(.92, .97, 1.) * 2.6 * uLampu.x, oranye * 4.2 * smoothstep(-.03, .03, uAlir * 1.06 - jalur), ks);
  }
  // lampu belakang: dua garis merah, sudut merah, garis putih = lampu mundur
  float ib = isi(b1.y);
  if (ib > 0.) {
    float s_ = ay + vObj.x + 2.36, tengah = step(s_, .27);
    float atasM = isi(.0075 + b2.x) * mix(1., step(.5, fract(s_ * 42.)), tengah), bawahM = isi(.0045 + b2.y), sudut = isi(min(s_ - 1.19, min(.052 - abs(vObj.z - 1.022), b1.y - .012)));
    float merah = max(max(atasM, bawahM), sudut * (.55 + .45 * step(.3, fract((s_ + vObj.z * .6) * 24.)))), mu = isi(.0035 + b2.z), muL = exp(-abs(b2.z) * 60.) ;
    alb = mix(alb, vec3(.014, .010, .012) + merah * vec3(.30, .006, .010) + mu * vec3(.45), ib); k = mix(k, .04, ib);
    float luar = smoothstep(.95, .99, s_);
    vec3 m = merah * mix(vec3(1., .03, .03) * (.10 + 1.5 * uLampu.w + 3.6 * uLampu.z), oranye * 3.2, ks * luar) + vec3(1., .02, .03) * .12 * uLampu.z;
    m += (mu * 5. + muL * .9) * vec3(.95, .97, 1.) * uLampu2.y;
    pijar += ib * m;
  }
  float ir = blkg ? isi(b2.w) : 0.;                                // kabut belakang, menyatu dengan pemantul merah
  alb = mix(alb, vec3(.26, .008, .012), ir); k = mix(k, .1, ir); pijar += ir * vec3(1., .03, .03) * (.05 + 4. * uLampu2.z);
  // lampu rem ketiga di bawah sirip atap
  float st = blkg && vObj.z > 1.44 ? isi(min(.13 - ay, .008 - abs(vObj.z - 1.535))) : 0.;
  alb = mix(alb, vec3(.25, .005, .008), st); pijar += st * vec3(1., .03, .03) * (.04 + 3.6 * uLampu.z);

  vec3 c = terang(alb, n, v, k, logam);
  // lapisan bening di atas cat
  float F = (.045 + .955 * pow(1. - max(dot(n, v), 0.), 5.)) * (1. - k) * pantul;
  c += studio(reflect(-v, n), 0.) * F * (hitam > .5 ? .35 : 1.);
  c *= mix(.55, 1., smoothstep(.15, .55, vObj.z)) * mix(1., .06, smoothstep(-.45, -.85, no.z) * smoothstep(.45, .3, vObj.z));
  // hanya bagian yang menghalangi yang memudar: bodi di sekeliling kabin, atau spatbor di atas roda; hidung, ekor, dan ambang tetap bercat
  float daerah = smoothstep(1.50, .95, vObj.x) * smoothstep(-2.10, -1.75, vObj.x) * smoothstep(.34, .58, vObj.z + .10 * step(vObj.x, -.9));
  vec2 kr = vec2(min(abs(vObj.x - 1.378), abs(vObj.x + 1.372)), vObj.z - .66);
  float tembus = max(uTembus * daerah, uTembusRoda * smoothstep(.62, .30, length(kr)) * smoothstep(.45, .62, ay));
  if (tembus > .001) {
    float tepi = pow(1. - max(dot(n, v), 0.), 2.), a = mix(1., clamp(.10 + .60 * tepi + .55 * celah + .35 * max(max(il, ib), db) + .12 * hitam + .25 * perak, 0., 1.), tembus);
    tulisP(mix(c, max(c, uCat * .5 + .06), tembus) + pijar, a, pijar); return;
  }
  tulis(c + pijar, 1.);
#endif
#endif
#endif
}
