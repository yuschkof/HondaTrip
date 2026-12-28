// Optional browser regression suite. Run against the built site, without a server.
const assert = require('node:assert/strict');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');

async function run(browser) {
  const page = await browser.newPage({viewport:{width:1366,height:850}});
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  page.setDefaultTimeout(5000);
  const text = selector => page.textContent(selector);
  const count = selector => page.locator(selector).count();
  const set = (selector, value) => page.locator(selector).evaluate((input, v) => {
    input.value = v;
    input.dispatchEvent(new Event('input', {bubbles:true}));
  }, value);

  await page.goto(pathToFileURL(process.argv[2]+'/index.html').href+'?lang=ru');
  assert.ok(await page.isVisible('#study .study-link'));
  await page.click('#en');
  assert.ok(await page.isHidden('#study'));
  await page.click('#ru');
  await page.setViewportSize({width:320,height:800});
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth),320);
  await page.click('#study .study-link');
  await page.waitForSelector('#chapter option', {state:'attached'});
  assert.equal(await count('#chapter option'),9);
  assert.equal(await count('.plain .plain-tag'),24);
  assert.equal(await count('section > .plain'),8);
  await page.selectOption('#chapter','#thermal');
  await page.waitForURL('**/research.html#thermal');
  assert.ok(await page.locator('#thermal h2').evaluate(h=>h.getBoundingClientRect().top >= document.querySelector('nav').getBoundingClientRect().bottom));
  await page.click('header .brand');
  await page.setViewportSize({width:1366,height:850});
  await page.fill('#query','Симуляторы');
  await page.click('.entry[href="#guide/simulators"]');
  await page.click('article a[href="research.html#overview"]');
  await page.waitForSelector('#shiftChart polyline');
  assert.equal(await count('section'),8);
  assert.equal(await count('#community .card:last-child tbody tr'),8);
  assert.equal(await count('#hds .stack-layer'),6);
  assert.equal(await count('#cmpSelect option'),9);
  assert.equal(await count('#mapSelect option'),11);
  assert.equal(await text('#dec3360'),'5 (держит)');
  assert.match(await text('#dec3360Info'),/вниз 61 \/ вверх 85/);
  assert.equal(await text('#decCmp'),'5 → 6');
  assert.match(await text('#decCmpInfo'),/вверх 64/);
  await page.check('#simBrk');
  assert.match(await text('#decCmpInfo'),/вверх —/);
  await page.uncheck('#simBrk');

  const dashed = '#shiftChart polyline[stroke-dasharray]';
  for (const version of ['L050','3060','3260','3160']) {
    await page.click('[data-ver="m2007_'+version+'"]');
    assert.equal(await count(dashed),0);
    assert.equal(await count('#shiftChart polyline'),10);
    assert.equal(await count('#shiftChart title'),version==='3160'?210:0);
  }
  const points = await page.evaluate(() => JSON.parse(document.querySelector('#data').textContent).live3160);
  const up = points.filter(([a,b])=>b>a).length;
  assert.equal(await count('#shiftChart circle title'),up);
  assert.equal(await count('#shiftChart rect title'),210-up);
  await page.click('#btnShowUp');
  assert.equal(await count('#shiftChart title'),210-up);
  await page.click('#btnShowUp');
  await page.click('#btnShowDn');
  assert.equal(await count('#shiftChart title'),up);
  await page.click('#btnShowDn');

  for (const v of ['v3350','v3270','v4050_d','v4050_s']) {
    await page.selectOption('#cmpSelect',v);
    assert.equal(await count(dashed),10);
  }
  const sport = await page.locator(dashed).evaluateAll(lines=>lines.map(line=>Array.from(line.points,p=>p.x)));
  assert.equal(sport[0].length,11);
  assert.deepEqual([2,8].map(i=>Math.round((sport[i][0]-48)*250/610)),[54,138]);
  assert.equal(await count('#shiftTable tbody tr'),14);
  assert.equal(await count('#shiftTable tbody td'),154);
  assert.doesNotMatch(await text('#shiftTable'),/NaN|undefined/);
  assert.equal(await text('#shiftTable tbody tr:first-child td:nth-child(3) .delta-tag'),'-14');
  assert.equal(await text('#shiftTable tbody tr:first-child td:nth-child(6) .delta-tag'),'-53');

  for (const [shape,ga,mu] of [[270,270,270],[180,150,171],[360,750,865]]) {
    await set('#cqShape',shape);
    await set('#cqGa',ga);
    assert.match(await text('#cqOut'),new RegExp('μ_eff = '+mu));
    if (mu===270) assert.match(await text('#cqOut'),/90\.0 Н·м/);
  }
  await set('#cqTmp',240);
  assert.doesNotMatch(await text('#cqOut'),/hot-fade/i);
  await set('#cqTmp',241);
  assert.match(await text('#cqOut'),/Hot-Fade.*×2/);
  await set('#cqTmp',300);
  assert.match(await text('#cqOut'),/заблокирован/);

  await page.click('[data-reset="270,270,270"]');
  await page.click('[data-bin="0"][data-step="+9"]');
  assert.deepEqual(await page.locator('.bin-val').allTextContents(),['276','267','267']);
  assert.equal(await text('#fricSum'),'810');
  assert.match(await text('#fricLog'),/\+6\/-3\/-3/);
  for (const [preset,peak] of [['jam','153.7'],['ice','311.3'],['highway','260.0']]) {
    await page.click('[data-preset="'+preset+'"]');
    assert.ok((await text('#thermalChart')).includes('Пик: '+peak+' °C'));
  }
  assert.equal(await count('#rampSelect option'),5);
  for (let i=0;i<5;i++) {
    await page.selectOption('#rampSelect',String(i));
    assert.equal(await count('#rampTable tbody tr'),6);
    assert.doesNotMatch(await text('#rampTable'),/undefined|NaN/);
  }

  const dids = new Set(await page.locator('#didTable tbody td:first-child').allTextContents());
  assert.equal(dids.size,15);
  for (const id of ['2480','24F1','BBBB']) {
    assert.ok(dids.has(id));
    await page.fill('#didSearch',id);
    assert.ok((await text('#didTable')).includes(id));
  }
  await page.fill('#didSearch','CLTMP');
  assert.match(await text('#didTable'),/CLTMP/);
  assert.equal(await count('#dtcTable tbody tr'),77);
  await page.fill('#dtcSearch','p0562');
  assert.match(await text('#dtcTable'),/P0562.*Fail-Safe/);
  await page.fill('#dtcSearch','P0666');
  assert.match(await text('#dtcTable'),/P0666/);
  assert.equal(new Set(await page.locator('#canTable tbody code').allTextContents()).size,30);
  for (const [dir,n] of Object.entries({rx:10,tx:2,uds:4,debug:14,all:30})) {
    await page.click('[data-can="'+dir+'"]');
    assert.equal(await count('#canTable tbody tr'),n);
  }
  assert.doesNotMatch(await text('main'),/\$|NaN|undefined/);
  for (const width of [1366,768,390,320]) {
    await page.setViewportSize({width,height:850});
    assert.equal(await page.evaluate(()=>document.body.scrollWidth),width);
  }
  assert.deepEqual(errors,[]);
  console.log('All seven study checks, thermal presets, braking, ramp tables and responsive widths OK');
}

(async () => {
  const browser = await chromium.launch({channel:process.env.CHROME_CHANNEL});
  try { await run(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode=1; });
