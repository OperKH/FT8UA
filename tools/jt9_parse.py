#!/usr/bin/env python3
"""Перетворити вивід jt9 («файл<TAB>рядок jt9») у формат порівняння: файл|текст|snr|dt|f."""
import re, sys
out = open(sys.argv[2], "w")
for line in open(sys.argv[1], errors="replace"):
    f, _, rest = line.partition("\t")
    m = re.match(r"\s*\d{4,6}\s+(-?\d+)\s+(-?[\d.]+)\s+(\d+)\s+~\s+(.*?)\s*$", rest)
    if m:
        txt = re.sub(r"\s+(a\d+|\?)$", "", m.group(4)).strip()
        out.write(f"{f}|{' '.join(txt.split())}|{m.group(1)}|{m.group(2)}|{m.group(3)}\n")
