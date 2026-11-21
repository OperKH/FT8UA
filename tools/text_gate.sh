#!/bin/bash
# Ворота текстів (автор 21.11, AGENTS.md п. 9): у текстах для користувача — без порівнянь з іншими програмами
# (WSJT-X, JTDX) і без інструкцій під окремі моделі трансиверів. Код виходу 1 — є порушення (рядки показано).
# Дозволено: «Про програму» (подяка WSJT-X — вимога GPL), перелік програм-джерел ADI (імпорт журналу),
# підказка ПК «вхід зайнятий іншою програмою», коментарі в коді. Список моделей трансиверів у CAT (AppOpts/Cat) — не текст довідки.
V=$(cd "$(dirname "$0")/.." && pwd)
python3 - "$V" <<'EOF'
import json, os, re, sys, glob
V = sys.argv[1]
bad = []
OTHER = re.compile(r'WSJT|JTDX')
RIGS = re.compile(r'FT-?81[78]|G90|IC-?705|X6100')
ALLOW = re.compile(r'\bADI\b|ADIF|LoTW|Log32|N1MM|іншою програмою|another app|in another')

def chk(path, text, rigs=True):
    for n, l in enumerate(text.split('\n'), 1):
        if OTHER.search(l) and not ALLOW.search(l): bad.append('%s:%d: %s' % (os.path.relpath(path, V), n, l.strip()[:140]))
        elif rigs and RIGS.search(l): bad.append('%s:%d: (модель) %s' % (os.path.relpath(path, V), n, l.strip()[:140]))

# Довідка, сайт, сторінка входу
for p in glob.glob(V + '/web/dovidka*.md') + [V + '/tools/site/download.html']:
    chk(p, open(p, encoding='utf-8').read())
lp = V + '/relay/src/ua/ft8ua/relay/LoginPage.java'
chk(lp, open(lp, encoding='utf-8').read(), rigs=False)
# Сторінки останнього випуску (старі — історія)
vf = sorted(glob.glob(V + '/docs/vypusky/0.*-testeram.md'), key=lambda p: [int(x) for x in re.findall(r'\d+', os.path.basename(p))[:3]])
if vf:
    ver = os.path.basename(vf[-1]).split('-')[0]
    for p in glob.glob(V + '/docs/vypusky/%s-*.md' % ver):
        chk(p, open(p, encoding='utf-8').read())
# Рядки інтерфейсу: лише рядкові літерали в коді (не коментарі) і переклад
for p in glob.glob(V + '/core/src/ua/ft8ua/core/*.java'):
    for n, l in enumerate(open(p, encoding='utf-8'), 1):
        code = re.sub(r'//.*$', '', l) if '"' not in l.split('//')[-1] else l
        for lit in re.findall(r'"((?:[^"\\]|\\.)*)"', code):
            if OTHER.search(lit) and not ALLOW.search(lit) and re.search(r'[А-Яа-яЇїІіЄє]', lit):
                bad.append('%s:%d: %s' % (os.path.relpath(p, V), n, lit[:140]))
en = json.load(open(V + '/web/ua2_en.json', encoding='utf-8'))
for sec in ('x', 't'):
    for k, v in en.get(sec, {}).items():
        for s in (k, v):
            if OTHER.search(s) and not ALLOW.search(s) and not s.startswith('На основі алгоритмів') and not s.startswith('Based on'):
                bad.append('web/ua2_en.json [%s]: %s' % (sec, s[:140])); break
if bad:
    print('✗ Тексти: порівняння з іншими програмами або окремі моделі трансиверів (AGENTS.md п. 9):')
    for b in bad[:30]: print('  ' + b)
    sys.exit(1)
print('Тексти: без порівнянь з іншими програмами й окремих моделей — OK')
EOF
