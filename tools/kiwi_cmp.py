#!/usr/bin/env python3
"""Порівняння FT8UA і jt9 на записах справжнього ефіру (без «правди»): кількість, унікальні, підозра на хибні.

  python3 tools/kiwi_cmp.py UA.txt JT9.txt [CTY.dat] > звіт.txt
Рядки файлів — «файл|текст|snr|dt|f» (DecoderBench decode / jt9_parse.py). Ім'я WAV — «приймач_ддммрр_ггххсс.wav»:
усе до першого «_» — назва приймача. Розшифровка FT8UA вважається підозрілою, якщо її позивних немає в jt9 жодного разу
(на тому ж приймачі) і є ознака: невідомий префікс (cty.dat), неможливий локатор, позивний трапився лише раз.
Підозрілі виводяться для ручного розбору (рядок «SUSP»)."""
import collections, re, sys

CALL = re.compile(r"^(?:[A-Z0-9]{1,4}/)?[A-Z0-9]{1,3}[0-9][A-Z0-9]{0,4}[A-Z](?:/[A-Z0-9]{1,4})?$")
GRID = re.compile(r"^[A-R]{2}[0-9]{2}$")
WORDS = {"CQ", "DE", "QRZ", "RR73", "RRR", "73", "TU", "DX", "TEST", "R"}


def load(p):
    d = collections.OrderedDict()
    for line in open(p, encoding="utf-8", errors="replace"):
        x = line.rstrip("\n").split("|")
        if len(x) >= 2 and x[1].strip():
            d.setdefault((x[0], " ".join(x[1].split())), x)
    return d


def load_cty(p):
    pre, exact = set(), set()
    if not p: return None
    body = open(p, encoding="latin-1").read()
    for rec in body.split(";"):
        if ":" in rec:
            head, _, lst = rec.rpartition(":")
            pre.add(head.split(":")[-1].strip().lstrip("*")) if head.count(":") >= 7 else None
        else:
            lst = rec
        for t in lst.replace("\n", " ").split(","):
            t = re.sub(r"[\(\[\{<~].*", "", t.strip())
            if not t: continue
            (exact if t.startswith("=") else pre).add(t.lstrip("="))
    return pre, exact


def known(call, cty):
    if cty is None: return True
    pre, exact = cty
    c = max(call.split("/"), key=len)
    if c in exact or call in exact: return True
    return any(c[:i] in pre for i in range(len(c), 0, -1))


def calls(txt):
    out = []
    for t in txt.split():
        if t.startswith("<"): continue
        if t in WORDS or GRID.match(t) or re.match(r"^R?[+-]\d\d$", t): continue
        out.append(t)
    return out


def main():
    U, J = load(sys.argv[1]), load(sys.argv[2])
    cty = load_cty(sys.argv[3]) if len(sys.argv) > 3 else None
    rx = lambda f: f.split("_")[0]
    jcalls = collections.defaultdict(set); ucount = collections.Counter()
    for (f, t) in J: jcalls[rx(f)].update(calls(t))
    for (f, t) in U: ucount.update((rx(f), c) for c in calls(t))
    st = collections.defaultdict(lambda: [set(), 0, 0, 0, 0])
    for (f, _) in list(U) + list(J): st[rx(f)][0].add(f)
    for k in U: st[rx(k[0])][1] += 1; st[rx(k[0])][3] += k not in J
    for k in J: st[rx(k[0])][2] += 1; st[rx(k[0])][4] += k not in U
    print("%-12s %6s %7s %7s %7s %7s" % ("приймач", "циклів", "FT8UA", "jt9", "лише UA", "лише jt9"))
    tot = [0, 0, 0, 0, 0]
    for r in sorted(st):
        v = st[r]; row = [len(v[0])] + v[1:]
        tot = [a + b for a, b in zip(tot, row)]
        print("%-12s %6d %7d %7d %7d %7d" % ((r,) + tuple(row)))
    print("%-12s %6d %7d %7d %7d %7d" % (("РАЗОМ",) + tuple(tot)))
    nsusp = 0
    for k, x in U.items():
        if k in J: continue
        f, t = k; r = rx(f); cs = calls(t)
        why = []
        for c in cs:
            if c in jcalls[r]: continue
            if not CALL.match(c): why.append("формат " + c)
            elif not known(c, cty): why.append("префікс " + c)
            if ucount[(r, c)] == 1: why.append("одноразовий " + c)
        g = [w for w in t.split() if GRID.match(w) and w != "RR73"]
        if any(w[:2] > "RR" for w in g): why.append("локатор")
        if not cs and not t.startswith("<"): why.append("вільний текст")
        tag = "SUSP" if why and not all(c in jcalls[r] for c in cs) else "only"
        nsusp += tag == "SUSP"
        print("%s %s|%s|snr %s dt %s f %s  %s" % (tag, f, t, x[2] if len(x) > 2 else "", x[3] if len(x) > 3 else "", x[4] if len(x) > 4 else "", "; ".join(why)))
    print("підозрілих:", nsusp)


if __name__ == "__main__":
    main()
