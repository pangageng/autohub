package id.autohub.app.hub

/**
 * Saat mobil berjalan: halaman tetap tampil normal dan bisa disentuh, hanya gambar bergerak yang dihitamkan
 * (video, kanvas, pemutar sematan) dan subtitle disembunyikan. Suara tetap jalan.
 */
object DriveMask {
    private const val CSS = "video,canvas,embed,object{filter:brightness(0)!important}" +
        "video::cue{opacity:0!important;color:transparent!important;background:transparent!important}" +
        ".player-timedtext,.ytp-caption-window-container,.caption-window,.vjs-text-track-display," +
        "[class*=subtitle i],[class*=timedtext i],[class*=captions-text i]{visibility:hidden!important}"

    /** Pasang (on=true) atau lepas penutup di halaman dan iframe yang bisa dibaca; iframe besar lain dihitamkan. */
    fun js(on: Boolean) = """(()=>{const on=$on;const css=${org.json.JSONObject.quote(CSS)};let n=0;
const pemutar=(f)=>{if(f.dataset.ahv==='1')return true;const u=(f.src||'')+' '+(f.title||'')+' '+(f.allow||'');if(/youtube|vimeo|dailymotion|vidio|twitch|tiktok|player|video|embed|stream|live|tv|autoplay|fullscreen|picture-in-picture/i.test(u))return true;
try{return !!(f.contentDocument&&f.contentDocument.querySelector('video,canvas'))}catch(e){return false}};
const apply=(d)=>{try{if(on&&d.fullscreenElement&&d.exitFullscreen){try{d.exitFullscreen()}catch(e){}}let s=d.getElementById('autohub-drive');
if(on){if(!s){s=(d.ownerDocument||d).createElement('style');s.id='autohub-drive';(d.head||d.documentElement||d).appendChild(s);}if(s.textContent!==css)s.textContent=css;}else if(s)s.remove();
d.querySelectorAll('*').forEach(e=>{if(e.shadowRoot)apply(e.shadowRoot)});
for(const f of d.querySelectorAll('iframe')){const r=f.getBoundingClientRect();
if(on&&r.width>=160&&r.height>=90&&pemutar(f)){f.dataset.ahd='1';f.style.setProperty('filter','brightness(0)','important');n++;}
else if(f.dataset.ahd){delete f.dataset.ahd;f.style.removeProperty('filter');}
try{if(f.contentDocument)apply(f.contentDocument)}catch(e){}}
n+=d.querySelectorAll('video,canvas').length}catch(e){}};apply(document);return (on?'tertutup ':'terbuka ')+n})()"""

    /** Letak kotak gambar bergerak (piksel CSS) untuk browser ringan, dihitamkan dengan kotak asli di atasnya. */
    /**
     * Kotak dipotong mengikuti yang benar-benar terlihat: batas layar dan wadah yang memotong isinya (overflow),
     * dengan mengikuti containing block untuk fixed/absolute; body/html tidak dianggap pemotong. Elemen tak
     * terlihat dilewati. Shadow DOM ditelusuri. Iframe ditutup bila tampak pemutar atau dilapori berisi video ([FRAME_JS]).
     */
    const val RECTS_JS = """(()=>{const out=[];
const pemutar=(f)=>f.dataset.ahv==='1'||/youtube|vimeo|dailymotion|vidio|twitch|tiktok|player|video|embed|stream|live|tv|autoplay|fullscreen|picture-in-picture/i.test((f.src||'')+' '+(f.title||'')+' '+(f.allow||''));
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
return JSON.stringify({w:innerWidth,r:out})})()"""

    /**
     * Dipasang di SEMUA frame sejak awal dokumen. Frame anak yang berisi video/kanvas terlihat melapor ke induknya
     * lewat postMessage; induk menandai iframe itu (data-ahv) dan meneruskan laporan ke atas (iframe bersarang).
     * Jadi iframe situs lain yang berisi video ikut ditutup tanpa menebak dari alamatnya, dan iklan tanpa video tidak.
     */
    const val FRAME_JS = """(()=>{if(window.__ahFrame)return;window.__ahFrame=1;
const naik=()=>{try{if(window!==parent)parent.postMessage({ahVideo:1},'*')}catch(e){}};
addEventListener('message',e=>{if(!e.data||e.data.ahVideo!==1)return;
for(const f of document.querySelectorAll('iframe')){try{if(f.contentWindow===e.source){f.dataset.ahv='1'}}catch(x){}}naik()});
if(window!==top){let n=0;const cek=()=>{const ada=[...document.querySelectorAll('video,canvas')].some(x=>{const r=x.getBoundingClientRect();return r.width>=100&&r.height>=60});
if(ada)naik();setTimeout(cek,ada||++n>60?3000:1000)};
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',cek);else cek()}})()"""
}
