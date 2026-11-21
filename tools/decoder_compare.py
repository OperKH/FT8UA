#!/usr/bin/env python3
"""Порівняння декодерів FT8 на синтетичному ефірі з відомим вмістом + аналіз Claude.

  python3 tools/decoder_compare.py WAVDIR OUT.md  ft8ua=ua.txt wsjtx=jt9.txt ft8_lib=lib.txt ...
Кожен файл декодувань має рядки «файл|текст|snr|dt|f» (порожні поля дозволені).
Якщо є ANTHROPIC_API_KEY і REF_SRC (тека з вихідниками декодерів), додає аналіз Claude.
"""
import collections, glob, json, os, sys, time, urllib.request, urllib.error

BINS = [(-99, -24), (-24, -21), (-21, -18), (-18, -15), (-15, -10), (-10, 99)]


def load_truth(d):
    t = {}
    for line in open(os.path.join(d, "truth.csv"), encoding="utf-8"):
        f, tx, snr, fr, dt, sc = line.rstrip("\n").split("|")
        t[(f, tx)] = dict(snr=float(snr), f=float(fr), dt=float(dt), scene=sc)
    return t


def load_dec(path):
    out = {}
    for line in open(path, encoding="utf-8", errors="replace"):
        p = line.rstrip("\n").split("|")
        if len(p) >= 2 and p[1].strip():
            out[(p[0], " ".join(p[1].split()))] = p
    return out


def stats(truth, dec):
    hit = [k for k in truth if k in dec]
    false = [k for k in dec if k not in truth]
    by_bin = []
    for lo, hi in BINS:
        ks = [k for k, v in truth.items() if lo <= v["snr"] < hi]
        by_bin.append((lo, hi, sum(k in dec for k in ks), len(ks)))
    by_scene = collections.defaultdict(lambda: [0, 0])
    for k, v in truth.items():
        by_scene[v["scene"]][1] += 1
        by_scene[v["scene"]][0] += k in dec
    return hit, false, by_bin, by_scene


def report(wavdir, decs, times):
    truth = load_truth(wavdir)
    names = list(decs)
    S = {n: stats(truth, decs[n]) for n in names}
    L = ["# Порівняння декодерів FT8", "",
         f"Синтетичний ефір: {len({k[0] for k in truth})} циклів, {len(truth)} сигналів з відомим текстом, SNR −27…+3 dB "
         "(як у WSJT-X: у смузі 2500 Гц). Сцени: білий шум, тіснява, імпульсні завади, несучі, сильний сусід, великий Δt.", "",
         "## Загалом", "", "| Декодер | Знайдено | % | Хибних | с/цикл |", "|---|---|---|---|---|"]
    for n in names:
        h, fa, _, _ = S[n]
        L.append(f"| {n} | {len(h)} | {100*len(h)/len(truth):.1f} | {len(fa)} | {times.get(n, '?')} |")
    L += ["", "## За рівнем сигналу (знайдено / всього)", "", "| SNR, dB | " + " | ".join(names) + " |", "|---|" + "---|" * len(names)]
    for i, (lo, hi) in enumerate(BINS):
        row = [f"{S[n][2][i][2]}/{S[n][2][i][3]}" for n in names]
        L.append(f"| {'<' if lo < -90 else ''}{lo if lo > -90 else hi}{'' if lo < -90 else '…' + (str(hi) if hi < 90 else '')} | " + " | ".join(row) + " |")
    scenes = sorted({v["scene"] for v in truth.values()})
    L += ["", "## За сценою (% знайдених)", "", "| Сцена | " + " | ".join(names) + " |", "|---|" + "---|" * len(names)]
    for sc in scenes:
        L.append(f"| {sc} | " + " | ".join(f"{100*S[n][3][sc][0]/max(1,S[n][3][sc][1]):.0f}%" for n in names) + " |")
    if "ft8ua" in decs:
        others = [n for n in names if n != "ft8ua"]
        miss = [k for k in truth if k not in decs["ft8ua"] and any(k in decs[o] for o in others)]
        only = [k for k in truth if k in decs["ft8ua"] and not any(k in decs[o] for o in others)]
        L += ["", f"## FT8UA пропустив, а інші знайшли: {len(miss)}", ""]
        for k in sorted(miss, key=lambda k: truth[k]["snr"])[:60]:
            v = truth[k]; who = ",".join(o for o in others if k in decs[o])
            L.append(f"- {k[0]} `{k[1]}` SNR {v['snr']:+.1f} f {v['f']:.0f} Δt {v['dt']:+.2f} ({v['scene']}) — знайшли: {who}")
        L += ["", f"## Знайшов лише FT8UA: {len(only)}", ""]
        for n in names:
            fa = S[n][1]
            if fa:
                L += [f"", f"## Хибні декодування {n}: {len(fa)}", ""] + [f"- {k[0]} `{k[1]}`" for k in fa[:20]]
    return "\n".join(L)


PROMPT = """Ти експерт із цифрових видів радіозв'язку і декодерів FT8 (WSJT-X, JTDX, WSJT-X Improved, MSHV, ft8_lib).
Перед тобою: (1) результати вимірювань — декодер програми FT8UA (Java, порт WSJT-X) проти інших декодерів на однаковому
синтетичному ефірі з відомим вмістом; (2) вихідний код декодера FT8UA; (3) вихідний код еталонних декодерів.

Склади звіт українською для автора FT8UA:
1. Висновки з вимірювань: де FT8UA відстає чи випереджає, на яких рівнях сигналу і сценах (тіснява, імпульсні завади,
   несучі, сильний сусід, великий Δt), чи є хибні декодування. Тільки те, що видно з цифр.
2. Помилки та розбіжності в коді FT8UA порівняно з еталоном (конкретні місця: метод/рядок, що не так, як виправити).
   Відрізняй справжні помилки від свідомих спрощень.
3. Пропозиції щодо покращення, впорядковані за очікуваним виграшем і складністю: що взяти з WSJT-X 3.x (багатопотоковий
   декодер, етапи), JTDX (компенсація АРП, агресивніші проходи), ft8_lib, AP-декодування, віднімання сигналів, фільтр
   хибних декодувань, подавлення імпульсних завад і несучих до декодера. Для кожної — очікуваний ефект і ризики.
   Зважай, що FT8UA працює на телефоні (обмежений процесор, цикл 15 с).
Пиши конкретно, без загальних фраз. Нічого не вигадуй про код, якого не бачиш."""


def claude(text):
    body = {"model": os.environ.get("ANALYSIS_MODEL", "claude-opus-5-5"), "max_tokens": 64000, "output_config": {"effort": os.environ.get("ANALYSIS_EFFORT", "medium")},
            "messages": [{"role": "user", "content": PROMPT + "\n\n" + text}]}
    req = urllib.request.Request("https://api.anthropic.com/v1/messages", data=json.dumps(body).encode(),
                                 headers={"x-api-key": os.environ["ANTHROPIC_API_KEY"], "anthropic-version": "2023-06-01",
                                          "content-type": "application/json"})
    for attempt in range(5):
        try:
            r = json.load(urllib.request.urlopen(req, timeout=900))
            txt = "".join(b.get("text", "") for b in r.get("content", []) if b.get("type") == "text").strip()
            if txt:
                return txt + ("\n\n(відповідь обрізана за довжиною)" if r.get("stop_reason") == "max_tokens" else "")
            print("порожня відповідь, stop_reason", r.get("stop_reason"), r.get("usage"), flush=True)
        except urllib.error.HTTPError as e:
            msg = e.read().decode(errors="replace")
            print("HTTP", e.code, msg[:300], flush=True)
            if e.code not in (429, 500, 502, 503, 529):
                return f"Аналіз не вдався: HTTP {e.code} {msg[:300]}"
        except Exception as e:
            print(type(e).__name__, e, flush=True)
        time.sleep(20 * (attempt + 1))
    return "Аналіз не вдався після 5 спроб."


def sources():
    parts = []
    files = ["core/src/ua/ft8ua/core/Ft8Wsjt.java"]
    ref = os.environ.get("REF_SRC", "")
    if ref:
        for pat in ["ft8d/*.f90", "ft8d/*.c", "ft8_lib/ft8/decode.c", "ft8_lib/ft8/decode.h", "ft8_lib/ft8/ldpc.c",
                    "ft8_lib/ft8/constants.c"]:
            files += sorted(glob.glob(os.path.join(ref, pat)))
    for f in files:
        try:
            txt = open(f, encoding="utf-8", errors="replace").read()
        except OSError:
            continue
        parts.append(f"===== {os.path.relpath(f, ref) if ref and f.startswith(ref) else f} =====\n{txt[:120000]}")
    return "\n\n".join(parts)[:600000]


def main():
    wavdir, out = sys.argv[1], sys.argv[2]
    decs, times = {}, {}
    for a in sys.argv[3:]:
        name, path = a.split("=", 1)
        if os.path.exists(path):
            decs[name] = load_dec(path)
        tpath = path + ".time"
        if os.path.exists(tpath):
            times[name] = open(tpath).read().strip()
    rep = report(wavdir, decs, times)
    print(rep, flush=True)
    if os.environ.get("ANTHROPIC_API_KEY"):
        rep += "\n\n---\n\n# Аналіз (Claude)\n\n" + claude("# ВИМІРЮВАННЯ\n\n" + rep + "\n\n# КОД\n\n" + sources())
    open(out, "w", encoding="utf-8").write(rep)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8").write(rep[:900000])
    print(rep[rep.find("# Аналіз"):] if "# Аналіз" in rep else "", flush=True)


if __name__ == "__main__":
    main()
