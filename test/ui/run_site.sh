#!/bin/bash
# Сайт і мережа: єдиний екран (маршрути, старі адреси 1.0 → «/», прапорець платформи), «Інструменти», сесія позивного, копія налаштувань, відстежувані, безпека через сайт.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/web10; P=7078; RP=18098
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
CP="$CP_UI"
pkill -f "data $D" 2>/dev/null; pkill -f "port $RP" 2>/dev/null; sleep 1; rm -rf $D; mkdir -p $D/relay

$J/javac --release 8 -encoding UTF-8 -nowarn -Xlint:-options -sourcepath $V/core/src -d $D/rcls $(find $V/core/src/ua/ft8ua/core/web -name '*.java') $V/relay/src/ua/ft8ua/relay/*.java 2>&1 | grep -v "Picked\|Note"
$J/java -Duser.home=$D -cp $D/rcls ua.ft8ua.relay.RelayServer --port $RP --data $D/relay > $V/uitest/web10_relay.log 2>&1 & RS=$!
quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dstdout.encoding=UTF-8 -cp $CP ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 300 > $V/uitest/web10.log 2>&1 & SP=$!
for i in $(seq 1 40); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
F=0; ok(){ if echo "$2" | grep -q -- "$3"; then echo "  ✓ $1"; else echo "  ✗ $1: $(echo "$2" | head -c 200)"; F=1; fi; }
no(){ if echo "$2" | grep -q -- "$3"; then echo "  ✗ $1: $(echo "$2" | grep -o -- ".\{0,60\}$3.\{0,60\}" | head -1)"; F=1; else echo "  ✓ $1"; fi; }
L=localhost:$P; R=localhost:$RP
curl -s "$L/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "$L/api/cmd?c=set&k=x.grid&v=KO50" >/dev/null
curl -s -F "file1=@$V/test/ui/day_test.adi" $L/importLogData >/dev/null; for i in $(seq 1 20); do curl -s $L/api/state | grep -q '"impPct":100' && break; sleep 0.5; done

echo "--- маршрути"
ok "/ — єдиний екран ua2.html" "$(curl -s $L/)" '<title>FT8UA</title>'
no "/ — модулі екрана вставлено (без «#include»)" "$(curl -s $L/)" '/\*#include'
ok "/ — модуль коду на місці" "$(curl -s $L/)" 'function renderOptsWide'
ok "/ — модуль стилів на місці" "$(curl -s $L/)" '^body.wide #app{$'

ok "?view=day — одне вікно 2.0" "$(curl -s "$L/?view=day")" 'FT8UA2.0'
ok "старе /app.html → /" "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' $L/app.html)" '302 .*/$'
ok "старе api/day.png → /" "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' $L/api/day.png)" '302 .*/$'
ok "старе api/today → /" "$(curl -s -o /dev/null -w '%{http_code}' $L/api/today)" '302'
no "app.html більше не віддається" "$(curl -s -o /dev/null -w '%{http_code}' $L/app.html)" '200'
H=$(curl -s -D - -o /dev/null $L/)
ok "заголовки: CSP" "$H" "Content-Security-Policy: default-src 'self'.*frame-ancestors 'none'"
ok "заголовки: X-Frame-Options DENY" "$H" 'X-Frame-Options: DENY'
ok "заголовки: nosniff" "$H" 'X-Content-Type-Options: nosniff'
ok "заголовки: Referrer-Policy" "$H" 'Referrer-Policy: no-referrer'
ok "заголовки й на API" "$(curl -s -D - -o /dev/null $L/api/state)" 'X-Content-Type-Options: nosniff'
echo "--- 2а (21.11): інша програма на цьому ПК (127.0.0.1 без ключа власника) — права як у локальної мережі"
ok "без ключа: пароль віддаленого доступу не задати" "$(command curl -s -X POST --data 'pin=Evil12345' $L/api/remote/pin)" '"ok":false'
ok "без ключа: доступ з інтернету не ввімкнути" "$(command curl -s "$L/api/cmd?c=set&k=x.remoteon&v=1")" '"ok":false'
ok "без ключа: адресу ретранслятора не змінити" "$(command curl -s "$L/api/cmd?c=set&k=p.remote_url&v=ws://127.0.0.1:9/x")" '"ok":false'
ok "без ключа: вхід QRZ не змінити" "$(command curl -s -X POST --data 'u=X&p=Y' $L/api/qrz)" '"ok":false'
ok "з невірним ключем — так само" "$(command curl -s -H 'X-FT8UA-Key: wrong-key-0123456789' -X POST --data 'pin=Evil12345' $L/api/remote/pin)" '"ok":false'
ok "без ключа: стан читається (права локальної мережі)" "$(command curl -s $L/api/state)" '"band"'
ok "файл ключа — лише власнику (600)" "$(stat -c %a $D/uikey)" '^600$'
echo "--- дії лише зі своєї сторінки (S3)"
ok "чужий сайт (Origin) — 403" "$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Origin: http://evil.example' "$L/api/cmd?c=rx")" '403'
ok "чужий сайт (Sec-Fetch-Site: cross-site) — 403" "$(curl -s -o /dev/null -w '%{http_code}' -H 'Sec-Fetch-Site: cross-site' "$L/api/cmd?c=rx")" '403'
ok "браузер без Sec-Fetch — GET-дія 403" "$(curl -s -o /dev/null -w '%{http_code}' -A 'Mozilla/5.0' "$L/api/cmd?c=rx")" '403'
ok "своя сторінка: POST з Origin = Host — 200" "$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "Origin: http://$L" "$L/api/cmd?c=rx")" '200'
ok "своя сторінка: GET same-origin — 200" "$(curl -s -o /dev/null -w '%{http_code}' -A 'Mozilla/5.0' -H 'Sec-Fetch-Site: same-origin' "$L/followCallsigns?add=TEST1")" '200'
ok "читання з чужого сайту не блокується сервером (стан)" "$(curl -s -o /dev/null -w '%{http_code}' -H 'Sec-Fetch-Site: cross-site' "$L/api/state")" '200'
ok "скрипт без браузера (curl GET) — як раніше" "$(curl -s -o /dev/null -w '%{http_code}' "$L/api/cmd?c=rx")" '200'
ok "контури країн зі станції (S4)" "$(curl -s $L/api/atlas | head -c 40)" '"type":"Topology"'
no "CSP без CDN" "$(curl -s -D - -o /dev/null $L/)" 'jsdelivr'
echo "--- W1: стиснення і кеш"
HG=$(curl -s -D - -o /tmp/ft8ua_gz.$$ -H 'Accept-Encoding: gzip' $L/)
ok "сторінка стиснута gzip" "$HG" 'Content-Encoding: gzip'
ok "стиснута сторінка розпаковується в ту саму" "$(gunzip -c /tmp/ft8ua_gz.$$ | head -c 4000)" '<title>FT8UA</title>'
GZ=$(stat -c %s /tmp/ft8ua_gz.$$); RAW=$(curl -s $L/ | wc -c); rm -f /tmp/ft8ua_gz.$$
ok "gzip менший удвічі ($GZ проти $RAW байт)" "$(( GZ * 2 < RAW ))" '^1$'
ET=$(echo "$HG" | grep -i '^ETag:' | tr -d '\r' | cut -d' ' -f2)
ok "сторінка: ETag і no-cache" "$HG" 'Cache-Control: no-cache'
ok "та сама версія — 304 без тіла" "$(curl -s -o /dev/null -w '%{http_code} %{size_download}' -H "If-None-Match: $ET" $L/)" '^304 0$'
ok "дані станції — no-store" "$(curl -s -D - -o /dev/null $L/api/state)" 'Cache-Control: no-store'
ok "контури країн — ETag" "$(curl -s -D - -o /dev/null $L/api/atlas)" 'ETag: '
ok "downAllQsl — ADI" "$(curl -s $L/downAllQsl)" '<EOR>'
ok "стан: платформа ПК (desk)" "$(curl -s $L/api/state)" '"plat":"desk"'
no "стан: без полів вебу 1.0" "$(curl -s $L/api/state)" '"lampL"\|"wtheme"\|"voxwait"'

echo "--- Інструменти"
for u in more QSLTable ImportLog QSOLogs showQSLCallsigns getCallsignQTH followCallsigns config debug newMessage callsignGrid showHash allTable; do
  ok "$u" "$(curl -s -w ' HTTP%{http_code}' $L/$u)" 'HTTP200'
done
ok "Пошук: усі 15" "$(curl -s "$L/QSOLogs?pageSize=50")" 'Знайдено: 15'
ok "Пошук: позивний DL1AA" "$(curl -s "$L/QSOLogs?callsign=DL1AA")" 'Знайдено: 1<'
ok "Пошук: 40m" "$(curl -s "$L/QSOLogs?band=40m")" 'Знайдено: 4'
ok "Пошук: сторінки по 50 — без «>>»" "$(curl -s "$L/QSOLogs?pageSize=50")" 'Знайдено'
ok "Знайдене в ADI" "$(curl -s "$L/QSOLogs?callsign=DL1AA&exportFile=adi" | grep -c '<EOR>')" '^1$'
ok "Експорт за період" "$(curl -s "$L/QSLTable?export=1&from=2026-11-09&to=2026-11-09" | grep -c '<EOR>')" '^15$'
ok "QTH: країна і відстань" "$(curl -s "$L/getCallsignQTH?callsign=DL1AA")" 'Відстань'
no "Налаштування: без пароля" "$(curl -s "$L/config")" 'remote_pin\|qrz_pass'
no "Таблиці: settings без секретів" "$(curl -s "$L/allTable?t=settings")" 'remote_pin\|remote_salt\|remote_token'

ok "Інструменти: картка «Копія налаштувань»" "$(curl -s $L/more)" 'href="settingsCopy"'
ok "Копія налаштувань: зберегти і відновити" "$(curl -s $L/settingsCopy)" 'api/settings-restore'
echo "--- відстежувані позивні"
curl -s "$L/followCallsigns?add=sp9xx" >/dev/null
ok "додано" "$(curl -s "$L/followCallsigns")" 'SP9XX'
curl -s "$L/followCallsigns?del=SP9XX" >/dev/null
no "видалено" "$(curl -s "$L/followCallsigns")" '<b>SP9XX</b>'

echo "--- сесія позивного"
curl -s "$L/api/cmd?c=set&k=x.call&v=UR5ABC" >/dev/null
ok "чужий позивний — смуга" "$(curl -s $L/api/state)" '"sess":"Позивний змінено: UT3UTX → UR5ABC'
ok "Ні — повернуто" "$(curl -s "$L/api/cmd?c=sessno")" 'повернуто: UT3UTX'
curl -s "$L/api/cmd?c=set&k=x.call&v=UR5ABC" >/dev/null
ok "Змінити — спершу питання" "$(curl -s "$L/api/cmd?c=sessadopt")" 'Почнеться сесія для UR5ABC'
ok "Змінити — нова сесія" "$(curl -s "$L/api/cmd?c=sessadopt&ok=1&go=1")" 'Сесія UR5ABC'
no "після зміни — без смуги" "$(curl -s $L/api/state)" '"sess"'
curl -s "$L/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "$L/api/cmd?c=sessadopt&now=1" >/dev/null

echo "--- копія налаштувань"
curl -s -X POST --data 'pin=Shack%2B2468' $L/api/remote/pin >/dev/null
SJ=$(curl -s $L/api/settings.json)
ok "копія є" "$SJ" '"my.call":"UT3UTX"'
no "у копії немає пароля, токена, віддаленого доступу" "$SJ" 'remote_\|qrz_pass\|qrz_api'

echo "--- через сайт (ретранслятор)"
curl -s "$L/api/cmd?c=set&k=p.remote_url&v=ws://127.0.0.1:$RP/relay" >/dev/null
curl -s "$L/api/cmd?c=set&k=x.remoteon&v=1" >/dev/null
for i in $(seq 1 30); do curl -s -X POST --data 'call=UT3UTX&pin=0' $R/login | grep -q "Невірний пароль" && break; sleep 1; done
H=$(curl -s -D - -o /dev/null -X POST --data 'call=ut3utx&pin=Shack%2B2468' $R/login)
LOC=$(echo "$H" | grep -i '^Location:' | tr -d '\r' | cut -d' ' -f2); CK=$(echo "$H" | grep -i '^Set-Cookie:' | tr -d '\r' | cut -d' ' -f2 | cut -d';' -f1)
ok "сайт: / — єдиний екран" "$(curl -s -b "$CK" $R$LOC)" '<title>FT8UA</title>'
HS=$(curl -s -D - -o /dev/null -b "$CK" $R$LOC)
ok "сайт: CSP і DENY на сторінці станції" "$HS" "Content-Security-Policy: default-src 'self'"
ok "сайт: HSTS" "$HS" 'Strict-Transport-Security: max-age='
ok "сайт: заголовки на сторінці входу" "$(curl -s -D - -o /dev/null $R/)" 'X-Content-Type-Options: nosniff'
ok "сайт: дія з чужого Origin — 403" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" -X POST -H 'Origin: https://evil.example' "${R}${LOC}api/cmd?c=rx")" '403'
ok "сайт: дія POST зі свого Origin — 200" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" -X POST -H "Origin: http://$R" "${R}${LOC}api/cmd?c=rx")" '200'
ok "сайт: gzip" "$(curl -s -D - -o /dev/null -H 'Accept-Encoding: gzip' -b "$CK" $R$LOC)" 'Content-Encoding: gzip'
ok "сайт: 304 за ETag" "$(curl -s -o /dev/null -w '%{http_code}' -H "If-None-Match: $ET" -b "$CK" $R$LOC)" '304'
ok "сайт: платформа remote" "$(curl -s -b "$CK" ${R}${LOC}api/state)" '"plat":"remote".*"web":true'
ok "сайт: копія налаштувань — без відновлення" "$(curl -s -b "$CK" ${R}${LOC}settingsCopy)" 'лише на самому пристрої'
ok "сайт: Інструменти" "$(curl -s -b "$CK" ${R}${LOC}more)" 'Пошук у журналі'
ok "сайт: відновлення налаштувань заборонено" "$(curl -s -b "$CK" -X POST --data '{"s":{"my.call":"X"}}' ${R}${LOC}api/settings-restore)" 'лише на самому пристрої'
ok "сайт: PIN змінити не можна" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" -X POST --data 'pin=12345678' ${R}${LOC}api/remote/pin)" '403'
ok "сайт: передача без дозволу — 403" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" "${R}${LOC}api/cmd?c=tx")" '403'
LOC0=$(echo "$LOC" | sed 's#/s/[^/]*/#/#') # К1 (20.11): сесія — токен у шляху /d/<id>/s/<токен>/; без нього — як без входу
ok "сайт: сесія в шляху, cookie немає" "$LOC $CK" '^/d/[^/]*/s/[A-Za-z0-9_-]*/ $'
ok "сайт: без входу — 401" "$(curl -s -o /dev/null -w '%{http_code}' ${R}${LOC0}api/state)" '401'
ok "сайт: сторінка без входу веде на вхід" "$(curl -s ${R}${LOC0})" "location.replace('/?e=session')"
no "сайт: копія налаштувань без секретів" "$(curl -s -b "$CK" ${R}${LOC}api/settings.json)" 'remote_\|qrz_pass'
kill $SP $RS 2>/dev/null; wait $SP $RS 2>/dev/null; sleep 2
echo "--- перезапуск станції не викидає з сайту"
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dstdout.encoding=UTF-8 -cp $CP ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 120 > $V/uitest/web10b.log 2>&1 & SP=$!
$J/java -Duser.home=$D -cp $D/rcls ua.ft8ua.relay.RelayServer --port $RP --data $D/relay > $V/uitest/web10_relay.log 2>&1 & RS=$!
for i in $(seq 1 60); do curl -s -o /dev/null -w '%{http_code}' -b "$CK" ${R}${LOC}api/state | grep -q 200 && break; sleep 1; done
ok "та сама сесія після перезапуску" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" ${R}${LOC}api/state)" '200'
kill $SP $RS 2>/dev/null
[ $F = 0 ] && echo "САЙТ І МЕРЕЖА: УСЕ ЗЕЛЕНЕ"; exit $F
