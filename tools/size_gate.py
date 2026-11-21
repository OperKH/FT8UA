#!/usr/bin/env python3
"""Ворота розміру ядра (K5): файл ядра > 600 рядків або метод > 120 рядків — червоне.

Декодер (Ft8Wsjt, Ft4Wsjt, Ldpc174, Msg77) — поза воротами. Винятки — tools/size_gate.txt: поточні великі файли/методи зі стелею «не більше, ніж зараз»
(рядок «шлях N» — стеля файла, «шлях#метод N» — стеля методу). Стеля лише знижується: коли файл
або метод стає меншим, ворота підказують нове число (оновити — `tools/size_gate.py --update`).

tools/size_gate.py [--update]   код виходу 0 — усе в межах.
"""
import os
import re
import sys

V = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
ROOT = os.path.join(V, 'core', 'src')
CEIL = os.path.join(V, 'tools', 'size_gate.txt')
MAX_FILE, MAX_METHOD = 600, 120
# Декодер — поза воротами (його розбиває лише план декодера, docs/plan/dekoder.md).
DECODER = ('Ft8Wsjt.java', 'Ft4Wsjt.java', 'Ldpc174.java', 'Msg77.java')

KEYWORDS = {'if', 'for', 'while', 'switch', 'catch', 'synchronized', 'return', 'new', 'else', 'try', 'do', 'throw'}
HEAD = re.compile(r'(\w+)\s*\([^()]*(?:\([^()]*\)[^()]*)*\)\s*(?:throws\s+[\w.,\s]+)?$', re.S)


def strip(src):
    """Код без коментарів, рядків і символів (переноси рядків лишаються — номери рядків ті самі)."""
    out, i, n = [], 0, len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            j = src.find('\n', i)
            i = n if j < 0 else j
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2)
            j = n if j < 0 else j + 2
            out.append('\n' * src.count('\n', i, j))
            i = j
        elif c in '"\'':
            j = i + 1
            while j < n and src[j] != c:
                j += 2 if src[j] == '\\' else 1
            out.append(c + c)
            i = j + 1
        else:
            out.append(c)
            i += 1
    return ''.join(out)


def methods(src):
    """[(назва, рядків)] для методів і конструкторів (тіло від «{» до «}» включно), разом із вкладеними."""
    s = strip(src)
    res, stack = [], []
    for i, c in enumerate(s):
        if c == '{':
            j = i - 1
            while j >= 0 and s[j] in ' \t\r\n':
                j -= 1
            k = max(s.rfind(';', 0, i), s.rfind('{', 0, i), s.rfind('}', 0, i))
            head = s[k + 1:i].strip()
            m = HEAD.search(head) if head.endswith(')') or 'throws' in head else None
            name = m.group(1) if m and m.group(1) not in KEYWORDS and '=' not in head.split('(')[0] and not head.split('(')[0].strip().endswith(('new', '->')) else None
            if name and re.search(r'\bnew\s+[\w.<>]+\s*\($', head[:m.start(1)] + name + '('):
                name = None
            stack.append((name, s.count('\n', 0, i)))
        elif c == '}' and stack:
            name, line0 = stack.pop()
            if name:
                res.append((name, s.count('\n', 0, i) - line0 + 1))
    return res


def scan():
    files, meths = {}, {}
    for d, _, fs in os.walk(ROOT):
        for f in fs:
            if not f.endswith('.java') or f in DECODER:
                continue
            p = os.path.join(d, f)
            rel = os.path.relpath(p, V).replace(os.sep, '/')
            src = open(p, encoding='utf-8').read()
            files[rel] = src.count('\n') + (0 if src.endswith('\n') else 1)
            for name, n in methods(src):
                key = rel + '#' + name
                meths[key] = max(meths.get(key, 0), n)
    return files, meths


def load():
    c = {}
    if os.path.exists(CEIL):
        for line in open(CEIL, encoding='utf-8'):
            line = line.split('//')[0].strip()
            if line:
                k, v = line.rsplit(None, 1)
                c[k] = int(v)
    return c


def main():
    files, meths = scan()
    ceil = load()
    if '--update' in sys.argv:
        out = {k: v for k, v in files.items() if v > MAX_FILE}
        out.update({k: v for k, v in meths.items() if v > MAX_METHOD})
        with open(CEIL, 'w', encoding='utf-8') as f:
            f.write('// Ворота розміру (tools/size_gate.py): стеля «не більше, ніж зараз» для файлів > %d рядків і методів > %d.\n' % (MAX_FILE, MAX_METHOD))
            f.write('// Лише знижувати. Нові файли й методи понад межу — не додавати сюди, а розбивати.\n')
            for k in sorted(out):
                f.write('%s %d\n' % (k, out[k]))
        print('Стелі оновлено: %d' % len(out))
        return 0
    bad, lower = [], []
    for k, v in sorted(list(files.items()) + list(meths.items())):
        lim = MAX_FILE if '#' not in k else MAX_METHOD
        cap = max(lim, ceil.get(k, lim))
        if v > cap:
            bad.append('%s: %d рядків (межа %d)' % (k, v, cap))
        elif k in ceil and v < ceil[k]:
            lower.append('%s: %d (стеля %d)' % (k, v, ceil[k]))
    for k in sorted(ceil):
        if k not in files and k not in meths:
            lower.append('%s: немає (стелю можна прибрати)' % k)
    for x in lower:
        print('  можна знизити стелю — ' + x)
    for x in bad:
        print('✗ завеликий ' + x)
    if bad:
        print('РОЗМІР: ✗ %d понад межу — розбийте (файл ≤ %d, метод ≤ %d рядків)' % (len(bad), MAX_FILE, MAX_METHOD))
        return 1
    print('РОЗМІР: УСЕ В МЕЖАХ (файлів %d, методів %d; винятків зі стелею %d)' % (len(files), len(meths), len(ceil)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
