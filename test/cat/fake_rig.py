#!/usr/bin/env python3
"""Тест: імітація трансивера на віртуальному порту (test/cat/run_pty.sh). Протоколи:
  kenwood — текст «FA00014074000;» (TS-480/590/2000, QDX, Malamute): FA; IF; MD; TX; RX;
  yaesu   — текст «FA014074000;» (FT-991A, FTDX10): FA; MD0C; MX1; MX0; TX1; TX0;
  ft817   — 5 байтів (FT-817/857/897, uBITX): частота 01, запит 03, PTT 08/88
Файл STOP — замовкнути. У stdout: «PTT ON/OFF», «FREQ <Гц>» — для перевірок."""
import sys, os, serial
port, proto = sys.argv[1], sys.argv[2]
stop = sys.argv[3] if len(sys.argv) > 3 else ''
s = serial.Serial(port, 115200, timeout=0.1)
freq = 7074000
def log(m): print(m, flush=True)
def bcd2(v): return ((v // 10) % 10) << 4 | (v % 10)
buf = b''
while True:
    silent = stop and os.path.exists(stop)
    d = s.read(64)
    if d: buf += d
    if proto == 'ft817':
        while len(buf) >= 5:
            c, buf = buf[:5], buf[5:]
            op = c[4]
            if op == 0x01:
                f = 0
                for b in c[:4]: f = f * 100 + (b >> 4) * 10 + (b & 15)
                freq = f * 10; log('FREQ %d' % freq)
            elif op == 0x03 and not silent:
                v = freq // 10
                s.write(bytes([bcd2(v // 1000000), bcd2(v // 10000), bcd2(v // 100), bcd2(v), 0x01]))
            elif op == 0x08: log('PTT ON')
            elif op == 0x88: log('PTT OFF')
        continue
    while b';' in buf:
        i = buf.index(b';'); c = buf[:i].decode('ascii', 'replace').strip(); buf = buf[i + 1:]
        if c == 'FA' or c == 'IF':
            if silent: continue
            w = 11 if proto == 'kenwood' else 9
            s.write(('%s%0*d' % (c, w, freq) + ('0' * 24 if c == 'IF' and proto == 'kenwood' else '0' * 26 if c == 'IF' else '') + ';').encode())  # Kenwood IF — 35 знаків після «IF» (як чекає Hamlib)
        elif proto == 'kenwood' and c in ('ID', 'PS', 'AI', 'MD', 'FR', 'FT') and not silent:  # для Hamlib (rigctld)
            s.write({'ID': 'ID020;', 'PS': 'PS1;', 'AI': 'AI0;', 'MD': 'MD2;', 'FR': 'FR0;', 'FT': 'FT0;'}[c].encode())
        elif c.startswith('FA') and c[2:].isdigit():
            freq = int(c[2:]); log('FREQ %d' % freq)
        elif proto == 'kenwood' and c.startswith('TX'): log('PTT ON')   # TX; TX0; TX1;
        elif proto == 'kenwood' and c == 'RX': log('PTT OFF')
        elif proto == 'yaesu' and c in ('MX1', 'TX1'): log('PTT ON')
        elif proto == 'yaesu' and c in ('MX0', 'TX0'): log('PTT OFF')
