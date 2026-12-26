const {load,expand}=require('./expanded.cjs'),assert=require('node:assert/strict'),fs=require('fs');
const defs=require('../profiles/signals.json');
const {him,trips}=require('./paths.cjs'),path=require('node:path');
const h=load(path.join(him,'iShift-20261226-121611.pcap')),moves=load(path.join(him,'iShift-20261226-123235.pcap'));
function check(t,expected){
 let r=h.find(x=>x.utc.includes(t));
 for(let [k,v] of Object.entries(expected))assert.equal(r[k],v,k);
}
check('08:28:21.457',{FI_CMFIRE:5,FI_MFCYL:'00000001',FI_NTDCA:332,FI_NTDCB:732,FI_DTDC:50,FI_DCRK:63,FI_NTDC:30,FI_NCRK:30});
check('08:28:23.607',{FI_ELOAD:35.5,FI_TCAT:357.4,FI_OILT:82,FI_LOIL:62});
check('08:28:43.593',{FI_TRGIDL:670,FI_TW86INI:-2,FI_TA86INI:3});
check('08:29:52.826',{TCM_VBAMT:13.97,TCM_NEW:667,TCM_TRQACT:-11.8,TCM_CLTMP:71,TCM_CLTPOSRQ:14.37,TCM_CLTPOSACT:14.38,TCM_ECLAMT:667,TCM_HNDBRK:'ON',TCM_AMTFTBRK:'OFF'});
check('08:29:59.395',{TCM_APSAMT:0.3,TCM_ECLAMT:1022,TCM_CLTPOSACT:14.38});
const run=moves.filter(x=>x.lever);
assert.equal(run.length,89);
assert.equal(run.map(x=>x.lever).filter((v,i)=>v!=='N'&&v!==run[i-1]?.lever).join(''),'DRDRDR');
assert(run.some(r=>r.gear_request_raw===1&&r.gear_actual_raw===24));
assert(run.some(r=>r.lever==='N'&&r.gear_actual_raw===16));
const lines=fs.readFileSync(path.join(trips,'Honda-20261226-123509-254.csv'),'utf8').trim().split(/\r?\n/),cols=lines.shift().split(',');
let n=0,seen=new Set();
for(let s of lines){
 let p=s.split(',');assert.equal(p.length,cols.length);
 let r=Object.fromEntries(cols.map((k,i)=>[k,p[i]]));assert.equal(r.status,'OK');
 let x=expand(Buffer.from(r.response_hex,'hex'));if(!x)continue;
 for(let {key} of defs){
  let v=x[key]??'';
  if(typeof v==='number'){assert(r[key]!=='');assert(Math.abs(v-Number(r[key]))<0.0000011,key)}
  else assert.equal(r[key],v,key);
  if(v!==''){n++;seen.add(key)}
 }
}
assert.equal(seen.size,241);
console.log('HDS samples and 3 maneuvers OK. Matched',n,'direct values in',seen.size,'columns to within 0.0000011.');
