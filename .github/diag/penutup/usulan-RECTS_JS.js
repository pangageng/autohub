// Usulan pengganti isi RECTS_JS di DriveMask.kt; lulus uji-penutup.js. Hapus berkas ini setelah dipakai.
(()=>{const out=[];
const pemutar=(f)=>/youtube|vimeo|dailymotion|vidio|twitch|tiktok|player|video|embed|stream|live|tv|autoplay|fullscreen|picture-in-picture/i.test((f.src||'')+' '+(f.title||'')+' '+(f.allow||''));
const induk=(n)=>n.assignedSlot||n.parentElement||(n.getRootNode().host||null);
const add=(e)=>{const r=e.getBoundingClientRect();let l=Math.max(0,r.left),t=Math.max(0,r.top),rr=Math.min(innerWidth,r.right),b=Math.min(innerHeight,r.bottom);
const c=getComputedStyle(e);if(c.visibility==='hidden')return;let pos=c.position;
for(let p=e;p&&p.nodeType===1;p=induk(p)){const cs=getComputedStyle(p);
if(cs.display==='none'||parseFloat(cs.opacity)===0)return;
if(p===e||p===document.body||p===document.documentElement)continue;
const wadah=cs.transform!=='none'||cs.filter!=='none'||cs.perspective!=='none'||/paint|layout|strict|content/.test(cs.contain)||/transform|filter|perspective/.test(cs.willChange);
if(pos==='fixed'&&!wadah)continue;
if(pos==='absolute'&&cs.position==='static'&&!wadah)continue;
if(cs.overflowX!=='visible'||cs.overflowY!=='visible'){const q=p.getBoundingClientRect();
if(cs.overflowX!=='visible'){l=Math.max(l,q.left);rr=Math.min(rr,q.right)}if(cs.overflowY!=='visible'){t=Math.max(t,q.top);b=Math.min(b,q.bottom)}}
pos=cs.position}
if(rr-l>=40&&b-t>=30)out.push([l,t,rr-l,b-t].map(Math.round))};
const cari=(d)=>{d.querySelectorAll('video,canvas,embed,object').forEach(add);
d.querySelectorAll('iframe').forEach(f=>{const r=f.getBoundingClientRect();if(r.width>=160&&r.height>=90&&pemutar(f))add(f)});
d.querySelectorAll('*').forEach(e=>{if(e.shadowRoot)cari(e.shadowRoot)})};cari(document);
return JSON.stringify({w:innerWidth,r:out})})()
