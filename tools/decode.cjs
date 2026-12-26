// Offline only. CH340 -> HIM serial envelope -> diagnostic responses, no writes to the car.
const fs=require('node:fs'),path=require('node:path');
const {parse}=require('./usb.cjs');
const escapes=new Map([[0x53,2],[0x45,3],[0x44,127],[0x4e,17],[0x46,19]]);
function* frames(ps) {
  const state={RX:null,TX:null};
  for(const {data,us,dir} of ps){
    let s=state[dir];
    for(const x of data){
      if(x===2){s={us,bytes:[2],esc:false};continue}
      if(!s)continue;
      if(x===3){
        const b=Buffer.from([...s.bytes,3]);
        if(!s.esc && b.length>=12 && b[1]===0x48 && b.readUInt16BE(2)+9===b.length)
          yield {us:s.us,dir,b};
        s=null;continue;
      }
      if(s.esc){if(!escapes.has(x)){s=null;continue} s.bytes.push(escapes.get(x));s.esc=false}
      else if(x===127)s.esc=true;
      else s.bytes.push(x);
      if(s.bytes.length>65544)s=null;
    }
    state[dir]=s;
  }
}
function decode(ps){
  const rows=[],requests=new Map(), groups=[];
  for(const {us,dir,b} of frames(ps)){
    if(dir==='TX' && b.length>=69 && b.readUInt32BE(59)===0x18da1ef1 && b[63]===0x22){
      const n=b.readUInt32BE(51);
      if(n>=7 && n===b.readUInt32BE(55)&&59+n<=b.length-3){
        const key=b.subarray(63,59+n).toString('hex');
        requests.set(key,(requests.get(key)||0)+1);
      }
    }
    if(dir!=='RX'||b.length<96||b.readUInt32BE(50)!==0x18daf11e||b[54]!==0x62)continue;
    const len=b.readUInt32BE(42);
    if(len+53!==b.length || (len-5)%38!==0)continue;
    const g={};
    for(let off=55;off<b.length-3;off+=38){
      g[b.readUInt16BE(off)]=b.subarray(off+6,off+38);
    }
    const time=new Date(Math.floor(us/1000)).toISOString();
    const ids=[];for(let k=55;k<b.length-3;k+=38)ids.push(b.readUInt16BE(k).toString(16));
    groups.push({time,ids,g});
    if(!g[0x24d0] && !g[0x24d3] && !g[0x2480])continue;
    const row={utc:time,group:ids.join(' ')};
    const word=(id,i)=>g[id].readInt16BE(i*2);
    function series(id,names,first,scale){
      if(!g[id])return;
      names.forEach((key,i)=>row[key]=word(id,first+i)/scale);
    }
    if(g[0x2480]){
      const a=i=>word(0x2480,i);
      Object.assign(row,{torque_Nm:a(1)/100,idle_target_rpm:a(3),engine_rpm:a(11),
        tcm_V:a(9)/100,clutch_C:a(10),slip_rpm:a(4),actuator_C:a(12),board_C:a(13),intake_C:a(14),coolant_C:a(15)});
    }
    series(0x24d0,['touch_long_mm','touch_medium_mm','touch_short_mm','command_mm','position_mm'],0,100);
    if(g[0x24d0]) row.position_minus_command_mm=(word(0x24d0,4)-word(0x24d0,3))/100;
    if(g[0x2490]){
      // Empirical labels for this TCM, based on alternating short maneuvers.
      const x=g[0x2490][1], y=g[0x2490][2];
      row.state_2490_hex='0x'+g[0x2490].subarray(1,3).toString('hex').toUpperCase();
      row.request_code=x;row.actual_code=y;
      row.gear_estimate=x!==y?'transition':({1:'1',2:'2',3:'3',4:'4',5:'5',6:'6',16:'R',24:'N'}[x]??'unknown');
    }
    series(0x24d3,['friction_1','friction_2','friction_3','friction_total','copy_1','copy_2','copy_3','copy_total'],0,1);
    series(0x24d1,['1','2','3','4','5','6','R','neutral'].map(x=>'selector_'+x+'_mm'),7,100);
    series(0x24d2,['1','2','3','4','5','6'].map(x=>'sync_'+x+'_mm'),0,100);
    series(0x24d5,['1','2','3','4','5','6','R'].map(x=>'gap_'+x+'_mm'),0,100);
    rows.push(row);
  }
  return {rows,groups,requests};
}
module.exports={decode,frames};
if(require.main===module){
  const {him}=require('./paths.cjs');
  const latest=dir=>fs.readdirSync(dir).filter(x=>/^iShift-\d+-\d+\.pcap$/.test(x)).sort().map(x=>path.join(dir,x)).at(-1);
  const src=process.argv[2]||latest('.')||latest(him);
  if(!src)throw Error('Pass a USBPcap file');
  const {rows,groups,requests}=decode(parse(src));
  if(!rows.length)throw Error('No supported i-SHIFT responses');
  const cols=[...new Set(rows.flatMap(r=>Object.keys(r)))];
  const dst=path.join(path.dirname(src),path.parse(src).name+'.decoded.csv');
  fs.writeFileSync(dst,[cols.join(','),...rows.map(r=>cols.map(c=>r[c]??'').join(','))].join('\r\n')+'\r\n');
  console.log(dst,rows.length,'records',groups.length,'responses',Object.fromEntries(requests));
  const live=rows.filter(r=>r.position_mm!=null&&r.tcm_V!=null);
  console.log(live.length,'live samples',live[0]?.utc,live.at(-1)?.utc);
  console.log('Last live sample',live.at(-1));
}
