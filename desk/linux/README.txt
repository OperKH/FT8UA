FT8UA @VER@ для Ubuntu / Linux (x86-64)

1. Розпакувати:   tar xzf FT8UA-@VER@-linux-x64.tar.gz
2. Один раз:      sudo apt install libwebkit2gtk-4.1-0
   Доступ до USB/COM-порту (CAT):  sudo usermod -aG dialout $USER  (потім вийти й увійти)
3. Запуск:        ./FT8UA/ft8ua.sh

Java ставити не треба — вона всередині (runtime/).
Екран також відкривається в браузері: http://127.0.0.1:7051
Ярлик у меню:   sed "s#@DIR@#$PWD/FT8UA#" FT8UA/FT8UA.desktop > ~/.local/share/applications/FT8UA.desktop
