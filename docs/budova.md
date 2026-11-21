# Будова FT8UA 2.0 (K14, 13.11.2026)

Коротка карта коду: що де лежить, як ідуть дані й потоки, де правила безпеки.

## 1. Шари
```
 оболонка (тонка)            ядро core/ (Java 8, усе спільне)                 екран web/ (один для всіх)
 ─────────────────           ─────────────────────────────────               ──────────────────────────
 android/  Ft8Service ─┐     App ── Station ── Ft8Wsjt/Ft4Wsjt (декодер)       ua2.html + ua2_*.js/css
           MainActivity│      │       └──── QsoEngine (QSO, автопілот)          (WebView / WebView2 /
 desk/     DeskMain   ─┼──►   ├─ Commands, StateJson, LogApi, WebApi ◄── HTTP ──  браузер / сайт)
           DeskSound   │      ├─ LogStore (SQLite: Db → AndroidDb | JdbcDb)
           DeskSerial  │      ├─ cat/Cat (CAT), Lamp, VoxCheck
                       │      └─ web/ Http, LocalServer, RemoteGate, RelayClient ── wss ──► relay/ (сайт UARO)
```
Оболонка дає лише звук (запис/відтворення), PTT/CAT-порт, файли й SQLite (`App.Platform`). Уся логіка — в ядрі; відмінності платформ для екрана — `plat` у `/api/state` (`phone`/`desk`/`web`/`remote`).

## 2. Модулі ядра (`core/src/ua/ft8ua/core/`)
**Серце**
- `App` — стан програми, налаштування, цикл `tick()` (раз на ~100 мс від оболонки), обробник HTTP (`Http.Handler`), інтерфейси оболонок (`App.Platform`, `Devices`, `Files` …); < 600 рядків (K8). Винесено: `TxFreq` (смуга й автовибір частоти TX), `ClockFix` (годинник за ефіром, GPS, SNTP, відсів неправдоподібних декодів), `Guards` (сторожа CAT, КСХ/ALC, ліміти автопілота), `QsoLog` (журнал для автомата QSO — `QsoEngine.Env`), `LogGuard` (автокопія й захист журналу), `Json`, `Wf64`.
- `Station` — прийом → розшифровка циклу → крок QSO → передача в свій слот; час — `Cycle` (слоти 15 / 7,5 с за UTC з поправкою), годинник — `Sntp`, поправка за ефіром.
- `QsoEngine` — автомат QSO (кроки 1–6, «без відповіді», запис у журнал), автопілот; `Rx` — одне розшифроване повідомлення.
- `Ft8Wsjt`, `Ft4Wsjt`, `Ldpc174`, `Msg77`, `Erf` — декодер і пакування повідомлень (порт WSJT-X, GPLv3). Окремий план — `docs/plan/dekoder.md`; поза воротами розміру.
- `Ft8Tx` — сигнал передачі (77 біт → LDPC → GFSK). Не чіпати без окремого рішення.
- `AudioIn` (будь-яка частота → 12 кГц з мітками часу), `Waterfall` (історія водоспаду, канон WSJT-X), `WavRec` (запис циклів, вимкнено).

**Екран і API**
- `WebApi` — маршрути, вставка модулів `web/` у сторінку, файли, імпорт з браузера.
- `Commands` — `/api/cmd?c=…`: таблиця «назва → команда» з прапорцями прав (`LOG`, `TX`, `NEVER`, `HERE`); сайт бере права звідси (K6).
- `StateJson` — `/api/state`, ефір, водоспад, меню діапазонів. `LogApi` — журнал, карта QSO, підсумок дня, календар.
- `AppOpts` — Опції (`/api/opts`) і їх зміна, межі значень. `WebMore` — сторінки «Інструменти». `BandInfo` — прогноз HAMQSL і кількість станцій PSK.

**Журнал і дані**
- `db/LogStore` (QSO з uuid і часом зміни, позначка `deleted`), `db/Db` (мінімальний SQLite), `db/Migrate10` (перенесення бази 1.0).
- `Adif` (експорт потоком), `AdiImport` (імпорт потоком, cp1251/UTF-8), `LogSum`, `DayStats`, `Worked` (мітки «вже є / нова»), `Qsl` + `Latin` (QSL-картка, транслітерація КМУ № 55).
- `Cty` + `CtyUpdate` (країна за позивним, cty.dat раз на 30 днів), `Bands` (частоти, вікна WSPR), `Locator`, `Block` (фільтр росії й білорусі).

**Зовнішні служби**
- `Qrz` + `Session` (QRZ.com XML і Logbook; надсилає лише власник позивного), `PskReporter` (надсилання прийнятих), `PskHeard` / `HeardWeak` / `OpenNow` / `VoxCheck` (хто нас чує, підказки), `Updater` (автооновлення з SHA-256), `Report` (журнал подій і «Надіслати звіт» без секретів).
- `Contest` — режим змагань FT Roundup і Cabrillo (прихований розділ Опцій). `TestAir` — тестовий ефір режиму розробника.

**Обладнання**
- `cat/Cat` (родини протоколів CAT), `cat/Rigs` (88 моделей), `Lamp` (лампа стану, підтвердження частоти VOX), сторожа CAT у `Guards.catGuard`.

**Мережа (`web/`)**
- `Http` (запит/відповідь, захисні заголовки), `LocalServer` (свій HTTP-сервер, без бібліотек), `Multipart`, `Base64`.
- `RemoteGate` (вхід через сайт: пароль перевіряє станція, права команд), `RelayClient` + `Tunnel` + `Ws` (тунель до ретранслятора UARO).

## 3. Оболонки
- `android/app/src/ua/ft8ua/android/`: `Ft8Service` (фонова служба: ядро, звук, CAT, сервер), `MainActivity` (WebView з `ua2.html`), `UsbSerial` / `BtSerial` (CAT USB і Bluetooth), `AndroidDb`, `BgWork` (робота у фоні), `UpdateProvider`, `Crash`.
- `desk/src/ua/ft8ua/desk/`: `DeskMain` (вікно WebView2/WebKitGTK, дані в %APPDATA%\FT8UA), `DeskSound`, `DeskSerial` (COM, RTS/DTR), `JdbcDb`, `Window`.
- `relay/` — ретранслятор сайту ft8ua.uaro.org.ua: `RelayServer`, `Registry` (токен пристрою — лише SHA-256), `RateLimit`, `ReportStore` (звіти тестерів), `Updates` (опис версії кладе лише автор), `LoginPage`. Сервер — лише автор.

## 4. Потоки
| Потік | Де | Що робить |
|---|---|---|
| звук оболонки | Android `Ft8Service` / `DeskSound` | `App.onAudio` → `Station.onAudio` + `Waterfall.feed` |
| цикл | оболонка викликає `App.tick()` | кроки QSO, передача в слот, раз на 1 с — сторожа CAT, QRZ, сайт, VOX, PSK |
| `ft8ua-early`, `ft8ua-decode`, `ft8ua-dec`, `ft8ua-ft4` | `Station`, декодери | розшифровка циклу (рання й повна) |
| `ft8ua-http` | `LocalServer` | запити екрана й домашньої мережі (`App` як `Http.Handler`) |
| `ft8ua-relay-*` | `RelayClient` | тунель до сайту, пінг, запити з сайту через `RemoteGate` |
| `ft8ua-sntp(-auto)`, `ft8ua-catguard`, `ft8ua-logguard`, `ft8ua-cty-update`, `ft8ua-bandinfo-auto`, `ft8ua-pskheard` | ядро | разові фонові задачі (мережа, перепідключення CAT) |

Спільний замок — сам `App` (`synchronized (app)` у `Commands` і обробниках); SQLite на ПК — одне з'єднання, лише synchronized. Фонові потоки ядра створює лише фабрика `Bg.start(r, назва)` (іменовані `ft8ua-…`, daemon, реєстр); `App.close()` → `Bg.stopAll` перериває всі й чекає до 0,8 с (K4, тест `ThreadsTest`, ворота «лише Bg» у test_quick). Поза реєстром — декодер (свій пул), `Station` і сервери `web/` (свій stop), перезапуск із WebMore (свідомо не daemon).

## 5. Дані
```
звук → AudioIn (12 кГц) → Station → декодер → Rx ─┬─► QsoEngine ─► Ft8Tx → звук/PTT (VOX або CAT)
                                                  ├─► StateJson ─► екран (/api/state, /api/spec)
                                                  └─► PskReporter, Worked, DayStats
QsoEngine → LogStore (SQLite) ─► LogApi / Adif / Qrz Logbook / Qsl
екран → /api/cmd → Commands → App (налаштування в LogStore) ;  сайт → RelayClient → RemoteGate → той самий App
```

## 6. Де правила безпеки
- **Передача (TX)**: лише після підтвердження частоти (`Lamp.voxOk`, `Commands.needVox`); через сайт — лише команди з `Commands.TX` і окремим дозволом (`RemoteGate.txCmds`); сторожа CAT і КСХ — `App.catGuard`; причини TX — у журналі подій (`Commands.LOG`).
- **Сайт**: `RemoteGate` (пароль PBKDF2 на станції, 5 спроб → 15 хв, сесія 4 год, «вийти всюди»), `Commands.NEVER`/`HERE` + `RemoteGate.neverCmds` (пароль/PIN, вхід QRZ, очищення журналу, віддалений доступ, оновлення — ніколи через сайт); `Http` — CSP та інші заголовки на всіх відповідях; `RelayServer` / `RateLimit` — ліміти й X-Real-IP.
- **Секрети**: вхід QRZ — лише через `/api/qrz`, Опції `p.qrz_*` не приймають (`AppOpts.set`); `Report` чистить налаштування від паролів, PIN, ключів і e-mail; ключ підпису APK — лише змінні `FT8UA_KS`, `FT8UA_KS_PASS`.
- **Чужий текст** (ефір, журнал, PSK, QRZ): на екрані — лише через `h()`; HTML інструментів — `WebMore` (екранування, план K9).
- **Тести**: `RemoteTest`, `RelayLoginTest`, `RelayRateTest`, `CommandsGoldenTest` (права команд узгоджені з сайтом), `test/ui/run_site.sh`, `test/ui/xss.js`, `FuzzTest`.

## 7. Ворота якості
`tools/test_quick.sh` (перед збіркою): компіляція ядра, ПК й Android-javac (без лямбд), ворота розміру (`tools/size_gate.py`, файл ≤ 600 / метод ≤ 120 рядків, стелі — `tools/size_gate.txt`), поріг попереджень javac (`tools/lint_gate.sh`), CAT, QSO, команди, екран у 2 розмірах на справжніх даних. `tools/test_all.sh` — повний набір, fuzz і покриття JaCoCo (`tools/coverage.sh`).

