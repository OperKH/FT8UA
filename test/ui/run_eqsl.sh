#!/bin/bash
# eQSL (QSL-картка листом) як людина: журнал → QSL → «Надіслати на пошту» → тост, мітка «QSL ✉» (384 і 1400 px),
# «Вже надіслано …», підтвердження повтору, масове надсилання, зрозуміла помилка. Справжнє ядро ПК без вікна;
# QRZ — мок (test/ui/qrzmock.py), пошта — заглушка -Dft8ua.mail.stub (поводиться як Android: успіх — порожній текст). Листів не шле.
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh; D=$V/uitest/eqsl; P=7074; M=7096
curl() { command curl -H "X-FT8UA-Key: ${FT8UA_KEY:-}" "$@"; } # 21.11 (2а): запити «з цього ПК» — з ключем власника (файл uikey у теці даних)
pkill -f "data $D" 2>/dev/null; pkill -f "qrzmock.py $M" 2>/dev/null; sleep 1
rm -rf $D; mkdir -p $D
python3 $V/test/ui/qrzmock.py $M > /dev/null 2>&1 & MP=$!
quiet_wav $D/quiet.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Xmx900m -Dstdout.encoding=UTF-8 -Dft8ua.net=1 -Dft8ua.qrz.book=http://127.0.0.1:$M/book -Dft8ua.qrz.xml=http://127.0.0.1:$M/xml -Dft8ua.mail.stub=$D/mail.txt \
  -cp "$CP_UI" ua.ft8ua.desk.DeskMain --wav $D/quiet.wav --headless --nosync --data $D --http $P --seconds 400 > $V/uitest/eqsl.log 2>&1 & SP=$!
for i in $(seq 1 40); do curl -s localhost:$P/api/state >/dev/null && break; sleep 0.5; done
export FT8UA_KEY=$(cat "$D/uikey" 2>/dev/null)
curl -s "localhost:$P/api/cmd?c=set&k=x.call&v=UT3UTX" >/dev/null; curl -s "localhost:$P/api/cmd?c=set&k=x.grid&v=KO50" >/dev/null
T=$(date -u +%Y%m%d)
printf '<adif_ver:5>3.1.4 <eoh>\n<call:5>HA5XX <qso_date:8>%s <time_on:4>0930 <band:3>40m <mode:3>FT8 <freq:5>7.074 <rst_sent:3>-10 <station_callsign:6>UT3UTX <eor>\n<call:5>HA5XX <qso_date:8>%s <time_on:6>081500 <band:3>40m <mode:3>FT8 <station_callsign:6>UT3UTX <eor>\n<call:5>OK1AB <qso_date:8>%s <time_on:4>1015 <band:3>40m <mode:3>FT8 <station_callsign:6>UT3UTX <eor>\n' $T $T $T > $D/t.adi
curl -s -F file1=@$D/t.adi localhost:$P/importLogData >/dev/null; sleep 3
curl -s -X POST --data 'u=UT3UTX&p=goodpass&k=GOODKEY' localhost:$P/api/qrz >/dev/null; sleep 4   # лише мок QRZ
curl -s "localhost:$P/api/cmd?c=set&k=x.qrzup&v=0" >/dev/null
curl -s "localhost:$P/api/qslbg?k=0&s=1" >/dev/null   # готовий фон картки
cd $V/test/ui && timeout 300 node eqsl.js $P $D; R=$?
kill $SP $MP 2>/dev/null; exit $R
