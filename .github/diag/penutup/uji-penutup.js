// Uji cepat penutup video saat mobil jalan, tanpa emulator: node uji-penutup.js [DriveMask.kt]
// Mengambil RECTS_JS dari kode AutoHub, menjalankannya pada halaman contoh, lalu membandingkan kotak hitam
// dengan letak video yang sebenarnya (video dicat ungu). Dua hal harus benar sekaligus:
//   aman: setiap titik video tertutup (paling sedikit 98%)
//   pas : luas penutup paling banyak 1,5 kali luas video
const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
const KT = process.argv[2] || path.join(__dirname, '../../../app/src/main/java/id/autohub/app/hub/DriveMask.kt');
const kode = fs.readFileSync(KT, 'utf8');
const RECTS = kode.match(/RECTS_JS = """([\s\S]*?)"""/)[1];
// Berjalan di semua frame: iframe situs lain yang berisi video memberi tahu induknya
const FRAME = (kode.match(/FRAME_JS = """([\s\S]*?)"""/) || [])[1];
// Lapisan kedua: js(true) menghitamkan video di dalam halaman (satu-satunya lapisan di Chrome komputer)
const CSS = [...kode.match(/CSS = ([\s\S]*?)\n\n/)[1].matchAll(/"((?:[^"\\]|\\.)*)"/g)].map(m => m[1]).join('');
const HITAM = kode.match(/fun js\(on: Boolean\) = """([\s\S]*?)"""/)[1].replace('$on', 'true').replace(/\$\{org[^}]*\}/, () => JSON.stringify(CSS));
const W = 1280, H = 640;
const V = '<video muted playsinline></video>';
const teks = '<p>isi halaman</p>'.repeat(40);
const dalam = encodeURIComponent('<style>body{margin:0}video{width:100vw;height:100vh;background:#f0f;display:block}</style>' + V);
const iklan = encodeURIComponent('<body style="margin:0;background:#fc0">iklan</body>');
// nama: [gaya, isi, gulir]
const HALAMAN = {
  'video kecil di halaman': ['video{width:480px;height:270px}', V + teks],
  'mirip YouTube HP: pemutar menempel di atas (fixed)': ['#p{position:fixed;top:48px;left:0;width:700px;height:394px;overflow:hidden}video{width:700px;height:394px}#i{margin-top:450px}', `<div id=p>${V}</div><div id=i>${teks}</div>`, 300],
  'video lebih tinggi dari pemutarnya (dipotong)': ['#p{width:480px;height:270px;overflow:hidden}video{width:480px;height:1400px}', `<div id=p>${V}</div>${teks}`],
  'iklan besar di iframe + video kecil': ['video{width:400px;height:225px}iframe{width:1200px;height:380px;border:0}', `<iframe src="data:text/html,${iklan}"></iframe><br>${V}`],
  'pemutar sematan (iframe player)': ['iframe{width:480px;height:270px;border:0}', `<iframe allow="autoplay; fullscreen" src="data:text/html,${dalam}"></iframe>${teks}`],
  'kanvas tersembunyi sebesar layar': ['#k{position:fixed;inset:0;width:100vw;height:100vh;opacity:0}video{width:480px;height:270px}', `<canvas id=k></canvas>${V}${teks}`],
  'halaman digulir, body tinggi 100% dan overflow-x hidden': ['html{height:100%}body{height:100%;overflow-x:hidden}#s{height:1500px}video{width:480px;height:270px}', `<div id=s></div>${V}${teks}`, 1300],
  'video fixed di dalam wadah overflow hidden': ['#w{width:300px;height:120px;overflow:hidden}video{position:fixed;right:20px;bottom:20px;width:480px;height:270px}', `<div id=w>${V}</div>${teks}`],
  'video absolute di dalam wadah overflow hidden kecil': ['#a{position:relative}#w{width:200px;height:60px;overflow:hidden}video{position:absolute;left:300px;top:100px;width:480px;height:270px}', `<div id=a><div id=w>${V}</div></div>${teks}`],
  'video terlihat di wadah visibility hidden': ['#w{visibility:hidden}video{visibility:visible;width:480px;height:270px}', `<div id=w>${V}</div>${teks}`],
  'video di dalam shadow DOM (pemutar komponen)': ['', `<div id=h></div>${teks}<script>const r=document.getElementById('h').attachShadow({mode:'open'});r.innerHTML='<style>video{width:480px;height:270px;background:#f0f}</style>${V}'</script>`],
  'video di iframe situs lain tanpa nama pemutar': ['iframe{width:480px;height:270px;border:0}', `<iframe src="https://lain.test/a"></iframe>${teks}`],
  'iklan besar dari situs lain (tanpa video) + video kecil': ['video{width:400px;height:225px}iframe{width:1200px;height:380px;border:0}', `<iframe src="https://lain.test/b"></iframe><br>${V}`],
  'video di iframe bertingkat (situs lain di dalam situs lain)': ['iframe{width:480px;height:270px;border:0}', `<iframe src="https://lain.test/c"></iframe>${teks}`],
};
const ungu = (a, i) => a[i] > 180 && a[i + 1] < 80 && a[i + 2] > 180;
(async () => {
  const b = await chromium.launch(); let gagal = 0;
  const p = await b.newPage({ viewport: { width: W, height: H } });
  if (FRAME) await p.addInitScript(FRAME);
  let isiUtama = '';
  const html = body => ({ contentType: 'text/html', body });
  await p.route('**/*', r => { const u = r.request().url(); return r.fulfill(html(u.startsWith('https://utama.test') ? isiUtama
    : u.endsWith('/b') ? decodeURIComponent(iklan)
    : u.endsWith('/c') ? '<style>body{margin:0}iframe{width:100vw;height:100vh;border:0;display:block}</style><iframe src="https://ketiga.test/a"></iframe>'
    : decodeURIComponent(dalam))); });
  const alat = await b.newPage();
  for (const [nama, [gaya, isi, gulir]] of Object.entries(HALAMAN)) {
    isiUtama = `<!doctype html><style>body{margin:0;background:#dfd}video{background:#f0f;display:block}${gaya}</style>${isi}`;
    await p.goto('https://utama.test/'); await p.waitForTimeout(nama.includes('situs lain') ? 1500 : 150);
    if (gulir) { await p.evaluate(y => scrollTo(0, y), gulir); await p.waitForTimeout(100); }
    const png = (await p.screenshot()).toString('base64');
    const kotak = JSON.parse(await p.evaluate(RECTS)).r;
    const px = await alat.evaluate(async ([png, W, H]) => {
      const im = await createImageBitmap(await (await fetch('data:image/png;base64,' + png)).blob());
      const c = new OffscreenCanvas(W, H).getContext('2d'); c.drawImage(im, 0, 0);
      return btoa(Array.from(c.getImageData(0, 0, W, H).data, x => String.fromCharCode(x)).join(''));
    }, [png, W, H]);
    await p.evaluate(HITAM); await p.waitForTimeout(50);
    const sisa = await alat.evaluate(async ([png, W, H]) => {
      const im = await createImageBitmap(await (await fetch('data:image/png;base64,' + png)).blob());
      const c = new OffscreenCanvas(W, H).getContext('2d'); c.drawImage(im, 0, 0);
      const d = c.getImageData(0, 0, W, H).data; let n = 0;
      for (let i = 0; i < d.length; i += 4) if (d[i] > 180 && d[i + 1] < 80 && d[i + 2] > 180) n++;
      return n;
    }, [(await p.screenshot()).toString('base64'), W, H]);
    const d = Buffer.from(px, 'base64'); let video = 0, bocor = 0, tutup = 0;
    for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
      const u = ungu(d, (y * W + x) * 4), t = kotak.some(k => x >= k[0] && x < k[0] + k[2] && y >= k[1] && y < k[1] + k[3]);
      if (u) video++; if (t) tutup++; if (u && !t) bocor++;
    }
    const aman = video > 0 && bocor <= video * 0.02, pas = tutup <= video * 1.5;
    const dalamOk = sisa <= video * 0.02, ok = aman && pas && dalamOk;
    if (!ok) gagal++;
    console.log(`${ok ? 'LULUS' : 'GAGAL'} ${nama}: ${video ? '' : 'contoh rusak, '}tertutup ${Math.round(100 - bocor / (video || 1) * 100)}%, luas penutup ${(tutup / (video || 1)).toFixed(2)}x video, dihitamkan di halaman ${Math.round(100 - sisa / (video || 1) * 100)}%`);
  }
  await b.close(); process.exit(gagal ? 1 : 0);
})();
