#version 300 es
precision highp float;
precision highp int;
in vec3 vObj, vN, vNo, vW;
in vec2 vUV;
flat in float vBahan;
uniform int uMode;
uniform int uBagian;                  // 0 bodi, 1-4 pintu (kiri dpn, kanan dpn, kiri blk, kanan blk), 5 bagasi, 6 panel sunroof
uniform float uBuka[7];               // indeks sama dengan uBagian; >0 = digambar terpisah
uniform float uMasuk, uCermin, uJalan, uGeser, uMalam;
uniform vec4 uLampu;                  // x DRL, y lampu utama, z rem, w lampu belakang
uniform vec2 uSein;                   // kiri, kanan
uniform vec3 uCat, uMata, uCahaya;
uniform sampler2D uSisi1, uSisi2, uSisi3, uDepan1, uBlkg1, uUjung, uAtas1;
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
  vec3 amb = mix(vec3(.10, .11, .125), vec3(.40, .43, .47), n.z * .5 + .5);
  float malam = mix(1., .42, uMalam);
  vec3 dif = alb * (amb + vec3(.95, .92, .88) * ndl) * malam * (1. - logam * .7);
  vec3 f0 = mix(vec3(.04), alb, logam);
  vec3 F = f0 + (1. - f0) * pow(1. - max(dot(n, v), 0.), 5.) * (1. - kasar * .7);
  return dif + studio(reflect(-v, n), kasar) * F;
}
void tulis(vec3 c, float a) {
  if (uCermin > .5) a *= exp(-vW.z * 1.5) * .9;            // pantulan memudar makin tinggi
  c = c * (1. + c * .12) / (1. + c * .55) * 1.28;
  c = pow(max(c, 0.), vec3(1. / 2.2));
  keluar = vec4(c * a, a);
}

void lantai() {
  vec2 p = vUV; float r = length(p * vec2(.82, 1.));
  float pudar = smoothstep(5.2, 1.6, r);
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
  float bx = -p.x - 2.25;
  float merah = smoothstep(-.1, .2, bx) * exp(-bx * 1.5) * exp(-p.y * p.y * .8);
  c += vec3(1., .05, .03) * merah * (.10 * uLampu.w + .32 * uLampu.z);
  for (int i = 0; i < 2; i++) {
    float sy = i == 0 ? 1. : -1.;
    c += vec3(1., .45, .04) * (i == 0 ? uSein.x : uSein.y) * .30 * (exp(-dot(p - vec2(2.35, sy * .9), p - vec2(2.35, sy * .9)) * 3.) + exp(-dot(p - vec2(-2.35, sy * .9), p - vec2(-2.35, sy * .9)) * 3.));
  }
  float a = clamp(pudar * gelap + max(c.r, c.b) * pudar * .8, 0., 1.);
  tulis(c * pudar / max(a, .2), a);
}

void main() {
  if (uMode == 3) { lantai(); return; }
  if (uMode == 4) { float d = length(vUV); float g = exp(-d * d * 7.) * .55 + exp(-d * d * 60.); keluar = vec4(uCat * g * smoothstep(1., .7, d), 0.); return; }
  if (uCermin > .5 && vW.z < .005) discard;
  vec3 v = normalize(uMata - vW), n = normalize(vN);
  if (dot(n, v) < 0. && uMode == 2) n = -n;

  if (uMode == 2) {
    int b = int(vBahan + .5);
    vec3 alb = vec3(.03); float k = .6, m = 0.; vec3 pijar = vec3(0.);
    if (b == 0) { alb = uCat; k = .1; m = .12; }
    else if (b == 2) { alb = vec3(.014); k = .9; }
    else if (b == 3) { alb = vec3(.62, .64, .67); k = .28; m = .8; }
    else if (b == 4) { alb = vec3(.30, .285, .27); k = .95; }
    else if (b == 5) { alb = vec3(.01); k = .1; pijar = mix(vec3(.05, .22, .40), vec3(.10, .45, .62), smoothstep(-.3, .3, sin(vObj.y * 24.) * sin(vObj.z * 40.))) * .9; }
    else if (b == 6) { alb = vec3(.035, .036, .04); k = .9; }
    else if (b == 7) { alb = vec3(.10, .105, .115); k = .35; m = .6; }
    else if (b == 8) { alb = vec3(.05); k = .0; m = .9; }
    tulis(terang(alb, n, v, k, m) + pijar, 1.); return;
  }

  // ---------- kulit bodi ----------
  float ay = abs(vObj.y); vec3 no = normalize(vNo); float kiri = step(0., vObj.y);
  vec4 s1 = ambil(texture(uSisi1, vec2((vObj.x + 2.4) / 4.8, (vObj.z - .1) / 1.6)));
  vec4 s2 = ambil(texture(uSisi2, vec2((vObj.x + 2.4) / 4.8, (vObj.z - .1) / 1.6)));
  vec4 s3 = ambil(texture(uSisi3, vec2((vObj.x + 2.4) / 4.8, (vObj.z - .1) / 1.6)));
  vec4 a1 = ambil(texture(uAtas1, vec2((vObj.x + 2.4) / 4.8, ay)));
  vec2 ue = vec2(ay, (vObj.z - .1) / 1.6);
  vec4 f1 = ambil(texture(uDepan1, ue)), b1 = ambil(texture(uBlkg1, ue)), e1 = ambil(texture(uUjung, ue));

  bool depanK = a1.x > -.03 && vObj.x > .02 && vObj.z > 1.08 && no.y * no.y < .72;   // kaca depan dan lis hitamnya
  bool sisi = ay > .5 && !depanK && (abs(no.y) > .60 || (vObj.z > 1.0 && abs(no.y) > .42 && vObj.x < .9 && vObj.x > -1.75));
  bool blkg = !sisi && vObj.x < -1.86;
  bool dpn = !sisi && vObj.x > 1.9 && vObj.z < .93;
  bool atas = !sisi && !blkg && !dpn;

  if (ay > .52 && s3.x > 0. && vObj.z < .80) discard;              // lubang roda

  // bagian yang bisa dibuka
  float pd = ay > .5 && no.z < .8 ? s2.x : -1., pb = ay > .5 && no.z < .8 ? s2.y : -1.;
  float bg = vObj.x < -1.80 && ay < .76 && !(sisi && ay > .735) ? b1.w : -1.;
  float pn = vObj.z > 1.4 ? a1.w : -1.;
  if (uBagian == 0) {
    if (pd > 0. && (kiri > .5 ? uBuka[1] : uBuka[2]) > 0.) discard;
    if (pb > 0. && (kiri > .5 ? uBuka[3] : uBuka[4]) > 0.) discard;
    if (bg > 0. && uBuka[5] > 0.) discard;
    if (pn > 0. && uBuka[6] > 0.) discard;
  } else if (uBagian == 1) { if (pd < 0. || kiri < .5) discard; }
  else if (uBagian == 2) { if (pd < 0. || kiri > .5) discard; }
  else if (uBagian == 3) { if (pb < 0. || kiri < .5) discard; }
  else if (uBagian == 4) { if (pb < 0. || kiri > .5) discard; }
  else if (uBagian == 5) { if (bg < 0.) discard; }
  else if (uBagian == 6) { if (pn < 0.) discard; }

  // kaca
  float kc = -1.;
  if (sisi) kc = s1.x; else if (blkg) kc = b1.x; else if (atas) kc = max(a1.x, vObj.z > 1.4 ? a1.y : -1.);
  if (uMode == 1) {
    if (kc < 0.) discard;
    bool depanKaca = atas && a1.x > 0.;
    float gelap = depanKaca ? .30 : (sisi && vObj.x > -.1 ? .46 : .74);
    if (dot(n, v) < 0.) n = -n;
    float F = .05 + .95 * pow(1. - max(dot(n, v), 0.), 4.);
    vec3 c = studio(reflect(-v, n), .0) * F * 1.5;
    float a = clamp(gelap + F * .6, 0., .96);
    a = mix(1., a, isi(kc));
    c = mix(vec3(.006), c + vec3(.006, .008, .010) * gelap, isi(kc - .004));
    tulis(c / max(a, .3), a); return;
  }
  // lapisan dalam (tebal pintu, kusen, langit-langit)
  if (uMasuk > 0. || dot(n, v) < 0.) {
    if (kc > -.012) discard;
    if (dot(n, v) < 0.) n = -n;
    tulis(terang(uMasuk > 0. && uMasuk < .015 ? uCat * .7 : vec3(.045, .046, .05), n, v, .85, 0.), 1.); return;
  }
  if (kc > 0.) discard;

  // cat
  vec3 alb = uCat; float k = .05, logam = .10; vec3 pijar = vec3(0.);
  float hitam = 0., garis = 1e3, lis = 0.;
  if (sisi) {
    hitam = max(isi(s1.y), vObj.z > .95 ? isi(s1.w + .004) : 0.);
    garis = min(min(abs(s2.x), abs(s2.y)), abs(s1.z));
    if (vObj.z > 1.02 && s1.w > -.02) garis = min(abs(s2.x + 0.), abs(s2.y));
    lis = isi(s3.z) * step(.9, vObj.z);
    float g = s3.y; garis = min(garis, abs(g));
    alb = mix(alb, alb * .82, isi(g));
  } else if (atas) {
    hitam = vObj.z > 1.4 ? isi(a1.y + .035) : isi(a1.x + .026);
    garis = abs(a1.z); if (vObj.z > 1.4) garis = min(garis, abs(a1.w));
    // lubang wiper di pangkal kaca depan
    hitam = max(hitam, isi(.028 - abs(a1.x + .03)) * step(.75, vObj.x));
  } else if (dpn) {
    hitam = isi(f1.y); garis = abs(f1.z);
    // kisi udara bawah
    if (f1.y > .0 && vObj.z < .42 && ay < .60) alb = alb;
  } else if (blkg) {
    hitam = max(isi(b1.z), isi(b1.x + .018)); garis = min(abs(b1.w), 1e3);
  }
  vec3 hit = vec3(.022, .023, .026);
  if (dpn && f1.y > 0. && ay < .62 && vObj.z > .27) hit *= .35 + 1.3 * smoothstep(.2, .6, abs(fract(vObj.z * 32.) - .5) * 2.);
  alb = mix(alb, hit, hitam); k = mix(k, .55, hitam); logam *= 1. - hitam;
  alb = mix(alb, vec3(.5), lis); logam = mix(logam, .8, lis);
  float w = clamp((fwidth(vObj.x) + fwidth(vObj.y) + fwidth(vObj.z)) * .6, 6e-4, .012);
  float celah = (1. - smoothstep(.0028, .0028 + w, garis)) * min(1., .0042 / w + .25);
  alb *= 1. - celah * .9; float pantul = 1. - celah * .85;

  // pelat nomor polos
  float plat = dpn ? isi(e1.x) : blkg ? isi(e1.y) : 0.;
  alb = mix(alb, vec3(.012), plat); k = mix(k, .5, plat);

  // lampu
  float ld = dpn || (atas && vObj.x > 1.7) ? f1.x : (sisi && vObj.x > 1.5 ? s2.z : -1.);
  float lb = blkg ? b1.y : (sisi && vObj.x < -1.7 ? s2.w : -1.);
  float il = isi(ld), ib = isi(lb);
  if (il > 0.) {
    vec3 dalam = vec3(.03, .034, .04);
    float tepiAtas = dpn ? f1.w : ld - .012;                        // pita DRL di tepi atas
    float pita = dpn ? isi(f1.w) : isi(ld) * isi(.016 - ld);
    float lensa = 0.;
    for (int i = 0; i < 3; i++) { vec2 c = vec2(.65 + float(i) * .085, .795 + float(i) * .012); lensa = max(lensa, dpn ? isi(.021 - length(vec2(ay, vObj.z) - c)) : 0.); }
    dalam += vec3(.10) * lensa;
    alb = mix(alb, dalam, il); k = mix(k, .03, il);
    float kd = kiri > .5 ? uSein.x : uSein.y;
    vec3 drl = mix(vec3(.9, .96, 1.) * 2.4 * uLampu.x, vec3(1., .42, .02) * 3., kd);
    pijar += il * (pita * (drl + vec3(.16, .17, .18)) + lensa * vec3(1., .97, .90) * 5. * uLampu.y + vec3(.25, .26, .28) * uLampu.y);
  }
  if (ib > 0.) {
    float garisT = smoothstep(.016, .004, abs(vObj.z - .992 - ay * .006));
    alb = mix(alb, vec3(.16, .006, .008), ib); k = mix(k, .05, ib);
    float ks = kiri > .5 ? uSein.x : uSein.y; float luar = smoothstep(.60, .66, ay);
    vec3 m = vec3(1., .025, .03) * (garisT * (1.5 * uLampu.w + 3.2 * uLampu.z) + .55 * uLampu.z + .18 * uLampu.w + .03);
    m = mix(m, vec3(1., .36, .02) * 2.6 * (.3 + garisT), ks * luar);
    pijar += ib * m;
  }
  vec3 c = terang(alb, n, v, k, logam);
  // lapisan bening di atas cat
  float F = (.045 + .955 * pow(1. - max(dot(n, v), 0.), 5.)) * (1. - k) * pantul;
  c += studio(reflect(-v, n), 0.) * F * (hitam > .5 ? .25 : 1.);
  // cahaya kabin dan bayangan di bagian bawah
  c *= mix(.55, 1., smoothstep(.15, .55, vObj.z));
  tulis(c + pijar, 1.);
}
