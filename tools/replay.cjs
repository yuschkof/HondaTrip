// Offline bridge between privacy-filtered CAN payloads and the historical HIM readers.
// No adapter, network or vehicle access. Only synthetic headers are generated.
const fs = require('node:fs'), path = require('node:path'), assert = require('node:assert/strict');
const {parse} = require('./usb.cjs'), {frames} = require('./decode.cjs');
const {expand,load} = require('./expanded.cjs');
const {him,replay} = require('./paths.cjs');
const dids = new Set(require('../profiles/signals.json').map(v=>v.did));
const hex = b=>b.toString('hex').toUpperCase();
const isTcm = id=>id==='18DA1EF1'||id==='18DAF11E';
function select(dir,b){
  const tx=dir==='TX', offset=tx?59:50;
  if(b.length<offset+9)return;
  const id=hex(b.subarray(offset,offset+4));
  if(!(tx?['18DA1EF1','18DA10F1']:['18DAF11E','18DAF110']).includes(id))return;
  const data=b.subarray(offset+4,tx?offset+b.readUInt32BE(51):-3);
  const payload=hex(data);
  if(data[0]===(tx?0x22:0x62)){
    const ids=tx?payload.slice(2).match(/.{1,4}/g):expand(data)?.ids.split(' ');
    if(!ids?.length||ids.some(k=>!dids.has(k)||k.startsWith('24')!==isTcm(id)))return;
    if(tx&&data.length!==1+2*ids.length)return;
  }else{
    if(isTcm(id))return;
    if(tx?!['010C','010C0D0B110405','0106070E0F10'].includes(payload):
      !/^41(?:0C....(?:0D..0B..11..04..05..)?|06..07..0E..0F..10....)$/.test(payload))return;
  }
  return {dir,id,payload};
}
function filtered(file){
 const out=[];
 for(const {us,dir,b} of frames(parse(file))){
   const kept=select(dir,b);
   if(kept)out.push(JSON.stringify({us,...kept}));
 }
 return out.join('\n')+'\n';
}
function fixture(lines){
 const head=Buffer.alloc(24);
 head.writeUInt32LE(0xa1b2c3d4);head.writeUInt16LE(2,4);head.writeUInt16LE(4,6);
 head.writeUInt32LE(65535,16);head.writeUInt32LE(249,20);
 const parts=[head],codes={2:83,3:69,127:68,17:78,19:70};
 for(const line of lines.trim().split(/\r?\n/)){
   const {us,dir,id,payload}=JSON.parse(line),tx=dir==='TX',offset=tx?59:50;
   const body=Buffer.from(id+payload,'hex'),b=Buffer.alloc(offset+body.length+3);
   b[0]=2;b[1]=72;b.writeUInt16BE(b.length-9,2);b[b.length-1]=3;
   b.writeUInt32BE(body.length,offset-8);b.writeUInt32BE(body.length,offset-4);
   body.copy(b,offset);
   assert.deepEqual(select(dir,b),{dir,id,payload});
   const wire=[2];
   for(const x of b.subarray(1,-1))if(codes[x])wire.push(127,codes[x]);else wire.push(x);
   wire.push(3);
   const p=Buffer.alloc(43);
   p.writeUInt32LE(Math.floor(us/1e6));p.writeUInt32LE(us%1e6,4);
   p.writeUInt32LE(27+wire.length,8);p.writeUInt32LE(27+wire.length,12);
   p.writeUInt16LE(27,16);p.writeUInt16LE(1,35);p[37]=tx?2:130;p[38]=3;
   p.writeUInt32LE(wire.length,39);
   parts.push(p,Buffer.from(wire));
 }
 return Buffer.concat(parts);
}
if(process.argv[2]==='--export'){
 const folder=process.argv[3];
 assert(folder,'Provide source folder');
 for(const f of fs.readdirSync(folder).filter(s=>/^iShift-20261226-\d{6}\.pcap$/.test(s))){
   fs.writeFileSync(path.join(replay,f.replace('.pcap','.jsonl')),filtered(path.join(folder,f)),{flag:'wx'});
 }
}
let sum=0;
for(const f of fs.readdirSync(replay).filter(s=>/^iShift-20261226-\d{6}\.jsonl$/.test(s))){
 const dest=path.join(him,f.replace('.jsonl','.pcap')),lines=fs.readFileSync(path.join(replay,f),'utf8'),buf=fixture(lines);
 if(fs.existsSync(dest))assert(fs.readFileSync(dest).equals(buf),'Refusing to replace '+dest);
 else fs.writeFileSync(dest,buf,{flag:'wx'});
 assert.equal(filtered(dest),lines);
 const rows=load(dest);
 if(process.argv[2]==='--export')assert.deepEqual(rows,load(path.join(process.argv[3],path.basename(dest))));
 sum+=rows.length;
 console.log(f,rows.length,'HDS groups');
}
assert.equal(sum,2028);
