#!/usr/bin/env python3
"""Тест: імітація Icom CI-V на віртуальному порту: адреса ADDR, відповідає на запит частоти (0x03) лише своєю адресою,
раз на 3 с шле трансляцію частоти (CI-V Transceive, FE FE 00 ADDR 00 ...). Файл STOP — замовкнути. Лог — у stdout."""
import sys, time, os, serial
port, addr = sys.argv[1], int(sys.argv[2], 16)
stop = sys.argv[3] if len(sys.argv) > 3 else ''
s = serial.Serial(port, 115200, timeout=0.1)
freq = 7074000
def bcd(f):
    out = []
    for _ in range(5):
        lo = f % 10; f //= 10; hi = f % 10; f //= 10
        out.append(hi << 4 | lo)
    return bytes(out)
buf = b''; last = 0
while True:
    silent = stop and os.path.exists(stop)
    d = s.read(64)
    if d: buf += d
    while b'\xfd' in buf:
        i = buf.index(b'\xfd'); fr = buf[:i + 1]; buf = buf[i + 1:]
        j = fr.find(b'\xfe\xfe')
        if j < 0: continue
        fr = fr[j:]
        if len(fr) < 6: continue
        dst, src, cmd = fr[2], fr[3], fr[4]
        print('RX dst=%02X cmd=%02X' % (dst, cmd), flush=True)
        if dst != addr or silent: continue
        if cmd == 0x03:
            s.write(b'\xfe\xfe' + bytes([src, addr, 0x03]) + bcd(freq) + b'\xfd')
        elif cmd == 0x05:
            freq = sum(((b >> 4) * 10 + (b & 15)) * 100 ** k for k, b in enumerate(fr[5:10]))
            s.write(b'\xfe\xfe' + bytes([src, addr, 0xFB, 0xFD]))
        else:
            s.write(b'\xfe\xfe' + bytes([src, addr, 0xFB, 0xFD]))
    if not silent and time.time() - last > 3:
        last = time.time()
        s.write(b'\xfe\xfe\x00' + bytes([addr, 0x00]) + bcd(freq) + b'\xfd')
