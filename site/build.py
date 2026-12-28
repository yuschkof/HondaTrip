"""Build the public reference from an explicit allowlist. No app, trip or HDS files."""
from pathlib import Path
import json
import re
import shutil
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent

def load(name):
    return json.loads((ROOT / 'profiles' / (name + '.json')).read_text(encoding='utf-8-sig'))

def paired(name):
    ru, en = load(name), load(name + '-en')
    if len(ru) != len(en):
        raise ValueError(f'{name} locale mismatch')
    return zip(ru, en)

def sensors():
    fields = {x['key']: x for x in load('signals')}
    result = []
    for (key, _, desc, low, high), (other, title, text) in paired('sensor-help'):
        if key != other:
            raise ValueError(f'Help keys differ for {key}')
        signal = fields.pop(key, None)
        if signal:
            group = 'i-SHIFT' if key.startswith('TCM_') else 'PGM-FI'
            unit, ru, did = signal['unit'], signal['label'], signal['did']
            if ru.isupper() and len(ru) > 20:
                ru = ru.capitalize()
            meta = [signal[x] for x in ('offset','width','mask','factor','add')]
        else:
            group = 'OBD-II'
            did, unit, ru, title = OBD[key]
            meta = []
        result.append(dict(id=key, group=group, name=[title,ru], body=[text,desc],
                           unit=unit, did=did, meta=meta, low=low, high=high))
    if fields:
        raise ValueError(f'Missing help for {list(fields)}')
    for key, did, offset, mask, factor, unit, label, *options in load('diagnostic-signals'):
        width = options[0] if options else 1
        if key.startswith('TCM_GRSFTTM'):
            en = f'Shift time {key[-2]} → {key[-1]}'
            info = ['Duration of the last upshift for this gear pair, in 0.01 s steps up to 2.55 s. '
                    'The reading may arrive late. Equal consecutive times look like a single reading.',
                    'Длительность последнего повышения для этой пары передач. Шаг 0,01 с, предел 2,55 с. '
                    'Значение может прийти позже переключения. Одинаковые времена подряд неразличимы.']
        elif key.startswith('FI_CCSTATUS'):
            en = f'Cruise control cancellation · {int(key[-1])+1}'
            info = ['A stored reason for cruise control cancellation. It may refer to an earlier event.',
                    'Причина отключения круиз-контроля из памяти блока. Может относиться к более раннему событию.']
        else:
            en, info = EXTRA[key]
        result.append(dict(id=key,group='i-SHIFT' if key.startswith('TCM_') else 'PGM-FI',
                           name=[en,label],body=info,unit=unit,did=did,
                           meta=[offset,width,mask,factor,0],low=None,high=None))
    return result

OBD = {
    'ECM_rpm': ('010C','rpm','Обороты двигателя','Engine speed'),
    'speed_kmh': ('010D','km/h','Скорость автомобиля','Vehicle speed'),
    'MAP_kPa': ('010B','kPa','Давление во впуске','Intake manifold pressure'),
    'throttle_pct': ('0111','%','Дроссель','Throttle position'),
    'load_pct': ('0104','%','Нагрузка двигателя','Calculated engine load'),
    'ECT_C': ('0105','°C','Температура ОЖ','Engine coolant temperature'),
    'STFT_pct': ('0106','%','Краткосрочная коррекция топлива','Short-term fuel trim'),
    'LTFT_pct': ('0107','%','Долгосрочная коррекция топлива','Long-term fuel trim'),
    'timing_deg': ('010E','°','Угол опережения зажигания','Ignition timing advance'),
    'IAT_C': ('010F','°C','Температура воздуха на впуске','Intake air temperature'),
    'MAF_gps': ('0110','g/s','Расход воздуха','Mass air flow')
}
EXTRA = {
    'FI_IEPSLD': ('Power steering current',['Electrical load from the steering assist motor.','Ток нагрузки электроусилителя руля.']),
    'FI_FANC': ('Fan command',[
        'The engine ECU requests fan operation when this flag is on. The flag does not measure fan speed.',
        'Включённый флаг означает, что ЭБУ двигателя запрашивает работу вентилятора. Скорость вращения по нему не определить.']),
    'FI_LOILREF': ('Average oil level',[
        'Average oil level in millimetres from the engine ECU. Compare with the current level (FI_LOIL) and low threshold (FI_LOILLO).',
        'Средний уровень масла в миллиметрах по данным ЭБУ. Сравни с текущим уровнем (FI_LOIL) и нижним порогом (FI_LOILLO).']),
    'FI_LOILLO': ('Low oil level threshold',[
        'The engine ECU uses this threshold to detect low oil level. Like FI_LOIL and FI_LOILREF, it is measured in millimetres.',
        'Порог, по которому ЭБУ определяет низкий уровень масла. Как и FI_LOIL и FI_LOILREF, он задан в миллиметрах.']),
    'FI_IDLBLC': ('Idle throttle learning',[
        'OK means the ECU has learned the throttle position at idle. NG means learning is incomplete.',
        'OK означает, что ЭБУ запомнил положение дросселя на холостом ходу. При NG обучение не завершено.']),
    'FI_POIL_B': ('VTEC oil pressure sensor voltage',[
        'Output voltage of the VTEC rocker arm oil pressure sensor. FI_EOP gives the pressure in kPa.',
        'Выходное напряжение датчика давления масла в контуре коромысел VTEC. Давление в кПа показывает FI_EOP.']),
    'FI_MILSTAT': ('Check Engine light (MIL)',[
        'The high bit of the engine diagnostic status byte indicates whether the Check Engine light is on.',
        'Старший бит байта диагностики двигателя показывает, включён ли индикатор Check Engine.']),
    'FI_NTRBCD': ('Engine DTC count',[
        'The lower seven bits of the MIL status byte give the number of engine trouble codes (0–127). Read the codes separately to identify them.',
        'Младшие семь бит байта состояния MIL содержат число кодов двигателя (0–127). Сами коды читаются отдельно.']),
    'FI_ACRPS': ('A/C pressure sensor voltage',['Sensor voltage, not pressure in bar.','Напряжение датчика давления кондиционера, в вольтах.'])
}

def render(dest, filename, data):
    template = (HERE/filename).read_text(encoding='utf-8')
    blob = json.dumps(data, ensure_ascii=False, allow_nan=False, separators=(',', ':')).replace('<', r'\u003c')
    (dest/filename).write_text(template.replace('%%DATA%%', blob), encoding='utf-8')


def build(dest, tag):
    if not re.fullmatch(r'v\d+\.\d+\.\d+',tag):
        raise ValueError('Expected a stable version tag')
    faults = []
    for (group, code, ru), (g, c, en) in paired('faults'):
        if (group,code) != (g,c):
            raise ValueError(f'Fault keys differ for {code}')
        system = {'Приборы':'Cluster','Климат':'HVAC'}.get(group,group)
        faults.append(dict(id=system+'-'+code,group=system,code=code,name=[en,ru]))
    articles = json.loads((HERE/'guide.json').read_text(encoding='utf-8'))
    data = dict(signals=sensors(), faults=faults, guide=articles, tag=tag)
    for tab in ('signals','faults','guide'):
        records = data[tab]
        if not records or len({x['id'] for x in records}) != len(records):
            raise ValueError(f'Empty or duplicate {tab}')
        for x in records:
            for pair in [x['name'],x.get('body',x['name']),*x.get('paragraphs',[])]:
                if len(pair)!=2 or not all(pair):
                    raise ValueError(f'Missing translation {x["id"]}')
    for item in articles:
        for key in item['links']:
            if not any(x['id']==key for x in data['signals']+faults):
                raise ValueError(f'Unknown reference {key}')
    dest.mkdir(parents=True,exist_ok=True)
    for filename in ['app.js','style.css','clutch.svg','research.js','research.css']:
        shutil.copyfile(HERE/filename,dest/filename)
    shutil.copyfile(ROOT/'docs/screenshots/h-shift.svg',dest/'icon.svg')
    render(dest, 'index.html', data)
    render(dest, 'research.html', json.loads((HERE/'research.json').read_text(encoding='utf-8')))
    print(tag, len(data['signals']), 'signals,', len(faults), 'faults,', len(articles), 'articles')

if __name__ == '__main__':
    build(Path(sys.argv[1]),sys.argv[2])
