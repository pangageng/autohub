const {chromium}=require('playwright'),http=require('http'),fs=require('fs');
const A=__dirname+'/../../app/src/main/assets/mobil3d/',B=__dirname+'/';
(async()=>{const sv=http.createServer((q,r)=>{const f=q.url.slice(1);if(!f){r.setHeader('content-type','text/html');return r.end('<body>')}const p=fs.existsSync(A+f)?A+f:B+f;r.setHeader('content-type',f.endsWith('.js')?'text/javascript':'application/octet-stream');r.end(fs.readFileSync(p))}).listen(8125);
const b=await chromium.launch({args:['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist']});const p=await b.newPage();p.on('pageerror',e=>console.log(e.message));
await p.goto('http://localhost:8125/');
const o=await p.evaluate(async()=>{const M=await import('/mobil.js');const c=document.createElement('canvas');c.width=560;c.height=326;const gl=c.getContext('webgl2',{antialias:true,preserveDrawingBuffer:true});const g=await M.buat(gl,f=>fetch('/'+f).then(r=>r.arrayBuffer()));
const out={};const CAT={putih:[.6,.62,.64],perak:[.3,.32,.35],abu:[.095,.11,.13],hitam:[.006,.0065,.008],hijau:[.1,.28,.26]};
for(const [n,cat] of Object.entries(CAT)){const foto=(k,s)=>{g({...M.keadaan(),cat,pitch:14,jarak:.92,...s},560,326);out[n+'-'+k]=c.toDataURL('image/webp',.8).split(',')[1]}
for(let i=0;i<12;i++){const t=i/11,e=t*t*(3-2*t);foto('putar'+i,{yaw:38+112*e})}
for(let i=0;i<9;i++)foto('jalan'+i,{yaw:150,jalan:1,geser:i/3,putaran:i*8*Math.PI/180})}
return out});
fs.mkdirSync(A+'kartu',{recursive:true});let t=0;for(const[k,v]of Object.entries(o)){const d=Buffer.from(v,'base64');t+=d.length;fs.writeFileSync(A+'kartu/'+k+'.webp',d)}console.log(Object.keys(o).length,t);await b.close();sv.close()})()
