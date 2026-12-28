"""Smoke test for the generated public artifact, without network access."""
from pathlib import Path
import json
import re
import sys

root = Path(sys.argv[1])
assert {p.name for p in root.iterdir()} == {'index.html','icon.svg','app.js','style.css','clutch.svg'}
html = (root/'index.html').read_text(encoding='utf-8')
data = json.loads(html.split('id="data" type="application/json">')[1].split('</script>')[0])
signals = {x['id']:x for x in data['signals']}
codes = {x['id']:x for x in data['faults']}
assert len(signals)>=271 and len(codes)>=2264
assert signals['TCM_TPLONG']['low']==7 and signals['TCM_TPLONG']['high']==14
assert signals['TCM_CLTMP']['did']=='2480'
assert signals['TCM_FRCOEFGA']['high']==700
assert len([x for x in codes.values() if x['group']=='i-SHIFT'])==61
js = (root/'app.js').read_text(encoding='utf-8')
exceptions = re.search("const allowed = '([^']+)'",js).group(1).split()
assert len(set(exceptions))==29 and all('i-SHIFT-'+x in codes for x in exceptions)
assert not re.search(r'FK2-\d{8}-|[A-Z]:[\\/]Users[\\/]|HDS-Research\.zip|[A-Z0-9]{3}FK2[A-Z0-9]{11}',html)
for article in data['guide']:
    assert article['paragraphs']
    for key in article['links']:
        assert key in signals or key in codes
print('Artifact allowlist, DTC references, profile ranges and guide links OK')
