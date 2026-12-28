"""Refresh the public, read-only research snapshot from a local study directory."""
import csv
import json
from pathlib import Path
import re
import sys


def dtcs(path):
    for line in path.read_text(encoding='utf-8').splitlines():
        match = re.match(r'^\s*#(\d+)\s+@(0x[0-9A-F]+):\s+([PCBU][0-9A-F]{4}).*?\|\s*(.*)$', line)
        if not match:
            continue
        idx, addr, code, desc = match.groups()
        title = re.search(r'\([PCBU][0-9A-F]{4}\)\s*(.*?)(?:\s+Component/System|\s+Fail Safe Action|$)', desc)
        action = re.search(r'Fail Safe Action\s*(.*?)(?:\s+Malfunction Criteria|$)', desc)
        criteria = re.search(r'Malfunction Criteria\s*(.*?)(?:\s+Estimated Malfunction|$)', desc)
        yield dict(idx=int(idx), addr=addr, code=code,
                   title=title[1].strip() if title else desc,
                   fs=action[1].strip() if action else '',
                   crit=criteria[1].strip() if criteria else '')


def snapshot(source):
    bundle = json.loads((source/'site_data.json').read_text(encoding='utf-8'))
    fields = ('did', 'payload_offset', 'ptr16', 'linear_addr', 'packing', 'signals_json')
    with (source/'did_ram_map.csv').open(encoding='utf-8-sig', newline='') as f:
        dids = [{k: row[k] for k in fields} for row in csv.DictReader(f)]
    # Export only the scatter coordinates, gears and brake flag. No timestamps or trace files.
    points = []
    with (source.parent/'shifts.csv').open(encoding='utf-8-sig', newline='') as f:
        for row in csv.DictReader(f):
            start, end = map(int, row['from_to'].strip())
            points.append([start, end, round(float(row['FI_VSP']), 1),
                           round(float(row['TCM_APSAMT']), 1),
                           int(row['TCM_AMTFTBRK'].strip().upper() == 'ON')])
    faults = list(dtcs(source/'dtc_master_table.txt'))
    if (len(dids), len({r['did'] for r in dids}), len(points), len(faults)) != (451, 15, 210, 77):
        raise ValueError('Unexpected study coverage, check the local inputs')
    return dict(bundle=bundle, dids=dids, dtcs=faults, live3160=points)


if __name__ == '__main__':
    data = snapshot(Path(sys.argv[1]))
    target = Path(__file__).with_name('research.json')
    # One record per line keeps updates reviewable without splitting numeric grids.
    encoder = json.JSONEncoder(ensure_ascii=False, allow_nan=False, separators=(',', ':'))
    encoded = ''.join('\n{' if part == '{' else part for part in encoder.iterencode(data))
    target.write_text(encoded.lstrip() + '\n', encoding='utf-8', newline='\n')
