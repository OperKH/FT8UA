#!/bin/bash
# Пакет FT8UA для Linux x64: desk/build.sh → jlink (вбудована Java) → tar.gz.
# Потрібно: JDK 17+ у $JDK (bin/jlink). Вихід: $OUT (типово desk/out/linux).
set -e
R=$(cd "$(dirname "$0")/.." && pwd); cd "$R"
V=$(sed -n 1p VERSION | tr -d "\r "); OUT=${OUT:-$R/desk/out/linux}; P=$OUT/FT8UA
bash desk/build.sh
rm -rf "$OUT"; mkdir -p "$P"
cp desk/out/ft8ua.jar "$P/"; cp -r desk/out/lib "$P/lib"
"$JDK/bin/jlink" --add-modules java.base,java.datatransfer,java.xml,java.prefs,java.desktop,java.logging,java.management,java.security.sasl,java.naming,java.net.http,java.sql,jdk.crypto.ec,jdk.unsupported \
  --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "$P/runtime"
find "$P/runtime" -name "*.debuginfo" -delete  # JDK з Ubuntu містить debuginfo (~750 МБ)
sed "s/@VER@/$V/g" desk/linux/README.txt > "$P/README.txt"
cp desk/linux/ft8ua.sh desk/linux/FT8UA.desktop desk/linux/ft8ua.png "$P/"; chmod +x "$P/ft8ua.sh"
tar -C "$OUT" -czf "$OUT/FT8UA-$V-linux-x64.tar.gz" FT8UA
echo "$OUT/FT8UA-$V-linux-x64.tar.gz"
