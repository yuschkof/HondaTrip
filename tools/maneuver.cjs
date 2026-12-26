// Offline report for this specific capture, timestamps in UTC+4.
const fs=require('node:fs'), assert=require('node:assert/strict');
const {him,reports}=require('./paths.cjs'),path=require('node:path');
const stem='iShift-20261226-115613';
const {rows,requests}=require('./decode.cjs').decode(require('./usb.cjs').parse(path.join(him,stem+'.pcap')));
const live=rows.filter(r=>r.tcm_V!=null&&r.position_mm!=null);
assert.equal(live.length,218);
assert.equal(requests.get('222490248024d0248124d1'),218);
const data=live.map(r=>[Date.parse(r.utc)+14400000,r.gear_estimate,r.command_mm,r.position_mm,r.position_minus_command_mm,r.engine_rpm,r.slip_rpm,r.clutch_C,r.tcm_V,r.state_2490_hex]);
const runs=data.filter(r=>['1','R'].includes(r[1]));
assert.equal(runs.length,37);
assert.equal(runs.filter(r=>Math.abs(r[4])<=0.10).length,35);
assert.equal(data[28][4],-1.33);
assert.equal(data[29][4],0.02);
assert(live.every(r=>[r.touch_short_mm,r.touch_medium_mm,r.touch_long_mm].every(v=>v===9.37)));
const page=`<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>i-SHIFT • 26 декабря • манёвры</title>
<style>
body{margin:0;background:#eef3f6;color:#172b40;font:15px/1.45 'Segoe UI',sans-serif;font-variant-numeric:tabular-nums}
main{max-width:1100px;margin:24px auto;padding:0 14px}section{background:white;padding:16px 20px;border-radius:14px;margin:14px 0}
h1{margin:4px 0;font-size:26px}small{letter-spacing:.08em;color:#41627a;font-weight:650}button{border:1px solid #c6d6e2;border-radius:7px;background:white;padding:7px 11px;margin:3px 3px 3px 0;cursor:pointer;color:inherit}
button[aria-pressed=true]{background:#15364f;color:white}#read{background:#edf4fa;padding:10px;border-radius:7px;margin:10px 0}svg{width:100%;display:block;touch-action:pan-y}text{font:13px 'Segoe UI',sans-serif;fill:#486078}.title{font-weight:bold;fill:#163548;font-size:15px}input{width:100%;accent-color:#12659a}p{margin:8px 0}#plot{overflow:auto}svg{min-width:730px}
</style><main><small>HONDA CIVIC FK2 &nbsp; / &nbsp; 26.12.2026 &nbsp; / &nbsp; UTC+4</small>
<h1>i-SHIFT · Три смены направления</h1>
<p>В 35 из 37 замеров с предполагаемой первой или задней передачей положение сцепления отличалось от команды максимум на 0,10 мм. Это описание замеров, заводской допуск неизвестен.</p>
<section><div id="buttons"></div><div id="read"></div><div id="plot"><svg viewBox="0 0 1010 540" aria-label="Сцепление, обороты и температура по времени"></svg></div>
<input type="range" aria-label="Выбрать замер"><p>Ведите по графику или двигайте ползунок. Точки — замеры. Линии прерваны при паузах свыше 1,5 с. Буквы и цифры над графиком — предполагаемые режимы, ↔ — переход.</p></section>
<section><b>Первая смена направления · 11:56:44,963</b>
<p>Команда 14,41 мм, положение 13,08 мм. Через 0,748 с положение уже 14,43 мм при той же команде. На двух следующих сменах между последним замером первой и первым замером перехода или задней прошло 2,34 и 2,50 с. Сравнить их в той же фазе нельзя.</p>
<p>После манёвров в 11:57:34,313 на предполагаемой нейтрали команда изменилась до 2,70 мм, положение до 1,90 мм. Следующий замер через 2,49 с — 14,37 и 14,39 мм. Причину по записи определить нельзя.</p>
<p>Все три точки касания остались на 9,37 мм. Показание температуры сцепления выросло с 66 до 84 °C, к концу записи снизилось до 81 °C. Данных о движении с полностью замкнутым сцеплением под нагрузкой нет.</p></section></main>
<script>
const d=${JSON.stringify(data)},svg=document.querySelector('svg'),slider=document.querySelector('input'),out=document.querySelector('#read');
const ranges=[['Манёвры',17,73,28],['1-й цикл',17,39,28],['2-й цикл',39,56,46],['3-й цикл',56,66,61],['После остановки',65,76,71],['Все 218 замеров',0,217,28]];
let start,end,X;
const time=i=>new Date(d[i][0]).toISOString().slice(11,23).replace('.',','),num=(v,n=2)=>v.toFixed(n).replace('.',','),gear=i=>d[i][1]==='transition'?'↔':d[i][1];
function pick(i){
 slider.value=i;
 const [t,g,c,p,e,r,s,h,v,raw]=d[i];
 out.textContent=time(i)+'  ·  '+gear(i)+'? ('+raw+')  ·  Команда '+num(c)+'  ·  Факт '+num(p)+'  ·  Разница '+num(e)+' мм  ·  '+r+' / '+s+' об/мин  ·  '+h+' °C  ·  '+num(v)+' В';
 document.querySelector('#cursor').setAttribute('transform','translate('+X(i)+' 0)');
}
function draw(k){
 const [,a,b,i]=ranges[k];start=a;end=b;slider.min=a;slider.max=b;
 document.querySelectorAll('button').forEach((btn,n)=>btn.setAttribute('aria-pressed',String(n===k)));
 X=j=>62+920*(d[j][0]-d[a][0])/(d[b][0]-d[a][0]);
 let h='';
 const line=(x,y,u,v,c)=>'<line x1="'+x+'" y1="'+y+'" x2="'+u+'" y2="'+v+'" stroke="'+c+'"/>';
 const label=(x,y,t,cl='',color='')=>'<text x="'+x+'" y="'+y+'" class="'+cl+'" style="fill:'+color+'" text-anchor="middle">'+t+'</text>';
 for(let j=a;j<=b;j++){
   if(b-a<70||j===a||gear(j)!==gear(j-1))h+=label(X(j),17,gear(j),'',gear(j)==='R'?'#9d4e00':'#126282');
 }
 const charts=[[56,110,[0,5,10,15],[[2,'Команда, мм','#bb5400'],[3,'Положение, мм','#006a9f']]],
 [207,75,[-1.5,-0.75,0,0.75],[[4,'Факт минус команда, мм','#894496']]],
 [323,87,[400,700,1000,1300],[[5,'Двигатель, об/мин','#007965'],[6,'Проскальзывание, об/мин','#a44365']]],
 [452,58,[65,75,85],[[7,'Температура сцепления, °C','#a34b14']]]];
 for(const [top,height,ticks,lines] of charts){
  const y=v=>top+height*(ticks.at(-1)-v)/(ticks.at(-1)-ticks[0]);
  for(let v of ticks) h+=line(62,y(v),982,y(v),'#dce6ed')+label(32,y(v)+4,String(v).replace('.',','));
  for(const [n,[idx,name,c]] of lines.entries()){
   h+=label(185+n*270,top-12,name,'title',c);
   let path='';
   for(let j=a;j<=b;j++){
    let x=X(j),v=y(d[j][idx]);
    path+=(j===a||d[j][0]-d[j-1][0]>1500?'M':'L')+x+' '+v+' ';
    h+='<circle cx="'+x+'" cy="'+v+'" r="'+(b-a>70?1.5:n?2.2:3.4)+'" fill="'+c+'"/>';
   }
   h+='<path fill="none" stroke="'+c+'" stroke-width="1.6" d="'+path+'"/>';
  }
 }
 let prev=-100;
 for(let j=a;j<=b;j++)if(X(j)-prev>103){h+=label(X(j),533,time(j).slice(0,8));prev=X(j)}
 svg.innerHTML=h+'<g id="cursor">'+line(0,21,0,513,'#203849')+'</g>';pick(i);
}
ranges.forEach(([name],k)=>{let b=document.createElement('button');b.textContent=name;b.onclick=()=>draw(k);document.querySelector('#buttons').append(b)});
slider.oninput=()=>pick(+slider.value);
svg.onpointermove=e=>{let r=svg.getBoundingClientRect(),x=(e.clientX-r.left)*1010/r.width,i=start;while(i<end&&x>(X(i)+X(i+1))/2)i++;pick(i)};
draw(0);
</script></html>`;
new Function(page.split('<script>')[1].split('</script>')[0]);
fs.writeFileSync(path.join(reports,stem+'.html'),page);
console.log('Verified session and saved report');
