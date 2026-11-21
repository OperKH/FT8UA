#!/bin/bash
# Віддалений доступ наскрізно: програма (ПК без вікна) → ретранслятор (як на ft8ua.uaro.org.ua) → браузер: позивний + PIN.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/remote; P=7076; RP=18097
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
pkill -f "data $D" 2>/dev/null; pkill -f "port $RP" 2>/dev/null; sleep 1; rm -rf $D; mkdir -p $D/relay;
$J/javac --release 8 -encoding UTF-8 -nowarn -Xlint:-options -sourcepath $V/core/src -d $D/rcls $(find $V/core/src/ua/ft8ua/core/web -name '*.java') $V/relay/src/ua/ft8ua/relay/*.java 2>&1 | grep -v "Picked\|Note"
$J/java -Duser.home=$D -cp $D/rcls ua.ft8ua.relay.RelayServer --port $RP --data $D/relay > $V/uitest/remote_relay.log 2>&1 & RS=$!
quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dstdout.encoding=UTF-8 -cp $V/cls_ui:$V/dcls_ui:$V/lib/sqlite-jdbc-3.54.1.0.jar:$V/lib/jSerialComm-2.11.4.jar:$V/lib/avaje-webview-0.10.jar ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 200 > $V/uitest/remote.log 2>&1 & SP=$!
for i in $(seq 1 30); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
F=0; ok(){ if echo "$2" | grep -q -- "$3"; then echo "  ✓ $1"; else echo "  ✗ $1: $(echo "$2" | head -c 300)"; F=1; fi; }
L=localhost:$P; R=localhost:$RP
curl -s "$L/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null
curl -s "$L/api/cmd?c=set&k=p.remote_url&v=ws://127.0.0.1:$RP/relay" >/dev/null
ok "увімкнути без пароля — відмова" "$(curl -s "$L/api/cmd?c=set&k=x.remoteon&v=1")" 'Спершу задайте пароль'
ok "пароль зберігся (POST, лише локально)" "$(curl -s -X POST --data 'pin=Shack%2B2468' $L/api/remote/pin)" 'Пароль збережено'
ok "увімкнено" "$(curl -s "$L/api/cmd?c=set&k=x.remoteon&v=1")" 'Віддалений доступ увімкнено'
for i in $(seq 1 30); do grep -q "на зв'язку з ft8ua" $D/*.txt 2>/dev/null; curl -s -X POST --data 'call=UT3UTX&pin=0' $R/login | grep -q "Невірний пароль" && break; sleep 1; done
ok "станція з'явилась на сервері (невірний пароль — відмова)" "$(curl -s -X POST --data 'call=UT3UTX&pin=1111' $R/login)" 'Невірний пароль'
H=$(curl -s -D - -o /dev/null -X POST --data 'call=ut3utx&pin=Shack%2B2468' $R/login)
LOC=$(echo "$H" | grep -i '^Location:' | tr -d '\r' | cut -d' ' -f2); CK=$(echo "$H" | grep -i '^Set-Cookie:' | tr -d '\r' | cut -d' ' -f2 | cut -d';' -f1)
ok "правильний пароль — на станцію" "$LOC" '^/d/.*/$'
ok "сторінка програми через сервер" "$(curl -s -b "$CK" $R$LOC)" 'FT8UA'
ok "стан станції через сервер (відносні адреси)" "$(curl -s -b "$CK" ${R}${LOC}api/state)" '"band"'
ok "передача з мережі без дозволу — 403" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" "${R}${LOC}api/cmd?c=cq")" '403'
ok "вхід QRZ з мережі — ніколи" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" ${R}${LOC}api/qrz)" '403'
ok "пароль з мережі змінити не можна" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" -X POST --data 'pin=12345678' ${R}${LOC}api/remote/pin)" '403'
ok "вимкнути доступ з мережі не можна" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" "${R}${LOC}api/cmd?c=set&k=x.remoteon&v=0")" '403'
curl -s "$L/api/cmd?c=set&k=x.remotetx&v=1" >/dev/null
ok "S5: сповіщення про новий вхід" "$(curl -s $L/api/state)" 'Новий вхід через сайт'
ok "S5: у Опціях — активні входи" "$(curl -s $L/api/opts)" 'Активні входи через сайт: 1'
ok "S5: «вийти всюди» з мережі — ніколи" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" "${R}${LOC}api/cmd?c=remotelogout&go=1")" '403'
ok "з дозволом — CQ з мережі" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" "${R}${LOC}api/cmd?c=cq")" '200'
ok "S5: «вийти всюди» на станції" "$(curl -s "$L/api/cmd?c=remotelogout&go=1")" 'завершено'
ok "S5: після «вийти всюди» сесія недійсна" "$(curl -s -o /dev/null -w '%{http_code}' -b "$CK" ${R}${LOC}api/state)" '401'
curl -s "$L/api/cmd?c=set&k=x.remoteon&v=0" >/dev/null; sleep 6
ok "вимкнули на станції — на сервері її немає" "$(curl -s -X POST --data 'call=UT3UTX&pin=Shack%2B2468' $R/login)" 'не на зв'
REP=$(curl -s $L/api/report); echo "$REP" | grep -q "remote_token\|remote_pin\|remote_salt" && echo "$REP" | grep -E "remote_(token|pin|salt)" | grep -vq "приховано" && { echo "  ✗ секрет у звіті"; F=1; } || echo "  ✓ у звіті немає пароля і токена"
kill $SP $RS 2>/dev/null
[ $F = 0 ] && echo "ВІДДАЛЕНИЙ ДОСТУП: УСЕ ЗЕЛЕНЕ"; exit $F
