#!/usr/bin/env python3
"""План підняття (п. 12, 16): журнали тестерів (~/ft8ua-logy, tools/zbir_logiv.sh) → зведення «модель → працює».

Для кожного позивного й пристрою: модель — з найсвіжішого звіту, QSO й розшифровки — найбільше з усіх. Стан:
  працює     — є QSO від FT8UA;
  декодує    — розшифровки є, QSO немає;
  тиша       — розшифровок немає.
Окремо — збої CAT/звуку з podii.txt і час від першої події до першої розшифровки (приблизно: podii + rozshyfrovky).
Результат — у терміналі й у ~/ft8ua-logy/zvedennia.md (поза репозиторієм: там позивні).
  python3 tools/rozbir_logiv.py [тека] [--md файл]
"""
import os, re, sys, zipfile, collections, datetime

D = os.path.expanduser(os.environ.get('FT8UA_LOGY', '~/ft8ua-logy'))
args = sys.argv[1:]
if args and not args[0].startswith('--'): D = args.pop(0)
MD = args[args.index('--md') + 1] if '--md' in args else os.path.join(D, 'zvedennia.md')

ERR = [('USB/порт зникає', re.compile(r'USB-пристрій не підключено|Порт \S+ не знайдено|Порт від.єднано')),
       ('CAT мовчить', re.compile(r'Трансивер не відповів|CAT: трансивер не відповідає|Немає з.єднання з трансивером')),
       ('CAT втрачено', re.compile(r'CAT втрачено')),
       ('звук пропадає', re.compile(r'Звук пропав')),
       ('дозвіл USB', re.compile(r'Дозвольте доступ до USB'))]


def read(z, n):
    try: return z.read(n).decode('utf-8', 'replace')
    except KeyError: return ''


def one(path):
    z = zipfile.ZipFile(path)
    rep, cfg, ev, qso, dec = (read(z, n) for n in ('pro_zvit.txt', 'nalashtuvannia.txt', 'podii.txt', 'qso.txt', 'rozshyfrovky.txt'))
    g = lambda pat, s, d='': (re.search(pat, s, re.M) or [None, d])[1]
    r = {'file': os.path.basename(path), 'ver': g(r'^Версія: (\S+)', rep), 'plat': g(r'^Платформа: (\S+)', rep),
         'os': g(r'^Система: (\S+)', rep), 'call': g(r'^Позивний: (\S*)', rep) or 'без позивного',
         'rig': g(r'^desk\.rig = (.*)$', cfg).strip() or g(r'^rig = (.*)$', cfg).strip(),
         'port': g(r'^desk\.port = (.*)$', cfg).strip(), 'ptt': g(r'^desk\.ptt = (.*)$', cfg).strip(),
         'qso': sum(1 for l in qso.splitlines() if 'FT8UA' in l), 'dec': sum(1 for l in dec.splitlines() if l.strip()),
         'conn': g(r'^Підключення: (.*)$', rep).strip()}
    r['err'] = collections.Counter(name for l in ev.splitlines() for name, p in ERR if p.search(l))
    r['state'] = 'працює' if r['qso'] else 'декодує' if r['dec'] else 'тиша'
    # час до першої розшифровки: перша подія дня → перший рядок розшифровок (HHMMSS); лише якщо в межах 2 год
    r['first'] = None
    m = re.search(r'^(\d{4}-\d\d-\d\d) (\d\d:\d\d:\d\d)', ev, re.M)
    d = re.search(r'^(\d{6})\s', dec, re.M)
    mm = re.search(r'перша розшифровка через (\d+) с', r['conn'])
    if mm: r['first'] = int(mm.group(1))
    elif m and d:
        t0 = datetime.datetime.strptime(m.group(1) + ' ' + m.group(2), '%Y-%m-%d %H:%M:%S')
        t1 = datetime.datetime.strptime(m.group(1) + ' ' + d.group(1), '%Y-%m-%d %H%M%S')
        s = (t1 - t0).total_seconds()
        if 0 <= s <= 7200: r['first'] = int(s)
    return r


def main():
    zips = sorted(f for f in os.listdir(D) if f.endswith('.zip'))
    if not zips: print('Журналів немає в', D); return
    dev = collections.OrderedDict()
    for f in zips:  # імена: дата_час_ПОЗИВНИЙ_ПРИСТРІЙ_… — за датою; модель і версія — з найсвіжішого, QSO/розшифровки — найбільше з усіх звітів
        p = f.split('_')
        dev.setdefault((p[2], p[3]) if len(p) > 3 else f, []).append(f)
    rows = []
    for fs in dev.values():
        rs = []
        for f in fs:
            try: rs.append(one(os.path.join(D, f)))
            except Exception as e: print('  ✗', f, e)
        if not rs: continue
        r = rs[-1]
        r['qso'] = max(x['qso'] for x in rs); r['dec'] = max(x['dec'] for x in rs)
        r['err'] = max((x['err'] for x in rs), key=lambda c: sum(c.values()))
        r['state'] = 'працює' if r['qso'] else 'декодує' if r['dec'] else 'тиша'
        fl = [x['first'] for x in rs if x['first'] is not None]
        r['first'] = min(fl) if fl else None
        rows.append(r)
    out = ['# Зведення журналів тестерів (%s, звітів %d, станцій/пристроїв %d)' % (datetime.date.today(), len(zips), len(rows)), '']
    by = collections.defaultdict(list)
    for r in rows: by[r['rig'] or ('без трансивера' if r['plat'] == 'phone' and not r['port'] else 'модель не вибрано')].append(r)
    out += ['## Моделі', '', '| Модель | Станцій | Працює | Декодує | Тиша | Збої (подій) |', '|---|---|---|---|---|---|']
    for rig, rs in sorted(by.items(), key=lambda x: (-len(x[1]), x[0])):
        c = collections.Counter(r['state'] for r in rs); e = collections.Counter()
        for r in rs: e.update(r['err'])
        out.append('| %s | %d | %d | %d | %d | %s |' % (rig, len(rs), c['працює'], c['декодує'], c['тиша'], ', '.join('%s %d' % kv for kv in e.most_common(3)) or '—'))
    f = sorted(r['first'] for r in rows if r['first'] is not None)
    out += ['', '## Перша розшифровка (від першої події, приблизно)', '']
    out.append('Звітів із часом: %d; медіана %s; ≤ 10 хв: %d з %d.' % (len(f), ('%d с' % f[len(f) // 2]) if f else '—', sum(1 for x in f if x <= 600), len(f)) if f else 'Немає даних.')
    out += ['', '## Станції', '', '| Позивний | Версія | Платформа | Модель | PTT | QSO | Розшифр. | Стан | Збої |', '|---|---|---|---|---|---|---|---|---|']
    for r in sorted(rows, key=lambda r: (r['state'] != 'працює', r['call'])):
        out.append('| %s | %s | %s | %s | %s | %d | %d | %s | %s |' % (r['call'], r['ver'], r['plat'], r['rig'] or '—', r['ptt'] or '—', r['qso'], r['dec'], r['state'],
                                                             ', '.join('%s %d' % kv for kv in r['err'].most_common(2)) or '—'))
    txt = '\n'.join(out) + '\n'
    with open(MD, 'w') as fh: fh.write(txt)
    os.chmod(MD, 0o600)
    print('\n'.join(out[:out.index('## Станції')]))
    print('Повністю (з позивними):', MD)


main()
