package ua.ft8ua.core;

import ua.ft8ua.core.cat.Rigs;

import java.util.*;

/**
 * Опції (/api/opts) і їх зміна (/api/cmd?c=set): ті самі розділи й порядок, що в 1.0 (Станція, Трансивер, Прийом і передача,
 * Звук, Автопілот, Фільтр країн, Сповіщення, Журнал, QSL, QRZ, Віддалений доступ, Оформлення, Звіт). Що на телефоні «налаштовується на телефоні», тут —
 * пристрої цієї оболонки ({@link App.Devices}).
 */
final class AppOpts {
    private AppOpts() { }

    static final String[] CQ_MODS = {"", "DX", "POTA", "SOTA", "WWFF", "EU", "NA", "SA", "AS", "AF", "OC", "TEST"};
    static final int[] NR_VALS = {5, 10, 20, 0};
    static final String[] NR_LABELS = {"Після 5 викликів (типово)", "Після 10 викликів", "Після 20 викликів", "Не переходити"};
    static final String[] PTT = {"CAT", "RTS", "DTR", "VOX"};
    /** Континенти для фільтра «Ефіру». */
    static final String[] CONTS = {"EU", "AS", "AF", "NA", "SA", "OC", "AN"};
    static final String[] CONT_NAMES = {"Європа", "Азія", "Африка", "Північна Америка", "Південна Америка", "Океанія", "Антарктида"};

    /** Будівник розділів у форматі 1.0. */
    static final class J {
        final StringBuilder b = new StringBuilder();
        boolean firstSec = true, firstItem = true;
        void sec(String id, String t, String s) {
            if (!firstSec) b.append("]},");
            firstSec = false; firstItem = true;
            b.append("{\"id\":").append(Json.q(id)).append(",\"t\":").append(Json.q(t)).append(",\"s\":").append(Json.q(s)).append(",\"items\":[");
        }
        J item(String ty, String k, String t, String h) {
            if (!firstItem) b.append(',');
            firstItem = false;
            b.append("{\"ty\":").append(Json.q(ty)).append(",\"k\":").append(Json.q(k)).append(",\"t\":").append(Json.q(t)).append(",\"h\":").append(Json.q(h == null ? "" : h));
            return this;
        }
        J v(String v) { b.append(",\"v\":").append(Json.q(v == null ? "" : v)); return this; }
        J v(boolean v) { b.append(",\"v\":").append(v); return this; }
        J f(String k, String v) { b.append(",\"").append(k).append("\":").append(Json.q(v)); return this; }
        J opts(String[] vals, String[] labels) {
            b.append(",\"o\":[");
            for (int i = 0; i < vals.length; i++) b.append(i > 0 ? "," : "").append('[').append(Json.q(vals[i])).append(',').append(Json.q(labels[i])).append(']');
            b.append(']');
            return this;
        }
        J opts(List<String> vl) { String[] a = vl.toArray(new String[0]); return opts(a, a); }
        void end() { b.append('}'); }
        String done() { if (!firstSec) b.append("]}"); return "{\"online\":true,\"sections\":[" + b + "]}"; }
    }

    /** Тексти «ⓘ» з 1.0 (assets/*_uk.txt): перший рядок — заголовок вікна. */
    static final Map<String, String> HELP = new HashMap<String, String>();
    static {
        HELP.put("callsign", "Позивний\n\nВаш позивний. Передавати в ефір можна лише з чинним дозволом.\n\nМодифікатор CQ\n\n1–4 літери або 3 цифри після CQ. Приклад: CQ POTA <позивний> <локатор>.");
        HELP.put("maidenhead", "Локатор\n\nКвадрат Maidenhead, щонайменше 4 символи (напр. KO50). У FT8 і FT4 передаються перші 4.\nКнопка поруч визначає локатор за геолокацією.");
        HELP.put("timeoffset", "Зсув часу\n\nЦикли FT8 і FT4 прив'язані до точного часу. Час синхронізується сам (інтернет, GPS, ефір). Ручний зсув — лише коли автоматична синхронізація недоступна.");
        HELP.put("controlMode", "Керування передачею\n\nVOX — передачу вмикає звук із програми.\nCAT — команди через послідовний порт: частота, вид роботи, PTT.\nRTS / DTR — PTT лінією RTS або DTR порту; частота й вид роботи — командами CAT. Для моделей з позначкою «PTT через RTS» вибирається автоматично.\n\nПідключення\nБільшість сучасних трансиверів мають USB із віртуальним послідовним портом і звуковою картою. Телефон під'єднується OTG-кабелем.\n\nПоради\n• ВЧ-наводка під час передачі може обривати USB — ставте ферити або USB-ізолятор.\n• Деякі OTG-адаптери й USB-хаби підвищують шум.");
        HELP.put("civ", "CI-V адреса і швидкість\n\nАдреса CI-V — адреса трансивера в протоколі ICOM. Швидкість — у бодах.\nПісля вибору моделі типові значення встановлюються самі. Приклад: IC-705 — A4, 115200 бод.\nЗмінюйте їх, лише якщо в меню трансивера задано інші.");
        HELP.put("rig", "Модель трансивера\n\nВід моделі залежать протокол керування, адреса CI-V і швидкість — вони встановлюються самі. Вашої моделі немає — виберіть сумісну того самого виробника.\n\nOmniRig (Windows): трансивер, порт і передачу налаштовують у вікні OmniRig. Тут виберіть «OmniRig (Windows)» і порт «OmniRig 1» або «OmniRig 2».\n\nHamlib rigctld (Windows, Linux, macOS): запустіть rigctld з моделлю й портом трансивера (типово порт 4532). Тут виберіть «Hamlib rigctld» і порт «rigctld 127.0.0.1:4532».");
        HELP.put("pttdelay", "Затримка PTT\n\nЧас між командою PTT і початком звуку. Трансивер має встигнути перейти на передачу, інакше початок сигналу загубиться.");
        HELP.put("alarm", "Тривоги КСХ / ALC\n\nПід час передачі програма читає КСХ і ALC з трансивера ICOM і попереджає, якщо КСХ 3,0 і більше або ALC зашкалює. КСХ від 3,0 кілька секунд поспіль — передача зупиняється.");
        HELP.put("port", "Тип з'єднання\n\nUSB — кабель (послідовний порт через OTG).\nBluetooth — бездротовий послідовний порт; Bluetooth має бути увімкнений.\n\nBluetooth-аудіо (гарнітура) трансивером не керує — потрібен послідовний порт Bluetooth.");
        HELP.put("frequency", "Частота передачі\n\nЗвукова частота сигналу в смузі трансивера: 100–3000 Гц.\nTX = RX — передача на частоті кореспондента.\nTX окремо — передача на заданій частоті; змінюється торканням водоспаду.\n\nВибирайте вільну ділянку водоспаду.");
        HELP.put("transDelay", "Затримка передачі\n\nЧас від початку циклу до початку передачі. За цей час програма розшифровує попередній цикл і відповідає в поточному.\nНе менша за час декодування. Завелика затримка вкорочує сигнал, і його гірше приймають.\nРекомендовано — до 1000 мс.");
        HELP.put("decode", "Декодування\n\nШвидке — один прохід.\nГлибоке — кілька проходів: більше слабких станцій, більше навантаження на процесор і батарею.\nЯкщо пристрій не встигає, програма тимчасово переходить на швидке.");
        HELP.put("audio", "Аудіовихід\n\nРозрядність: 16 або 32 біти.\nЧастота дискретизації — відліків за секунду. Вища точніша, але більше навантажує пристрій.");
    }

    /** 1.0 RateFix.status(): «12 000 Гц (+0,0 %) — у нормі». */
    static String rateStatus(App app, App.Devices dv) {
        AudioIn ai = dv == null ? null : dv.audioIn();
        double m = ai == null ? 0 : ai.measuredRate();
        if (m <= 0) return "ще вимірюється (≈20 с прийому)";
        double r = m / ai.nominal(), pc = (r - 1) * 100;
        if (Math.abs(pc) < 0.05) pc = 0; // «+0,0 %», не «-0,0 %» (як 1.0)
        String s = String.format(Locale.US, "%,d", Math.round(r * 12000)).replace(',', ' ') + " Гц" + String.format(Locale.US, " (%+.1f %%)", pc).replace('.', ',');
        if (Math.abs(pc) < 1.5) return s + " — у нормі";
        return s + (AudioIn.fixMode != 1 ? " — виправляється автоматично" : " — корекцію вимкнено");
    }

    static String[] ints(int... v) { String[] s = new String[v.length]; for (int i = 0; i < v.length; i++) s[i] = String.valueOf(v[i]); return s; }

    /** Розділ «Сповіщення і фон» (винесено з json, межа розміру методу). */
    static void notifySec(App app, J j) {
        // ---- Сповіщення і фон
        j.sec("notify", "Сповіщення і фон", "Звуки, вібрація, екран, фон");
        j.item("b", "p.phone_alerts", "Сповіщення, коли мене кличуть", "Системне сповіщення, коли програма згорнута (телефон — у шторці, ПК — у кутку екрана)").v(!"0".equals(app.setting("phone_alerts", "1"))).end();
        if ("phone".equals(app.deviceKind)) j.item("b", "p.vibrate", "Вібрація", "Коротка вібрація, коли вас кличуть").v(!"0".equals(app.setting("vibrate", "1"))).end(); // у ПК вібромотора немає
        j.item("s", "p.snd_set", "Звуки програми", "Набір звуків: виклик, QSO, помилка. Звучать, коли програма відкрита (на телефоні, ПК і в браузері)").v(app.setting("snd_set", "1"))
                .opts(new String[]{"0", "1", "2", "3", "4", "5"}, new String[]{"Вимкнено", "Класичний", "Месенджер", "Морзе", "Дзвіночок", "Тихий клік"}).end();
        j.item("b", "p.web_beep", "Звук і повідомлення в програмі", "Звук і спливне повідомлення, коли вас кличуть і коли QSO записано — поки програма відкрита").v(!"0".equals(app.setting("web_beep", "1"))).end();
        { // Android: робота у фоні (оптимізація батареї + екрани виробників)
            Lamp.Health hh = app.pf instanceof Lamp.Health ? (Lamp.Health) app.pf : null;
            Boolean bg = hh == null ? null : hh.backgroundAllowed();
            if (bg != null) j.item("bg", "", "Робота у фоні", bg ? "Android дозволив FT8UA працювати у фоні. На Xiaomi, Samsung, Huawei ще перевірте «Без обмежень» / автозапуск — кнопка відкриє потрібний екран"
                    : "Android обмежує FT8UA у фоні — прийом і автопілот можуть зупинятися, коли екран вимкнено. Натисніть і дозвольте").v(bg ? "дозволено" : "обмежено").end();
        }
        j.item("s", "p.idle_off", "Вимикати, якщо нікого не чути", "Програма закриється сама, якщо стільки часу нікого не чути, немає передачі й ви нічого не натискали. За 2 хв — попередження. Не діє з віддаленим доступом").v(app.setting("idle_off", "60"))
                .opts(ints(0, 30, 60, 180), new String[]{"Ніколи", "Через 30 хв", "Через 1 год (типово)", "Через 3 год"}).end();
        j.item("b", "p.keep_screen", "Не гасити екран під час роботи", "Поки програма відкрита, екран не гасне. Батарея сідає швидше").v("1".equals(app.setting("keep_screen", "0"))).end();
    }

    /** Змагання — прихований розділ (автор 13.11): відкривається 7 торканнями по «Автопілот» або з «Розробник» → «Показати розділ «Змагання»»; видно й тоді, коли режим змагань увімкнено. */
    static void contestSec(App app, J j) {
        if (!app.qso.contest && !app.contest.unlocked()) return;
        j.sec("contest", "Змагання", "FT Roundup: обмін RST + номер, журнал змагань, Cabrillo");
        j.item("b", "x.contest", "Режим змагань", "CQ з назвою змагань, обмін «559 0012» (RST + наскрізний номер), формат FT Roundup. Частота — своя (нижче) або 7,077 / 3,576 МГц на 40 і 80 м; вашу нестандартну частоту програма не змінює. Повтори позначено «ПОВТОР».").v(app.qso.contest).end();
        j.item("t", "x.contest_name", "Назва для CQ", "1–4 літери: «CQ UKR UT0XXX KN88»").v(app.contest.name()).f("ph", "UKR").end();
        j.item("t", "x.contest_freq", "Своя частота змагань, кГц", "Напр. 7080. Порожньо — 7077 на 40 м і 3576 на 80 м").v(app.setting("contest.freq", "")).f("ph", "7077").end();
        j.item("s", "x.contest_cat", "Категорія", "Для звіту Cabrillo").v(app.setting("contest.cat", "SINGLE-OP ALL"))
                .opts(new String[]{"SINGLE-OP ALL", "SINGLE-OP 40M", "SINGLE-OP 80M", "MULTI-OP ALL", "CHECKLOG"}, new String[]{"Один оператор, усі діапазони", "Один оператор, 40 м", "Один оператор, 80 м", "Кілька операторів", "Контрольний звіт"}).end();
        j.item("t", "x.contest_loc", "Регіон (LOCATION)", "Для звіту Cabrillo; чемпіонат України — SU").v(app.setting("contest.loc", "SU")).end();
        j.item("t", "x.contest_title", "CONTEST у звіті", "Назва змагань для заголовка Cabrillo (як вимагає суддівська програма)").v(app.contest.title()).end();
        j.item("c", "contestnew", "Почати нові змагання", "Окремий журнал змагань з нуля, номер 0001. Основний журнал не змінюється").f("bl", "Почати").end();
        j.item("c", "cabrillo", "Звіт Cabrillo", app.qso.contest ? app.contest.status() : "QSO в журналі змагань: " + app.contest.count()).f("bl", "Створити").end();
        if (!app.qso.contest) j.item("c", "contesthide", "Сховати розділ «Змагання»", null).f("bl", "Сховати").end();
    }

    static void afterQso(J j, QsoEngine q) { // 27.11 (тестер)
        j.item("s", "x.after_qso", "Після QSO (без автопілота)", "Що робити, коли QSO завершено або станція так і не відповіла: далі кликати CQ чи вимкнути передачу")
                .v(q.stopAfterQso ? "stop" : "cq").opts(new String[]{"cq", "stop"}, new String[]{"Далі CQ (типово)", "Вимкнути передачу"}).end();
    }

    static String json(App app) {
        QsoEngine q = app.qso;
        App.Devices dv = app.pf instanceof App.Devices ? (App.Devices) app.pf : null;
        J j = new J();
        // ---- Станція
        j.sec("station", "Станція", "Позивний, локатор, модифікатор CQ");
        j.item("t", "x.call", "Позивний", null).v(app.dev.meCall()).f("ph", "UT0XXX").f("hl", HELP.get("callsign")).end();
        j.item("t", "x.grid", "Локатор", null).v(app.dev.meGrid()).f("ph", "KN88").f("hl", HELP.get("maidenhead")).f("gps", "1").end();
        {
            List<String> v = new ArrayList<String>(Arrays.asList(CQ_MODS)), l = new ArrayList<String>();
            if (!v.contains(q.modifier)) v.add(q.modifier);
            String[] desc = {"Без модифікатора (звичайний CQ)", "DX — лише далекі станції", "POTA — Parks on the Air", "SOTA — Summits on the Air",
                    "WWFF — заповідники", "EU — Європа", "NA — Північна Америка", "SA — Південна Америка", "AS — Азія", "AF — Африка", "OC — Океанія", "TEST — контест"};
            for (int i = 0; i < v.size(); i++) l.add(i < desc.length ? desc[i] : "CQ " + v.get(i));
            j.item("cq", "x.cqmod", "Модифікатор CQ", "Додається до CQ: DX — чекаю інші континенти, POTA — працюю з парку, EU — лише Європа").v(q.modifier)
                    .opts(v.toArray(new String[0]), l.toArray(new String[0])).end();
        }
        j.item("c", "synctime", "Годинник", "FT8 потребує точного часу (до ±1 с). Синхронізація з інтернетом (SNTP), без прав адміністратора: програма веде власну поправку, системний годинник не змінюється")
                .f("bl", "Синхронізувати час").end();
        Commands.gpsPortItem(j, app); if (app.pf instanceof App.Gps) // 29.11: ПК — USB-GPS
            j.item("b", "x.gpsauto", "Час по GPS автоматично", "Після запуску і кожні 30 хв. Потрібен увімкнений GPS. Останнє: " + app.clk.gpsStatus())
                    .v(!"0".equals(app.setting("gps_time_auto", "1"))).end();
        {
            long cur = app.clockBase + app.clockAir;
            List<String> val = new ArrayList<String>(), lab = new ArrayList<String>();
            boolean put = cur % 500 == 0;
            for (int i = 0; i < 31; i++) {
                int v = i * 500 - 7500;
                if (!put && cur < v) { val.add(String.valueOf(cur)); lab.add(sec(cur, 2)); put = true; }
                val.add(String.valueOf(v)); lab.add(sec(v, 1));
            }
            if (!put) { val.add(String.valueOf(cur)); lab.add(sec(cur, 2)); }
            j.item("s", "x.utcdelay", "Зсув часу", "Ручна поправка, коли синхронізувати час не вдається. Δt більшості станцій має бути біля нуля").v(String.valueOf(cur))
                    .opts(val.toArray(new String[0]), lab.toArray(new String[0])).f("hl", HELP.get("timeoffset")).end();
        }
        j.item("b", "x.ntpauto", "Час з інтернету автоматично", "Після запуску і кожні 30 хв (SNTP), без прав адміністратора").v(!"0".equals(app.setting("ntp_auto", "1"))).end();
        j.item("b", "x.airclk", "Підправляти годинник за ефіром", "Якщо в більшості станцій два цикли поспіль однаковий зсув Δt від 0,25 с, програма підправляє годинник (затримка звуку пристрою). Синхронізація з інтернетом чи GPS цю поправку не скидає.")
                .v("1".equals(app.setting("clock_air_auto", "1"))).end();
        // ---- Трансивер (1.0: Керування · CI-V/Бод · Трансивер · Затр. PTT · Тривоги · Тест CAT/PTT · Тон)
        j.sec("rig", "Трансивер", "Модель, PTT, тест CAT і PTT");
        if (dv != null) {
            String ptt = app.setting("desk.ptt", "VOX");
            j.item("rg", "w.ptt", "Керування", null).v(ptt).opts(new String[]{"VOX", "CAT", "RTS", "DTR"}, new String[]{"VOX", "CAT", "RTS", "DTR"}).f("hl", HELP.get("controlMode")).end();
            Rigs.Rig rg = Rigs.byName(app.setting("desk.rig", ""));
            String civ = Integer.toHexString(app.rigCiv(rg)).toUpperCase(Locale.ROOT);
            j.item("cb", "w.civ", "CI-V", null).v(civ.length() < 2 ? "0" + civ : civ).f("v2", String.valueOf(app.rigBaud(rg))).f("hl", HELP.get("civ")).end();
            if (Rigs.rtsHandshake(rg) && !"RTS".equals(ptt)) j.item("b", "w.rts", "Тримати RTS", "Для трансиверів, які приймають CAT лише з піднятою лінією RTS (меню «CAT RTS»). Не вмикайте, якщо інтерфейс вмикає передачу лінією RTS: трансивер одразу стане на передачу").v("1".equals(app.setting("desk.rts", "0"))).end();
            List<String> names = new ArrayList<String>(Arrays.asList(""));
            for (Rigs.Rig r : Rigs.all()) if (!r.network() || r.set == ua.ft8ua.core.cat.Cat.RIGCTLD || r.set == ua.ft8ua.core.cat.Cat.OMNIRIG && Commands.hasBridge(dv, r.set)) names.add(r.name); // 29.11: rigctld — на всіх платформах (адреса нижче); OmniRig — лише якщо встановлено (Windows)
            String[] lab = names.toArray(new String[0]);
            lab[0] = "Немає";
            j.item("s", "w.rig", "Трансивер", null).v(app.setting("desk.rig", "")).opts(names.toArray(new String[0]), lab).f("row", "1").f("hl", HELP.get("rig")).end(); Commands.rigctlItem(j, app, rg);
            if (!"VOX".equals(ptt) || !app.setting("desk.rig", "").isEmpty()) {
                List<String> ports = new ArrayList<String>(dv.serialPorts());
                String cp = app.setting("desk.port", "");
                if (!cp.isEmpty() && !ports.contains(cp)) ports.add(0, cp);
                ports.add(0, "");
                String[] pl = ports.toArray(new String[0]);
                pl[0] = "Не вибрано";
                j.item("s", "w.port", "Порт", null).v(cp).opts(ports.toArray(new String[0]), pl).f("row", "1").f("hl", HELP.get("port")).end();
            }
        }
        j.item("n", "x.pttdelay", "Затр. PTT", null).v(app.station.pttDelayMs + " мс").f("hl", HELP.get("pttdelay")).end();
        if (dv != null) {
            j.item("al", "p.swr_alarm", "Тривоги", null).v(!"0".equals(app.setting("swr_alarm", "1"))).f("v2", "0".equals(app.setting("alc_alarm", "1")) ? "0" : "1").f("hl", HELP.get("alarm")).end();
            j.item("rt", "", "Перевірка трансивера", null).end();
        }
        j.item("c", "tune", "Тон для налаштування", "10 с безперервного тону на частоті TX — для налаштування потужності й ALC. Увага: це передача в ефір.").f("bl", "10 с").end();
        // ---- Прийом і передача
        j.sec("rxtx", "Прийом і передача", "Декодування, частота TX");
        j.item("n", "x.txhz", "TX, Гц", null).v(String.valueOf(Math.round(q.txHz))).f("hl", HELP.get("frequency")).end();
        j.item("n", "x.txdelay", "Затр. TX", null).v(app.station.txDelayMs + " мс").f("hl", HELP.get("transDelay")).end();
        j.item("rg", "x.deep", "Декодування", null).v(app.station.deep ? "1" : "0").opts(new String[]{"0", "1"}, new String[]{"Швидке", "Глибоке"}).f("hl", HELP.get("decode")).end();
        j.item("b", "x.autotx", "Автовибір вільної частоти TX", "Програма сама переносить частоту передачі на вільне місце водоспаду").v(!"0".equals(app.setting("auto_txfreq", "1"))).end();
        j.item("s", "x.slot", "Слот передачі", "Слот 1 — парні 15-секундні цикли, слот 2 — непарні. Коли ви кличете станцію, слот вибирається сам.").v(String.valueOf(q.mySeq())).opts(new String[]{"0", "1"}, new String[]{"1", "2"}).end();
        j.item("s", "x.txband", "Смуга передачі трансивера", "Частота передачі не виходить за межі фільтра трансивера. Якщо не знаєте — лишіть типову").v(app.setting("tx_band", "0"))
                .opts(new String[]{"0", "1", "2", "3"}, new String[]{"500–2400 Гц (типово)", "300–2700 Гц (широкий фільтр)", "800–2200 Гц (вузький фільтр)", "Своя"}).end(); TxFreq.items(j, app);
        j.item("s", "p.msg_raw", "Повідомлення в «Ефірі»", "Зрозумілі: «хто викликає кого». Як в ефірі: текст FT8 без змін — спершу кого кличуть, потім хто кличе").v(app.setting("msg_raw", "0")).opts(new String[]{"0", "1"}, new String[]{"Зрозумілі (типово)", "Як в ефірі"}).end();
        j.item("b", "x.txrx", "Частота TX = RX", "Відповідати на частоті кореспондента. Зазвичай вимкнено: краще передавати на вільному місці").v(q.syncFreq).end();
        // ---- Звук (1.0: Вхід | Вихід · Обробка входу · Підсилення · Розрядність/Частота · Корекція частоти)
        j.sec("sound", "Звук", "Рівень виходу, пристрої");
        boolean phone = "phone".equals(app.deviceKind);
        if (dv != null) {
            for (boolean in : new boolean[]{true, false}) {
                List<String> d = new ArrayList<String>(dv.soundDevices(in));
                String cur = app.setting(in ? "desk.in" : "desk.out", "");
                if (!cur.isEmpty() && !d.contains(cur)) d.add(0, cur);
                d.add(0, "");
                String[] l = d.toArray(new String[0]);
                l[0] = "Автоматично (обирає система)";
                j.item("s", in ? "w.in" : "w.out", in ? "Вхід (прийом)" : "Вихід (передача)", null).v(cur).opts(d.toArray(new String[0]), l).f("half", in ? "1" : "2").end();
            }
            if (phone) // 1.0 «Обробка входу» (джерело запису Android)
                j.item("s", "x.in_source", "Обробка входу", null).v(String.valueOf((int) App.num(app.setting("in_source", "-1"), -1)))
                        .opts(ints(-1, 0, 1, 9, 6, 5), new String[]{"Авто (без обробки телефона)", "Стандартна обробка Android (якщо «Авто» не приймає)", "Мікрофон",
                                "Без обробки (UNPROCESSED, рекомендовано для FT8)", "Розпізнавання голосу (без AGC)", "Камера/відео"}).end();
        }
        j.item("s", "p.in_gain_db", "Підсилення входу", "Підсилює сигнал лише для декодера, водоспаду й індикатора. Індикатор червоний (перевантаження) — зменште рівень на трансивері, а не тут.")
                .v(String.valueOf((int) App.num(app.setting("in_gain_db", "0"), 0)))
                .opts(ints(-20, -12, -6, 0, 6, 12, 20), new String[]{"−20 дБ", "−12 дБ", "−6 дБ", "0 дБ (без змін)", "+6 дБ", "+12 дБ", "+20 дБ"}).end();
        if (dv != null) // 29.11 (правило 10): і на ПК
            j.item("ao", "p.out_bits", "Аудіовихід", null).v("32".equals(app.setting("out_bits", "16")) ? "32" : "16")
                    .f("v2", String.valueOf((int) App.num(app.setting("out_rate", "48000"), 48000))).f("hl", HELP.get("audio")).end();
        j.item("s", "p.rate_fix", "Корекція частоти дискретизації", "Зараз: " + rateStatus(app, dv) + ". Виправляє неточну частоту звукової карти телефона чи USB-кабелю, інакше сигнали «пливуть» і гірше декодуються.")
                .v(String.valueOf(AudioIn.fixMode)).opts(new String[]{"0", "2", "1"}, new String[]{"Авто: прийом і передача (рекомендовано)", "Лише прийом", "Вимкнено"}).end();
        // ---- Автопілот
        j.sec("auto", "Автопілот", "Автоматичні QSO, пріоритети, ліміти");
        j.item("b", "x.autopilot", "Автопілот QSO", "Програма сама вибирає станції, що дають CQ, кличе їх і проводить QSO до кінця").v(q.autopilot).end();
        j.item("s", "x.ap_priority", "Пріоритет вибору станцій", "Кого автопілот кличе першим. «Збалансовано» враховує сигнал, нові позивні, DX і тих, хто вас чув").v(String.valueOf(q.priority))
                .opts(ints(0, 1, 2, 3), new String[]{"Збалансовано (типово)", "Спершу DX (інші континенти)", "Спершу ті, хто кличе CQ DX", "Найсильніший сигнал"}).end();
        j.item("b", "x.ap_heard", "Перевага станціям, що нас чули", "Автопілот спершу кличе тих, хто вас чув (PSK Reporter). У pile-up, де вас не чули, не кличе").v(q.apHeard).end();
        j.item("s", "p.ap_max_qso", "Зупинитися після", "Автопілот вимкнеться після стількох QSO").v(app.setting("ap_max_qso", "0"))
                .opts(ints(0, 10, 25, 50, 100), new String[]{"Без ліміту", "10 QSO", "25 QSO", "50 QSO", "100 QSO"}).end();
        j.item("s", "p.ap_hours", "Час роботи", "Автопілот вимкнеться через цей час").v(app.setting("ap_hours", "0"))
                .opts(ints(0, 1, 2, 4, 8), new String[]{"Без обмеження", "1 година", "2 години", "4 години", "8 годин"}).end();
        j.item("s", "p.ap_cq_limit", "Зупинитися, якщо ніхто не відповідає", "Якщо на ваші CQ ніхто не відповідає, автопілот зупиниться").v(app.setting("ap_cq_limit", "0"))
                .opts(ints(0, 5, 10, 20), new String[]{"Не зупинятися (типово)", "Після 5 CQ поспіль", "Після 10 CQ поспіль", "Після 20 CQ поспіль"}).end();
        {
            List<String> v = new ArrayList<String>(), l = new ArrayList<String>();
            boolean known = false;
            for (int i = 0; i < NR_VALS.length; i++) { v.add(String.valueOf(NR_VALS[i])); l.add(NR_LABELS[i]); if (NR_VALS[i] == q.noReplyLimit) known = true; }
            if (!known) { v.add(String.valueOf(q.noReplyLimit)); l.add("Після " + q.noReplyLimit + " викликів"); }
            j.item("s", "x.noreply", "Якщо станція не відповідає — до іншої станції або на CQ",
                    "Скільки разів кликати станцію, що мовчить. Далі без автопілота — CQ; з автопілотом — інша станція з CQ, а якщо її немає — CQ. Не менше 5.")
                    .v(String.valueOf(q.noReplyLimit)).opts(v.toArray(new String[0]), l.toArray(new String[0])).end(); afterQso(j, q); // поруч — «Після QSO»
        }
        if (app.pf instanceof App.Battery && ((App.Battery) app.pf).batteryLevel() >= 0) // 29.11: телефон і ноутбук; стаціонарний ПК без батареї — без пункту
            j.item("s", "p.ap_battery", "Зупинитися при заряді нижче", "Автопілот зупиниться, щоб не розрядити батарею телефона чи ноутбука. Під час заряджання не діє").v(app.setting("ap_battery", "0"))
                    .opts(ints(0, 20, 30, 50), new String[]{"Не стежити", "20%", "30%", "50%"}).end();
        j.sec("filter", "Фільтр країн", "Заблоковані країни, приховані країни і префікси");
        // 1.0: напис угорі розділу замість перемикача — свинособачий фільтр вбудований і не вимикається
        j.item("ban", "", "🚫 Станції росії та білорусі заблоковані", "R, UA–UI, EU–EW: не показуються, не викликаються, відповіді не надсилаються").end();
        int hidden = app.block().hiddenDxcc.size();
        j.item("cf", "x.hidden", "Приховані країни", "Станції цих країн не показуються в ефірі, і автопілот їх не кличе").v(hidden == 0 ? "Не вибрано — натисніть, щоб вибрати країни" : "Приховано країн: " + hidden + " — натисніть, щоб змінити").f("bl", "Вибрати").end();
        {   // 1.0 CountryFilter.prefixSummary: перші 8 через кому, далі « … (N)»
            List<String> pl = new ArrayList<String>();
            for (String x : app.setting("filter.prefixes", "").toUpperCase(Locale.ROOT).split("[\\s,;]+")) if (!x.isEmpty()) pl.add(x);
            StringBuilder ps = new StringBuilder();
            for (int i = 0; i < pl.size() && i < 8; i++) ps.append(i > 0 ? ", " : "").append(pl.get(i));
            if (pl.size() > 8) ps.append(" … (").append(pl.size()).append(')');
            j.item("pf", "x.prefixes", "Приховані префікси", "Те саме для окремих префіксів — через пробіл, наприклад UN7 4L")
                    .v(pl.isEmpty() ? "Не задано — натисніть, щоб додати" : ps.toString()).f("raw", String.join(", ", pl)).end();
        }
        {   // черга 24: полювання — автопілот кличе й відповідає лише цим країнам / префіксам (приховані мають пріоритет)
            Block b = app.block();
            j.item("b", "x.hunt", "Полювання: лише ці країни / префікси", "Автопілот кличе й відповідає лише станціям зі списку нижче. В «Ефірі» видно всіх, ручні виклики не обмежено. Порожній список — полювання вимкнено").v(b.huntOn).end();
            int hn = b.huntDxcc.size();
            j.item("cf", "x.hunt_dxcc", "Полювання: країни", "Країни, яким автопілот кличе й відповідає").v(hn == 0 ? "Не вибрано — натисніть, щоб вибрати країни" : "Вибрано країн: " + hn + " — натисніть, щоб змінити").f("bl", "Вибрати").end();
            List<String> hl = new ArrayList<String>(b.huntPrefixes);
            StringBuilder hs = new StringBuilder();
            for (int i = 0; i < hl.size() && i < 8; i++) hs.append(i > 0 ? ", " : "").append(hl.get(i));
            if (hl.size() > 8) hs.append(" … (").append(hl.size()).append(')');
            j.item("pf", "x.hunt_prefixes", "Полювання: префікси", "Через пробіл, наприклад VK ZL JA")
                    .v(hl.isEmpty() ? "Не задано — натисніть, щоб додати" : hs.toString()).f("raw", String.join(", ", hl)).end();
        }
        {
            StringBuilder hc = new StringBuilder();
            for (String c : CONTS) if (app.hiddenCont().contains(c)) hc.append(hc.length() > 0 ? " " : "").append(c);
            j.item("ct", "x.cont", "Приховані континенти", "Станції цих континентів не показуються в «Ефірі», автопілот їх не кличе. Якщо вони кличуть вас — це видно у «Виклику»")
                    .v(hc.toString()).opts(CONTS, CONT_NAMES).end();
        }
        notifySec(app, j);
        // ---- Журнал
        j.sec("log", "Журнал", "PSK Reporter, ADI, SWL, підсумок");
        j.item("s", "", "Експорт журналу (ADI)", "Увесь журнал одним файлом ADI у «Завантаження/FT8UA» — для QRZ, LoTW, eQSL, Clublog").f("bl", "Зберегти й поділитися").f("href", "api/log.adi").end();
        j.item("b", "p.psk_spot", "Надсилати на PSK Reporter", "Станції, які ви чуєте, з'являються на карті pskreporter.info. Рекомендовано").v(!"0".equals(app.setting("psk_spot", "1"))).end();
        j.item("b", "p.adi_backup", "Автокопія журналу (ADI)", "Після кожного QSO весь журнал зберігається у «Завантаження/FT8UA/<позивний>/ft8ua_log.adi» (на ПК — у теці «Завантаження» користувача). Файл лишається й після видалення програми").v(!"0".equals(app.setting("adi_backup", "1"))).end();
        j.item("c", "logsum", "Загальний підсумок журналу", "Картинка з підсумком: QSO, країни, діапазони, найдальше QSO").f("bl", "Створити").end();
        j.item("c", "dxcc", "Прогрес DXCC", "Скільки країн зроблено й підтверджено — усього й по діапазонах; список країн без підтвердження").f("bl", "Відкрити").end();
        j.item("imp", "", "Імпорт журналу (ADI)", "Файл ADI з QRZ, LoTW, JTDX, WSJT-X, Log32 тощо. Після імпорту в «Ефірі» видно, з ким ви вже працювали").f("bl", "Вибрати файл").end();
        j.item("c", "impundo", "Скасувати останній імпорт", "Прибирає QSO, додані останнім імпортом ADI. Логбук QRZ.com не змінюється").f("bl", "Скасувати").end();
        j.item("c", "logclear", "Очистити журнал програми", "Видаляє всі QSO лише в телефоні. Спершу весь журнал зберігається у «Завантаження/FT8UA/ft8ua_log_до_очищення_….adi». Логбук QRZ.com не змінюється").f("bl", "Очистити").end();
        // ---- QSL-картка (1.0 WebOpts «qsl»)
        Qsl qs = app.qsl;
        j.sec("qsl", "QSL-картка", "Шаблон, ім'я, стиль, лист");
        j.item("qd", "", "Оформлення картки", "45 готових фонів або власне зображення, 10 стилів написів, попередній перегляд. Таблиця з даними QSO додається внизу сама.")
                .v("Фон, стиль, побажання, таблиця").end();
        j.item("t", "p.tx_pwr", "Типова потужність, Вт", "Потужність передавача — пишеться в журнал (ADI) і на QSL-картку").v(app.setting("tx_pwr", "")).end();
        j.item("t", "p.my_rig", "Трансивер (назва і модель)", null).v(app.setting("my_rig", "")).end();
        j.item("t", "p.my_antenna", "Антена", "Пишеться в журнал (ADI) і на QSL-картку").v(app.setting("my_antenna", "")).end();
        j.item("qp", "", "Попередній перегляд", null).v("Картка з умовними даними").end();
        j.item("b", "p.qsl_text", "Домальовувати текст", "Ім'я, QTH, зони, e-mail і сайт поверх вашого зображення").v(qs.b("qsl_text", true)).end();
        j.item("b", "p.qsl_call", "Позивний на картці", "Великими літерами над іменем").v(qs.b("qsl_call", true)).end();
        j.item("t", "p.qsl_name", "Ім'я", null).v(app.setting("qsl_name", "")).end();
        j.item("t", "p.qsl_surname", "Прізвище", null).v(app.setting("qsl_surname", "")).end();
        j.item("t", "p.qsl_nick", "Позивний (не радіо), необов'язково", null).v(app.setting("qsl_nick", "")).end();
        j.item("t", "p.qsl_email", "Електронна пошта, необов'язково", null).v(app.setting("qsl_email", "")).end();
        j.item("t", "p.qsl_site", "Сайт, необов'язково", null).v(app.setting("qsl_site", "")).end();
        j.item("t", "p.qsl_title", "Підпис під іменем, необов'язково (знак | — новий рядок)", "Латиницею, як на QSL. Українські літери програма транслітерує сама").v(app.setting("qsl_title", "")).end();
        String mt = app.setting("qsl_mail_tpl", "");
        j.item("mt", "p.qsl_mail_tpl", "Шаблон листа з QSL-карткою", "Текст листа до картки. Слова в {дужках} замінюються даними QSO").v("Змінити").f("raw", mt.trim().isEmpty() ? Qsl.MAIL_TPL : mt).f("def", Qsl.MAIL_TPL).end();
        // ---- QRZ.com (1.0 WebOpts «qrz»)
        Qrz qr = app.qrz;
        j.sec("qrz", "QRZ.com", "Логбук QRZ, загальний підсумок");
        j.item("qrz", "", "Підключення QRZ.com", qr.anyEntered()
                ? "З підпискою QRZ XML у QSL-картці з'являється кнопка «E-mail» (якщо в профілі кореспондента на QRZ вказано пошту), з ключем API логбука — надсилання QSO в QRZ Logbook."
                : "Необов'язково. З підпискою QRZ: e-mail для QSL-карток і надсилання QSO в логбук QRZ.").v(qr.summary()).end();
        if (qr.bookOk()) j.item("b", "x.qrzup", "Надсилати QSO в QRZ Logbook", "Кожне QSO за ~20 с з'являється в логбуці QRZ.com, пропущені програма дошле сама. Підтвердження з QRZ повертаються в журнал").v(qr.uploadOn()).end();
        if (qr.key().length() > 0) j.item("c", "qrzkey", "Ключ API логбука", null).f("bl", "Перевірити").end();
        if (qr.bookOk()) {
            j.item("c", "qrzsync", "Вивантажити журнал у QRZ Logbook", null).f("bl", "Вивантажити").end();
            j.item("c", "qrzdl", "Завантажити журнал з QRZ Logbook", null).f("bl", "Завантажити").end();
            j.item("c", "qrzsum", "Підсумок станції за даними QRZ", null).f("bl", "Створити").end();
        }
        // ---- Віддалений доступ
        Remote rm = app.remote;
        j.sec("remote", "Віддалений доступ", "Локальна мережа, ft8ua.uaro.org.ua");
        String lan = rm.lanUrl();
        // 10.11 (автор): без перемикача — лише адреса, яку можна скопіювати (як 1.0 «Веб-версія»)
        j.item("lnk", "", "Веб-версія (комп'ютер у тій самій мережі Wi‑Fi)", "Відкрийте цю адресу в браузері на ПК чи планшеті. Торкніться, щоб скопіювати")
                .v(lan.isEmpty() ? "Адреса з'явиться після підключення до Wi‑Fi" : lan).f("url", lan).end();
        j.item("b", "x.remoteon", "Доступ через інтернет", rm.siteHost() + " · " + rm.status()).v(rm.gate.enabled()).end(); String direct = rm.directUrl(); if (!direct.isEmpty()) j.item("lnk", "", "Пряма адреса цього пристрою", "Торкніться, щоб скопіювати").v(direct).f("url", direct).end();
        j.item("pin", "", "Пароль для входу з інтернету", "Від 8 символів — не такий, як на інших сайтах. Програма зберігає лише відбиток пароля; сервер UARO пароль не бачить. Новий пароль скасовує всі входи")
                .v(rm.pinSet() ? "Задано" : "Не задано").end();
        { // S5: хто зараз зайшов через сайт
            List<String[]> ss = rm.gate.active();
            StringBuilder sb = new StringBuilder();
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd.MM HH:mm", Locale.ROOT);
            for (String[] x : ss) { if (sb.length() > 0) sb.append("; "); sb.append(x[1].isEmpty() ? "браузер" : x[1]).append(", ").append(x[0]).append(" — востаннє ").append(f.format(new Date(Long.parseLong(x[2])))); }
            j.item("c", "remotelogout", "Активні входи через сайт: " + ss.size(), ss.isEmpty() ? "Зараз входів немає. Про кожен новий вхід програма повідомить" : sb.toString()).f("bl", "Вийти всюди").end();
        }
        j.item("b", "x.remotetx", "Дозволити передачу з інтернету", "Без цього з мережі видно ефір і журнал, але передачу, CQ, виклики й автопілот увімкнути не можна").v(rm.gate.txAllowed()).end();
        // ---- Оформлення
        j.sec("look", "Оформлення", "Тема, мова");
        j.item("w", "", "Тема", null).end();
        j.item("s", "p.lang", "Мова інтерфейсу", null).v("1".equals(app.setting("lang", "0")) ? "1" : "0").opts(new String[]{"0", "1"}, new String[]{"Українська", "English"}).end();
        // ---- Оновлення (п. 20): перевірка з сайту UARO; завантаження й встановлення — лише на самому пристрої
        {
            Updater u = app.updater;
            Updater.Info x = u.info;
            boolean desk = "desk".equals(u.plat());
            j.sec("upd", "Оновлення", "Нова версія з сайту UARO");
            j.item("c", "updcheck", "Оновлення програми", u.status()).f("bl", "Перевірити").end();
            if (u.plat() != null && x != null && Updater.newer(x, Version.CODE)) {
                String n = x.notes.replaceAll("(?m)^#+ *", "").trim();
                if (n.length() > 400) n = n.substring(0, 400) + "…";
                if ("ready".equals(u.state)) j.item("c", "updinstall", "Версія " + x.version + " готова", desk ? "Програма перезапуститься з новою версією" : "Відкриється встановлення Android — підтвердіть там").f("bl", desk ? "Перезапустити" : "Встановити").end();
                else if (!"dl".equals(u.state)) j.item("c", "upddl", "Нова версія " + x.version + (x.date.isEmpty() ? "" : " від " + x.date), n).f("bl", "Завантажити").end();
            }
            j.item("b", "p.upd_auto", "Перевіряти автоматично", "Раз на 12 годин; лише повідомлення — завантаження й встановлення тільки вашим натисканням").v(!"0".equals(app.setting("upd_auto", "1"))).end();
        }
        // ---- Звіт
        if (TestLog.test()) { j.sec("help", "Альфа-версія", "Журнал роботи — автору"); j.item("b", "x.autolog", "Надсилати журнал автору", // 18.11 (автор): замість «Завантажити звіт»
                "Альфа-версія: журнал роботи (позивний, розшифровки, QSO, помилки) раз на 6 год і після падіння йде на сервер UARO. Без паролів, ключів і e-mail").v(TestLog.on(app)).end(); }
        j.item("c", "vertap", "Версія", null).f("bl", App.VERSION).end();
        contestSec(app, j); // ---- Змагання — прихований розділ (автор 13.11)
        // ---- Розробник (як вікно 1.0: відкривається 7 торканнями по версії)
        if (app.dev.unlocked()) {
            j.sec("dev", "Розробник", "Тестовий ефір, записи, віртуальна станція");
            j.item("b", "x.dev", "Тестовий ефір", "Прийом із записів ефіру, відповідає віртуальна станція. Передача, PSK Reporter, QRZ і e-mail вимкнені. Тестові QSO позначаються «ТЕСТ» і видаляються при виході. Після перезапуску режим вимикається.").v(app.dev.active()).end();
            j.item("s", "x.devrec", "Записи ефіру", "«Мої записи WAV» — справжній ефір, записаний вами перемикачем «Запис циклів у WAV» нижче (окремо для FT8 і FT4). Якщо записів поточного режиму немає — грають вбудовані станції.")
                    .v(String.valueOf(app.dev.recSetting())).opts(ints(0, 1, 2, 3), new String[]{"За діапазоном", "40 м (07.11)", "15 м (06.11)", "Мої записи WAV"}).end();
            j.item("s", "x.devreply", "Віртуальна станція відповідає", null).v(String.valueOf(app.dev.replyMode())).opts(ints(0, 1, 2), new String[]{"Завжди", "Іноді", "Ніколи"}).end();
            j.item("b", "x.wavrec", "Запис циклів у WAV", "Лише живий ефір. Технічні файли в теці програми (до 300 МБ). Вимикається через 10 хв."
                    + (app.wavRec.count() > 0 ? " Записано: " + app.wavRec.count() : "")).v(app.wavRec.on()).end();
            if (app.wavRec.count() > 0) j.item("c", "wavclear", "Видалити записи WAV", "Звільнити місце: усі записані цикли буде видалено.").f("bl", "Видалити").end();
            if (!app.contest.unlocked()) j.item("c", "contestshow", "Показати розділ «Змагання»", "Режим змагань (FT Roundup / чемпіонат України): обмін RST + номер, своя частота, звіт Cabrillo").f("bl", "Показати").end();
            if (!TestAir.TESTING) j.item("c", "devhide", "Сховати розділ «Розробник»", null).f("bl", "Сховати").end();
        }
        return j.done();
    }

    static String sec(long ms, int dec) {
        return (ms > 0 ? "+" : "") + String.format(Locale.ROOT, "%." + dec + "f", ms / 1000f).replace('.', ',') + " с";
    }

    // ------------------------------------------------------------------ K7: таблиця простих опцій
    /** Дія після збереження: повна відповідь ({@link App#ok}) або null — «збережено» без повідомлення. */
    interface Hook { String run(App app, int n, boolean on); }
    static final Hook OWN_BAND = new Hook() { public String run(App app, int n, boolean on) { // 29.11: своя смуга TX — що діє насправді
        int[] b = TxFreq.own(app);
        boolean ok = App.num(app.setting("tx_hi", "2400"), 2400) - App.num(app.setting("tx_lo", "500"), 500) >= 100;
        return App.ok(true, (ok ? "Смуга TX " : "Межі ближче 100 Гц — діє ") + b[0] + "–" + b[1] + " Гц"); } };

    /**
     * Одна опція: ключ запиту, ключ збереження, вид, межі, типове, назва. Перевірка значення — лише тут ({@link #norm}).
     * Вид: 'b' — так/ні; 'i' — ціле в межах (поза межами — помилка); 'c' — ціле, обрізається до меж; 'e' — одне з переліку.
     */
    static final class Opt {
        final String k, store, name, err; final char kind; final int min, max; final Integer def; final String[] vals;
        final boolean digits; Hook hook;
        Opt(String k, String store, char kind, int min, int max, Integer def, String[] vals, boolean digits, String err, String name) {
            this.k = k; this.store = store; this.kind = kind; this.min = min; this.max = max; this.def = def; this.vals = vals; this.digits = digits; this.err = err; this.name = name;
        }
        Opt hook(Hook h) { hook = h; return this; }
        /** Значення для збереження або null — некоректне. Типове (def) — коли число не розібрано. */
        String norm(String v) {
            v = v == null ? "" : v.trim();
            if (kind == 'b') return v.equals("1") || v.equals("true") ? "1" : v.isEmpty() || v.equals("0") || v.equals("false") ? "0" : null;
            if (kind == 'e' && def == null) return Arrays.asList(vals).contains(v) ? v : null;
            double d = App.num(digits ? v.replaceAll("[^0-9]", "") : v, Double.NaN);
            if (Double.isNaN(d) || Double.isInfinite(d)) { if (def == null) return null; d = def; }
            int n = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, d));
            if (kind == 'c') n = Math.max(min, Math.min(max, n));
            else if (kind == 'e') { if (!Arrays.asList(vals).contains(String.valueOf(n))) return null; }
            else if (n < min || n > max) return null;
            return String.valueOf(n);
        }
    }

    static Opt b(String k, String store, String name) { return new Opt(k, store, 'b', 0, 1, null, null, false, null, name); }
    static Opt i(String k, String store, int min, int max, Integer def, boolean digits, String err, String name) { return new Opt(k, store, 'i', min, max, def, null, digits, err, name); }
    static Opt c(String k, String store, int min, int max, int def, String name) { return new Opt(k, store, 'c', min, max, def, null, false, null, name); }
    static Opt e(String k, String store, Integer def, String[] vals, String name) { return new Opt(k, store, 'e', 0, 0, def, vals, false, null, name); }

    static String reopenSound(App app, boolean status) {
        App.Devices d = app.pf instanceof App.Devices ? (App.Devices) app.pf : null;
        String r = d == null ? "" : d.reopenSound();
        boolean ok = r == null || r.isEmpty();
        return App.ok(ok, ok ? (status && d != null ? "Звук: " + d.soundStatus() : "Збережено") : r);
    }

    /** Усі прості опції (решта — з власною логікою — у {@link #set}). */
    static final Map<String, Opt> OPTS = new LinkedHashMap<String, Opt>();
    static void add(Opt o) { OPTS.put(o.k, o); }
    static {
        add(b("x.gpsauto", "gps_time_auto", "Час з GPS автоматично").hook(new Hook() { public String run(App app, int n, boolean on) { if (on) app.gpsNext = 0; return null; } }));
        add(b("x.autotx", "auto_txfreq", "Частота TX автоматично"));
        add(b("x.crashauto", "crash_auto", "Звіт про падіння автоматично"));
        add(b("x.autolog", "autolog", "Журнал тестера автоматично"));
        add(b("x.ntpauto", "ntp_auto", "Час з інтернету автоматично").hook(new Hook() { public String run(App app, int n, boolean on) { if (on) app.ntpNext = 0; return null; } }));
        add(b("x.airclk", "clock_air_auto", "Поправка годинника за ефіром"));
        add(c("x.txband", "tx_band", 0, 3, 0, "Де шукати частоту TX"));
        add(i("x.txlo", "tx_lo", 100, 2900, 500, true, "100–2900 Гц", "TX від, Гц").hook(OWN_BAND));
        add(i("x.txhi", "tx_hi", 200, 3000, 2400, true, "200–3000 Гц", "TX до, Гц").hook(OWN_BAND));
        add(c("x.rxwide", "rx_wide", 0, 1, 0, "Прийом від").hook(new Hook() { public String run(App app, int n, boolean on) { app.station.rxLo = n == 1 ? 100 : 200; return null; } }));
        add(i("x.txdelay", "txdelay", 0, 2500, 500, true, "0–2500 мс", "Затримка TX").hook(new Hook() { public String run(App app, int n, boolean on) {
            app.station.txDelayMs = n; return App.ok(true, n > 1000 ? "Збережено. Рекомендовано не більше 1000 мс" : n + " мс"); } }));
        add(i("x.pttdelay", "pttdelay", 0, 2000, 100, true, "0–2000 мс", "Затримка PTT").hook(new Hook() { public String run(App app, int n, boolean on) {
            app.station.pttDelayMs = n; return App.ok(true, n + " мс"); } }));
        add(i("x.txhz", "txhz", 100, 3000, null, false, "частота поза межами", "Частота TX, Гц").hook(new Hook() { public String run(App app, int n, boolean on) {
            app.qso.txHz = n; return App.ok(true, "TX " + n + " Гц"); } }));
        add(b("x.deep", "deep", "Глибокий декодер").hook(new Hook() { public String run(App app, int n, boolean on) { app.station.deep = on; return null; } }));
        add(b("x.txrx", "synfreq", "TX = RX").hook(new Hook() { public String run(App app, int n, boolean on) { app.qso.syncFreq = on; return null; } }));
        add(c("x.vol", "volume", 0, 100, 100, "Гучність").hook(new Hook() { public String run(App app, int n, boolean on) { app.volume = n; app.applyVolume(); return App.ok(true, n + "%"); } }));
        add(b("x.autopilot", "autopilot", "Автопілот").hook(new Hook() { public String run(App app, int n, boolean on) { // 14.11: передачу вмикає лише кнопка АВТО/TX (з перевірками), вимкнення — зупиняє
            app.qso.autopilot = on;
            if (!on) { app.qso.setActivated(false); app.station.stopTx(); return null; }
            return app.qso.activated() ? null : App.ok(true, "Автопілот увімкнено — передача почнеться після натискання АВТО або TX"); } }));
        add(i("x.ap_priority", "ap.priority", 0, 3, 0, false, null, "Пріоритет автопілота").hook(new Hook() { public String run(App app, int n, boolean on) { app.qso.priority = n; return null; } }));
        add(b("x.ap_heard", "ap.heard", "Перевага тим, хто нас чув").hook(new Hook() { public String run(App app, int n, boolean on) { app.qso.apHeard = on; return null; } }));
        add(b("x.hunt", "hunt.on", "Полювання: лише ці країни / префікси").hook(new Hook() { public String run(App app, int n, boolean on) {
            app.loadFilter(app.block());
            return App.ok(true, on && !app.block().hunting() ? "Список порожній — полювання не діє, доки не виберете країни або префікси" : ""); } }));
        add(e("x.in_source", "in_source", -1, new String[]{"-1", "0", "1", "9", "6", "5"}, "Джерело звуку").hook(new Hook() { public String run(App app, int n, boolean on) { return reopenSound(app, true); } }));
        add(i("x.devrec", "dev.rec", 0, 3, null, false, null, "Тестовий ефір: запис").hook(new Hook() { public String run(App app, int n, boolean on) { return App.ok(true, "Збережено"); } }));
        add(i("x.devreply", "dev.reply", 0, 2, null, false, null, "Тестовий ефір: відповіді").hook(new Hook() { public String run(App app, int n, boolean on) { return App.ok(true, "Збережено"); } }));
        add(e("p.rate_fix", "rate_fix", 0, new String[]{"0", "1", "2"}, "Поправка частоти дискретизації").hook(new Hook() { public String run(App app, int n, boolean on) { AudioIn.fixMode = n; return null; } }));
        add(e("p.out_bits", "out_bits", null, new String[]{"16", "32"}, "Розрядність виходу").hook(new Hook() { public String run(App app, int n, boolean on) { return reopenSound(app, false); } }));
        add(e("p.out_rate", "out_rate", null, new String[]{"12000", "24000", "48000"}, "Частота дискретизації виходу").hook(new Hook() { public String run(App app, int n, boolean on) { return reopenSound(app, false); } }));
    }

    /** Зміна опції з таблиці: перевірка → збереження → дія. null — ключа в таблиці нема. */
    static String setTable(App app, String k, String v) {
        Opt o = OPTS.get(k);
        if (o == null) return null;
        String x = o.norm(v);
        if (x == null) return App.ok(false, o.err != null ? o.err : "Невірне значення");
        app.set(o.store, x);
        boolean on = "1".equals(x);
        int n = o.kind == 'b' ? (on ? 1 : 0) : Integer.parseInt(x);
        String r = o.hook == null ? null : o.hook.run(app, n, on);
        return r != null ? r : App.ok(true, "");
    }

    /** К2: прості налаштування «p.ключ», які можна змінити командою set (екран, мережа, сайт). Решта — лише своїми командами або на пристрої. */
    static final Set<String> PSET = new HashSet<String>(Arrays.asList("msg_raw", "swr_alarm", "alc_alarm", "in_gain_db", "ap_max_qso", "ap_hours", "ap_cq_limit", "ap_battery",
            "phone_alerts", "vibrate", "snd_set", "web_beep", "keep_screen", "psk_spot", "adi_backup", "tx_pwr", "my_rig", "my_antenna", "qsl_text", "qsl_call",
            "qsl_name", "qsl_surname", "qsl_nick", "qsl_email", "qsl_site", "qsl_title", "qsl_mail_tpl", "qsl_sign", "qsl_text_style", "qsl_table_style",
            "qsl_table_tall", "lang", "theme", "upd_auto", "idle_off"));

    /** Зміна опції; null — ключ не цей. */
    static String set(App app, String k, String v) {
        QsoEngine q = app.qso;
        if (k.startsWith("x.contest")) return app.contest.set(k, v); // змагання — у Contest
        if (k.equals("x.rigctld")) return Commands.setRigctl(app, v); // 29.11: адреса rigctld
        if (k.equals("x.gpsport")) { app.set("gps_port", v == null ? "" : v.trim()); return App.ok(true, v == null || v.trim().isEmpty() ? "GPS-приймач не вибрано" : "GPS-приймач: " + v.split(" — ")[0] + " — натисніть «Час по GPS»"); }
        String tbl = setTable(app, k, v);
        if (tbl != null) return tbl;
        if (k.startsWith("p.")) { // прості налаштування 1.0 (WebOpts «p.ключ»); QRZ — лише через /api/qrz
            String key = k.substring(2);
            if (!PSET.contains(key) || v == null || v.length() > 4000) return null; // К2: лише білий список (без remote*, owner_call, inst_id, txdelay…); QRZ — окремо
            app.set(key, "true".equals(v) ? "1" : "false".equals(v) ? "0" : v);
            return App.ok(true, "");
        }
        App.Devices dv = app.pf instanceof App.Devices ? (App.Devices) app.pf : null;
        v = v == null ? "" : v;
        boolean on = v.equals("1") || v.equals("true");
        if (k.equals("x.call") || k.equals("callsign")) {
            String c = v.trim().toUpperCase(Locale.ROOT);
            if (!c.isEmpty() && !c.matches("[A-Z0-9/]{3,13}")) return App.ok(false, "Позивний: лише A–Z, 0–9 і «/», 3–13 знаків"); // огляд 19.11 Д5: пробіл ламав Cabrillo
            app.setMyCall(c); // Ж1: зупиняє передачу й АВТО, пояснює чому
            if (app.setting("owner_call", "").length() < 3 && c.matches("[A-Z0-9/]*[0-9][A-Z0-9/]*") && c.length() >= 4) app.session.owner(); // перший позивний — власник сесії (1.0)
            return App.ok(true, c);
        }
        if (k.equals("x.grid") || k.equals("grid")) {
            String g = v.trim().toUpperCase(Locale.ROOT);
            if (!Locator.isGrid(g)) return App.ok(false, "Локатор: 4 або 6 знаків, напр. KO50 чи KO50AA");
            if (app.dev.active() && app.dev.realGrid != null) app.dev.realGrid = g; else q.myGrid = g; // тестовий ефір: справжній — після виходу
            app.set("my.grid", g);
            return App.ok(true, g);
        }
        if (k.equals("x.cqmod")) {
            String m = v.trim().toUpperCase(Locale.ROOT);
            if (!(m.isEmpty() || m.matches("[A-Z]{1,4}|[0-9]{3}"))) return App.ok(false, "Потрібно 1–4 латинські літери або 3 цифри");
            q.modifier = m; app.set("cqmod", m);
            return App.ok(true, m.isEmpty() ? "CQ" : "CQ " + m);
        }
        if (k.equals("x.remoteon")) {
            if (on && !app.remote.pinSet()) return App.ok(false, "Спершу задайте пароль для входу з інтернету");
            app.remote.gate.setEnabled(on);
            app.remote.apply();
            return App.ok(true, on ? "Віддалений доступ увімкнено" : "Віддалений доступ вимкнено, входи з мережі скасовано");
        }
        if (k.equals("x.wavrec")) { app.wavRec.set(on); return App.ok(true, on ? "Запис циклів у WAV увімкнено на 10 хв" : "Запис WAV вимкнено"); }
        if (k.equals("x.lan")) return App.ok(true, ""); // локальний доступ завжди увімкнено, як 1.0
        if (k.equals("x.remotetx")) { app.remote.gate.setTxAllowed(on); return App.ok(true, ""); }
        if (k.equals("x.qrzup")) { String e = app.qrz.setUploadByUser(on); return e.isEmpty() ? App.ok(true, "") : App.ok(false, e.substring(1)); }
        if (k.equals("x.cont")) {
            StringBuilder s = new StringBuilder();
            for (String c : v.toUpperCase(Locale.ROOT).split("[ ,]+")) if (Arrays.asList(CONTS).contains(c) && s.indexOf(c) < 0) s.append(s.length() > 0 ? " " : "").append(c);
            app.set("filter.cont", s.toString());
            return App.ok(true, s.length() == 0 ? "Показуються всі континенти" : "Приховано: " + s);
        }
        if (k.equals("x.utcdelay")) {
            long d = (long) App.num(v, 0);
            if (Math.abs(d) > 30000) return App.ok(false, "Забагато");
            app.clockAir = 0; app.clockSetBase(d);
            return App.ok(true, sec(d, 2));
        }
        if (k.equals("x.slot")) { if (q.mySeq() != (int) App.num(v, 0)) q.toggleSlot(); return App.ok(true, ""); }
        if (k.equals("x.after_qso")) { q.stopAfterQso = "stop".equals(v); app.set("after_qso", q.stopAfterQso ? "stop" : "cq"); return App.ok(true, ""); }
        if (k.equals("x.noreply")) {
            int n = (int) App.num(v, 5);
            if (n != 0 && n < 5) n = 5;
            q.noReplyLimit = n; app.set("noreply", String.valueOf(n));
            return App.ok(true, "");
        }
        if (k.equals("x.prefixes") || k.equals("x.hunt_prefixes")) { // 1.0 parsePrefixes: лише літери, цифри й «/», до 8 знаків, без повторів
            List<String> l = new ArrayList<String>();
            for (String p : v.toUpperCase(Locale.ROOT).split("[\\s,;]+")) { p = p.replaceAll("[^A-Z0-9/]", ""); if (p.length() > 0 && p.length() <= 8 && !l.contains(p)) l.add(p); }
            app.set(k.equals("x.prefixes") ? "filter.prefixes" : "hunt.prefixes", String.join(" ", l)); app.loadFilter(app.block()); return App.ok(true, "");
        }
        if (k.equals("x.hidden")) { app.set("filter.dxcc", v.trim()); app.loadFilter(app.block()); return App.ok(true, ""); }
        if (k.equals("x.hunt_dxcc")) { app.set("hunt.dxcc", v.trim()); app.loadFilter(app.block()); return App.ok(true, ""); }
        if (k.equals("x.dev")) {
            if (on) { String e = app.dev.start(); return App.ok(e.isEmpty(), e.isEmpty() ? "Тестовий ефір увімкнено" : e); }
            app.dev.stop();
            return App.ok(true, "Тестовий ефір вимкнено");
        }
        if (dv != null && (k.equals("w.civ") || k.equals("w.baud"))) {
            String t = v.trim().toUpperCase(Locale.ROOT);
            if (k.equals("w.civ")) { if (!t.isEmpty() && !t.matches("[0-9A-F]{1,2}")) return App.ok(false, "CI-V: 1–2 шістнадцяткові знаки, напр. A4"); }
            else if (!t.isEmpty() && !(t.matches("[0-9]{3,6}") && Rigs.baudOk(Integer.parseInt(t)))) return App.ok(false, "Бод: лише стандартні — 4800, 9600, 19200, 38400, 57600, 115200…");
            app.set("desk." + k.substring(2), t);
            String r = dv.reopenRig();
            return App.ok(r == null || r.isEmpty(), r == null || r.isEmpty() ? "Трансивер: " + dv.rigStatus() : r);
        }
        if (dv != null && (k.equals("w.rig") || k.equals("w.port") || k.equals("w.ptt") || k.equals("w.rts"))) {
            if (k.equals("w.rig")) { app.set("desk.civ", ""); app.set("desk.baud", ""); } // 1.0: адреса й швидкість — типові для нової моделі
            app.set("desk." + k.substring(2), v); String pre = k.equals("w.rig") ? Commands.rigPreset(app, dv, v) : k.equals("w.port") ? Commands.portPreset(app, v) : ""; // А2: пресет моделі
            String r = dv.reopenRig();
            return App.ok(r == null || r.isEmpty(), r == null || r.isEmpty() ? "Трансивер: " + dv.rigStatus() + pre : r);
        }
        if (dv != null && (k.equals("w.in") || k.equals("w.out"))) {
            app.set("desk." + k.substring(2), v);
            String r = dv.reopenSound();
            return App.ok(r == null || r.isEmpty(), r == null || r.isEmpty() ? "Звук: " + dv.soundStatus() : r);
        }
        return null;
    }
}
