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
const apply=(d)=>{try{let s=d.getElementById('autohub-drive');
if(on){if(!s){s=d.createElement('style');s.id='autohub-drive';(d.head||d.documentElement).appendChild(s);}if(s.textContent!==css)s.textContent=css;}else if(s)s.remove();
for(const f of d.querySelectorAll('iframe')){const r=f.getBoundingClientRect();
if(on&&r.width>=160&&r.height>=90){f.dataset.ahd='1';f.style.setProperty('filter','brightness(0)','important');n++;}
else if(f.dataset.ahd){delete f.dataset.ahd;f.style.removeProperty('filter');}
try{if(f.contentDocument)apply(f.contentDocument)}catch(e){}}
n+=d.querySelectorAll('video,canvas').length}catch(e){}};apply(document);return (on?'tertutup ':'terbuka ')+n})()"""

    /** Letak kotak gambar bergerak (piksel CSS) untuk browser ringan, dihitamkan dengan kotak asli di atasnya. */
    const val RECTS_JS = """(()=>{const out=[];const add=(e)=>{const r=e.getBoundingClientRect();
if(r.width>=40&&r.height>=30&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth)out.push([r.left,r.top,r.width,r.height].map(Math.round))};
document.querySelectorAll('video,canvas,embed,object').forEach(add);
document.querySelectorAll('iframe').forEach(f=>{const r=f.getBoundingClientRect();if(r.width>=160&&r.height>=90)add(f)});
return JSON.stringify({w:innerWidth,r:out})})()"""
}
