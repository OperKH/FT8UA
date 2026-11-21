#!/bin/bash
# FT8UA 2.0: повний прогін тестів (пакування/сигнал проти WSJT-X, туди й назад, сценарії QSO, стійкість). Код виходу 0 — усе зелене.
set -u
V=$(cd "$(dirname "$0")/.." && pwd); S=$(cd "$V/.." && pwd)
J=$V/jdk/jdk-25.0.5+8/bin; [ -x "$J/javac" ] || J=$(dirname "$(readlink -f "$(which javac)")")
fail=0
step() { echo; echo "=== $1"; }
step "Компіляція ядра без Android (Java 8)"
rm -rf "$V/cls" "$V/tcls"; mkdir -p "$V/cls" "$V/tcls"
"$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -d "$V/cls" "$V"/core/src/ua/ft8ua/core/*.java 2>&1 | grep -v Picked || true
"$J/javac" -encoding UTF-8 -cp "$V/cls" -d "$V/tcls" "$V"/test/*.java 2>&1 | grep -v Picked || true
[ -f "$V/cls/ua/ft8ua/core/Ft8Tx.class" ] && echo OK || { echo ПОМИЛКА; exit 1; }
for d in run run2 run3 run4; do
  step "Золотий набір $d проти WSJT-X"
  (cd "$V/$d" && "$V/ref/ref77" < corpus.txt > ref.txt && "$J/java" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls" Golden corpus.txt ref.txt . 2>&1 | grep -v Picked | grep -E "^РІЗН|Невизнач|Сигнал|ЗБІГ|РОЗБ") || true
  (cd "$V/$d" && "$J/java" -cp "$V/cls:$V/tcls" Golden corpus.txt ref.txt . > /dev/null 2>&1) || fail=1
done
step "Туди й назад: генерація → декодери WSJT-X і FT8UA"
"$J/java" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls" RoundTrip "$V/rt" 2>&1 | grep -v Picked
for s in 0 1 2; do
  a=$("$S/wsjt/ft8wav" "$V/rt/rt$s.wav" 3 2>&1 | grep -c " a0 ")
  b=$(java -cp "$V/dec1" W "$V/rt/rt$s.wav" 3 2>/dev/null | grep -vc decoded)
  echo "rt$s: WSJT-X $a/8, FT8UA $b/8"; [ "$a" = 8 ] && [ "$b" = 8 ] || fail=1
done
step "Сценарії QSO (етап 2): два ядра в ефірі"
"$J/java" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls" QsoSim 2>&1 | grep -v Picked | grep -E "✗|СЦЕНАРІЇ" || true
"$J/java" -cp "$V/cls:$V/tcls" QsoSim > /dev/null 2>&1 || fail=1
step "Стійкість до будь-якого вводу"
"$J/java" -Dstdout.encoding=UTF-8 -cp "$V/cls:$V/tcls" Robust 2>&1 | grep -v Picked | tail -3 || fail=1
echo; [ $fail = 0 ] && echo "FT8UA 2.0: УСІ ТЕСТИ ЗЕЛЕНІ" || echo "FT8UA 2.0: Є ПОМИЛКИ"
exit $fail
