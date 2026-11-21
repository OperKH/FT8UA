#!/usr/bin/env python3
# cmp.py SETDIR A.txt [B.txt] — % за сценами й SNR, хибні, виграш/втрати
import sys, collections
sys.path.insert(0, '/home/claude/ag_g/tools')
from decoder_compare import load_truth, load_dec, BINS
d = sys.argv[1]; T = load_truth(d)
runs = [(p, load_dec(p)) for p in sys.argv[2:]]
scenes = sorted({v['scene'] for v in T.values()})
def pct(ks, D): return 100.0*sum(k in D for k in ks)/max(1,len(ks))
hdr = "%-18s" % "" + "".join("%10s" % p.split('/')[-1][:9] for p, _ in runs)
print(hdr)
print("%-18s" % "ALL" + "".join("%10.2f" % pct(list(T), D) for _, D in runs), len(T))
for s in scenes:
    ks = [k for k, v in T.items() if v['scene'] == s]
    print("%-18s" % s + "".join("%10.2f" % pct(ks, D) for _, D in runs), len(ks))
for lo, hi in BINS:
    ks = [k for k, v in T.items() if lo <= v['snr'] < hi]
    print("%-18s" % ("snr %d..%d" % (lo, hi)) + "".join("%10.2f" % pct(ks, D) for _, D in runs), len(ks))
print("%-18s" % "FALSE" + "".join("%10d" % sum(1 for k in D if k not in T) for _, D in runs))
for p, D in runs:
    for k in D:
        if k not in T: print("  false", p.split('/')[-1], k, D[k][2:])
if len(runs) == 2:
    A, B = runs[0][1], runs[1][1]
    g = [k for k in T if k in B and k not in A]; l = [k for k in T if k in A and k not in B]
    print("gain", len(g), "lost", len(l))
    for k in l: print("  lost", k, T[k])
