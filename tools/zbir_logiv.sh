#!/bin/bash
# 18.11: журнали тестерів із сервера сайту → ~/ft8ua-logy (поза репозиторієм: там позивні й QSO).
# Забирає лише нові ZIP і друкує коротко: позивний, кількість, падіння.
# bash tools/zbir_logiv.sh            — забрати нові
# bash tools/zbir_logiv.sh --spysok   — лише показати, що лежить на сервері
set -e
H=${FT8UA_SITE:-ft8ua-site}
R=/var/lib/ft8ua-relay/reports
D=${FT8UA_LOGY:-$HOME/ft8ua-logy}
mkdir -p "$D"; chmod 700 "$D"
if [ "$1" = "--spysok" ]; then ssh -o BatchMode=yes "$H" "ls -1 $R 2>/dev/null | grep -c '\.zip$' || true"; exit 0; fi
srv=$(ssh -o BatchMode=yes "$H" "ls -1 $R 2>/dev/null | grep '\.zip$' | sort; echo OK") || { echo "ПОМИЛКА: немає SSH до $H (брандмауер сайту обмежує частоту — спробуйте за хвилину)"; exit 1; }
nov=$(comm -13 <(ls -1 "$D" | grep '\.zip$' | sort) <(echo "$srv" | grep '\.zip$'))
[ -z "$nov" ] && { echo "Нових журналів немає (усього в $D: $(ls -1 "$D" | grep -c '\.zip$' || true))"; exit 0; }
echo "$nov" | ssh -o BatchMode=yes "$H" "cd $R && xargs tar cf -" | tar xf - -C "$D"
chmod 600 "$D"/*.zip
echo "Нових: $(echo "$nov" | wc -l) → $D"
echo "$nov" | awk -F_ '{print $3}' | sort | uniq -c | sort -rn | head -20
for f in $nov; do unzip -l "$D/$f" 2>/dev/null | grep -q crash.txt && echo "  падіння: $f"; done
exit 0
