#!/usr/bin/env python3
"""Тестовий ефір на запущеній програмі (Windows, macOS, Linux): N QSO автопілотом через локальний API.
python3 tools/air_test.py http://127.0.0.1:7051 2   — код 0, якщо QSO зроблено. Лише тестовий ефір (UT0TST), у справжній не передає."""
import json, sys, time, urllib.request
U, N = sys.argv[1], int(sys.argv[2])
def get(p): return json.load(urllib.request.urlopen(U + p, timeout=10))
def api(q): return get("/api/cmd?" + q)
api("c=set&k=x.call&v=UT0TST"); api("c=set&k=x.grid&v=KN88")
r = api("c=set&k=x.dev&v=1")
if not r.get("ok") or not get("/api/state").get("dev"): print("тестовий ефір не ввімкнувся", r); sys.exit(1)
api("c=vox&b=%d" % get("/api/state")["bandHz"])
q0 = get("/api/state").get("qs", 0)
api("c=auto&v=1")
t0, dec, seen, mx, on, s = time.time(), [], None, 0.0, None, {}
while time.time() - t0 < 120 + N * 150:
    s = get("/api/state")
    if s.get("utc", 0) // 15000 != seen and s.get("decMs"): seen = s["utc"] // 15000; dec.append(s["decMs"])
    if s.get("tx"): on = on or time.time()
    elif on: mx = max(mx, time.time() - on); on = None
    if s.get("qs", 0) - q0 >= N: break
    time.sleep(0.25)
api("c=auto&v=0"); api("c=tx&v=0"); api("c=set&k=x.dev&v=0")
dec.sort(); n = s.get("qs", 0) - q0
print("AIR: ver=%s QSO +%d/%d za %d s, dekod med %s max %s ms, TX max %.1f s" % (s.get("ver"), n, N, time.time() - t0, dec[len(dec)//2] if dec else "-", dec[-1] if dec else "-", mx))
sys.exit(0 if n >= N and mx < 16 else 1)
