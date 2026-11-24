#!/bin/bash
# Перенесення коду в публічний репозиторій UARO: github.com/uaro-radio/FT8UA.
# Цей репозиторій (ut3utx-73/FT8UA, приватний) — чорновик з повною історією, планами й звітами.
# Публічний — лише код, збірка, тести, довідка й ліцензії; кожне перенесення — один коміт «FT8UA <версія>».
#
#   tools/public_sync.sh          — підготувати коміт у ~/projects/ft8ua-public і показати, що змінилось (без push)
#   tools/public_sync.sh --push   — те саме + push (ЛИШЕ ЗА КОМАНДОЮ АВТОРА: це публікація)
#
# Береться закомічений HEAD (не робоча тека). Перед комітом — перевірка на пошту, IP, ключі й паролі:
# знайдено — коміту не буде.
set -e
R=$(cd "$(dirname "$0")/.." && pwd)
P=${FT8UA_PUBLIC:-$HOME/projects/ft8ua-public}
URL=https://github.com/uaro-radio/FT8UA.git
NAME="UT3UTX"; MAIL="UT3UTX-73@users.noreply.github.com"   # не особиста пошта

# Не публікується: внутрішні плани, звіти, стан, журнал правок, правила для ШІ, робочі процеси Claude.
EXCL=(tools/tg_doba.js tools/tg_016.js tools/zbir_logiv.sh AGENTS.md CLAUDE.md .claude docs/review docs/plan docs/spec docs/vypusky docs/stan.md docs/pravky.md
      docs/baza_znan.md docs/pobazhannia docs/claude_povnyi.md docs/rozghortannia-relay.md docs/dovidka.md
      .github/workflows/claude.yml .github/workflows/code-review.yml .github/workflows/check-translation.yml
      .github/workflows/decoder-compare.yml)

[ -n "$(git -C "$R" status --porcelain --untracked-files=no)" ] && echo "⚠ Є незакомічені зміни — переноситься лише HEAD."
if [ ! -d "$P/.git" ]; then
  git clone -q "$URL" "$P" 2>/dev/null || { mkdir -p "$P"; git -C "$P" init -q -b main; git -C "$P" remote add origin "$URL"; }
fi
git -C "$P" fetch -q origin 2>/dev/null && git -C "$P" rev-parse -q --verify origin/main >/dev/null && git -C "$P" reset -q --hard origin/main || true

# знімок HEAD → публічна тека (.git лишається)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
git -C "$R" archive HEAD | tar -x -C "$T"
for x in "${EXCL[@]}"; do rm -rf "$T/$x"; done
cp "$R/tools/public/README.md" "$T/README.md"
cp "$R/tools/public/docs_README.md" "$T/docs/README.md"
# будова: без розділу «Плани» і посилань на внутрішні документи
sed -i '/^## 8\. Плани/,$d; 3s/ Правила роботи — .*$//' "$T/docs/budova.md"
find "$P" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
cp -a "$T/." "$P/"

# перевірка: особисте й секрети
BAD=$(cd "$P" && grep -rIlE "[A-Za-z0-9._%+-]+@(gmail|ukr\.net|i\.ua|meta\.ua|yahoo|outlook|proton)" --exclude-dir=.git . || true;
      cd "$P" && find . -path ./.git -prune -o -type f \( -name "*.jks" -o -name "*.keystore" -o -name "*.p12" -o -name "*.pk8" -o -name "*.pem" -o -name ".env" -o -name "pass.txt" \) -print || true)
H=$(getent hosts ft8ua.uaro.org.ua | awk '{print $1; exit}')
[ -n "$H" ] && BAD="$BAD$(cd "$P" && grep -rIlF "$H" --exclude-dir=.git . || true)"
if [ -n "$BAD" ]; then echo "✗ Особисте або секрети — коміту немає:"; echo "$BAD" | sort -u; exit 1; fi

V=$(sed -n 1p "$R/VERSION" | tr -d '\r ')
S=$(git -C "$R" rev-parse --short HEAD)
cd "$P"; git add -A
if git diff --cached --quiet; then echo "Змін немає (публічний уже = HEAD $S)."; else
  git -c user.name="$NAME" -c user.email="$MAIL" commit -q -m "FT8UA $V" -m "Знімок робочого репозиторію ($S)."
  echo "Коміт: $(git log --oneline -1)"; git show --stat --format= HEAD | tail -1
fi
if [ "$1" = "--push" ]; then git push -q -u origin main && echo "✓ Опубліковано: $URL"; else echo "Push не зроблено (tools/public_sync.sh --push — за командою автора). Тека: $P"; fi
