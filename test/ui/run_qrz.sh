#!/bin/bash
# QRZ 2.0 проти мок-сервера (без справжнього акаунта): вхід XML, ключ, звірка, досилка, підтвердження, завантаження, звіт без секретів.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/qrz; P=7072; M=7095
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
pkill -f "data $D" 2>/dev/null; pkill -f "qrzmock.py $M" 2>/dev/null; sleep 1
rm -rf $D; mkdir -p $D;
python3 $V/test/ui/qrzmock.py $M & MP=$!
quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dstdout.encoding=UTF-8 -Dft8ua.net=1 -Dft8ua.qrz.book=http://127.0.0.1:$M/book -Dft8ua.qrz.xml=http://127.0.0.1:$M/xml -cp $V/cls_ui:$V/dcls_ui:$V/lib/sqlite-jdbc-3.54.1.0.jar:$V/lib/jSerialComm-2.11.4.jar:$V/lib/avaje-webview-0.10.jar ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 300 > $V/uitest/qrz.log 2>&1 &
SP=$!
for i in $(seq 1 30); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
F=0; ok(){ if echo "$2" | grep -q -- "$3"; then echo "  ✓ $1"; else echo "  ✗ $1: $2"; F=1; fi; }
curl -s "localhost:$P/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null
O=$(curl -s localhost:$P/api/opts); ok "без входу: один рядок «Не підключено»" "$O" '"ty":"qrz","k":"","t":"Підключення QRZ.com","h":"Необов'
echo "$O" | grep -q qrzsync && { echo "  ✗ пункти логбука видно без ключа"; F=1; }
printf '<adif_ver:5>3.1.4 <eoh>\n<call:5>SP9XX <qso_date:8>20261101 <time_on:4>1201 <band:3>20m <mode:3>FT8 <station_callsign:6>UT3UTX <eor>\n<call:6>UR5ABC <qso_date:8>20261103 <time_on:4>0900 <band:3>40m <mode:3>FT8 <station_callsign:6>UT3UTX <eor>\n' > $D/t.adi
curl -s -F file1=@$D/t.adi localhost:$P/importLogData >/dev/null; sleep 3
R=$(curl -s -X POST --data 'u=ut3utx&p=badpass&k=' localhost:$P/api/qrz); sleep 2
ok "поганий пароль" "$(curl -s localhost:$P/api/opts)" 'UT3UTX · помилка входу: Username'
R=$(curl -s -X POST --data 'u=UT3UTX&p=goodpass&k=GOODKEY' localhost:$P/api/qrz); ok "Підключити" "$R" 'Перевіряю QRZ'
sleep 4
O=$(curl -s localhost:$P/api/opts); ok "підписка XML" "$O" 'UT3UTX · підписка XML до 05.11.2027'
ok "надсилання увімкнулось саме" "$O" '"k":"x.qrzup","t":"Надсилати QSO в QRZ Logbook"[^}]*"v":true'
ok "пункт «Вивантажити»" "$O" 'qrzsync'
G=$(curl -s localhost:$P/api/qrz); ok "GET без пароля і ключа" "$G" '"hp":true,"hk":true,"kt":"DKEY"'
echo "$G" | grep -q "goodpass\|GOODKEY" && { echo "  ✗ секрет у відповіді"; F=1; }
ok "ключ" "$(curl -s "localhost:$P/api/cmd?c=qrzkey")" 'ключ API працює'
L=$(curl -s "localhost:$P/api/log"); ok "журнал з QRZ (автозавантаження при новому ключі)" "$L" 'DL1AA'
ok "підтвердження QRZ у журналі" "$L" '"call":"SP9XX"[^}]*"qz":true'
ok "автодосилка UR5ABC одразу після підключення" "$(curl -s localhost:$M/log)" '"action": "INSERT", "adif": "<call:6>UR5ABC'
curl -s "localhost:$P/api/cmd?c=set&k=x.qrzup&v=0" >/dev/null
printf '<adif_ver:5>3.1.4 <eoh>\n<call:6>EA1ZZZ <qso_date:8>20261104 <time_on:4>1000 <band:3>20m <mode:3>FT8 <station_callsign:6>UT3UTX <eor>\n' > $D/t2.adi
curl -s -F file1=@$D/t2.adi localhost:$P/importLogData >/dev/null; sleep 3
A=$(curl -s "localhost:$P/api/cmd?c=qrzsync"); ok "звірка вручну: бракує EA1ZZZ" "$A" 'Немає в QRZ: 1 QSO.*EA1ZZZ  04.11.2026 10:00'
curl -s "localhost:$P/api/cmd?c=qrzsync&go=1" >/dev/null; sleep 2
ok "надіслано в мок" "$(curl -s localhost:$M/log)" '"action": "INSERT", "adif": "<call:6>EA1ZZZ'
ok "друга звірка — усе є" "$(curl -s "localhost:$P/api/cmd?c=qrzsync")" 'вже є в QRZ'
ok "масове QSL: спершу шаблон" "$(curl -s localhost:$P/api/qslbatch)" 'Спершу виберіть шаблон QSL'
ok "e-mail кореспондента з QRZ XML (немає — так і кажемо)" "$(curl -s "localhost:$P/api/qslmail?call=SP9XX")" 'e-mail не вказано'
REP=$(curl -s localhost:$P/api/report)
echo "$REP" | grep -q "goodpass\|GOODKEY\|abc123" && { echo "  ✗ секрет у звіті"; F=1; } || echo "  ✓ у звіті немає пароля, ключа, сесії"
R=$(curl -s -X POST -H 'X-Remote: 1' --data 'a=off' localhost:$P/api/qrz)
R=$(curl -s -X POST --data 'a=off' localhost:$P/api/qrz); ok "Відключити" "$R" 'QRZ відключено'
O=$(curl -s localhost:$P/api/opts); ok "після відключення — знову «Не підключено»" "$O" '"t":"Підключення QRZ.com","h":"Необов[^"]*","v":"Не підключено"'
kill $SP $MP 2>/dev/null
[ $F = 0 ] && echo "QRZ: УСЕ ЗЕЛЕНЕ"; exit $F
