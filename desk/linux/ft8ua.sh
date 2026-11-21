#!/bin/bash
# FT8UA 2.0 для Ubuntu/Linux: запуск із вбудованою Java (окремо ставити Java не треба).
# Вікну програми потрібна бібліотека WebKitGTK:  sudo apt install libwebkit2gtk-4.1-0
D=$(cd "$(dirname "$(readlink -f "$0")")" && pwd)
exec "$D/runtime/bin/java" --enable-native-access=ALL-UNNAMED -jar "$D/ft8ua.jar" "$@"
