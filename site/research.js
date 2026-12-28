'use strict';
const APP_DATA = JSON.parse(document.getElementById('data').textContent);
const BUNDLE = APP_DATA.bundle;
const DIDS = APP_DATA.dids;
const escapeText = value => String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');


// ---------- 1. SHIFT MAPS & SIMULATOR ----------
const mapSelect = document.getElementById('mapSelect');
const cmpSelect = document.getElementById('cmpSelect');
const btnShowUp = document.getElementById('btnShowUp');
const btnShowDn = document.getElementById('btnShowDn');
let showUp = true, showDn = true;

BUNDLE.maps.forEach((m, idx) => {
  const opt = document.createElement('option');
  opt.value = idx;
  opt.textContent = `${m.id} — ${m.title} (${m.v3360.addr})`;
  mapSelect.appendChild(opt);
});

const UP_COLORS = ['#195ca3', '#008371', '#966200', '#bd4511', '#ae2666'];
const DN_COLORS = ['#133963', '#06564b', '#6e5100', '#80330d', '#781447'];
const COL_LABELS = ['1→2','2→3','3→4','4→5','5→6','2→1','3→2','4→3','5→4','6→5'];

function interpMap(mObj, colIdx, pedalPct) {
  const rawY = pedalPct * 255 / 100;
  const ys = mObj.y;
  const g = mObj.grid;
  if (rawY <= ys[0]) return g[0][colIdx];
  if (rawY >= ys[ys.length - 1]) return g[ys.length - 1][colIdx];
  for (let i = 0; i < ys.length - 1; i++) {
    if (rawY >= ys[i] && rawY <= ys[i + 1]) {
      const span = ys[i + 1] - ys[i];
      if (span === 0) return g[i][colIdx];
      const t = (rawY - ys[i]) / span;
      return g[i][colIdx] + t * (g[i + 1][colIdx] - g[i][colIdx]);
    }
  }
  return g[0][colIdx];
}

function interpBrk(brkObj, gear, brkY) {
  // X = [2,3,4,5,6] -> col = gear - 2
  const col = Math.max(0, Math.min(4, gear - 2));
  const ys = brkObj.y;
  const g = brkObj.grid;
  if (brkY <= ys[0]) return g[0][col];
  if (brkY >= ys[ys.length - 1]) return g[ys.length - 1][col];
  for (let i = 0; i < ys.length - 1; i++) {
    if (brkY >= ys[i] && brkY <= ys[i + 1]) {
      const t = (brkY - ys[i]) / (ys[i + 1] - ys[i]);
      return g[i][col] + t * (g[i + 1][col] - g[i][col]);
    }
  }
  return g[0][col];
}

function getBrkForMap(mapId) {
  const link = { T2:'BRK_BASE', T1:'BRK_T1', T3:'BRK_T3', T4:'BRK_T4', T5:'BRK_T5', T6:'BRK_T6', T7:'BRK_T7', T8:'BRK_T8' };
  const bid = link[mapId] || 'BRK_BASE';
  return BUNDLE.braking.find(b => b.id === bid) || BUNDLE.braking[0];
}

function evalDecision(mObj, brkObj, speed, pedalPct, gear, braking, brkY) {
  // Exact C166 priority from 0x15A74 (cal[0x89A31] = 2):
  // 1) Check downshift first
  let dnThr = null, upThr = null;
  let nextGear = gear;
  let reason = 'Удержание передачи';
  if (gear > 1) {
    dnThr = braking ? interpBrk(brkObj, gear, brkY) : interpMap(mObj, gear + 3, pedalPct);
    if (speed < dnThr) {
      nextGear = gear - 1;
      reason = braking ? `Понижение при торможении (< ${dnThr.toFixed(1)} км/ч)` : `Понижение (< ${dnThr.toFixed(1)} км/ч)`;
    }
  }
  // 2) Only if not braking, check upshift (0x15A80)
  if (!braking && nextGear < 6) {
    upThr = interpMap(mObj, nextGear - 1, pedalPct);
    if (speed >= upThr) {
      nextGear = nextGear + 1;
      reason = `Повышение (≥ ${upThr.toFixed(1)} км/ч)`;
    }
  } else if (braking) {
    upThr = null;
  }
  return { nextGear, reason, dnThr, upThr };
}

const FW_PROFILES = {
  m2007_L050: {
    name: '28125-RPJ-L050 (2007 MY · заводская)',
    hasBin: false,
    tone: 'warn',
    badge: '<span class="badge-inline b-unk">unknown · нет .rwd · ECU.mdb + отзывы</span>',
    style: 'Базовая конвейерная настройка 2007 года — ранняя экономия, резкие переходы, склонность к «клевкам» на 1–2–3 передачах.',
    diff: 'Исходная заводская версия ветки 2007 MY (в ECU.mdb: <em>Initial calibration for Mass-produ.</em>). Именно после неё вышли 4 поколения исправлений.',
    note: 'Файла <code>28125-RPJ-L050.rwd</code> нет в локальном пакете 2018 года, поэтому на графике показана финальная 3360 без выдуманного пунктира.'
  },
  m2007_3060: {
    name: '28125-RPJ-3060 (2007 MY · AMT Update)',
    hasBin: false,
    tone: 'warn',
    badge: '<span class="badge-inline b-unk">unknown · нет .rwd · ECU.mdb</span>',
    style: 'Спокойная городская езда — ранняя сервисная правка заводской логики переключений и калибровки.',
    diff: '<strong>Что изменилось после L050:</strong> первое сервисное обновление 2007 MY (в ECU.mdb: <em>AMT Update</em>, заменяет <code>L050</code>). Точные байты карт неизвестны без .rwd.',
    note: 'Файла <code>28125-RPJ-3060-M1.rwd</code> нет на диске — кривые на графике отображают финальную 3360.'
  },
  m2007_3160: {
    name: '28125-RPJ-3160 (2007 MY · Ноя 2008 · запись с FK2)',
    hasBin: false,
    tone: 'warn',
    badge: `<span class="badge-inline b-seen">${APP_DATA.live3160.length} живых точек из shifts.csv</span> <span class="badge-inline b-unk">unknown · нет .rwd</span>`,
    style: 'Консервативная городская настройка 2008 года — по записи <code>shifts.csv</code> переключает раньше порогов T2 у 3360: <code>1→2</code> на 19–26, <code>2→3</code> на 34–38, <code>3→4</code> на 48–50, <code>4→5</code> на 60–64, <code>5→6</code> на 76–81 км/ч, а торможение <code>3→2</code> только на 29 км/ч (против 37 в 3360).',
    diff: '<strong>Что изменилось после 3060:</strong> в ECU.mdb официально описана как <em>I-shift P0919</em> — фикс ложных ошибок и таймаутов положения нейтрали актуатора переключения (заменяет <code>L050</code> и <code>3060</code>).',
    note: `<strong>На графике показаны данные ${APP_DATA.live3160.length} реальных переключений с FK2 на 3160</strong> (кружки — повышения, ромбики — понижения) поверх сплошных линий <code>RPJ-3360</code>.`
  },
  m2007_3260: {
    name: '28125-RPJ-3260 (2007 MY · Фев 2012 · AS Software)',
    hasBin: false,
    tone: 'warn',
    badge: '<span class="badge-inline b-unk">unknown · нет .rwd · ECU.mdb + форум</span>',
    style: 'Универсальный спокойный и предсказуемый город — коробка перестала «подтыкать» слишком ранние передачи и стала ровнее реагировать на газ.',
    diff: '<strong>Что изменилось после 3160:</strong> в ECU.mdb описана как <em>06-08MY 1.8 EU CIVIC i-SHIFT AS Software</em> (вышла одновременно с <code>3250</code> и <code>3170</code>). По отзывам Одинокого кота и клуба, именно это поколение убрало постоянную «работу педалью газа» для помощи роботу.',
    note: 'Файла <code>28125-RPJ-3260-M1.rwd</code> нет на диске (заменена финальной 3360 в сентябре 2013).'
  },
  v3360_only: {
    name: '28125-RPJ-3360 (2007 MY · Сен 2013 · финальная)',
    hasBin: true,
    tone: 'good',
    badge: '<span class="badge-inline b-seen">seen · полный .rwd разобран 100%</span>',
    style: '<strong>Бодрый город + уверенная трасса:</strong> самые высокие городские пороги среди исследованных версий дорестайла. Мотор R18A2 держится в зоне тяги (5→6 только с 85 км/ч на малом газе), нет «клевков» на 2-й, увереннее торможение двигателем.',
    diff: '<strong>Что изменилось к финалу (доказано по таблицам vs 3350/3270):</strong> подняты все городские пороги T2 (<code>23/40/55/69/85 км/ч</code>), выровнена ось педали газа, усилено торможение двигателем (<code>3→2</code> с 37 км/ч, <code>6→5</code> с 82 км/ч), перенастроены подъёмы <code>T3..T7</code> и <strong>вдвое смягчено смыкание 2-й передачи</strong> (<code>0x86E1C</code>: <code>80→35..40</code>). Прямо ставится поверх <code>3160</code>.',
    note: 'Отображаются сплошные линии <strong>RPJ-3360</strong> без пунктира сравнения.'
  },
  v3350: {
    name: 'Сравнение: RPJ-3360 (2007 MY) vs RPJ-3350 (2006 MY · финал)',
    hasBin: true,
    tone: '',
    badge: '<span class="badge-inline b-seen">seen · оба .rwd разобраны 100%</span>',
    style: '<strong>RPJ-3350 (2006 MY):</strong> ранние переключения в городе, переход на 6-ю уже на <strong>64 км/ч</strong> (<code>20/33/42/52/64</code>), резкая ступенька педали и жёсткое смыкание 2-й передачи (<code>80</code> в <code>0x86E1C</code>).',
    diff: '<strong>Чем 3360 отличается от 3350 (347 изменённых байт калибровок при 100% одинаковом коде):</strong> 3360 поднимает 5→6 с 64 до 85 км/ч, сглаживает педаль, вдвое смягчает сцепление на 2-й передаче (<code>80→35..40</code>) и раньше сбрасывает передачи при торможении.',
    note: 'Пунктир на графике и зелёно-жёлтые Δ в таблице — точное побайтовое сравнение <strong>3360 vs 3350</strong>.'
  },
  v3270: {
    name: 'Сравнение: RPJ-3360 (2007 MY) vs RPJ-3270 (2008 MY · финал)',
    hasBin: true,
    tone: '',
    badge: '<span class="badge-inline b-seen">seen · оба .rwd разобраны 100%</span>',
    style: '<strong>RPJ-3270 (2008 MY):</strong> «золотая середина» для спокойного плавного города — мягкое сцепление уже как в 3360 (<code>35..40</code> на 2-й), но переключения в D раньше (<code>20/35/47/56/75 км/ч</code>), а карты подъёмов T3..T7 — старые.',
    diff: '<strong>Чем 3360 отличается от 3270 (281 байт отличий):</strong> в 3360 ещё выше городская T2 (+5..+10 км/ч, 5→6 с 85 вместо 75), более плавная ось газа, переработаны карты подъёмов/динамики <code>T3..T7</code> и дополнительно подправлены 3 таблицы сцепления (<code>0x86608, 0x86678, 0x869BA</code>).',
    note: 'Пунктир на графике и Δ в таблице — точное побайтовое сравнение <strong>3360 vs 3270</strong>.'
  },
  v4050_d: {
    name: 'Сравнение: RPJ-3360 (2007 MY) vs RPJ-4050 Normal D (2009 рестайл)',
    hasBin: true,
    tone: '',
    badge: '<span class="badge-inline b-seen">seen · оба .rwd разобраны 100%</span>',
    style: '<strong>RPJ-4050 Normal D (2009 MY):</strong> комфортный спокойный город (пороги вверх <code>20/35/47/56/75</code> как у 3270), но с <strong>повышенным сбросом 2→1 до 13 км/ч</strong> (вместо 6 км/ч на дорестайле) — реже пытается «вытянуть» в пробке со 2-й.',
    diff: '<strong>Отличия от дорестайла 3360:</strong> более новая сборка ПО <code>561781_093</code> (карты <code>10×11</code> по адресу <code>0x6E1DC</code>) специально под рестайл 2009 с кнопкой Sport. На дорестайл 2007 официально не ставится (в ECU.mdb привязана только к <code>L120</code>).',
    note: 'Пунктир на графике — реальная карта <code>RPJ-4050</code> (для T2 используется <code>0x6E1DC</code> Normal D, для T3..T8 — парные карты 4050).'
  },
  v4050_s: {
    name: 'Сравнение: RPJ-3360 (2007 MY) vs RPJ-4050 Sport S (2009 рестайл · Спорт)',
    hasBin: true,
    tone: '',
    badge: '<span class="badge-inline b-seen">seen · оба .rwd разобраны 100%</span>',
    style: '<strong>RPJ-4050 Sport S (2009 MY):</strong> полноценный <strong>спортивный режим</strong> — держит низкие передачи даже при лёгком газе (<code>2→3</code> с 54 км/ч, <code>3→4</code> с 85, <code>4→5</code> с 111, <code>5→6</code> с 138 км/ч!), рано скидывает вниз и крутит на <strong>+6 км/ч выше на полном газе</strong>.',
    diff: '<strong>Отличие от 3360:</strong> наглядно показывает, насколько высоко инженеры Honda сами готовы держать обороты R18A2 в заводской карте <code>0x6E264</code> — отличный ориентир для теоретического понимания пределов калибровки.',
    note: 'Пунктир на графике — реальная Sport-карта <code>0x6E264</code> из расшифрованной <code>28125-RPJ-4050-M1.rwd</code>.'
  }
};

function getCompareMapObj(m, cmpKey) {
  if (cmpKey === 'v3350') return m.v3350;
  if (cmpKey === 'v3270') return m.v3270;
  if (cmpKey === 'v4050_d' || cmpKey === 'v4050_s') {
    const idxMap = { T2: cmpKey === 'v4050_s' ? 1 : 0, T3: 2, T4: 3, T5: 4, T6: 5, T7: 6, T8: 7 };
    const i = idxMap[m.id];
    return i !== undefined ? BUNDLE.rpj4050_t1_t8[i] : BUNDLE.rpj4050_t1_t8[cmpKey === 'v4050_s' ? 1 : 0];
  }
  return null;
}

function renderShiftSection() {
  const m = BUNDLE.maps[+mapSelect.value];
  const cmpKey = cmpSelect.value;
  const prof = FW_PROFILES[cmpKey] || FW_PROFILES.v3350;
  const cmpObj = getCompareMapObj(m, cmpKey);

  // Sync quick buttons
  document.querySelectorAll('#verQuickBar .btn').forEach(b => b.setAttribute('aria-pressed', b.dataset.ver === cmpKey));
  btnShowUp.setAttribute('aria-pressed', showUp);
  btnShowDn.setAttribute('aria-pressed', showDn);

  // Render firmware profile card
  const vp = document.getElementById('verProfile');
  vp.className = 'callout ' + (prof.tone || '');
  vp.innerHTML =
    `<strong>${prof.name}</strong> ${prof.badge}<br>` +
    `<span style="display:block;margin-top:4px"><strong>Стиль вождения</strong> <span class="badge-inline b-inf">inferred</span> ${prof.style}</span>` +
    `<span style="display:block;margin-top:4px">${prof.diff}</span>` +
    `<span style="display:block;margin-top:4px;color:var(--muted)">${prof.note}</span>`;

  const badge = m.conf === 'seen'
    ? '<span class="badge-inline b-seen">seen · подтверждено кодом</span>'
    : '<span class="badge-inline b-inf">inferred · вывод по числам</span>';
  document.getElementById('mapMeta').innerHTML = `<strong>${escapeText(m.id)} · ${escapeText(m.title)}</strong> ${badge}<br>${escapeText(m.desc)}`;

  const limit = document.getElementById('mapLimit');
  const notes = [];
  if (cmpKey.startsWith('v4050')) {
    if (m.id === 'T1' || m.id.startsWith('EXTRA')) notes.push('Для этой карты у 4050 использована базовая D или Sport, выбранная выше.');
    if (document.getElementById('simBrk').checked) notes.push('Для 4050 симулятор использует тормозную карту 3360.');
  }
  if (m.id.startsWith('EXTRA')) notes.push('Для EXTRA используется базовая карта торможения.');
  limit.textContent = notes.join(' ');
  limit.hidden = !notes.length;

  // Draw SVG chart
  const svg = document.getElementById('shiftChart');
  const W = 680, H = 420, pad = { l: 48, r: 22, t: 22, b: 42 };
  const pw = W - pad.l - pad.r, ph = H - pad.t - pad.b;
  const xPos = spd => pad.l + (Math.min(250, spd) / 250) * pw;
  const yPos = pct => pad.t + ph - (pct / 100) * ph;

  let out = '';
  for (let s = 0; s <= 250; s += 25) {
    const x = xPos(s);
    out += `<line x1="${x}" y1="${pad.t}" x2="${x}" y2="${pad.t+ph}" stroke="var(--line)" stroke-width="1"/>`;
    out += `<text x="${x}" y="${H-16}" class="tick" fill="var(--muted)" font-size="12" text-anchor="middle">${s}</text>`;
  }
  for (let p = 0; p <= 100; p += 20) {
    const y = yPos(p);
    out += `<line x1="${pad.l}" y1="${y}" x2="${pad.l+pw}" y2="${y}" stroke="var(--line)" stroke-width="1"/>`;
    out += `<text x="${pad.l-8}" y="${y+4}" class="tick" fill="var(--muted)" font-size="12" text-anchor="end">${p}%</text>`;
  }
  out += `<text x="${pad.l+pw/2}" y="${H-2}" class="axis-title" fill="var(--muted)" font-size="12" text-anchor="middle">Скорость (км/ч)</text>`;
  out += `<text x="14" y="${pad.t+ph/2}" class="axis-title" fill="var(--muted)" font-size="12" text-anchor="middle" transform="rotate(-90 14 ${pad.t+ph/2})">Педаль газа (%)</text>`;

  function poly(mObj, col, color, dashed) {
    const pts = mObj.y.map((yv, r) => `${xPos(mObj.grid[r][col]).toFixed(1)},${yPos(yv*100/255).toFixed(1)}`).join(' ');
    return `<polyline fill="none" stroke="${color}" stroke-width="${dashed ? 1.6 : 2.5}" ${dashed ? 'stroke-dasharray="5 4" opacity="0.65"' : ''} points="${pts}"/>`;
  }

  for (let c = 0; c < 5; c++) {
    if (showUp) {
      if (cmpObj) out += poly(cmpObj, c, UP_COLORS[c], true);
      out += poly(m.v3360, c, UP_COLORS[c], false);
      const lx = xPos(m.v3360.grid[m.v3360.h - 1][c]);
      out += `<text x="${Math.min(W-16, lx)}" y="${pad.t - 6}" fill="${UP_COLORS[c]}" font-size="12" font-weight="700" text-anchor="middle">${COL_LABELS[c]}</text>`;
    }
    if (showDn) {
      if (cmpObj) out += poly(cmpObj, c + 5, DN_COLORS[c], true);
      out += poly(m.v3360, c + 5, DN_COLORS[c], false);
    }
  }

  // Overlay recorded RPJ-3160 shifts when m2007_3160 is selected!
  if (cmpKey === 'm2007_3160') {
    APP_DATA.live3160.forEach(pt => {
      const [gFrom, gTo, vsp, aps] = pt;
      const isUp = gTo > gFrom;
      if (isUp && !showUp) return;
      if (!isUp && !showDn) return;
      const col = isUp ? UP_COLORS[Math.max(0, Math.min(4, gFrom - 1))] : DN_COLORS[Math.max(0, Math.min(4, gTo - 1))];
      const px = xPos(vsp), py = yPos(aps);
      if (isUp) {
        out += `<circle cx="${px.toFixed(1)}" cy="${py.toFixed(1)}" r="3.2" fill="${col}" stroke="white" stroke-width="0.8" opacity="0.88"><title>3160 живой лог: ${gFrom}→${gTo} · ${vsp} км/ч · газ ${aps}%</title></circle>`;
      } else {
        out += `<rect x="${(px-2.6).toFixed(1)}" y="${(py-2.6).toFixed(1)}" width="5.2" height="5.2" transform="rotate(45 ${px.toFixed(1)} ${py.toFixed(1)})" fill="${col}" stroke="white" stroke-width="0.8" opacity="0.82"><title>3160 живой лог: ${gFrom}→${gTo} · ${vsp} км/ч · газ ${aps}%</title></rect>`;
      }
    });
  }

  // Current simulator point
  const spd = +document.getElementById('simSpd').value;
  const ped = +document.getElementById('simPed').value;
  const cx = xPos(spd), cy = yPos(ped);
  out += `<line x1="${cx}" y1="${pad.t}" x2="${cx}" y2="${pad.t+ph}" stroke="var(--accent)" stroke-width="1" opacity="0.7"/>`;
  out += `<line x1="${pad.l}" y1="${cy}" x2="${pad.l+pw}" y2="${cy}" stroke="var(--accent)" stroke-width="1" opacity="0.7"/>`;
  out += `<circle cx="${cx}" cy="${cy}" r="5.5" fill="var(--accent)" stroke="#fff" stroke-width="1.5"/>`;
  svg.innerHTML = out;

  // Simulator calculation
  const gear = +document.getElementById('simGear').value;
  const braking = document.getElementById('simBrk').checked;
  const brkY = +document.getElementById('simBrkY').value;
  document.getElementById('brkRow').hidden = !braking;
  document.getElementById('simSpdLbl').textContent = `${spd} км/ч`;
  document.getElementById('simPedLbl').textContent = `${ped} %`;
  document.getElementById('simGearLbl').textContent = `${gear}-я передача`;
  document.getElementById('simBrkYLbl').textContent = `${brkY}`;

  const brkPair = getBrkForMap(m.id);
  const d6 = evalDecision(m.v3360, brkPair.v3360, spd, ped, gear, braking, brkY);
  document.getElementById('dec3360').textContent = d6.nextGear === gear ? `${gear} (держит)` : `${gear} → ${d6.nextGear}`;
  document.getElementById('dec3360').style.color = d6.nextGear > gear ? 'var(--green)' : d6.nextGear < gear ? 'var(--amber)' : 'var(--text)';
  document.getElementById('dec3360Info').textContent =
    `${d6.reason}. Пороги: вниз ${d6.dnThr !== null ? d6.dnThr.toFixed(0) : '—'} / вверх ${d6.upThr !== null ? d6.upThr.toFixed(0) : '—'} км/ч`;

  const cmpTitles = {
    v3350: 'RPJ-3350 (2006)',
    v3270: 'RPJ-3270 (2008)',
    v4050_d: 'RPJ-4050 D (2009)',
    v4050_s: 'RPJ-4050 Sport (2009)',
    v3360_only: 'Только RPJ-3360',
    m2007_3260: 'RPJ-3260 (2007)',
    m2007_3160: 'RPJ-3160 (2007 · авто)',
    m2007_3060: 'RPJ-3060 (2007)',
    m2007_L050: 'RPJ-L050 (2007 · завод)'
  };
  document.getElementById('decCmpTitle').textContent = cmpTitles[cmpKey] || cmpKey;
  if (cmpObj) {
    const brkCmp = (cmpKey === 'v3350' || cmpKey === 'v3270') ? brkPair[cmpKey] : brkPair.v3360;
    const dC = evalDecision(cmpObj, brkCmp, spd, ped, gear, braking, brkY);
    document.getElementById('decCmp').textContent = dC.nextGear === gear ? `${gear} (держит)` : `${gear} → ${dC.nextGear}`;
    document.getElementById('decCmp').style.color = dC.nextGear > gear ? 'var(--green)' : dC.nextGear < gear ? 'var(--amber)' : 'var(--text)';
    document.getElementById('decCmpInfo').textContent =
      `${dC.reason}. Пороги: вниз ${dC.dnThr !== null ? dC.dnThr.toFixed(0) : '—'} / вверх ${dC.upThr !== null ? dC.upThr.toFixed(0) : '—'} км/ч`;
  } else if (cmpKey === 'v3360_only') {
    document.getElementById('decCmp').textContent = 'Финал 2007';
    document.getElementById('decCmp').style.color = 'var(--green)';
    document.getElementById('decCmpInfo').textContent = 'Выбери 3350 / 3270 / 4050 для живого сравнения пунктиром.';
  } else if (cmpKey === 'm2007_3160') {
    document.getElementById('decCmp').textContent = `${APP_DATA.live3160.length} точек`;
    document.getElementById('decCmp').style.color = 'var(--amber)';
    document.getElementById('decCmpInfo').textContent = 'На графике показаны реальные переключения с FK2 (shifts.csv): 2→3 ~38, 3→4 ~50, 4→5 ~64, 5→6 ~81, тормоз 3→2 ~29 км/ч.';
  } else {
    document.getElementById('decCmp').textContent = 'Нет .rwd';
    document.getElementById('decCmp').style.color = 'var(--amber)';
    document.getElementById('decCmpInfo').textContent = 'Файл этой версии отсутствует в локальной базе — симуляция доступна после добавления её .rwd.';
  }

  // Table
  const tbl = document.getElementById('shiftTable');
  let th = '<thead><tr><th>Педаль % (Y)</th>' + COL_LABELS.map(l => `<th>${l}</th>`).join('') + '</tr></thead><tbody>';
  const v6 = m.v3360;
  const sameRows = cmpObj && cmpObj.h === v6.h;
  for (let r = 0; r < v6.h; r++) {
    const pctNum = v6.y[r] * 100 / 255;
    const pct = pctNum.toFixed(1);
    let yNote = '';
    if (sameRows && cmpObj.y[r] !== v6.y[r]) {
      yNote = `<span class="delta-tag" style="color:var(--amber)">было ${(cmpObj.y[r]*100/255).toFixed(1)}%</span>`;
    }
    th += `<tr><td><strong>${pct}%</strong> (${v6.y[r]})${yNote}</td>`;
    for (let c = 0; c < v6.w; c++) {
      const val = v6.grid[r][c];
      let cls = '', dtag = '';
      if (cmpObj) {
        const cmpVal = sameRows ? cmpObj.grid[r][c] : Math.round(interpMap(cmpObj, c, pctNum));
        if (cmpVal !== val) {
          const d = val - cmpVal;
          cls = d > 0 ? 'diff-up' : 'diff-dn';
          dtag = `<span class="delta-tag">${d > 0 ? '+' : ''}${d}</span>`;
        }
      }
      th += `<td class="${cls}">${val}${dtag}</td>`;
    }
    th += '</tr>';
  }
  tbl.innerHTML = th + '</tbody>';
}

document.querySelectorAll('#verQuickBar .btn').forEach(btn => {
  btn.addEventListener('click', () => {
    cmpSelect.value = btn.dataset.ver;
    renderShiftSection();
  });
});
mapSelect.addEventListener('change', renderShiftSection);
cmpSelect.addEventListener('change', renderShiftSection);
['simSpd','simPed','simGear','simBrk','simBrkY'].forEach(id => document.getElementById(id).addEventListener('input', renderShiftSection));
btnShowUp.addEventListener('click', () => { showUp = !showUp; renderShiftSection(); });
btnShowDn.addEventListener('click', () => { showDn = !showDn; renderShiftSection(); });
renderShiftSection();

// ---------- 2. CLUTCH THERMAL SIMULATOR ----------
const [tInit,tCool,tTrq,tSlip,tDur,tRot,tInitLbl,tCoolLbl,tTrqLbl,tSlipLbl,tDurLbl,tRotLbl] =
  ['tInit','tCool','tTrq','tSlip','tDur','tRot','tInitLbl','tCoolLbl','tTrqLbl','tSlipLbl','tDurLbl','tRotLbl']
    .map(id => document.getElementById(id));

document.querySelectorAll('[data-preset]').forEach(button => {
  button.addEventListener('click', () => setThermalPreset(button.dataset.preset));
});
function setThermalPreset(p) {
  if (p === 'jam') {
    tInit.value = 110; tCool.value = 90; tTrq.value = 55; tSlip.value = 700; tDur.value = 20; tRot.value = 0;
  } else if (p === 'ice') {
    tInit.value = 80; tCool.value = 85; tTrq.value = 140; tSlip.value = 1600; tDur.value = 18; tRot.value = 0;
  } else {
    tInit.value = 260; tCool.value = 85; tTrq.value = 0; tSlip.value = 0; tDur.value = 40; tRot.value = 2200;
  }
  renderThermal();
}

function renderThermal() {
  const initT = +tInit.value;
  const tw = +tCool.value;
  const sink = Math.max(30, Math.min(70, tw));
  const trqNm = +tTrq.value;
  const slip = +tSlip.value;
  const dur = +tDur.value;
  const rotAfter = +tRot.value;

  tInitLbl.textContent = `${initT} °C`;
  tCoolLbl.textContent = `${tw} °C (сток ${sink} °C)`;
  tTrqLbl.textContent = `${trqNm} Н·м`;
  tSlipLbl.textContent = `${slip} об/мин`;
  tDurLbl.textContent = `${dur} с`;
  tRotLbl.textContent = rotAfter === 0 ? '0 (стоим в пробке)' : `${rotAfter} об/мин`;

  // Simulate exact 10ms fixed-point steps: dur seconds of slip, then 45s of cooling!
  const totalSec = dur + 45;
  let acc = initT * 65536;
  const pts = [{ t: 0, T: initT }];
  let maxT = initT;
  // Firmware torque 0xC4C8 is in 0.1 Nm (consistent with 0x888C2 = 400/900/1400 -> 40/90/140 Nm!)
  const trqRaw = trqNm * 10;
  for (let sec = 1; sec <= totalSec; sec++) {
    const active = sec <= dur;
    for (let tick = 0; tick < 100; tick++) { // 100 Hz (10 ms)
      if (active && trqRaw > 0 && slip >= 70) {
        acc += Math.trunc((trqRaw * slip) / 262);
      }
      const curT = Math.trunc(acc / 65536);
      const rot = active ? Math.max(0, Math.min(1000, slip * 0.4)) : rotAfter;
      acc -= Math.trunc(((curT - sink) * (rot + 231)) / 858);
      if (acc < 0) acc = 0;
      if (acc > 500 * 65536) acc = 500 * 65536;
    }
    const T = acc / 65536;
    if (T > maxT) maxT = T;
    pts.push({ t: sec, T });
  }

  document.getElementById('st250').classList.toggle('lit', maxT >= 250);
  document.getElementById('st300').classList.toggle('lit', maxT >= 300);
  document.getElementById('st400').classList.toggle('lit', maxT >= 400);
  document.getElementById('st500').classList.toggle('lit', maxT >= 499);

  const svg = document.getElementById('thermalChart');
  const W = 640, H = 320, pad = { l: 46, r: 20, t: 18, b: 36 };
  const pw = W - pad.l - pad.r, ph = H - pad.t - pad.b;
  const yMax = Math.max(320, Math.min(510, Math.ceil(maxT / 50) * 50 + 30));
  const xp = t => pad.l + (t / totalSec) * pw;
  const yp = T => pad.t + ph - (T / yMax) * ph;

  let out = '';
  // Shaded slip zone
  out += `<rect x="${xp(0)}" y="${pad.t}" width="${xp(dur)-xp(0)}" height="${ph}" fill="rgba(225,29,72,0.09)"/>`;
  out += `<text x="${Math.max(82, (xp(0)+xp(dur))/2)}" y="${pad.t+14}" fill="var(--accent)" font-size="12" text-anchor="middle">Буксование (${dur} с)</text>`;
  out += `<text x="${(xp(dur)+xp(totalSec))/2}" y="${pad.t+14}" fill="#195ca3" font-size="12" text-anchor="middle">Остывание (+45 с)</text>`;

  // Threshold lines
  [[250,'#966200','250°C стоп TPLONG'], [300,'#ae2666','300°C перегрев P19E6'], [400,'#6841a5','400°C P2787']].forEach(([val, col, lbl]) => {
    if (val <= yMax) {
      const y = yp(val);
      out += `<line x1="${pad.l}" y1="${y}" x2="${pad.l+pw}" y2="${y}" stroke="${col}" stroke-dasharray="4 4" opacity="0.7"/>`;
      out += `<text x="${pad.l+pw-4}" y="${y-4}" fill="${col}" font-size="12" text-anchor="end">${lbl}</text>`;
    }
  });
  for (let T = 0; T <= yMax; T += 100) {
    const y = yp(T);
    out += `<line x1="${pad.l}" y1="${y}" x2="${pad.l+pw}" y2="${y}" stroke="var(--line)"/>`;
    out += `<text x="${pad.l-6}" y="${y+4}" class="tick" fill="var(--muted)" font-size="12" text-anchor="end">${T}°</text>`;
  }
  for (let t = 0; t <= totalSec; t += 10) {
    out += `<text x="${xp(t)}" y="${H-12}" class="tick" fill="var(--muted)" font-size="12" text-anchor="middle">${t}с</text>`;
  }

  const pstr = pts.map(p => `${xp(p.t).toFixed(1)},${yp(p.T).toFixed(1)}`).join(' ');
  out += `<polyline fill="none" stroke="#195ca3" stroke-width="2.6" points="${pstr}"/>`;
  const last = pts[pts.length - 1];
  document.getElementById('thermalSummary').textContent =
    `Пробуксовка ${dur} с · Остывание 45 с · Пик ${maxT.toFixed(1)} °C · В конце ${last.T.toFixed(1)} °C`;
  out += `<text x="${xp(dur)+6}" y="${Math.max(pad.t+28, yp(maxT)-6)}" fill="var(--ink)" font-size="12" font-weight="700">Пик: ${maxT.toFixed(1)} °C</text>`;
  out += `<text x="${xp(last.t)-4}" y="${Math.min(pad.t+ph-6, yp(last.T)-8)}" fill="#195ca3" font-size="12" text-anchor="end">Конец: ${last.T.toFixed(1)} °C</text>`;
  svg.innerHTML = out;
}
['tInit','tCool','tTrq','tSlip','tDur','tRot'].forEach(id => document.getElementById(id).addEventListener('input', renderThermal));
renderThermal();

// ---------- 3. FRICTION 810 SIMULATOR ----------
let fric = [308, 251, 251];
document.querySelectorAll('[data-bin]').forEach(button => {
  button.addEventListener('click', () => stepFric(+button.dataset.bin, +button.dataset.step));
});
document.querySelectorAll('[data-reset]').forEach(button => {
  button.addEventListener('click', () => resetFric(...button.dataset.reset.split(',').map(Number)));
});
function drawFric() {
  fric.forEach((v, i) => document.getElementById('bin' + i).textContent = v);
  const sum = fric[0] + fric[1] + fric[2];
  const sp = Math.max(...fric) - Math.min(...fric);
  document.getElementById('fricSum').textContent = sum;
  document.getElementById('fricWarning').hidden = sum === 810;
  document.getElementById('fricSpread').textContent = sp;
}
function resetFric(a, b, c) {
  fric = [a, b, c];
  drawFric();
  document.getElementById('fricLog').textContent = `Сброс на (${a}, ${b}, ${c}) · сумма = ${a+b+c}`;
}
function stepFric(idx, delta) {
  const before = [...fric];
  // Step 1 (0x2528E): +-9 to selected bin
  fric[idx] += delta;
  const after9 = [...fric];
  // Step 2 (0x252B8): clamp bin1 between min(bin0,bin2) and max(bin0,bin2)
  const lo = Math.min(fric[0], fric[2]), hi = Math.max(fric[0], fric[2]);
  fric[1] = Math.max(lo, Math.min(hi, fric[1]));
  // Step 3 (0x25332): recenter mean to 270
  const mean = Math.trunc((fric[0] + fric[1] + fric[2]) / 3);
  fric = fric.map(v => v + 270 - mean);
  // Step 4 (0x2536E): spread clamp <= 90 (0x5A)
  let clamped = false;
  if (delta > 0) {
    const mx = Math.max(...fric);
    fric = fric.map(v => { if (v < mx - 90) { clamped = true; return mx - 90; } return v; });
  } else {
    const mn = Math.min(...fric);
    fric = fric.map(v => { if (v > mn + 90) { clamped = true; return mn + 90; } return v; });
  }
  drawFric();
  const d = fric.map((v, i) => v - before[i]);
  document.getElementById('fricLog').textContent =
    `Бин ${idx+1} (${delta>0?'+9':'-9'}): (${before}) → сырое (${after9}) → среднее ${mean} → сдвиг (${270-mean}) → (${fric}) [итого Δ = ${d.map(x=>x>=0?'+'+x:x).join('/')}]${clamped ? ' · СРАБОТАЛ ЛИМИТ РАЗБРОСА 90!' : ''}`;
}
drawFric();

// ---------- 4. CLUTCH RAMP TABLES ----------
const rampSelect = document.getElementById('rampSelect');
BUNDLE.ramps.forEach((r, idx) => {
  const opt = document.createElement('option');
  opt.value = idx;
  opt.textContent = r.title;
  rampSelect.appendChild(opt);
});
function renderRamp() {
  const r = BUNDLE.ramps[+rampSelect.value];
  const v6 = r.v3360, v5 = r.v3350, v2 = r.v3270;
  let html = '<thead><tr><th>Передача (Y) \\ Педаль (X)</th>' + v6.x.map(x => `<th>${x}%</th>`).join('') + '</tr></thead><tbody>';
  for (let row = 0; row < v6.h; row++) {
    html += `<tr><td><strong>${v6.y[row]}-я</strong></td>`;
    for (let col = 0; col < v6.w; col++) {
      const val = v6.grid[row][col];
      const o5 = v5.grid[row][col], o2 = v2.grid[row][col];
      let cls = '', tag = '';
      if (val !== o5 || val !== o2) {
        cls = val > (val === o5 ? o2 : o5) ? 'diff-up' : 'diff-dn';
        tag = `<span class="delta-tag">3350:${o5}${o2!==o5?' / 3270:'+o2:''}</span>`;
      }
      html += `<td class="${cls}">${val}${tag}</td>`;
    }
    html += '</tr>';
  }
  document.getElementById('rampTable').innerHTML = html + '</tbody>';
}
rampSelect.addEventListener('change', renderRamp);
renderRamp();

// ---------- 5. ALL 15 UDS DIDs SEARCH ----------
function renderDids() {
  const q = document.getElementById('didSearch').value.trim().toLowerCase();
  const filtered = DIDS.filter(r =>
    !q || `${r.did} ${r.payload_offset} ${r.ptr16} ${r.linear_addr} ${r.packing} ${r.signals_json}`.toLowerCase().includes(q)
  );
  let html = '<thead><tr><th>DID</th><th>Смещ.</th><th>RAM/ROM</th><th>Формат</th><th>Сигнал H-Shift</th></tr></thead><tbody>';
  document.getElementById('didCount').textContent = 'DID — ' + new Set(filtered.map(r => r.did)).size + ' · Смещений — ' + filtered.length;
  filtered.forEach(r => {
    html += `<tr><td><code>${escapeText(r.did)}</code></td><td>${escapeText(r.payload_offset)}</td><td><code>${escapeText(r.linear_addr)}</code></td><td style="text-align:left;color:var(--muted)">${escapeText(r.packing)}</td><td style="text-align:left">${escapeText(r.signals_json) || '—'}</td></tr>`;
  });
  if (!filtered.length) html += '<tr><td colspan="5">Ничего не найдено</td></tr>';
  document.getElementById('didTable').innerHTML = html + '</tbody>';
}
document.getElementById('didSearch').addEventListener('input', renderDids);
renderDids();

// ---------- 6. CLUTCH TORQUE & FRCOEFGA CALCULATOR ----------
function updateClutchCalc() {
  const lut = +document.getElementById('cqLut').value;
  const shape = +document.getElementById('cqShape').value;
  const ga = +document.getElementById('cqGa').value;
  const tmp = +document.getElementById('cqTmp').value;
  document.getElementById('cqLutVal').textContent = `${lut} Н·м`;
  document.getElementById('cqShapeVal').textContent = `${shape}`;
  document.getElementById('cqGaVal').textContent = `${ga}`;
  document.getElementById('cqTmpVal').textContent = `${tmp} °C`;

  const rawMu = Math.round(shape * ga / 270);
  const muEff = Math.max(171, Math.min(865, rawMu));
  const torque = 3.0 + (lut - 3.0) * muEff / 270;
  const hdsOk = ga >= 200 && ga <= 700;
  const hotFade = tmp > 240;
  const freezeUp = tmp >= 300;
  let stateHtml = '';
  if (freezeUp) {
    stateHtml = '<span style="color:var(--red)"><strong>≥ 300 °C:</strong> рост FRCOEFGA заблокирован, creep выключен, hot-fade 2× (лимит −100)</span>';
  } else if (hotFade) {
    stateHtml = '<span style="color:var(--amber)"><strong>&gt; 240 °C (Hot-Fade):</strong> отрицательные шаги трения ×2, лимит сброса −100 вместо −50</span>';
  } else {
    stateHtml = '<span style="color:var(--green)">Штатный режим адаптации FRCOEFGA (+2/+4/+6, −1/−2/−3, лимит −50)</span>';
  }
  const el = document.getElementById('cqOut');
  el.className = 'callout ' + (freezeUp ? 'bad' : (hotFade || !hdsOk ? 'warn' : 'good'));
  el.innerHTML =
    `<strong>μ_eff = ${muEff}</strong> ${rawMu !== muEff ? `(ограничено из ${rawMu} в [171..865])` : '(в пределах [171..865])'} · ` +
    `HDS-окно [200..700]: <strong>${hdsOk ? 'норма' : 'ВНЕ ДОПУСКА'}</strong><br>` +
    `Расчётный момент сцепления: <strong>${torque.toFixed(1)} Н·м</strong> (LUT = ${lut} Н·м)<br>` +
    stateHtml;
}
['cqLut','cqShape','cqGa','cqTmp'].forEach(id => document.getElementById(id).addEventListener('input', updateClutchCalc));
updateClutchCalc();

// ---------- 7. F-CAN 30 MESSAGE OBJECTS TABLE ----------
const CAN_OBJS = [
  {mo:'MO#4',  id:'0x0D0', dir:'rx',    dlc:6, who:'ABS / VSA → TCM', desc:'4 скорости колёс (4 × 12 бит, 0x3CB10)'},
  {mo:'MO#25', id:'0x0F0', dir:'rx',    dlc:8, who:'Шина F-CAN',     desc:'Служебный управляющий кадр (flags 0x2864)'},
  {mo:'MO#0',  id:'0x13A', dir:'rx',    dlc:8, who:'PGM-FI → TCM',    desc:'Целевой ХХ NEIDLE (B0<<4) и флаги ДВС'},
  {mo:'MO#14', id:'0x164', dir:'rx',    dlc:8, who:'BCM / кузов → TCM', desc:'Концевики и выключатели (0x3CC6E)'},
  {mo:'MO#2',  id:'0x17C', dir:'rx',    dlc:8, who:'PGM-FI → TCM',    desc:'Обороты, педаль газа, концевики тормоза BRKNOST/BRKNCST'},
  {mo:'MO#5',  id:'0x19E', dir:'tx',    dlc:7, who:'TCM → PGM-FI',    desc:'Запрос момента/оборотов ДВС (2×12 бит), инв. защита + ниббл-CRC 0x20'},
  {mo:'MO#3',  id:'0x1A0', dir:'rx',    dlc:4, who:'Селектор → TCM',  desc:'Положение рычага и лепестки (SHFTVLD, SHFTRW, SHFTR)'},
  {mo:'MO#13', id:'0x1A2', dir:'tx',    dlc:8, who:'TCM → Приборка',  desc:'Индикация передачи, A/M, перегрев, зуммер + ниббл-CRC 0x15'},
  {mo:'MO#6',  id:'0x1A4', dir:'rx',    dlc:8, who:'F-CAN RX',        desc:'Входящий кадр статуса (0xD1D9)'},
  {mo:'MO#7',  id:'0x1AA', dir:'rx',    dlc:8, who:'F-CAN RX',        desc:'Входящий кадр статуса (0xD1E1)'},
  {mo:'MO#1',  id:'0x324', dir:'rx',    dlc:8, who:'PGM-FI → TCM',    desc:'Температуры: ОЖ TW = B0 − 40 °C, воздух TA = B1 − 40 °C'},
  {mo:'MO#8',  id:'0x3FF', dir:'rx',    dlc:1, who:'F-CAN RX',        desc:'1-байтный служебный/пробуждающий кадр'},
  ...Array.from({length: 14}, (_, i) => ({
    id:'0x' + (0x640 + i).toString(16).toUpperCase(), dir:'debug', dlc:8,
    who:'TCM → стенд LuK', desc:'Потоковая инженерная телеметрия LuK ASG'
  })),
  {mo:'MO#26', id:'0x18DAF11E', dir:'uds', dlc:8, who:'TCM → Сканер', desc:'UDS 29-bit ответ блока i-SHIFT (ISO-TP)'},
  {mo:'MO#27', id:'0x18DA1EF1', dir:'uds', dlc:8, who:'Сканер → TCM', desc:'UDS 29-bit физический запрос к блоку i-SHIFT'},
  {mo:'MO#28', id:'0x18DB2FF1', dir:'uds', dlc:8, who:'Сканер → Все', desc:'UDS 29-bit функциональный широковещательный запрос'},
  {mo:'MO#29', id:'0x18DBEFF1', dir:'uds', dlc:8, who:'Сканер → OBD', desc:'UDS 29-bit функциональный запрос Honda/OBD'}
];
let canFilter = 'all';
function renderCan() {
  document.querySelectorAll('#canFilterBar .btn').forEach(b => b.setAttribute('aria-pressed', b.dataset.can === canFilter));
  const rows = CAN_OBJS.filter(c => canFilter === 'all' || c.dir === canFilter);
  const badge = d => d==='rx' ? '<span class="badge-inline b-seen">RX</span>'
                   : d==='tx' ? '<span class="badge-inline b-inf">TX</span>'
                   : d==='uds' ? '<span class="badge-inline" style="background:rgba(167,139,250,.18);color:var(--purple)">UDS</span>'
                   : '<span class="badge-inline b-unk">DEBUG</span>';
  let html = '<thead><tr><th>ID</th><th>Напр.</th><th>DLC</th><th>Узлы</th><th>Назначение (по коду)</th></tr></thead><tbody>';
  rows.forEach(c => {
    html += `<tr><td><code>${c.id}</code></td><td>${badge(c.dir)}</td><td>${c.dlc}</td><td style="text-align:left;white-space:nowrap">${c.who}</td><td style="text-align:left">${escapeText(c.desc)}</td></tr>`;
  });
  document.getElementById('canTable').innerHTML = html + '</tbody>';
}
document.querySelectorAll('#canFilterBar .btn').forEach(btn => {
  btn.addEventListener('click', () => {
    canFilter = btn.dataset.can;
    renderCan();
  });
});
renderCan();

// ---------- 8. ALL 77 DTCs & FAIL-SAFE SEARCH ----------
const DTCS = APP_DATA.dtcs || [];
function renderDtcs() {
  const q = document.getElementById('dtcSearch').value.trim().toLowerCase();
  const rows = DTCS.filter(d => !q || `${d.code} ${d.addr} ${d.title} ${d.fs} ${d.crit}`.toLowerCase().includes(q));
  let html = '<thead><tr><th>#</th><th>Код</th><th>Описание и Fail-Safe (что делает робот)</th></tr></thead><tbody>';
  rows.forEach(d => {
    html += `<tr><td>${d.idx}</td><td><code>${escapeText(d.code)}</code><small>${escapeText(d.addr)}</small></td><td style="text-align:left"><strong>${escapeText(d.title) || '—'}</strong>` +
      (d.fs ? `<br><span style="color:var(--amber)">Fail-Safe: ${escapeText(d.fs)}</span>` : '') +
      (d.crit ? `<br><span style="color:var(--muted)">Условие: ${escapeText(d.crit)}</span>` : '') +
      `</td></tr>`;
  });
  if (!rows.length) html += '<tr><td colspan="3" style="text-align:center;color:var(--muted)">Ничего не найдено</td></tr>';
  document.getElementById('dtcCount').textContent = 'Найдено записей — ' + rows.length;
  document.getElementById('dtcTable').innerHTML = html + '</tbody>';
}
document.getElementById('dtcSearch').addEventListener('input', renderDtcs);
renderDtcs();

// Highlight the current chapter, including direct links into the study.
const chapters = [...document.querySelectorAll('nav a')];
const chapterMenu = document.getElementById('chapter');
for (const link of chapters) chapterMenu.add(new Option(link.textContent, link.hash));
chapterMenu.addEventListener('change', () => { location.hash = chapterMenu.value; });
function highlightChapter() {
  const current = chapters.filter(a => document.querySelector(a.hash).getBoundingClientRect().top <= 115).pop() || chapters[0];
  if (current.hasAttribute('aria-current')) return;
  chapters.forEach(a => a.removeAttribute('aria-current'));
  current.setAttribute('aria-current', 'location');
  chapterMenu.value = current.hash;
}
window.addEventListener('scroll', highlightChapter, {passive:true});
window.addEventListener('resize', highlightChapter);
highlightChapter();
