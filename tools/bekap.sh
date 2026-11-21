#!/bin/bash
# Бекап FT8UA на сервері: git bundle (уся історія, усі гілки) + те, чого немає в git:
# ref20 (еталонні записи), ключ підпису (~/projects/work), випуски (~/ft8ua-beta*), скрипти прогону (~/ft8ua-stab).
# ~/backup/ft8ua/<дата_час>/, права 700; лишаються 5 останніх. Спершу — git push (GitHub).
set -e
V=$(cd "$(dirname "$0")/.." && pwd)
B=${FT8UA_BEKAP:-$HOME/backup/ft8ua}
T=$B/$(date +%Y%m%d_%H%M)
mkdir -p "$T"; chmod 700 "$B" "$T"
cd "$V"
git push -q origin --all 2>&1 | tail -2 || echo "git push: не вдалося (бекап на сервері все одно робиться)"
git bundle create -q "$T/ft8ua.bundle" --all
# Д13: збій перевірки — помилка й код ≠ 0 (раніше «&&» під set -e мовчав)
if git bundle verify -q "$T/ft8ua.bundle" >/dev/null 2>&1; then echo "git bundle: OK ($(git rev-parse --short HEAD))"; else echo "ПОМИЛКА: git bundle verify — копія $T/ft8ua.bundle пошкоджена" >&2; exit 1; fi
tar czf "$T/ref20.tgz" -C "$V" ref20 2>/dev/null || true
if [ -d "$HOME/projects/work" ]; then tar czf "$T/work-klyuch.tgz" -C "$HOME/projects" work || { echo "ПОМИЛКА: копія ключа підпису (work) не вдалася" >&2; exit 1; }; chmod 600 "$T/work-klyuch.tgz"; fi
for d in "$HOME"/ft8ua-beta* "$HOME/ft8ua-stab"; do [ -d "$d" ] || continue; tar czf "$T/$(basename "$d").tgz" --exclude='*.log' -C "$HOME" "$(basename "$d")" || { echo "ПОМИЛКА: архів $(basename "$d")" >&2; exit 1; }; done
(cd "$T" && sha256sum * > SHA256SUMS)
ls -1dt "$B"/2* | tail -n +6 | xargs -r rm -rf
echo "⚠ Ключ підпису APK — лише на цьому диску: потрібна копія поза сервером (флешка, сейф)."
echo "Бекап: $T ($(du -sh "$T" | cut -f1)); усього копій: $(ls -1d "$B"/2* | wc -l)"
