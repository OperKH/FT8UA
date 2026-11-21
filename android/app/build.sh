#!/bin/bash
# FT8UA 2.0 для Android (тестова збірка): ядро + оболонка → javac → dex → smali → apktool → підпис.
# Збирати ЛИШЕ з дозволу автора (правило проєкту). Версія — файл VERSION (tools/version.sh set <назва> — усі платформи + примітки).
#
# Змінні оточення (усе, чого немає в репозиторії):
#   JDK            — тека JDK 17+ (типово: $V/jdk/jdk-25.0.5+8 або java з PATH)
#   FT8UA_TOOLS    — тека інструментів: aosp/android-33/android.jar, dex-tools-v2.4/lib/dx-30.0.2.jar, apktool.jar, signer.jar
#                    (Bs — з android/tools/bs у репозиторії); типово: ../tools поруч із репозиторієм
#   FT8UA_KS       — ключ підпису (.jks), типово ../work/ua.jks; НІКОЛИ не в репозиторій
#   FT8UA_KS_PASS  — пароль ключа; або файл ../work/ks.pass (поза репозиторієм)
set -e
B=$(cd "$(dirname "$0")" && pwd); V=$(cd "$B/../.." && pwd); S=$(cd "$V/.." && pwd)
T=${FT8UA_TOOLS:-$S/tools}
if [ -n "$JDK" ]; then J=$JDK/bin; elif [ -x "$V/jdk/jdk-25.0.5+8/bin/javac" ]; then J=$V/jdk/jdk-25.0.5+8/bin; else J=$(dirname "$(command -v javac)"); fi
KS=${FT8UA_KS:-$S/work/ua.jks}
KSP=${FT8UA_KS_PASS:-$( [ -f "$S/work/ks.pass" ] && cat "$S/work/ks.pass" )}
"$V/tools/version.sh" || { echo "ПОМИЛКА: версія різна на платформах — tools/version.sh apply"; exit 1; }
[ -f "$T/aosp/android-33/android.jar" ] || { echo "ПОМИЛКА: немає $T/aosp/android-33/android.jar (задайте FT8UA_TOOLS)"; exit 1; }
[ -f "$KS" ] && [ -n "$KSP" ] || { echo "ПОМИЛКА: немає ключа підпису (FT8UA_KS / FT8UA_KS_PASS)"; exit 1; }
# спільні файли — лише з репозиторію: assets/ (країни, суша, тестовий ефір) і web/ (єдиний екран ua2.html)
A=$V/assets
BS=$V/android/tools/bs; [ -f "$BS/Bs.java" ] || BS=$T/bs
rm -rf $B/cls $B/out $B/proj/smali $B/proj/build && mkdir -p $B/cls $B/out $B/proj/assets/web
$J/javac --release 8 -encoding UTF-8 -nowarn -Xlint:-options -cp $T/aosp/android-33/android.jar:$V/lib/usbserial/usb-serial-for-android-3.8.1.jar -d $B/cls $(find $V/core/src $B/src -name '*.java') 2>&1 | grep -v Picked | tee $B/out/javac.log
[ -f $B/cls/ua/ft8ua/android/Ft8Service.class ] || { echo "ПОМИЛКА КОМПІЛЯЦІЇ"; exit 1; }
cp $A/ua_cty.dat $A/ua_cty_adif.txt $A/ua_countries.txt $A/country_labels.txt $A/land_rough.json $A/countries-110m.json $A/dev_air40.txt $A/dev_air15.txt $V/web/* $B/proj/assets/web/  # екран: ua2.html + модулі ua2*.css / ua2_*.js + переклад
(cd $B/cls && unzip -n -q $V/lib/usbserial/usb-serial-for-android-3.8.1.jar "com/*" && $J/jar cf $B/out/c.jar .)
$J/java -cp $T/dex-tools-v2.4/lib/dx-30.0.2.jar com.android.dx.command.Main --dex --min-sdk-version=26 --output=$B/out/classes.dex $B/out/c.jar 2>&1 | grep -v Picked || true
[ -f $B/out/classes.dex ] || { echo "ПОМИЛКА DEX"; exit 1; }
# лямбди / посилання на методи на Android (dx без desugar) падають «No static method metafactory» — не випускати такий APK
# бібліотека usb-serial 3.8.1 мала лямбду в ProlificSerialDriver (кабелі PL2303) — замінено нашою копією без лямбди (android/app/src/com/hoho/…; unzip -n її не перезаписує)
L=$(grep -rla "LambdaMetafactory" $B/cls 2>/dev/null | head -3); if [ -n "$L" ]; then echo "ПОМИЛКА: у коді є лямбда (LambdaMetafactory) — замініть на анонімний клас: $L"; exit 1; fi
if [ ! -f "$BS/Bs.class" ]; then $J/javac -nowarn -cp $T/apktool.jar -d $BS $BS/Bs.java 2>&1 | grep -v Picked || true; fi
$J/java -cp $T/apktool.jar:$BS Bs $B/out/classes.dex $B/proj/smali 2>&1 | grep -v Picked || true
[ -f $B/proj/smali/ua/ft8ua/android/Ft8Service.smali ] || { echo "ПОМИЛКА SMALI"; exit 1; }
$J/java -jar $T/apktool.jar b $B/proj -o $B/out/unsigned.apk 2>&1 | grep -v Picked | tail -2 || true
[ -s $B/out/unsigned.apk ] || { echo "ПОМИЛКА APKTOOL"; exit 1; }
# Д14: пароль — через змінну середовища (Sign.java), не в аргументах (видно в ps)
SG=$V/android/tools/bs; if [ ! -f "$SG/Sign.class" ] || [ "$SG/Sign.java" -nt "$SG/Sign.class" ]; then $J/javac -nowarn -d $SG $SG/Sign.java 2>&1 | grep -v Picked || true; fi
FT8UA_SIGN_PASS="$KSP" $J/java -cp $T/signer.jar:$SG Sign -a $B/out/unsigned.apk -o $B/out/signed --ks "$KS" --ksAlias ua 2>&1 | grep -iE "error|success" | head -3
ls $B/out/signed/*.apk >/dev/null 2>&1 || { echo "ПОМИЛКА ПІДПИСУ"; exit 1; }
ls -la $B/out/signed/*.apk
