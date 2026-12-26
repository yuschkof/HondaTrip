// Expand only the observed data lists, omitting identification and unrelated USB traffic.
const fs=require('fs'),path=require('path'),defs=require('../profiles/signals.json');
const {parse}=require('./usb.cjs'),{frames}=require('./decode.cjs');
const by=Object.groupBy(defs,f=>f.did);
function value(f,p){
 let n=0;
 for(let j=0;j<f.width;j++){
  let i=f.offset+j-(p.length===36?4:6);
  if(i<0||f.offset+j>=p.length||!(p[i>>3]&(128>>(i%8))))return '';
  n=n*256+(p[f.offset+j]&f.mask);
 }
 if(f.bit)n=+!!n;
 if(f.signed)n=n<<16>>16;
 if(f.key==='FI_MFCYL')return n.toString(2).padStart(8,'0');
 if(f.states.length)return f.states.find(([a,b])=>a<=n&&n<=b)?.[2]??'raw_'+n;
 return +(n*f.factor+f.add).toFixed(6);
}
function expand(r){
 if(r[0]!==98)return;
 let out={},ids=[],pos=1;
 while(pos<r.length){
  const did=r.subarray(pos,pos+2).toString('hex').toUpperCase(),len=did.startsWith('24')||did==='266F'?36:54;
  if(!by[did]||pos+2+len>r.length)return;
  const p=r.subarray(pos+2,pos+2+len);
  for(let f of by[did])out[f.key]=value(f,p);
  pos+=2+len;ids.push(did);
 }
 if(!ids.length)return;
 if(out.TCM_TMGRREQ!==undefined){
  out.gear_request_raw=r[ids.indexOf('2490')*38+8];
  out.gear_actual_raw=r[ids.indexOf('2490')*38+9];
  out.lever=out.TCM_SHFTRWN==='ON'?'N':out.TCM_SHFTRWR==='ON'?'R':out.TCM_SHFTRWD==='ON'?'D':'?';
 }
 return {ids:ids.join(' '),...out};
}
function load(file){
 let rows=[];
 if(file.endsWith('.pcap')){
  for(let {us,b,dir} of frames(parse(file))){
   if(dir!=='RX'||b.length<96||![0x18daf11e,0x18daf110].includes(b.readUInt32BE(50)))continue;
   let data=expand(b.subarray(54,-3));if(data)rows.push({utc:new Date(us/1000).toISOString(),...data});
  }
 }else{
  let [head,...lines]=fs.readFileSync(file,'utf8').trimEnd().split(/\r?\n/);
  for(let line of lines){
   const cells=line.split(',');
   const r=Object.fromEntries(head.split(',').map((k,i)=>[k,cells[i]]));
   if(r.status!=='OK')continue;
   const x=expand(Buffer.from(r.response_hex,'hex'));
   if(x)rows.push({utc:r.utc_received,...x});
   else if(r.request_hex.startsWith('01'))rows.push({utc:r.utc_received,ids:r.request_hex,...Object.fromEntries(Object.entries(r).slice(27,38))});
  }
 }
 return rows;
}
function save(file,rows){
 const cols=Array.from(new Set(rows.flatMap(r=>Object.keys(r))));
 const cell=x=>/[",\r\n]/.test(x)?'"'+String(x).replaceAll('"','""')+'"':x??'';
 fs.writeFileSync(file,'\uFEFF'+[cols.join(','),...rows.map(r=>cols.map(c=>cell(r[c])).join(','))].join('\r\n')+'\r\n');
}
if(require.main===module){
 let all=[];
 for(const file of process.argv.slice(2)){
  let rows=load(file);all.push(...rows);
  const dir=path.join(path.dirname(file),'Expanded');fs.mkdirSync(dir,{recursive:true});
  save(path.join(dir,path.parse(file).name+'.csv'),rows);
  console.log(file,rows.length,'packets',defs.filter(f=>rows.some(r=>r[f.key]!=null&&r[f.key]!=='')).length,'fields');
 }
 const catalog=defs.map(f=>{
  const z=new Set(all.map(r=>r[f.key]).filter(v=>v!=null&&v!==''));
  return {'Колонка':f.key,'Сигнал HDS':f.label,'Единица':f.unit,'DID':f.did,'Байт после DID (с нуля)':f.offset,'Байт всего':f.width,'Маска':'0x'+f.mask.toString(16),'Значений в выборке':z.size,'Наблюдение':!z.size?'Нет измерений':z.size===1?'Не менялся':'Менялся','Примечание':f.info};
 });
 if(all.length)save(path.join(__dirname,'../profiles/Honda-signals.csv'),catalog);
}
module.exports={load,save,expand,value};
