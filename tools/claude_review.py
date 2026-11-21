#!/usr/bin/env python3
"""Повна перевірка коду FT8UA через Claude API (шукає помилки, не стиль).

Запуск: ANTHROPIC_API_KEY=... python3 tools/claude_review.py [вихідний_файл.md]
"""
import json, os, subprocess, sys, time, urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor

MODEL = os.environ.get("REVIEW_MODEL", "claude-sonnet-5-5")
EXT = (".java", ".kt", ".js", ".html", ".py", ".sh")
SKIP = ("lib/", ".github/")
CHUNK = int(os.environ.get("REVIEW_CHUNK", "60000"))  # символів на один запит
WORKERS = 6

PROMPT = """Ти досвідчений рецензент коду. Перед тобою частина файлу з проєкту FT8UA —
українська програма для радіоаматорського зв'язку FT8/FT4 (Java 8 ядро, Android, Windows, веб-інтерфейс).

Знайди ТІЛЬКИ справжні помилки, які можуть зламати роботу:
- падіння (NullPointer, вихід за межі масиву, ділення на нуль, необроблені винятки);
- логічні помилки (неправильні умови, плутанина одиниць, частот, часу UTC, порядку байтів);
- витоки ресурсів (незакриті потоки, сокети, файли, аудіо);
- проблеми потоків (гонки, взаємні блокування, зміна UI не з того потоку);
- безпека (ін'єкції, XSS у веб-інтерфейсі, відкриті порти без перевірки, паролі в коді);
- помилки протоколу FT8/FT4, CAT, ADIF.
НЕ пиши про стиль, назви змінних, коментарі, форматування чи «можна покращити».

Формат відповіді (українською), кожна знахідка окремим пунктом:
- [КРИТИЧНО|ВАЖЛИВО|ДРІБНО] рядок N: що не так → як виправити
Якщо справжніх помилок немає — напиши рівно: ОК
"""


def files():
    out = subprocess.run(["git", "ls-files"], capture_output=True, text=True).stdout.split()
    only = os.environ.get("REVIEW_FILES", "").split()
    if only:
        return [f for f in out if f in only]
    return [f for f in out if f.endswith(EXT) and not f.startswith(SKIP)]


def chunks(path):
    lines = open(path, encoding="utf-8", errors="replace").read().split("\n")
    buf, size, start = [], 0, 1
    for i, line in enumerate(lines, 1):
        numbered = f"{i}: {line}"
        if size + len(numbered) > CHUNK and buf:
            yield start, i - 1, "\n".join(buf)
            buf, size, start = [], 0, i
        buf.append(numbered)
        size += len(numbered) + 1
    if buf:
        yield start, len(lines), "\n".join(buf)


def ask(text):
    body = {"model": MODEL, "max_tokens": int(os.environ.get("REVIEW_MAX_TOKENS", "32000")),
            "messages": [{"role": "user", "content": PROMPT + "\n\n" + text}]}
    req = urllib.request.Request(
        "https://api.anthropic.com/v1/messages", data=json.dumps(body).encode(),
        headers={"x-api-key": os.environ["ANTHROPIC_API_KEY"],
                 "anthropic-version": "2023-06-01", "content-type": "application/json"})
    for attempt in range(6):
        try:
            r = json.load(urllib.request.urlopen(req, timeout=600))
            txt = "".join(b.get("text", "") for b in r.get("content", []) if b.get("type") == "text").strip()
            if txt and r.get("stop_reason") != "max_tokens":
                return txt, r.get("usage", {})
            if txt and attempt >= 2:
                return txt + "\n(відповідь обрізана за довжиною)", r.get("usage", {})
            print(f"  порожня відповідь (stop_reason={r.get('stop_reason')}), повтор", flush=True)
        except urllib.error.HTTPError as e:
            msg = e.read().decode(errors="replace")
            if e.code in (429, 500, 502, 503, 529):
                print(f"  HTTP {e.code}, повтор через {10 * (attempt + 1)} с", flush=True)
            else:
                return f"ПОМИЛКА API {e.code}: {msg[:300]}", {}
        except Exception as e:  # мережа, таймаут
            print(f"  {type(e).__name__}: {e}, повтор", flush=True)
        time.sleep(10 * (attempt + 1))
    return "ПОМИЛКА: не вдалося отримати відповідь після 6 спроб", {}


def review(job):
    path, a, b, text = job
    head = f"Файл: {path} (рядки {a}–{b})\n\n"
    res, usage = ask(head + text)
    print(f"✓ {path} {a}–{b}", flush=True)
    return path, a, b, res, usage


def main():
    out_path = sys.argv[1] if len(sys.argv) > 1 else "review.md"
    jobs = [(f, a, b, t) for f in files() for a, b, t in chunks(f)]
    print(f"Файлів: {len(files())}, запитів: {len(jobs)}, модель: {MODEL}", flush=True)
    with ThreadPoolExecutor(WORKERS) as ex:
        results = list(ex.map(review, jobs))

    tin = sum(u.get("input_tokens", 0) for *_, u in results)
    tout = sum(u.get("output_tokens", 0) for *_, u in results)
    found = [r for r in results if r[3].strip() != "ОК"]
    lines = [f"# Перевірка коду FT8UA ({MODEL})", "",
             f"Файлів: {len(set(r[0] for r in results))}, запитів: {len(results)}, "
             f"із зауваженнями: {len(found)}. Токени: вхід {tin}, вихід {tout}.", ""]
    for path, a, b, res, _ in sorted(found, key=lambda r: (r[0], r[1])):
        lines += [f"## {path} (рядки {a}–{b})", "", res, ""]
    report = "\n".join(lines)
    open(out_path, "w", encoding="utf-8").write(report)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8").write(report[:900000])
    print(report)


if __name__ == "__main__":
    main()
