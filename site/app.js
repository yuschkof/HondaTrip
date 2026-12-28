'use strict';
const $ = id => document.getElementById(id);
const data = JSON.parse($('data').textContent);
const repo = 'https://github.com/yuschkof/HondaTrip';
const tabs = ['signals', 'faults', 'guide'];
const encode = encodeURIComponent;
const escapeText = value => String(value).replace(/[&<>"']/g, c => ({
  '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;'
})[c]);
const query = $('query');
const params = new URLSearchParams(location.search);
let ru = (params.get('lang') || navigator.language).toLowerCase().startsWith('ru');
const t = (en, russian) => ru ? russian : en;
const local = pair => pair[Number(ru)];
const norm = s => s.toLowerCase().replace(/ё/g,'е').replace(/[\s_–-]+/g,'');
const labels = {signals:['Parameters','Параметры'],faults:['Fault codes','Коды ошибок'],guide:['Research & guides','Разборы и инструкции']};
const groups = {Cluster:['Instruments','Приборы'],HVAC:['Climate','Климат']};
const title = g => groups[g] ? local(groups[g]) : g;
const popular = ['TCM_CLTMP','TCM_ECLAMT','TCM_CLTPOSRQ','TCM_CLTPOSACT','TCM_TMGRACT','TCM_VBAMT','TCM_TPLONG'];
const stages = [['Gear ends','Положения передач'],['Synchronizers','Синхронизаторы'],['TP1 / TP2','TP1 / TP2'],['Friction','Трение'],['TP3','TP3']];
const allowed = 'P0504 P0512 P0780 P0942 P19E6 P19E7 P19E8 P19E9 P19EA P19FA P19FB P19FC P19FD P19FE P19FF P2786 P2787 U0100 U0103 U0155 U0401 U0404 U1261 U1400 U1401 U1402 U1403 U1404 U1405'.split(' ');
const exceptions = [allowed,allowed.filter(x=>x!=='P19FC'),allowed.filter(x=>!['P19FC','P19E6','P2787'].includes(x)),['P19E7'],[]];
const records = new Map();
for (const tab of tabs) for (const row of data[tab]) {
  records.set(row.id,{row,tab});
  row.index = norm([row.id,row.group,...(groups[row.group]||[]),row.did,row.code,...row.name,...(row.body||[]),...(row.paragraphs||[]).flat(),...(row.links||[])].join(' '));
}
const href = (tab,id='') => '#'+tab+(id?'/'+encode(id):'');
function link(id) {
  const {tab,row} = records.get(id);
  const caption = tab==='guide'?local(row.name):(row.code||id);
  return '<a class="pill" href="'+href(tab,id)+'">'+escapeText(caption)+'</a>';
}
let active, selected, group='', limit=40, stage=3;
const isMobile = matchMedia('(max-width: 780px)');
function language() {
  document.documentElement.lang=t('en','ru');
  document.querySelector('h1').textContent=t('i-SHIFT reference','Справочник i-SHIFT');
  $('download').textContent=t('Get Android app','Скачать APK')+' ↗';
  $('download').title='H-Shift '+data.tag;
  query.placeholder=t('Search codes, parameters and guides','Поиск по кодам, параметрам и статьям');
  query.setAttribute('aria-label',query.placeholder);
  $('tabs').setAttribute('aria-label',t('Reference sections','Разделы справочника'));
  $('study').hidden=!ru;
  $('hints').innerHTML=t('Try','Например')+' '+['i-SHIFT-P19E7','TCM_CLTMP','learning'].map(link).join(' ')+
    t(' <a class="pill" href="research.html" hreflang="ru">Simulators (RU) →</a>','');
  for (const l of ['en','ru']) $(l).setAttribute('aria-pressed',String(l===document.documentElement.lang));
  $('notice').textContent='H-Shift '+data.tag+' · '+t('Independent project. Not affiliated with Honda.','Независимый проект. Не связан с Honda.');
  $('sources').textContent=t('Sources and limits','Источники и ограничения');
}
function changeLanguage(val) {
  ru=val;
  const url=new URL(location.href);
  url.searchParams.set('lang',t('en','ru'));
  history.replaceState(null,'',url);
  language();
  paint();
}
const searchRows = () => {
  const words=query.value.trim().split(/\s+/).map(norm).filter(Boolean);
  const key=norm(query.value);
  function rank(x){
    if(key && [x.id,x.code,x.did].some(s=>s&&norm(s)===key))return -100;
    if(key && norm(local(x.name)).includes(key))return -50;
    if(popular.includes(x.id))return popular.indexOf(x.id);
    return 10;
  }
  return Object.fromEntries(tabs.map(tab=>[tab,data[tab].filter(x=>words.every(w=>x.index.includes(w))).sort((a,b)=>rank(a)-rank(b))]));
};
function showRow(row,chosen) {
  const key = row.code || (active==='signals'?row.id:row.group);
  return '<a class="entry" href="'+href(active,row.id)+'" '+(chosen?'aria-current="page"':'')+'><span><strong>'+
    escapeText(local(row.name))+'</strong><small>'+escapeText(key)+(active==='guide'?'':' &nbsp;·&nbsp; '+title(row.group))+
    '</small></span><span class="unit">'+escapeText(row.unit||'')+'</span><span class="chev" aria-hidden="true">›</span></a>';
}
function field(k,v) {
  return '<div><dt>'+escapeText(k)+'</dt><dd>'+escapeText(v)+'</dd></div>';
}
function detail(row) {
  let body='';
  if(active==='signals') {
    body='<p>'+escapeText(local(row.body))+'</p><dl>'+field(t('Signal','Сигнал'),row.id)+field(t('System','Система'),title(row.group))+
         field(row.group==='OBD-II'?'OBD-II PID':t('Group','Группа'),row.did);
    if(row.unit)body+=field(t('Unit','Единица'),row.unit);
    if(row.low!=null||row.high!=null){
      body+=field(t('Profile limits','Границы профиля'),(row.low??'…')+' – '+(row.high??'…')+' '+row.unit);
    }
    body+='</dl>';
    if(row.meta.length) {
      const [start,width,mask,factor,add]=row.meta;
      body+='<details><summary>'+t('Signal layout','Расположение в ответе')+'</summary><dl>'+
        field(t('Offset after group ID','Смещение после кода группы'),start)+field(t('Width in bytes','Длина в байтах'),width)+
        field(t('Mask','Маска'),'0x'+mask.toString(16).toUpperCase())+field(t('Scale','Множитель'),+factor.toPrecision(7))+field(t('Offset in units','Слагаемое'),add)+'</dl></details>';
    }
  } else if(active==='faults') {
    body='<dl>'+field(t('Code','Код'),row.code)+field(t('System','Система'),title(row.group))+'</dl>';
    if(row.group==='i-SHIFT'){
      const matches=stages.filter((_,i)=>exceptions[i].includes(row.code)).map(local);
      body+='<h3>'+t('Exceptions during learning','Исключения при обучении')+'</h3><p>'+
        (matches.length?t('Listed by HDS after these stages — ','В списке исключений HDS после этапов — ')+matches.join(', '):t('No matching exception in the five checks studied.','Нет в списках исключений пяти изученных проверок.'))+'</p>'+link('exceptions');
    }
    body+='<p class="note">'+t('A catalog entry does not establish a fault or confirm direct scan support. Check the reporting module.','Запись в каталоге не подтверждает неисправность или поддержку прямого чтения. Сверь блок, который сообщил код.')+'</p>';
  } else {
    body=row.paragraphs.map(p=>'<p>'+escapeText(local(p))+'</p>').join('');
    if(row.id==='exceptions') {
      body+='<div class="stage"><label for="stage">'+t('Learning stage','Этап обучения')+'</label><select id="stage">'+
      stages.map((x,i)=>'<option value="'+i+'" '+(i===stage?'selected':'')+'>'+local(x)+' · '+exceptions[i].length+'</option>').join('')+
      '</select><div id="codes" aria-live="polite"></div></div>';
    }
    if(row.id==='shifts')body+='<figure><div class="meter" aria-hidden="true"><b>53%</b><b>47%</b></div><figcaption>'+
      t('125 already engaged · 109 with one mismatch','125 уже включены · 109 с одним расхождением')+'</figcaption></figure>';
    if(row.id==='firmware')body+='<dl>'+[['3160','I-shift P0919'],['3260','EU Civic 1.8 i-SHIFT'],['3360','TBD']].map(([a,b])=>field('28125-RPJ-'+a,b)).join('')+'</dl>';
    if(row.id==='sources')body+='<div class="references">'+[
      [repo+'/tree/main/profiles','H-Shift · '+t('Public catalogs','Открытые профили')],
      [repo+'/blob/main/site/README.md',t('Research methods and coverage','Методы исследования и охват')],
      ['https://8g.hondaclub.cz/files/service_bulletin/Tips_09.pdf','Honda UK · Hints & Tips 09 (2011)'],
      ['https://8g.hondaclub.cz/files/service_bulletin/HUK000000000844.pdf','Honda UK · Service News (2006)']
    ].map(([url,name])=>'<a href="'+url+'">'+name+' ↗</a>').join('')+'</div>';
  }
  const section = {simulators:'overview',firmware:'shifts',shifts:'shifts',learning:'hds',
    heat:'thermal',friction:'friction',TCM_CLTMP:'thermal',TCM_FRCOEFGA:'internals',TCM_TPLONG:'friction'}[row.id];
  if(section)body+='<a class="pill" href="research.html#'+section+'" hreflang="ru">'+
    t('Interactive i-SHIFT study (RU)','Интерактивное исследование i-SHIFT')+' →</a>';
  const related=active==='guide'?row.links:data.guide.filter(x=>x.links.includes(row.id)).map(x=>x.id);
  if(related.length)body+='<h3>'+t('Related entries','Связанные материалы')+'</h3><div class="links">'+related.map(link).join('')+'</div>';
  return '<div class="detail-top"><span class="eyebrow">'+escapeText(row.code||row.group)+'</span><button id="share">'+t('Copy link','Скопировать ссылку')+'</button></div>'+
    '<h2 tabindex="-1">'+escapeText(local(row.name))+'</h2>'+body;
}
function paint(choose=false) {
  const previous=document.querySelector('.list')?.scrollTop||0;
  const all=searchRows();
  if(choose){
    const exact=tabs.find(tab=>all[tab].some(x=>[x.code,x.id].some(s=>s&&norm(s)===norm(query.value))));
    active=exact||(all[active].length?active:tabs.find(k=>all[k].length))||active;
    history.replaceState(null,'',href(active));
  }
  $('tabs').innerHTML=tabs.map(tab=>'<a '+(active===tab?'aria-current="page"':'')+' href="'+href(tab)+'">'+local(labels[tab])+' <span>'+all[tab].length+'</span></a>').join('');
  const list=all[active];
  const filter=['',...new Set(data[active].map(x=>x.group))];
  const results=group?list.filter(x=>x.group===group):list;
  const position=results.findIndex(x=>x.id===selected);
  if(position>=limit)limit=position+1;
  const current=results[position]||results[0];
  document.title=(current&&selected?local(current.name):local(labels[active]))+' · H-Shift';
  const empty='<div class="empty"><h2>'+t('No matches here','Здесь ничего не найдено')+'</h2><p>'+t('Try another section or clear the filters.','Попробуй другой раздел или сбрось фильтры.')+'</p><button id="reset">'+t('Reset search','Сбросить поиск')+'</button></div>';
  const mobileDetail=isMobile.matches && selected && current;
  $('workspace').innerHTML='<section class="list" '+(mobileDetail?'hidden':'')+'><div class="toolbar"><select aria-label="'+t('System','Система')+'" id="filter">'+
    filter.map(g=>'<option '+(group===g?'selected':'')+' value="'+g+'">'+(g?title(g):t('All systems','Все системы'))+'</option>').join('')+
    '</select><span role="status">'+t('Results','Найдено')+' &nbsp;'+results.length+'</span></div>'+
    (results.length?results.slice(0,limit).map(x=>showRow(x,current===x&&!isMobile.matches)).join(''):empty)+
    (results.length>limit?'<button id="more">'+t('Show more','Показать ещё')+'</button>':'')+'</section>'+
    (current&&(!isMobile.matches||mobileDetail)?'<article>'+(mobileDetail?'<a class="back" href="'+href(active)+'">← '+local(labels[active])+'</a>':'')+detail(current)+'</article>':'');
  if(!choose && (selected || limit>40))document.querySelector('.list').scrollTop=previous;
  $('filter').onchange=e=>{group=e.target.value;resetSelection();paint();$('filter').focus()};
  if($('reset'))$('reset').onclick=()=>{query.value='';group='';resetSelection();paint();query.focus()};
  if($('more'))$('more').onclick=()=>{const old=limit;limit+=40;paint();document.querySelectorAll('.entry')[old]?.focus()};
  if($('share'))$('share').onclick=async e=>{
    const url=new URL(location.href);
    url.hash=href(active,current.id);
    url.searchParams.set('lang',t('en','ru'));
    try{await navigator.clipboard.writeText(url.href);e.target.textContent=t('Copied','Скопировано')}
    catch{window.prompt(t('Copy this link','Скопируй ссылку'),url.href)}
  };
  if($('stage')){
    const update=()=>{stage=Number($('stage').value);$('codes').innerHTML=exceptions[stage].map(x=>link('i-SHIFT-'+x)).join(' ')||t('No listed exceptions','Нет известных исключений')};
    $('stage').onchange=update;
    update();
  }
}
function resetSelection(){
  selected='';limit=40;
  history.replaceState(null,'',href(active));
}
function route(scroll=false){
  const [tab,key]=location.hash.slice(1).split('/');
  let id;
  try{id=decodeURIComponent(key||'')}catch{id=''}
  if(!tabs.includes(tab)){query.value='';group=''}
  const next=tabs.includes(tab)?tab:'signals';
  if(active!==next){group='';limit=40}
  active=next;
  selected=records.get(id)?.tab===active?id:'';
  if(selected){
    const row=records.get(selected).row;
    if(group&&row.group!==group)group='';
    if(!query.value.trim().split(/\s+/).every(w=>row.index.includes(norm(w))))query.value='';
  }
  paint();
  if(selected && !isMobile.matches){
    const list=document.querySelector('.list'), entry=list.querySelector('[aria-current]');
    if(entry && (entry.offsetTop<list.scrollTop+64 || entry.offsetTop+entry.offsetHeight>list.scrollTop+list.clientHeight)){
      list.scrollTop=Math.max(0,entry.offsetTop-list.clientHeight/3);
    }
  }
  if(scroll){
    if(selected)document.querySelector('article h2')?.focus({preventScroll:true});
    if(isMobile.matches||$('tabs').getBoundingClientRect().top<0)$('tabs').scrollIntoView();
  }
}
$('en').onclick=()=>changeLanguage(false);
$('ru').onclick=()=>changeLanguage(true);
query.oninput=()=>{group='';limit=40;selected='';paint(true)};
$('search').onsubmit=e=>{e.preventDefault();document.querySelector('.entry')?.click()};
window.addEventListener('hashchange',()=>route(true));
isMobile.addEventListener('change',()=>paint());
document.addEventListener('keydown',e=>{
  if(e.key==='/'&&!e.ctrlKey&&!e.metaKey&&document.activeElement!==query){e.preventDefault();query.focus();query.select()}
});
language();
route();
