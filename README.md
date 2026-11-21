# FT8UA

Програма для цифрових видів зв'язку FT8 і FT4 для радіоаматорів. Android, Windows і Linux — один інтерфейс українською.

**Статус:** альфа-версія (0.x). Можливі збої — повідомлення про них дуже допомагають.

**Завантажити:** [ft8ua.uaro.org.ua/download](https://ft8ua.uaro.org.ua/download/) · [Інструкція тестерам](https://ft8ua.uaro.org.ua/download/testeram.html)

## Можливості
- Декодування FT8 і FT4, зокрема слабких сигналів.
- QSO вручну й автопілот.
- Журнал SQLite: фільтри, календар, редагування, імпорт і експорт ADIF.
- QRZ Logbook, QSL-картки поштою, PSK Reporter, карта QSO.
- Керування трансивером: VOX, CAT, RTS/DTR; USB і Bluetooth на Android.
- Доступ до своєї станції з браузера — у домашній мережі або через сайт.

## Будова
| Тека | Що всередині |
|---|---|
| `core/` | ядро на Java 8: декодер і кодер FT8/FT4, QSO й автопілот, CAT, журнал, ADIF, PSK Reporter, QRZ, карта, веб-сервер і API |
| `android/app/` | оболонка Android: WebView, звук, USB/Bluetooth CAT, робота у фоні |
| `desk/` | оболонка Windows і Linux: webview, jSerialComm, javax.sound |
| `relay/` | ретранслятор віддаленого доступу (сайт ↔ станція) |
| `web/` | екран програми (`ua2.html`), переклад, довідка |
| `assets/` | спільні дані: cty.dat, країни, контури суходолу, логотип |
| `test/`, `tools/` | автотести, збірка, пакування |
| `lib/` | сторонні бібліотеки (ліцензії — у `NOTICE`) |

Докладніше — [docs/budova.md](docs/budova.md).

## Збірка
Потрібен JDK 17+ (для оболонки ПК — JDK 25).

- **ПК (jar):** `desk/build.sh` → `desk/out/ft8ua.jar`. Лише перевірити компіляцію: `desk/build.sh --check`.
- **Linux (tar.gz з вбудованою Java):** `tools/pack_linux.sh`.
- **Windows (установник):** `tools/pack_windows.sh` (потрібен `makensis`).
- **Android:** `android/app/build.sh`. Потрібні `FT8UA_TOOLS` (android.jar API 33, dx, apktool, signer) і власний ключ підпису: `FT8UA_KS`, `FT8UA_KS_PASS`.

Ключі підпису й паролі в репозиторій не додаються.

## Тести
`tools/test_quick.sh` — швидкий набір (≈ 6 хв): ядро, декодер, QSO, CAT, журнал, веб, екран (потрібні Node.js і Playwright). Той самий набір щоночі запускає GitHub Actions.

## Повідомити про проблему
[Issues](../../issues) або Telegram [@UT3UTX](https://t.me/UT3UTX): що робили, що очікували, що сталося, коли (UTC), версія програми.

## Підпис коду
Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/). Підписуватиметься лише установник Windows, зібраний тут у GitHub Actions (заявку до SignPath Foundation подано; до схвалення установник без підпису) — див. [CODE_SIGNING_POLICY.md](CODE_SIGNING_POLICY.md).

## Ліцензія
GNU GPL v3 — див. [LICENSE](LICENSE). Декодер FT8/FT4 — порт алгоритмів WSJT-X (GPL v3); подяки й ліцензії бібліотек — у [NOTICE](NOTICE).

© ГО «Оператори аматорських радіостанцій України» (UARO), UT3UTX.

---

**English.** FT8UA is an FT8/FT4 program for radio amateurs: Android, Windows and Linux with one interface (Ukrainian; English is partial). Alpha stage. Downloads: [ft8ua.uaro.org.ua/download](https://ft8ua.uaro.org.ua/download/). License: GPL v3.
