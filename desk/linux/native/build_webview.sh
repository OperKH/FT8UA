#!/bin/bash
# libwebview.so (webview 0.11.0 — та сама версія API, що в avaje-webview 0.10) під webkit2gtk-4.1.
# Навіщо: avaje-webview 0.10 зібрано під webkit2gtk-4.0, якого немає в Ubuntu 24.04+/26.04 → немає вікна.
# Файл кладеться в ft8ua.jar за тим самим шляхом ресурсу й перекриває бібліотеку з avaje (ft8ua.jar перший у classpath).
# Потрібно: g++ pkg-config libwebkit2gtk-4.1-dev libgtk-3-dev. Запуск: bash desk/linux/native/build_webview.sh
set -e
D=$(cd "$(dirname "$0")" && pwd); W=$(mktemp -d)
curl -sSLf https://github.com/webview/webview/archive/refs/tags/0.11.0.tar.gz | tar xz -C "$W"
O="$D/io/avaje/webview/nativelib/linux/x86_64/gnu"; mkdir -p "$O"
g++ -std=c++11 -O2 -fPIC -shared -DWEBVIEW_BUILD_SHARED -I"$W/webview-0.11.0/core/include" "$W/webview-0.11.0/core/src/webview.cc" \
  $(pkg-config --cflags --libs gtk+-3.0 webkit2gtk-4.1) -ldl -Wl,-soname,libwebview.so -s -o "$O/libwebview.so"
rm -rf "$W"; echo "OK: $O/libwebview.so"
