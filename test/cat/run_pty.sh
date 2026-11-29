#!/bin/bash
# Наскрізно через віртуальний порт (socat): імітація Icom (test/cat/fake_icom.py, адреса 94, CI-V Transceive), далі Kenwood, Yaesu, FT-817 (fake_rig.py) ↔ FT8UA ПК без вікна,
# модель IC-7300MK2 (B6). Перевіряє: адресу CI-V взято з відповіді (94) і частоту поставлено повторно; «Тест CAT»;
# трансивер замовк — «CAT: трансивер не відповідає»; знову відповідає — зелена. Потрібні socat і pyserial (немає — код 2, «пропущено»).
V=$(cd "$(dirname "$0")/../.." && pwd); . $V/tools/env.sh
command -v socat >/dev/null && python3 -c "import serial" 2>/dev/null || { echo "⚠ пропущено: немає socat або pyserial"; exit 2; }
[ -f "$V/dcls_ui/ua/ft8ua/desk/DeskMain.class" ] || build_ui >/dev/null 2>&1
T=$V/uitest/pty; P=7098; D=$T/data; F=0
pkill -f "fake_icom.py $T" 2>/dev/null; pkill -f "fake_rig.py $T" 2>/dev/null; pkill -f "data $D" 2>/dev/null; sleep 1; rm -rf $T; mkdir -p $D
socat pty,raw,echo=0,link=$T/ttyA pty,raw,echo=0,link=$T/ttyB 2> $T/socat.log & SO=$!
sleep 1
python3 -I $V/test/cat/fake_icom.py $T/ttyB 94 $T/stop > $T/rig.log 2>&1 & FR=$!
quiet_wav $D/q.wav
$J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dft8ua.net=1 -cp "$CP_UI" ua.ft8ua.desk.DeskMain --wav $D/q.wav --headless --nosync --data $D --http $P --seconds 300 \
  --port "$(readlink -f $T/ttyA)" --rig "ICOM IC-7300MK2" --ptt CAT > $T/app.log 2>&1 & AP=$!
trap 'kill $AP $FR $SO 2>/dev/null' EXIT
K() { curl -s -m3 -H "X-FT8UA-Key: $(cat $D/uikey 2>/dev/null)" "$@"; }
for i in $(seq 1 40); do K localhost:$P/api/state >/dev/null && break; sleep 0.5; done
lamp() { K localhost:$P/api/state | python3 -c "import json,sys;d=json.load(sys.stdin);print(' '.join(str(c[0])+':'+c[2] for c in d['lamp']['chk'] if c[1]=='Керування'))"; }
ok() { if [ "$1" = 1 ]; then echo "OK   $2"; else echo "FAIL $2"; F=1; fi; }
sleep 15
l=$(lamp); civ=$(K "localhost:$P/api/opts" | grep -o '"w.civ"[^}]*' | grep -o '"v":"[^"]*"' | head -1); ct=$(K "localhost:$P/api/cmd?c=cattest")
ok $([[ "$civ" == *'"94"'* ]] && echo 1) "CI-V з відповіді: $civ"
ok $([[ "$l" == "0:CAT" ]] && echo 1) "лампа зелена: $l"
ok $([[ "$ct" == *"14.074"* || "$ct" == *"14,074"* ]] && echo 1) "Тест CAT і частота після зміни адреси: $ct"
touch $T/stop; sleep 90
l=$(lamp); ok $([[ "$l" == 1:*"не відповідає"* ]] && echo 1) "трансивер мовчить 90 с — жовта: ${l:0:60}"
rm -f $T/stop; sleep 35
l=$(lamp); ok $([[ "$l" == "0:CAT" ]] && echo 1) "знову відповідає — зелена: $l"
kill $AP $FR 2>/dev/null; sleep 1

# Інші протоколи (test/cat/fake_rig.py): лампа, «Тест CAT», частоту поставлено, PTT по CAT вмикається й вимикається
for pr in "kenwood|KENWOOD TS-590" "yaesu|YAESU FT-891 / FT-991 / FT-991A (DATA-USB)" "ft817|YAESU FT-817"; do
  proto=${pr%%|*}; rig=${pr#*|}; D=$T/data_$proto; mkdir -p $D; quiet_wav $D/q.wav
  python3 -I $V/test/cat/fake_rig.py $T/ttyB $proto > $T/rig_$proto.log 2>&1 & FR=$!
  $J/java -Duser.home=$D -Dft8ua.psk=http://127.0.0.1:9/query -Dft8ua.net=1 -cp "$CP_UI" ua.ft8ua.desk.DeskMain --wav $D/q.wav --headless --nosync --data $D --http $P --seconds 120 \
    --port "$(readlink -f $T/ttyA)" --rig "$rig" --ptt CAT > $T/app_$proto.log 2>&1 & AP=$!
  for i in $(seq 1 40); do K localhost:$P/api/state >/dev/null && break; sleep 0.5; done
  K "localhost:$P/api/cmd?c=set&k=x.call&v=UT0TST" >/dev/null; K "localhost:$P/api/cmd?c=set&k=x.grid&v=KN88" >/dev/null
  sleep 8
  l=$(lamp); ct=$(K "localhost:$P/api/cmd?c=cattest"); pt=$(K "localhost:$P/api/cmd?c=ptttest"); sleep 1
  ok $([[ "$l" == "0:CAT" ]] && echo 1) "$proto ($rig): лампа зелена: $l"
  ok $([[ "$ct" == *"14.074"* ]] && grep -q "FREQ 14074000" $T/rig_$proto.log && echo 1) "$proto: частоту поставлено, Тест CAT: ${ct:0:70}"
  ok $(grep -q "PTT ON" $T/rig_$proto.log && grep -q "PTT OFF" $T/rig_$proto.log && echo 1) "$proto: PTT по CAT увімкнено й вимкнено"
  kill $AP $FR 2>/dev/null; sleep 1
done
[ $F = 0 ] && echo "CAT ЧЕРЕЗ ПОРТ: УСЕ ЗЕЛЕНЕ" || echo "CAT ЧЕРЕЗ ПОРТ: ПРОВАЛЕНО"
exit $F
