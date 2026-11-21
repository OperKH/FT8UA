#!/usr/bin/env python3
"""Порожні catch (код 10/10, K3): дозволено лише там, де причина очевидна (закриття ресурсу, сон, розбір чисел/дат
із чужих даних, відкат) або написана коментарем у тому ж рядку. Решта — Report.err(…), щоб збій було видно в журналі
подій і звіті тестерів. Файли, які ще не перевірено, мають стелю в tools/catch_gate.txt («не більше, ніж зараз»).

  python3 tools/catch_gate.py           — перевірка (код 1 — нове непояснене)
  python3 tools/catch_gate.py --list    — показати всі непояснені
  python3 tools/catch_gate.py --update  — переписати стелі (лише коли їх зменшили)
"""
import os, re, sys

V = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ROOTS = ["core/src", "android/app/src/ua", "desk/src", "relay/src"]
SKIP = {"Ft8Wsjt.java", "Ft4Wsjt.java", "Ldpc174.java", "Msg77.java"}  # декодер — окремий план
CEIL = os.path.join(V, "tools", "catch_gate.txt")
EMPTY = re.compile(r'catch \(([\w.| ]+) (\w+)\) \{ *\}')
OBVIOUS = re.compile(r'\.close\(|disconnect\(|[Ss]leep\(|\.join\(|parse(Int|Long|Double|Float)\(|valueOf\(|rollback\(|\.stop\(|'
                     r'interrupt\(|destroy\(|\.release\(|unregister|\.cancel\(|\.delete\(|closePort\(|InterruptedException')


def scan():
    out = {}
    for r in ROOTS:
        for dp, _, fs in os.walk(os.path.join(V, r)):
            for f in fs:
                if not f.endswith(".java") or f in SKIP:
                    continue
                p = os.path.join(dp, f)
                rel = os.path.relpath(p, V)
                if "/com/hoho/" in rel:
                    continue
                L = open(p, encoding="utf-8").read().split("\n")
                for i, l in enumerate(L):
                    for m in EMPTY.finditer(l):
                        tail = l[m.end():]
                        ctx = "\n".join(L[max(0, i - 3):i]) + "\n" + l[:m.start()]
                        if "//" in tail or tail.lstrip().startswith("/*") or OBVIOUS.search(l[:m.start()]) or OBVIOUS.search(m.group(1)) or (i > 0 and OBVIOUS.search(L[i - 1]) and l.strip().startswith(("}", "catch"))):
                            continue
                        out.setdefault(rel, []).append(i + 1)
    return out


def main():
    got = scan()
    if "--list" in sys.argv:
        for k in sorted(got):
            print(k, got[k])
        return 0
    if "--update" in sys.argv:
        with open(CEIL, "w", encoding="utf-8") as o:
            o.write("# Стелі непояснених порожніх catch (tools/catch_gate.py): файл і кількість. Рости не можна.\n")
            for k in sorted(got):
                o.write("%s %d\n" % (k, len(got[k])))
        print("Стелі оновлено: %d файлів" % len(got))
        return 0
    ceil = {}
    if os.path.exists(CEIL):
        for l in open(CEIL, encoding="utf-8"):
            l = l.strip()
            if l and not l.startswith("#"):
                k, v = l.rsplit(" ", 1)
                ceil[k] = int(v)
    bad = [(k, v) for k, v in sorted(got.items()) if len(v) > ceil.get(k, 0)]
    for k, v in bad:
        print("✗ %s: непояснений порожній catch (рядки %s) — Report.err(…) або коментар чому" % (k, ", ".join(map(str, v))))
    if bad:
        return 1
    print("ПОРОЖНІ CATCH: OK (непояснених у файлах зі стелею: %d)" % sum(len(v) for v in got.values()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
