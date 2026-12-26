const fs = require('node:fs');
function parse(file) {
  const buf = fs.readFileSync(file);
  if(buf.length < 24 || buf.readUInt32LE(0)!==0xa1b2c3d4 || buf.readUInt32LE(20)!==249) throw Error('Expected USBPcap (DLT 249)');
  const packets=[];
  let pos=24;
  for(;pos+16<=buf.length;) {
    const len=buf.readUInt32LE(pos+8);
    if(pos+16+len>buf.length)break;
    const us=buf.readUInt32LE(pos)*1e6+buf.readUInt32LE(pos+4);
    pos+=16;
    const p=buf.subarray(pos,pos+len);pos+=len;
    if(p.length<27)throw Error('short USBPcap header');
    const ep=p[21],h=p.readUInt16LE(0),n=p.readUInt32LE(23);
    if(p[22]!==3 || ![0x82,2].includes(ep)||!n)continue;
    if(h<27||h+n>p.length)throw Error('truncated transfer');
    packets.push({us,dev:p.readUInt16LE(19),dir:ep===2?'TX':'RX',data:p.subarray(h,h+n)});
  }
  if(new Set(packets.map(p=>p.dev)).size>1)throw Error('Multiple devices in capture');
  return packets;
}
module.exports={parse};
if(require.main===module){
  const ps=parse(process.argv[2]);
  const groups={};
  for(const p of ps){const k=p.dir+' '+p.data.length+' '+p.data.subarray(0,3).toString('hex');groups[k]=(groups[k]||0)+1}
  console.log('transfers',ps.length, 'top', Object.entries(groups).sort((a,b)=>b[1]-a[1]).slice(0,12));
  for(const p of ps.slice(Number(process.argv[3]||-20),process.argv[4]?Number(process.argv[4]):undefined))console.log((p.us-ps[0].us)/1000,p.dir,p.data.length,p.data.toString('hex').slice(0,260));
}
