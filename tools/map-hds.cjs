// Read local HDS tables. IDs are specific to HDS PC 3.104.024 and this vehicle.
// Positions include the 4/6 support bytes after the two-byte DID.
const fs=require("fs"),base="C:/GenRad/DiagSystem/Data/",[b,s,m,ru]=["Values","Strings","Messages_ENG","Messages_RUS"].map(f=>fs.readFileSync(base+f)),u=(o,a=b)=>a.readUInt32LE(o),w=(o,a=b)=>a.readUInt16LE(o),str=(o,a=s)=>a.toString("latin1",o,a.indexOf(0,o)),msg=i=>i< u(0,m)?str(u(8+i*4,m),m):"?",t=Array.from({length:w(0)},(_,i)=>({n:u(2+i*40),p:u(6+i*40),name:str(10+i*40,b)}));
for(let [i,x] of t.entries()){x.size=((t[i+1]?.p??b.length)-x.p)/x.n};
const rec=(i,j=0)=>b.subarray(t[i].p+j*t[i].size,t[i].p+(j+1)*t[i].size),hex=a=>a.toString('hex');
const words=a=>Array.from({length:a.length/2},(_,i)=>w(2*i,a)),row=(i,j)=>words(rec(i,j)),each=(i,fn)=>{for(let j=0;j<t[i].n;j++)fn(row(i,j),j,rec(i,j))};
const key=i=>str(u(0,rec(1,i))),nm=(i,j,k=0)=>str(u(k,rec(i,j))),sigs=[],refs=[],cv=[];
each(47,([a,b,c])=>(refs[a]??=[]).push(b));
each(49,([a,b])=>cv[a]=b);
each(42,(x,i)=>sigs.push({i,k:nm(42,i,2),id:x[5],msg:msg(x[5]),x,p:refs[i],c:cv[i]}));
const pids=q=>q.p?.map(p=>row(35,p).slice(2))??[],did=q=>pids(q)[0]?.[3].toString(16),float=(a,i)=>a.readFloatLE(i),flt=(i,j)=>float(rec(i,j),2);
const ids=['2480','2481','2490','24d0','24d1','24d2','24d3','24d5','2610','2612','2668','2611','2660','2661','2664','2613','2666','2662','2663','2665','2670','266f'],sel=sigs.filter(q=>[35,180].includes(q.x[0])&&ids.includes(did(q)));
const cf=[],mp=[],en=[],fmt=[],rus=i=>i<u(0,ru)?new TextDecoder("windows-1251").decode(ru.subarray(u(8+i*4,ru),ru.indexOf(0,u(8+i*4,ru)))):"?";
each(15,([k],j,r)=>(cf[k]??=[]).push(+float(r,2).toPrecision(7)));
each(16,([k],j,r)=>(mp[k]??=[]).push([float(r,2),+float(r,6).toPrecision(7)]));
each(17,([k],j,r)=>(en[k]??=[]).push([float(r,2),float(r,6),msg(w(10,r))]));
each(72,([k,j])=>fmt[k]=row(71,j));

const engine='NE VSP ECT ECT2A IAT MAP GAIR CLV BARO ABSTH RELTH APP APP1 APPS1 APP2 APPS2 RELTHW THO THICMD TH-1 TH-2 MDUTYF THREQCRU DBWRLY RDBWRLY XILAF LAMBDA LAMBDA_AFR CMDEQRAT/KCMD KLAF KLAFAVE FSS HTCNT SVO2 SHTCNT ISO2HT IDLING FC FCDEC VB IG1LVL ELD ACGF ACGL ACGC ACTLGEAR VNC CRTMSW BKSW BKPD ACS ACRP ACC STS RSTRCNT2 STENCAN STENHWP STENHWEN STENHW STEN STRCNT2 RSTRCNT STRCNT SCS OPSWR LCMD LACT LIFT VTS RVTS EOP OILT LOIL CNDOLVL TOUT IG KNRTD NLSMPL KIGKREF KIGKREFE DPCS WARN DSTMIL SVSCMD SVM FLR FANH FANL IMBLIZ TRGIDL KCREND CNLHSTAT0 NEORMAX CF119S TW86INI TA86INI DEXEC67S1 TCAT CMFIRE MFCYL NMFACYL1 NMFACYL2 NMFACYL3 NMFACYL4 NTDCA NMFBCYL1 NMFBCYL2 NMFBCYL3 NMFBCYL4 NTDCB DTDC DCRK NTDC NCRK CRMSW CRSETSW CRRESSW CRCANCELSW CEATSFT_CRMTCLS CRPL IALSTAT VTCSTP ELOAD'.split(' ').map(k=>sel.find(q=>q.x[0]===35&&q.k===k)),box=sel.filter(q=>q.x[0]===180&&q.x[4]<=120&&q.msg!=='?').sort((a,b)=>a.x[4]-b.x[4]),all=[...box,...engine];
const units={0:'',10:'V',20:'A',21:'mA',41:'kPa',80:'°C',100:'rpm',110:'s',112:'ms',120:'%',151:'km/h',171:'mm',172:'km',190:'°',201:'g/s',220:'Nm'};
const assert=require('assert/strict');
const result=[];
for(const q of all){
 if(['AMTVLDSSW','AMTSSW'].includes(q.k))continue; // unavailable on this TCM
 const pid=pids(q).filter(x=>x[3]!==65535);
 const [[offset,mask,,num]]=pid;
 assert(pid.every(([a,,,b],i)=>b===num&&a===offset+i)&&pid.length<=2,q.k);
 const c=q.c,name=q.k,ecu=q.x[0]===180?'TCM':'FI';
 let [factor,add]=cf[c]??[1,0],unit=units[q.x[9]]||'';
 const signed=!!mp[c];
 if(signed){assert([1190,781,2887,3245,420].includes(c));factor=[2887,3245].includes(c)?0.01:1;}
 if(name==='ABSTH')factor=100/255; // HDS displays % instead of the internal volts
 if(name==='ACRP'){unit='MPa';factor=.001}
 if(name==='XILAF')factor=1/256;
 if(name==='CMDEQRAT/KCMD')factor=0.0000305;
 let states=en[c]??[],bit=mask!==255&&(mask&(mask-1))===0;
 if(bit&&states.length)states=states.slice(0,2).map((x,j)=>[j,j,x[2]]);
 const key=ecu+'_'+name.replace(/[^A-Z0-9]/g,'_');
 const info=['TMGRREQ','TMGRACT'].includes(name)?'код 18 hex отображается в HDS как НЕТ, режим по SHFTRWN и SHFTRWR':name==='ACTLGEAR'?'сопоставить с TCM при движении':name==='CMDEQRAT/KCMD'?'приближение по шкале HDS, проверить в динамике':name==='MFCYL'?'маска цилиндров':q.x[0]===35&&['ELOAD','KCREND','VTCSTP','APP','VTS'].includes(name)?'вариант сигнала требует проверки при изменении':'';
 result.push({key,did:num.toString(16).toUpperCase(),offset,width:pid.length,mask,bit,signed,factor,add,unit,label:rus(q.id),states,info});
}
assert.equal(new Set(result.map(x=>x.key)).size,result.length);
fs.writeFileSync(require('node:path').join(__dirname,'../profiles/signals.json'),JSON.stringify(result,null,1));
console.log('Mapped',result.length,'TCM',result.filter(x=>x.key.startsWith('TCM')).length);

