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
const pemutar=(f)=>{const u=(f.src||'')+' '+(f.title||'')+' '+(f.allow||'');if(/youtube|vimeo|dailymotion|vidio|twitch|tiktok|player|video|embed|stream|live|tv|autoplay|fullscreen|picture-in-picture/i.test(u))return true;
try{return !!(f.contentDocument&&f.contentDocument.querySelector('video,canvas'))}catch(e){return false}};
const apply=(d)=>{try{if(on&&d.fullscreenElement){try{d.exitFullscreen()}catch(e){}}let s=d.getElementById('autohub-drive');
if(on){if(!s){s=d.createElement('style');s.id='autohub-drive';(d.head||d.documentElement).appendChild(s);}if(s.textContent!==css)s.textContent=css;}else if(s)s.remove();
for(const f of d.querySelectorAll('iframe')){const r=f.getBoundingClientRect();
if(on&&r.width>=160&&r.height>=90&&pemutar(f)){f.dataset.ahd='1';f.style.setProperty('filter','brightness(0)','important');n++;}
else if(f.dataset.ahd){delete f.dataset.ahd;f.style.removeProperty('filter');}
try{if(f.contentDocument)apply(f.contentDocument)}catch(e){}}
n+=d.querySelectorAll('video,canvas').length}catch(e){}};apply(document);return (on?'tertutup ':'terbuka ')+n})()"""

    /** Letak kotak gambar bergerak (piksel CSS) untuk browser ringan, dihitamkan dengan kotak asli di atasnya. */
    /**
     * Kotak dipotong mengikuti yang benar-benar terlihat: batas layar dan wadah yang memotong isinya (overflow),
     * jadi elemen video yang lebih besar dari pemutarnya tidak membuat penutup memanjang menutupi halaman.
     * Elemen tak terlihat (visibility/opacity/display) dilewati.
     */
    const val RECTS_JS = """(()=>{const out=[];
const pemutar=(f)=>/youtube|vimeo|dailymotion|vidio|twitch|tiktok|player|video|embed|stream|live|tv|autoplay|fullscreen|picture-in-picture/i.test((f.src||'')+' '+(f.title||'')+' '+(f.allow||''));
const add=(e)=>{let r=e.getBoundingClientRect();let l=Math.max(0,r.left),t=Math.max(0,r.top),rr=Math.min(innerWidth,r.right),b=Math.min(innerHeight,r.bottom);
for(let p=e;p&&p.nodeType===1;p=p.parentElement){const cs=getComputedStyle(p);
if(cs.display==='none'||cs.visibility==='hidden'||parseFloat(cs.opacity)===0)return;
if(p!==e&&cs.overflow!=='visible'&&(cs.overflowX!=='visible'||cs.overflowY!=='visible')){const q=p.getBoundingClientRect();
if(cs.overflowX!=='visible'){l=Math.max(l,q.left);rr=Math.min(rr,q.right)}if(cs.overflowY!=='visible'){t=Math.max(t,q.top);b=Math.min(b,q.bottom)}}}
if(rr-l>=40&&b-t>=30)out.push([l,t,rr-l,b-t].map(Math.round))};
document.querySelectorAll('video,canvas,embed,object').forEach(add);
document.querySelectorAll('iframe').forEach(f=>{const r=f.getBoundingClientRect();if(r.width>=160&&r.height>=90&&pemutar(f))add(f)});
return JSON.stringify({w:innerWidth,r:out})})()"""
}
