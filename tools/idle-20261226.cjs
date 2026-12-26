const fs=require('fs'),path=require('node:path'),{load,save}=require('./expanded.cjs');
const {him,trips,reports}=require('./paths.cjs');
const files=fs.readdirSync(him).filter(f=>/^iShift-20261226-\d+\.pcap$/.test(f))
  .concat(fs.readdirSync(trips).filter(f=>/^Honda-20261226-\d+-\d+\.csv$/.test(f)).map(f=>'Trips/'+f))
  .sort((a,b)=>a.split('-')[2].localeCompare(b.split('-')[2]));
const by=files.map((file,i)=>load(path.join(file.startsWith('Trips/')?trips:him,path.basename(file))).map(r=>({...r,t:Date.parse(r.utc),i}))),all=by.flat(),tm=r=>new Date(r.t+14400000).toISOString().slice(11,23),round=x=>+x.toFixed(3),stats=z=>{z=z.filter(x=>x!=null&&x!==''&&isFinite(x)).map(Number).sort((a,b)=>a-b);return [z.length,...[0,.05,.5,.95,1].map(k=>z[Math.round(k*(z.length-1))]),round(z.reduce((a,b)=>a+b,0)/z.length)]},rng=(a,k)=>stats(a.map(x=>x[k])).slice(1,6).join('/'),E=all.filter(r=>r.FI_NE!=null),T=all.filter(r=>r.TCM_NEW!=null),M=all.filter(r=>r.FI_CMFIRE!=null),B=all.filter(r=>r.FI_TRGIDL!=null);
const long=E.filter(r=>r.i===6&&r.FI_IDLING==='ON'),match=(r,arr,dt)=>arr.filter(x=>x.i===r.i&&x.t>=r.t&&x.t-r.t<=dt)[0],pairs=long.map(r=>({...r,other:match(r,B,3000)})).filter(r=>r.other),base=pairs.filter(r=>r.other.FI_TRGIDL===670&&r.other.FI_FANH==='OFF'&&r.other.FI_FANL==='OFF'&&r.FI_ACC==='OFF'),warm=E.filter(r=>r.FI_IDLING==='ON'&&r.FI_VSP===0&&r.FI_APP===0&&r.FI_ACTLGEAR==='Neutral'),standing=T.filter(r=>['FL','FR','RL','RR'].every(s=>r['TCM_NWHL'+s]===0)&&r.TCM_APSAMT===0&&r.lever==='N'&&r.gear_request_raw===24&&r.gear_actual_raw===24&&r.TCM_NEW<850&&r.TCM_CLTPOSACT!=null),stable=standing.filter(r=>r.TCM_CLTPOSRQ>=14);
const assert=require('assert');
assert.deepStrictEqual([all.length,T.length,warm.length,M.length,pairs.length,base.length,standing.length,stable.length],[2218,799,238,238,222,200,593,586]);
const anchors=standing.filter(r=>r.TCM_CLTPOSRQ<14).filter((r,i,a)=>!i||r.t-a[i-1].t>3000);
const events=anchors.map(r=>T.filter(x=>r.i===x.i&&x.t>=r.t-3800&&x.t<=r.t+4800));
const rev=T.filter(r=>r.i===6&&tm(r)>='12:30:28'&&tm(r)<'12:30:46');
const fields=(rows,keys)=>rows.map(r=>[tm(r),...keys.split(' ').map(k=>r[k])]);
const engine=pairs.map(r=>[tm(r),r.FI_NE,r.other.FI_TRGIDL,r.FI_ECT,r.FI_ECT2A,r.other.FI_ELOAD,tm(r.other),r.other.FI_FANH]);
const chartData={events:events.map(z=>fields(z,'TCM_VBAMT TCM_CLTPOSACT TCM_CLTPOSRQ TCM_NEW')),engine,rev:fields(rev,'TCM_NEW TCM_APSAMT TCM_CLTPOSACT')};
assert(events.length===5&&events[2].some(x=>x.TCM_VBAMT===11.67));
const included=new Set([...warm,...pairs.map(r=>r.other),...M,...standing,...events.flat(),...rev,...all.filter(r=>r.STFT_pct)]);
const output=all.filter(r=>included.has(r)).map(r=>{
 const {t,i,...row}=r;
 return {file:files[i],local_time:tm(r),PGM_idle:warm.includes(r)?1:0,TCM_idle:standing.includes(r)?1:0,clutch_event:events.findIndex(z=>z.includes(r))+1,...row}
});
save(path.join(reports,'Idle-20261226.csv'),output);
const inventory=by.map((z,i)=>'<tr><td>'+files[i]+'</td><td>'+tm(z[0]).slice(0,8)+' – '+tm(z.at(-1)).slice(0,8)+'</td><td>'+z.length+'</td><td>'+warm.filter(x=>x.i===i).length+'</td><td>'+standing.filter(x=>x.i===i).length+'</td></tr>').join('');
const html=`<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Civic FK2 · Холостой ход · 26 декабря</title>
<style>
*{box-sizing:border-box}body{background:#f1f4f6;color:#142d3b;margin:0;font:16px/1.55 Segoe UI,Arial,sans-serif;font-variant-numeric:tabular-nums}main{width:min(100%,1040px);margin:auto;padding:25px 14px 60px}section,header{background:white;padding:clamp(15px,3.5vw,36px);margin-bottom:18px;border-radius:18px}header{background:#102f42;color:white}small,.light{color:#526974;font-size:14px}header small{color:#92e2d5;letter-spacing:1.6px;font-weight:600}h1,h2,h3{line-height:1.18;margin:8px 0 18px}h1{font-size:clamp(30px,5vw,46px)}h2{font-size:26px}h3{margin-top:25px;font-size:19px}p{margin:10px 0}a{color:#006d72}strong{color:#994118}header strong{color:#ffcc98}.row{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:12px;margin-top:24px}.row div{border-top:1px solid #ffffff44;padding-top:12px;color:#cddde3;font-size:14px}.row b{display:block;font-size:26px;color:white}table{border-collapse:collapse;font-size:14px;width:100%}td,th{text-align:left;border-bottom:1px solid #dce6eb;padding:7px 10px}th{color:#466372;background:#f2f6f8}.scroll{overflow:auto}button{padding:8px 13px;border:1px solid #bdd2d9;border-radius:7px;background:white;color:#183a4b;font:inherit;font-size:14px;margin:3px 6px 4px 0;cursor:pointer}button[aria-pressed=true]{background:#163c52;color:white}svg{width:100%;display:block;touch-action:pan-y;cursor:crosshair}svg text{fill:#45606e;font:13px Segoe UI,Arial,sans-serif}.legend{font-size:14px;font-weight:600;margin:12px 0 0}.legend span{margin-right:18px}.readout{background:#ecf5f5;color:#123f46;padding:10px 14px;font-size:14px;border-radius:7px;min-height:45px}details{margin-top:20px}summary{cursor:pointer;font-weight:600}li{margin:7px 0}aside{border-left:4px solid #de823d;padding:10px 14px;background:#fff6ed;margin:17px 0} @media print{section,header{padding:10px}body{background:white}header{print-color-adjust:exact}svg{break-inside:avoid}button[aria-pressed=false]{display:none}} 
</style>
<main><header><small>HONDA CIVIC FK2　/　i-SHIFT　/　26.12.2026</small>
<h1>На холостом ходу</h1>
<p>Двигатель держит заданные обороты. У коробки стоит перепроверить <strong>одно низкое показание напряжения</strong> в момент движения привода сцепления.</p>
<div class="row"><div><b>11,67 В</b>минимум на блоке i-SHIFT</div><div><b>671 об/мин</b>медиана при цели 670</div><div><b>9,37 мм</b>три значения точки касания</div></div></header>
<section><small>01　/　i-SHIFT</small><h2>Что произошло в 12:12:39</h2>
<p>При неподвижных колёсах и нулевом сигнале педали газа блок запросил перемещение сцепления с 14,37 до 3,24 мм. По мере движения привода напряжение в данных коробки снизилось с 13,91 до 13,19 и затем до <strong>11,67 В</strong>. В следующем ответе через 0,98 с снова было 13,91 В.</p>
<div id="buttons"></div><div id="clutch"></div>
<p class="light">Выберите эпизод и наведите указатель на график или используйте стрелки после щелчка. Точки показывают ответы блока. Линии соединяют отсчёты для наглядности. Между ними значения неизвестны.</p>
<div class="scroll"><table><tr><th>Время</th><th>Питание TCM</th><th>Команда</th><th>Положение</th><th>об/мин</th></tr>
<tr><td>12:12:38,819</td><td>13,91 В</td><td>14,37 мм</td><td>14,38 мм</td><td>756</td></tr>
<tr><td>12:12:39,297</td><td>13,19 В</td><td>10,44 мм</td><td>12,73 мм</td><td>756</td></tr>
<tr><td>12:12:39,733</td><td><strong>11,67 В</strong></td><td>3,24 мм</td><td>9,10 мм</td><td>709</td></tr>
<tr><td>12:12:40,714</td><td>13,91 В</td><td>14,37 мм</td><td>14,39 мм</td><td>759</td></tr></table></div>
<p>Среди 799 ответов с напряжением TCM во всех режимах медиана 14,05 В, границы 5-го и 95-го процентилей — 13,85 и 14,20 В. Ниже 12 В оказался один отсчёт. В <a href="../trips/Honda-20261226-121232-921.csv">исходном CSV</a> ему соответствуют байты 04 8F поля 2480. Рычаг в N до и после этого отсчёта, в самом ответе положение рычага не передавалось.</p>
<p>Блок двигателя показывал 14,0 В в 12:12:37,850 и 12:12:45,379. Между этими замерами у него нет показания напряжения. Пока неизвестно, что происходило на клеммах аккумулятора, сколько длилось снижение и было ли оно локальным.</p>
<aside>В <a href="../../docs/HDS.md">архиве HDS</a> за 29 марта 2026 года у i-SHIFT был P0562, низкое напряжение питания. Это повод проверить повторяемость. Текущий статус старой ошибки по этой записи не установлен.</aside>
<h3>Как ведёт себя привод</h3>
<p>В нейтрали зафиксированы пять эпизодов со снижением команды ниже 14 мм. После каждого фактическое положение вернулось к 14,39–14,40 мм. В 585 из 586 отсчётов с командой от 14 мм расхождение не превышало 0,05 мм. Медиана абсолютной разницы — 0,02 мм. Это описание выборки, не заводской допуск.</p>
<p>Исключение в 11:49:32,585 попало на обратный ход. Команда уже 14,37 мм, положение ещё 2,02 мм. Через 0,76 с измерено 14,40 мм. Частоты опроса мало для оценки времени срабатывания или заедания.</p>
<p>Краткосрочная, средняя и долгосрочная точки касания совпадали во всех 801 ответах с этими полями. Все три признака обучения имели значение Learnt в 702 ответах. По постоянству значений нельзя оценить остаточный ресурс диска или пробуксовку при разгоне.</p></section>
<section><small>02　/　PGM-FI　·　12:17:26 – 12:29:09</small><h2>Два подъёма оборотов при охлаждении</h2>
<p>На длинном участке в нейтрали педаль газа была отпущена, компрессор кондиционера выключен. При температуре 103 °C дважды появились команды вентиляторам. Показание электрической нагрузки поднималось примерно с 17,5 до 35–36 А. Цель возрастала с 670 до 710–720 об/мин.</p>
<div id="ranges"></div><div id="motor"></div>
<p>В 12:25:18 обороты достигли 790, в 12:28:15 — 775. В следующих замерах уже 713 и 711 об/мин. После снятия нагрузки видны 658 и 662 об/мин с возвратом к цели. В обоих циклах температура первого датчика затем опустилась до 96 °C. Такая повторяемость связывает оба подъёма с изменением нагрузки.</p>
<p class="light">222 замера, медианный интервал 3,61 с. Цель, команды вентиляторов и ELD опрошены на 0,24–1,94 с позже оборотов. Время каждого пакета видно под графиком. Пересчёт ELD в амперы требует независимой сверки.</p>
<h3>Работа при цели 670 об/мин</h3>
<p>В 198 из 200 замеров без команд вентиляторам и компрессору разница с целью не превышала 10 об/мин. В начале участка при цели 710 об/мин двигатель тоже держался вблизи неё.</p>
<table><tr><th>Показатель</th><th>Медиана</th><th>5-й – 95-й процентиль</th></tr>
<tr><td>Обороты, об/мин</td><td>671</td><td>665–676</td></tr>
<tr><td>Давление во впуске, кПа</td><td>26</td><td>25–26</td></tr>
<tr><td>Расход воздуха, г/с</td><td>1,84</td><td>1,72–1,91</td></tr>
<tr><td>Время впрыска, мс</td><td>2,552</td><td>2,532–2,584</td></tr>
<tr><td>Лямбда</td><td>1,001</td><td>0,996–1,009</td></tr></table>
<p>Во всех 238 отобранных замерах PGM-FI регулирование смеси было замкнутым. Максимальная разница заданного и фактического угла дросселя составила 0,06°. В 16 отдельных ответах OBD из HondaTrip краткосрочная коррекция от −4,69 до +0,78 %, долгосрочная от −4,69 до −3,13 %. Они относятся к коротким проверкам на месте, в том числе с подгазовкой.</p>
<h3>Что со счётчиками пропусков</h3>
<p>С 11:46:38 до 12:35:27 во всех 238 ответах группы 2663 поле CMFIRE оставалось равным 5, маска MFCYL — 00000001 (первый цилиндр). Оба набора текущих счётчиков для четырёх цилиндров оставались нулевыми. Рост пропусков за время наблюдений не зарегистрирован. По этой маске нельзя датировать события или отнести все пять к первому цилиндру.</p></section>
<section><small>03　/　ВНЕ УСТОЙЧИВОГО ХОЛОСТОГО ХОДА</small><h2>Отдельный подъём до 1 275 об/мин</h2>
<p>В 12:30:29–33 блок коробки видел небольшое нажатие газа. В 12:30:37–40 его показание педали было нулевым, а обороты выросли с 931 до 1 275 и к 12:30:42 снизились до 738. Рычаг стоял в N, сцепление оставалось около 14,39 мм.</p>
<div id="rev"></div>
<p>В тот момент опрашивалась коробка. Между ответами можно пропустить короткое нажатие, а синхронных данных дросселя двигателя нет. Причина подъёма не установлена. Этот участок исключён из расчёта стабильности оборотов двигателя.</p></section>
<section><small>04　/　СЛЕДУЮЩАЯ ЗАПИСЬ</small><h2>Что сравнить в поездке</h2>
<ol><li>Начать запись на стоянке и оставить минуту обычного холостого хода для сравнения. Если получится записать холодный пуск, проверить изменения счётчиков по цилиндрам.</li>
<li>На обычных троганиях и переключениях 1→2 сопоставить команду и ход привода, обороты двигателя и вала, передачу и питание TCM. Если почувствуется рывок, после парковки отметить примерное время и условия.</li>
<li>При повторных провалах питания сопоставить TCM с независимой быстрой записью напряжения на аккумуляторе в сервисе. Проверить питание и массу блока. Разнесённые по времени замеры двигателя могут пропустить короткий провал.</li></ol>
<details><summary>Исходные файлы и отбор данных</summary>
<p>Десять файлов за 26 декабря 2026 года. Время ноутбука UTC+4. Запись с перерывами. В 2 218 группах ответов есть также манёвры и подгазовки. Повторные выгрузки и пустые журналы исключены.</p>
<div class="scroll"><table><tr><th>Файл</th><th>Интервал</th><th>Группы</th><th>ХХ двигателя</th><th>ХХ коробки</th></tr>${inventory}</table></div>
<p>Для двигателя требовались признак холостого хода, N, нулевая скорость и педаль. Для коробки — N по рычагу, коды запроса и факта 24, все четыре скорости колёс и педаль равны нулю, менее 850 об/мин и доступное положение сцепления. Порог аналитический. Для графиков взяты также соседние ответы, включая те, где рычаг не опрашивался. Эпизоды разделены интервалом более 3 с между снижениями команды.</p>
<p>Поля извлечены локальным декодером по таблицам HDS. Отдельные преобразования не проверены независимыми измерениями. Неполные пакеты оставлены без заполнения пропусков. Число замеров не равно длительности режима.</p></details>
<p><a href="Idle-20261226.csv">Выборка CSV с исходными метками времени</a>　·　<a href="../../profiles/Honda-signals.csv">Справочник сигналов</a></p></section></main><script>
const data=${JSON.stringify(chartData)}, el=id=>document.getElementById(id), fmt=x=>String(x).replace('.',','), clock=s=>Date.parse('2026-12-26T'+s+'Z');
function plot(id,rows,panels,focus,read){
 const root=el(id),W=Math.max(350,root.clientWidth),L=42,R=W-44,H=W>560?128:110,first=clock(rows[0][0]),span=clock(rows.at(-1)[0])-first;
 const X=r=>L+(R-L)*(clock(r[0])-first)/span;
 const group=(a,b,c)=>'<line x1="'+a+'" x2="'+b+'" y1="'+c+'" y2="'+c+'" stroke="#dfe7ea"/>';
 let html='';
 for(const [min,max,lines] of panels){
 html+='<div class="legend">'+lines.map(([k,n,c])=>'<span style="color:'+c+'">● '+n+'</span>').join('')+'</div>';
 const Y=v=>10+(max-v)*(H-20)/(max-min);
 let s='<svg viewBox="0 0 '+W+' '+(H+19)+'">';
 for(let v of [min,(min+max)/2,max])s+=group(L,R,Y(v))+'<text x="34" text-anchor="end" y="'+(Y(v)+4)+'">'+fmt(v)+'</text>';
 const count=Math.min(rows.length,Math.max(3,Math.floor(W/115)));
 for(let i=0;i<count;i++){const r=rows[Math.round(i*(rows.length-1)/(count-1))];s+='<text x="'+X(r)+'" y="'+(H+13)+'" text-anchor="middle">'+r[0].slice(0,8)+'</text>'}
 for(let [k,n,c] of lines){
 s+='<polyline fill="none" stroke="'+c+'" stroke-width="1.9" points="'+rows.map(r=>X(r)+','+Y(r[k])).join(' ')+'"/>';
 s+=rows.map(r=>'<circle fill="'+c+'" cx="'+X(r)+'" cy="'+Y(r[k])+'" r="'+(rows.length>60?1.7:3)+'"/>').join('');
 }
 html+=s+'<line class="pointer" y1="3" y2="'+H+'" stroke="#192f43" stroke-dasharray="3 3"/></svg>';
 }
 root.tabIndex=0;root.innerHTML=html+'<div class="readout"></div>';
 function show(i){focus=i;root.querySelectorAll('.pointer').forEach(p=>{for(let a of ['x1','x2'])p.setAttribute(a,X(rows[i]))});root.lastChild.textContent=read(rows[i])}
 root.onpointermove=e=>{let rect=root.getBoundingClientRect(),x=(e.clientX-rect.left)*W/rect.width;show(rows.reduce((a,r,i)=>Math.abs(X(r)-x)<Math.abs(X(rows[a])-x)?i:a,0))};
 root.onkeydown=e=>{if(['ArrowRight','ArrowLeft'].includes(e.key)){e.preventDefault();show(Math.max(0,Math.min(rows.length-1,focus+(e.key==='ArrowRight'?1:-1))))}};
 show(focus);
}
const teal='#007b74',orange='#ba5317',blue='#325fb1';
let idx=2,scope=0;
function buttons(id,labels,selected,change){el(id).innerHTML='';labels.forEach((label,i)=>{let b=document.createElement('button');b.textContent=label;b.setAttribute('aria-pressed',i===selected);b.onclick=()=>change(i);el(id).appendChild(b)})}
function drawC(){
 buttons('buttons',['11:49:31','11:57:33','12:12:39','12:30:46','12:33:57'],idx,i=>{idx=i;drawC()});
 let z=data.events[idx];plot('clutch',z,[[11,15,[[1,'Питание TCM, В',orange]]],[0,16,[[2,'Положение, мм',teal],[3,'Команда, мм',blue]]]],z.findIndex(r=>r[1]===Math.min(...z.map(x=>x[1]))),r=>r[0]+'　·　'+fmt(r[1])+' В　·　положение '+fmt(r[2])+' мм　·　команда '+fmt(r[3])+' мм　·　'+r[4]+' об/мин')
}
function drawE(){
 buttons('ranges',['11 мин 43 с','Первый цикл','Второй цикл'],scope,i=>{scope=i;drawE()});
 let z=scope===0?data.engine:scope===1?data.engine.slice(145,168):data.engine.slice(200);
 plot('motor',z,[[640,800,[[1,'Обороты, об/мин',teal],[2,'Цель, об/мин',blue]]],[84,106,[[3,'Температура ОЖ 1, °C',orange],[4,'Температура ОЖ 2, °C',teal]]],[10,40,[[5,'Электрическая нагрузка, А',blue]]]],z.findIndex(r=>r[1]>770),r=>r[0]+'　·　'+r[1]+' об/мин　·　ОЖ '+r[3]+' / '+r[4]+' °C　｜　'+r[6]+'　·　цель '+r[2]+'　·　'+fmt(r[5])+' А　·　FANH '+r[7])
}
function draw(){drawC();drawE();plot('rev',data.rev,[[600,1300,[[1,'Обороты по TCM, об/мин',teal]]],[0,1,[[2,'Педаль по TCM, °',orange]]]],data.rev.findIndex(r=>r[1]===1275),r=>r[0]+'　·　'+r[1]+' об/мин　·　газ '+fmt(r[2])+'°　·　сцепление '+fmt(r[3])+' мм')}
draw();window.addEventListener('resize',draw);
</script></html>`;
fs.writeFileSync(path.join(reports,"Idle-20261226.html"),html);
console.log(output.length,"rows",html.length,"chars");

