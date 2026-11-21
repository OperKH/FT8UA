#!/usr/bin/env python3
"""Тривалий прогін FT8UA в емуляторі (передреліз, п. 9): тестовий ефір + автопілот, рядок раз на 10 хв.
Лише emulator-5554 (ANDROID_SERIAL), лише тестовий ефір застосунку. Зупинка: kill $(cat ~/ft8ua-stab/stab.pid)
Лог: ~/projects/ft8ua/docs/review/stabilnist-2026-11-17.md (таблиця), подробиці — ~/ft8ua-stab/events.log"""
import json, os, subprocess, sys, time, urllib.request

A = os.path.expanduser("~/Android/Sdk/platform-tools/adb")
SER = "emulator-5554"
U = "http://127.0.0.1:7062"
OUT = os.path.expanduser(os.environ.get("STAB_OUT", "~/projects/ft8ua/docs/review/stabilnist-2026-11-17.md"))  # 21.11: STAB_OUT — свій звіт на прогін
EV = os.path.expanduser("~/ft8ua-stab/events.log")
HOURS = float(sys.argv[1]) if len(sys.argv) > 1 else 48
STEP = 600


def adb(*a, t=30):
    try:
        return subprocess.run([A, "-s", SER] + list(a), capture_output=True, text=True, timeout=t).stdout
    except Exception as e:
        return ""


def ev(m):
    with open(EV, "a") as f:
        f.write(time.strftime("%d.%m %H:%M:%S ") + m + "\n")


def st():
    try:
        return json.load(urllib.request.urlopen(U + "/api/state", timeout=5))
    except Exception:
        return None


def cmd(q):
    try:
        urllib.request.urlopen(U + "/api/cmd?" + q, timeout=5).read()
    except Exception:
        pass


def pid():
    return adb("shell", "pidof", "ua.ft8ua").strip()


ALLOW = ("Allow", "While using the app", "Дозволити", "Під час використання додатка")


def dialogs():
    """18.11: свіжа установка — системні запити (фон, мікрофон, Bluetooth, сповіщення) блокували програму 55 хв. Підтверджуємо самі."""
    import re
    for _ in range(6):
        top = adb("shell", "dumpsys", "activity", "activities")
        m = re.search(r"topResumedActivity=\S+ \S+ (\S+)", top)
        if not m or m.group(1).startswith("ua.ft8ua/"):
            return
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        x = adb("shell", "cat", "/sdcard/u.xml")
        hit = None
        for t in ALLOW:
            mm = re.search(r'text="' + re.escape(t) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
            if mm:
                hit = [int(v) for v in mm.groups()]
                break
        if not hit:
            ev("діалог поверх програми без кнопки дозволу: " + m.group(1))
            return
        adb("shell", "input", "tap", str((hit[0] + hit[2]) // 2), str((hit[1] + hit[3]) // 2))
        ev("системний запит підтверджено: " + m.group(1))
        time.sleep(3)


def setup():
    """Тестовий ефір + автопілот (після перезапуску програми тестовий ефір вимикається — вмикаємо знову)."""
    adb("forward", "tcp:7062", "tcp:7052")
    if not pid():
        adb("shell", "am", "start", "-n", "ua.ft8ua/.android.MainActivity")
        time.sleep(15)
    dialogs()
    cmd("c=set&k=x.call&v=UT0TST"); cmd("c=set&k=x.grid&v=KO50"); cmd("c=set&k=x.dev&v=1")
    s = st()
    if s and s.get("bandHz"):
        cmd("c=vox&b=%d" % s["bandHz"])
    cmd("c=auto&v=1")


def pss():
    o = adb("shell", "dumpsys", "meminfo", "ua.ft8ua")
    for l in o.splitlines():
        if l.strip().startswith("TOTAL"):
            p = [x for x in l.split() if x.isdigit()]
            if p:
                return int(p[0]) // 1024
    return 0


if not os.path.exists(OUT):
    with open(OUT, "w") as f:
        f.write("# Стабільність: тестовий ефір + автопілот в емуляторі (передреліз, п. 9)\n\n"
                "Запуск 17.11.2026, емулятор potuzhnyi (ft8ua34, Android 14), FT8UA 2.0.0-test47 (ключ емулятора). "
                "Скрипт ~/ft8ua-stab/stab.py (nohup), рядок раз на 10 хв; події — ~/ft8ua-stab/events.log.\n"
                "QSO — приріст лічильника за 10 хв / усього; декодування — медіана й максимум за 10 хв (мс); "
                "падіння — нові записи logcat -b crash для ua.ft8ua; ANR — am_anr у events; перезап. — змінився pid; "
                "авто — скільки разів автопілот вимкнувся сам (і був увімкнений скриптом).\n\n"
                "| час | год | PSS МБ | QSO +/усього | декод. мед/макс мс | декодів/цикл мед | падіння | ANR | перезап. | авто вимк. |\n"
                "|---|---|---|---|---|---|---|---|---|---|\n")

adb("logcat", "-b", "crash", "-c")
setup()
t0 = time.time(); p0 = pid(); ev("старт, pid " + p0)
tot_q = 0; last_qs = None; seen = None; crashes = anrs = restarts = autooff = 0
dec, nd = [], []
nxt = t0 + STEP; q_int = 0
anr_seen = set()
while time.time() - t0 < HOURS * 3600:
    s = st()
    if s:
        qs = s.get("qs", 0)
        if last_qs is not None and qs >= last_qs:
            q_int += qs - last_qs
        last_qs = qs
        if s.get("decMs") and s.get("utc", 0) // 15000 != seen:
            seen = s["utc"] // 15000
            dec.append(s["decMs"]); nd.append(s.get("ndec", 0))
        if not s.get("auto"):
            autooff += 1; ev("автопілот вимкнувся: note=%s" % s.get("note", "")); setup()
    p = pid()
    if p != p0:
        restarts += 1; ev("pid %s → %s" % (p0, p or "немає")); p0 = p; last_qs = None
        time.sleep(5); setup(); p0 = pid()
    if time.time() >= nxt:
        nxt += STEP
        c = adb("logcat", "-d", "-b", "crash")
        n = c.count("ua.ft8ua")
        if n:
            crashes += 1; ev("падіння:\n" + "\n".join(c.splitlines()[:30])); adb("logcat", "-b", "crash", "-c")
        for l in adb("logcat", "-d", "-b", "events", "-s", "am_anr").splitlines():
            if "ua.ft8ua" in l and l not in anr_seen:
                anr_seen.add(l); anrs += 1; ev("ANR: " + l)
        tot_q += q_int
        d = sorted(dec); k = sorted(nd)
        row = "| %s | %.1f | %d | +%d / %d | %s / %s | %s | %d | %d | %d | %d |\n" % (
            time.strftime("%d.%m %H:%M"), (time.time() - t0) / 3600, pss(), q_int, tot_q,
            d[len(d) // 2] if d else "-", d[-1] if d else "-", k[len(k) // 2] if k else "-",
            crashes, anrs, restarts, autooff)
        with open(OUT, "a") as f:
            f.write(row)
        dec, nd, q_int = [], [], 0
    time.sleep(2)
cmd("c=auto&v=0"); cmd("c=stop")
ev("кінець: %.1f год" % HOURS)
with open(OUT, "a") as f:
    f.write("\nКінець прогону: %s.\n" % time.strftime("%d.%m %H:%M"))
