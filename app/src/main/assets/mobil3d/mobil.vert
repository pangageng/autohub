#version 300 es
// Dipakai sama persis oleh AutoHub (Mobil3D.kt) dan pratinjau browser (alat/mobil3d/mobil.js).
precision highp float;
precision highp int;
layout(location=0) in vec3 aPos;      // 1/10 mm
layout(location=1) in float aBahan;
layout(location=2) in vec3 aNormal;
uniform mat4 uVP, uModel;
uniform int uMode;                    // 0 kulit buram, 1 kulit kaca, 2 benda, 3 lantai, 4 cahaya
uniform float uMasuk;                 // geser ke dalam (m): lapisan tebal pintu dan kusen
uniform float uCermin;                // 1 = pantulan di lantai
uniform vec4 uTitik;                  // mode 4: pusat dan ukuran cahaya
uniform vec3 uUkur;                   // ukuran benda (ruas lengan direntangkan)
uniform vec3 uKanan, uAtas;           // mode 4: arah layar
out vec3 vObj, vN, vNo, vW;
out vec2 vUV;
flat out float vBahan;
void main() {
  if (uMode == 4) {
    vec2 c = vec2(gl_VertexID & 1, (gl_VertexID >> 1) & 1) * 2. - 1.;
    vUV = c; vW = uTitik.xyz + (uKanan * c.x + uAtas * c.y) * uTitik.w;
    if (uCermin > .5) vW.z = -vW.z;
    gl_Position = uVP * vec4(vW, 1.); vObj = vN = vNo = vec3(0.); vBahan = 0.; return;
  }
  if (uMode == 3) {
    vec2 c = vec2(gl_VertexID & 1, (gl_VertexID >> 1) & 1) * 2. - 1.;
    vUV = c * 9.; vW = vec3(vUV, 0.); gl_Position = uVP * vec4(vW, 1.); vObj = vN = vNo = vec3(0.); vBahan = 0.; return;
  }
  vec3 n = normalize(aNormal);
  vObj = aPos * 1e-4 * uUkur; vNo = n; vUV = vec2(0.);
  if (uUkur.x != 1.) n = normalize(n / uUkur);
  vec4 w = uModel * vec4(vObj - n * uMasuk, 1.);
  vW = w.xyz; vN = mat3(uModel) * n; vBahan = aBahan;
  if (uCermin > .5) w.z = -w.z;
  gl_Position = uVP * w;
}
