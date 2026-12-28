"""Smoke test for the generated public artifact, without network access."""
from pathlib import Path
import json
import re
import sys

root = Path(sys.argv[1])
assert {p.name for p in root.iterdir()} == {
    'index.html','icon.svg','app.js','style.css','clutch.svg',
    'research.html','research.css','research.js'
}
html = (root/'index.html').read_text(encoding='utf-8')
data = json.loads(html.split('id="data" type="application/json">')[1].split('</script>')[0])
signals = {x['id']:x for x in data['signals']}
codes = {x['id']:x for x in data['faults']}
assert len(signals)>=276 and len(codes)>=2267
for key, did, offset, mask, factor, unit in [
    ('FI_LOILLO','2666',8,255,0.5,'mm'),
    ('FI_IDLBLC','2660',22,4,1,''),
    ('FI_POIL_B','2612',31,255,5/255,'V'),
    ('FI_MILSTAT','2660',6,128,1,''),
    ('FI_NTRBCD','2660',6,127,1,'')
]:
    signal = signals[key]
    assert signal['did']==did and signal['unit']==unit and signal['meta']==[offset,1,mask,factor,0], key
assert signals['TCM_TPLONG']['low']==7 and signals['TCM_TPLONG']['high']==14
assert signals['TCM_CLTMP']['did']=='2480'
assert signals['TCM_FRCOEFGA']['high']==700
for offset, pair in enumerate(('12','23','34','45','56'), 18):
    shift = signals['TCM_GRSFTTM'+pair]
    assert shift['did']=='24D5' and shift['meta']==[offset,1,255,0.01,0] and shift['unit']=='s'
    en, ru = shift['body']
    assert '2.55 s' in en and '2,55 с' in ru
assert len([x for x in codes.values() if x['group']=='i-SHIFT'])==64
assert all('i-SHIFT-'+code in codes for code in ('C1545','P19F1','P19F8'))
js = (root/'app.js').read_text(encoding='utf-8')
exceptions = re.search("const allowed = '([^']+)'",js).group(1).split()
assert len(set(exceptions))==29 and all('i-SHIFT-'+x in codes for x in exceptions)
study = (root/'research.html').read_text(encoding='utf-8')
script = (root/'research.js').read_text(encoding='utf-8')
assert not re.search(r'FK2-\d{8}-|[A-Z]:[\\/]Users[\\/]|HDS-Research\.zip|[A-Z0-9]{3}FK2[A-Z0-9]{11}|time_utc_plus4|\d\d:\d\d:\d\d\.\d{3}',html+study+script)
assert 'research.html' in js and '%%DATA%%' not in study
assert '$' not in study and not re.search(r'\$(?!\{)', script)
assert re.findall(r'<section id="(\w+)">',study) == [
    'shifts','thermal','friction','ramps','internals','community','hds','tuning']
for anchor in re.findall(r'href="#(\w+)"', study):
    assert f'id="{anchor}"' in study, anchor
research = json.loads(study.split('id="data" type="application/json">')[1].split('</script>')[0])
bundle = research['bundle']
assert {k:len(v) for k,v in bundle.items()} == dict(maps=11,braking=8,ramps=5,rpj4050_t1_t8=8)
for group, entries in bundle.items():
    for entry in entries:
        for grid in ([entry] if group == 'rpj4050_t1_t8' else [entry[k] for k in ('v3350','v3270','v3360')]):
            assert len(grid['grid']) == len(grid['y']) == grid['h']
            assert all(len(row) == len(grid['x']) == grid['w'] for row in grid['grid'])
assert len(research['live3160']) == 210
assert all(len(row)==5 and all(isinstance(n,(float,int)) for n in row) for row in research['live3160'])
assert len(research['dids']) == 451 and len({r['did'] for r in research['dids']}) == 15
assert [d['idx'] for d in research['dtcs']] == list(range(1,78))
assert [research['dtcs'][i]['code'] for i in (0,-1)] == ['P0562','P0666']
print('Study links, maps, DID, DTC and scatter data OK')
for article in data['guide']:
    assert article['paragraphs']
    for key in article['links']:
        assert key in signals or key in codes
print('Artifact allowlist, DTC references, profile ranges and guide links OK')
