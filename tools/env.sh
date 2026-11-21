# Спільне оточення тестів (source tools/env.sh): V — корінь репозиторію, J — тека java/javac, шляхи класів.
V=${V:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}
J=${J:-$V/jdk/jdk-25.0.5+8/bin}; [ -x "$J/javac" ] || J=$(dirname "$(readlink -f "$(command -v javac)")")
SQ=$V/lib/sqlite-jdbc-3.54.1.0.jar
DL="$SQ:$V/lib/jSerialComm-2.11.4.jar:$V/lib/avaje-webview-0.10.jar"
CP_UI="$V/cls_ui:$V/dcls_ui:$DL"
export NODE_PATH=${NODE_PATH:-$(npm root -g 2>/dev/null)}
# Ядро + оболонка ПК для тестів екрана (без jar): cls_ui, dcls_ui/web — ті самі файли, що піде в збірку.
build_ui() {
  rm -rf "$V/cls_ui" "$V/dcls_ui"; mkdir -p "$V/cls_ui" "$V/dcls_ui/web"
  "$J/javac" --release 8 -encoding UTF-8 -Xlint:-options -nowarn -d "$V/cls_ui" $(find "$V/core/src" -name '*.java') 2>&1 | grep -v "Picked\|Note"
  "$J/javac" -encoding UTF-8 -nowarn -cp "$V/cls_ui:$DL" -d "$V/dcls_ui" "$V"/desk/src/ua/ft8ua/desk/*.java 2>&1 | grep -v "Picked\|Note"
  cp "$V"/assets/* "$V"/web/* "$V/dcls_ui/web/"
  [ -f "$V/dcls_ui/ua/ft8ua/desk/DeskMain.class" ]
}
# Тиша замість звукової карти (--wav, 14 с — коротше слоту, без «Звук пропав»): тести не слухають справжній ефір і не займають звук живої станції.
quiet_wav() { python3 -I -c "import wave,sys;w=wave.open(sys.argv[1],'wb');w.setnchannels(1);w.setsampwidth(2);w.setframerate(12000);w.writeframes(bytes(12000*2*14));w.close()" "$1"; }
