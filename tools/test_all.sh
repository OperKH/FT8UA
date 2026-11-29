#!/bin/bash
# FT8UA 2.0: ПОВНИЙ прогін (раз на ніч, ~15 хв). Без збірки 1.0: CAT — проти еталонів test/cat, веб — realdata.js.
# Спершу швидкий набір (tools/test_quick.sh), далі довгі кроки. Кроки з даними поза репозиторієм (записи ефіру,
# WSJT-X, журнал US2YW) виконуються, лише якщо ці дані є поруч, інакше — «пропущено». Код виходу 0 — усе зелене.
set -u
V=$(cd "$(dirname "$0")/.." && pwd); S=$(cd "$V/.." && pwd); . "$V/tools/env.sh"
fail=0
step() { echo; echo "=== $1"; }
skip() { echo "⚠ пропущено: $1"; }
"$V/tools/test_quick.sh" || fail=1
X="-Dstdout.encoding=UTF-8 -cp $V/cls:$V/tcls:$SQ"
"$J/javac" -encoding UTF-8 -nowarn -cp "$V/cls" -d "$V/tcls" "$V"/test/Golden.java "$V"/test/RoundTrip.java "$V"/test/DecoderBench.java 2>&1 | grep -v "Picked\|Note"

# ---- декодер / пакування проти WSJT-X (дані поза репозиторієм; декодер веде окрема сесія)
for d in run run2 run3 run4; do
  [ -f "$V/$d/corpus.txt" ] && [ -x "$V/ref/ref77" ] || { skip "золотий набір $d (немає $V/$d або ref77)"; continue; }
  step "Золотий набір $d проти WSJT-X"
  (cd "$V/$d" && "$V/ref/ref77" < corpus.txt > ref.txt && "$J/java" $X Golden corpus.txt ref.txt . 2>&1 | grep -v Picked | grep -E "^РІЗН|Невизнач|Сигнал|ЗБІГ|РОЗБ") || true
  (cd "$V/$d" && "$J/java" $X Golden corpus.txt ref.txt . > /dev/null 2>&1) || fail=1
done
if [ -x "$S/wsjt/ft8wav" ]; then
  step "Туди й назад: генерація → декодер WSJT-X"
  "$J/java" $X RoundTrip "$V/rt" 2>&1 | grep -v Picked
  for s in 0 1 2; do a=$("$S/wsjt/ft8wav" "$V/rt/rt$s.wav" 3 2>&1 | grep -c " a0 "); echo "rt$s: WSJT-X $a/8"; [ "$a" = 8 ] || fail=1; done
else skip "туди й назад (немає $S/wsjt/ft8wav)"; fi

step "Стрес-ефір: 6 станцій з автопілотом, втрати 0/60 %"
for L in 0.0 0.6; do "$J/java" $X QsoStress 7 3000 $L 2>&1 | grep -v Picked | head -1; "$J/java" $X QsoStress 7 3000 $L > /dev/null 2>&1 || fail=1; done

step "Наскрізний ефір: розходження годинників (FT8 ±700/900 мс)"
for args in "ft8 700" "ft8 -900"; do
  timeout 300 "$J/java" $X AirSim $args 2>&1 | grep -v Picked | grep -E "✗|ЕФІР"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
done
step "Запис будь-якої частоти → 12 кГц (корекція «біжучого» кодека)"
timeout 300 "$J/java" $X AudioInTest 2>&1 | grep -v Picked | grep -E "✗|ЗАПИС"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1

step "Журнал, QSL, опції (K11): експорт ADI ↔ імпорт, підсумок і DXCC, лічильники доби, лист/картка без секретів, межі опцій"
rm -rf "$V/logdatatest"; timeout 300 "$J/java" $X ua.ft8ua.core.LogDataTest "$V/logdatatest" "$V/assets" 2>&1 | grep -v "Picked\|WARN" | grep -E "✗|ЖУРНАЛ, QSL"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1

step "Fuzz (K12): ADI, Http.read, кадри Ws, Msg77.unpack77 — 10 000 зіпсованих входів кожному"
rm -rf "$V/fuzztest"; timeout 600 "$J/java" -Xmx512m $X FuzzTest "$V/fuzztest" 10000 2026 2>&1 | grep -v "Picked\|WARN" | grep -E "✗|FUZZ"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1

ADI=${ADI:-/mnt/user-data/uploads/wsjtx_log.adi}
step "База 2.0 і перенесення з 1.0 (синтетична база 1.0; журнал US2YW, якщо є)"
"$J/java" -Xmx1g $X MigrateTest "$V/mig" "$ADI" 2>&1 | grep -v "Picked\|WARNING" | grep -E "✗|перенесення:|ПЕРЕНЕС" || fail=1
"$J/java" -Xmx1g $X MigrateTest "$V/mig" "$ADI" > /dev/null 2>&1 || fail=1
"$J/java" -Xmx32m $X MigrateTest "$V/mig" x mem 2>&1 | grep -v "Picked\|WARNING" | grep "мала" || fail=1

step "Країни/DXCC за позивним (cty.dat AD1C)"
timeout 300 "$J/java" -Xmx256m $X CtyTest "$V/assets" "$V/assets/ua_countries.txt" "$ADI" 2>&1 | grep -v Picked | grep -E "✗|КРАЇНИ|журнал US2YW"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1

step "Імпорт ADI: граничні, cp1251, без дублів, неіснуючі дати (27.11: раніше лише з журналом US2YW)"
rm -rf "$V/imptest"; timeout 900 "$J/java" -Xmx64m $X ImportTest "$V/imptest" "$ADI" 2>&1 | grep -v "Picked\|WARN" | grep -E "✗|ІМПОРТ|US2YW"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
if [ -f "$ADI" ]; then
  step "Імпорт з браузера через HTTP (US2YW 91 МБ, пам'ять 96 МБ)"
  timeout 600 "$J/java" -Xmx96m $X HttpImportTest "$V/imptest" "$ADI" 2>&1 | grep -v "Picked\|WARN" | grep -E "ІМПОРТ|impMsg"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
else skip "імпорт US2YW (немає $ADI)"; fi

step "Екран 2.0 наскрізно (ПК без вікна): VOX, Розробник, тестовий ефір, QSO, журнал, карта, спектр, лампа, звіт"
timeout 400 bash "$V/test/ui/run_e2e.sh" 2>&1 | grep -E "^FAIL|УСЕ ЗЕЛЕНЕ|ПРОВАЛЕНО"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
step "CAT через віртуальний порт: імітація Icom, адреса CI-V з відповіді, лампа, «Тест CAT» (27.11)"
timeout 300 bash "$V/test/cat/run_pty.sh" 2>&1 | grep -E "^FAIL|УСЕ ЗЕЛЕНЕ|ПРОВАЛЕНО|пропущено"; r=${PIPESTATUS[0]}; [ $r = 0 ] || [ $r = 2 ] || fail=1
echo; echo "=== QRZ.com проти мок-сервера"; timeout 200 bash "$V/test/ui/run_qrz.sh" | grep -E "✗|УСЕ ЗЕЛЕНЕ"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
echo; echo "=== Добовий звіт"; timeout 200 bash "$V/test/ui/run_day.sh" | grep -E "^FAIL|УСЕ ЗЕЛЕНЕ"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
echo; echo "=== Віддалений доступ: програма → ретранслятор → браузер"; timeout 200 bash "$V/test/ui/run_remote.sh" | grep -E "✗|УСЕ ЗЕЛЕНЕ"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
echo; echo "=== Сайт і мережа: Інструменти, сесія, теми, копія налаштувань, безпека через сайт"; timeout 400 bash "$V/test/ui/run_site.sh" | grep -E "✗|УСЕ ЗЕЛЕНЕ"; [ "${PIPESTATUS[0]}" = 0 ] || fail=1
step "Покриття коду тестами (JaCoCo, лише звіт без порогу — K11)"
bash "$V/tools/coverage.sh" 2>&1 | grep -v Picked | tail -25
echo; [ $fail = 0 ] && echo "FT8UA 2.0: УСІ ТЕСТИ ЗЕЛЕНІ" || echo "FT8UA 2.0: Є ПОМИЛКИ"
exit $fail
