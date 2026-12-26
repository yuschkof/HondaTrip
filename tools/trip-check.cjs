const fs=require('fs'),path=require('path'),assert=require('assert/strict');
const dir=path.join(__dirname,'../samples/trips');
for(const name of fs.readdirSync(dir).filter(f=>/^Honda-.*\.csv$/.test(f))){
const [head,...lines]=fs.readFileSync(path.join(dir,name),'utf8').trimEnd().split(/\r?\n/);
const cols=head.split(',');
const rows=lines.map(l=>{const parts=l.split(',');assert.equal(parts.length,cols.length);return Object.fromEntries(cols.map((c,i)=>[c,parts[i]]))});
if(!rows.length)continue;
const good=rows.filter(r=>r.status==='OK'),ids=new Set();
for(const r of good){
 const q=r.request_hex, a=r.response_hex;
 if(q.startsWith('22')){
 let pos=2;assert(a.startsWith('62'));
 for(let i=2;i<q.length;i+=4){
 let id=q.slice(i,i+4);assert.equal(a.slice(pos,pos+4),id);ids.add(id);
 if(id==='24D0')assert.equal(parseInt(a.slice(pos+28,pos+32),16)/100,Number(r.position_mm));
 pos+=id.startsWith('24')||id==='266F'?76:112;
 }
 assert.equal(a.length,pos);
 }else assert(a.startsWith('41'+q.slice(2,4)));
}
console.log(name,rows.length,'rows',ids.size,'DIDs',rows.length-good.length,'errors');
for(let k of ['position_mm','gear_estimate','ECM_rpm','STFT_pct']){
 let a=good.filter(r=>r[k]!==''),gaps=a.slice(1).map((r,i)=>r.elapsed_ms-a[i].elapsed_ms).sort((x,y)=>x-y);
 if(gaps.length)console.log(k,a.length,'avg Hz',(1000*gaps.length/(a.at(-1).elapsed_ms-a[0].elapsed_ms)).toFixed(2),'median ms',gaps[gaps.length>>1],'max ms',gaps.at(-1));
}
}
