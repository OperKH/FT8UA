#!/usr/bin/env python3
"""Поріг короткого заміру декодера (GitHub Actions, черга п. 18).

  python3 tools/bench_gate.py WAVDIR NEW.txt [OLD.txt]
WAVDIR — синтетичний ефір DecoderBench (truth.csv), NEW/OLD — декодування «файл|текст|…» цього й попереднього коміту.
Червоне (код 1): є хибні декодування або правильних менше, ніж у попередньому коміті.
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from decoder_compare import load_truth, load_dec  # noqa: E402


def score(truth, path):
    dec = load_dec(path)
    hit = sum(1 for k in truth if k in dec)
    false = sorted(k for k in dec if k not in truth)
    return hit, false


def main():
    wav, new = sys.argv[1], sys.argv[2]
    old = sys.argv[3] if len(sys.argv) > 3 and os.path.isfile(sys.argv[3]) else None
    truth = load_truth(wav)
    n = len(truth)
    h, f = score(truth, new)
    lines = [f"Декодер, {len({k[0] for k in truth})} циклів, {n} сигналів:",
             f"- цей коміт: {h} ({100.0 * h / n:.1f} %), хибних {len(f)}"]
    bad = []
    if f:
        bad.append("хибні декодування: " + "; ".join(f"{a} «{b}»" for a, b in f[:10]))
    if old:
        ho, fo = score(truth, old)
        lines.append(f"- попередній: {ho} ({100.0 * ho / n:.1f} %), хибних {len(fo)}")
        if h < ho:
            bad.append(f"правильних менше, ніж у попередньому коміті ({h} < {ho})")
    else:
        lines.append("- попереднього заміру немає — порівнюю лише хибні")
    lines.append("ПОРІГ: " + ("ПРОВАЛЕНО — " + "; ".join(bad) if bad else "OK (не гірше, хибних 0)"))
    text = "\n".join(lines)
    print(text)
    s = os.environ.get("GITHUB_STEP_SUMMARY")
    if s:
        with open(s, "a", encoding="utf-8") as o:
            o.write(text.replace("\n", "\n\n") + "\n")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
