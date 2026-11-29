#!/usr/bin/env python3
"""Тест: імітація мосту ft8ua_omnirig.ps1 (той самий протокол): stdin — «FA;», «FA<Гц>;», «TX1;», «RX;», «MD2;»,
stdout — «ST<код> <текст>;» при зміні стану, «FA<11 цифр>;» на запит. Аргументи: [--state N] (типово 4 — на зв'язку),
[--log файл] — команди (PTT ON/OFF, FREQ, MODE, EOF), [--die N] — вийти після N команд (обрив); останній — номер Rig."""
import sys
a = sys.argv[1:]
def opt(k, d):
    return a[a.index(k) + 1] if k in a else d
st = int(opt('--state', '4')); die = int(opt('--die', '0'))
lg = open(opt('--log', ''), 'a') if opt('--log', '') else None
def log(m):
    if lg: lg.write(m + '\n'); lg.flush()
def say(s): sys.stdout.write(s); sys.stdout.flush()
freq, told, n, buf = 7074000, -1, 0, ''
while True:
    ch = sys.stdin.read(1)
    if not ch: log('EOF'); break
    if ch != ';': buf += ch; continue
    k, buf = buf.strip(), ''
    if not k: continue
    n += 1
    if st != told: told = st; say('ST%d %s;' % (st, 'On-line' if st == 4 else 'Rig is not configured'))
    if k == 'FA':
        if st == 4: say('FA%011d;' % freq)
    elif k.startswith('FA') and k[2:].isdigit(): freq = int(k[2:]); log('FREQ %d' % freq)
    elif k == 'TX1': log('PTT ON')
    elif k == 'RX': log('PTT OFF')
    elif k == 'MD2': log('MODE DIG')
    if die and n >= die: log('DIE'); sys.exit(1)
