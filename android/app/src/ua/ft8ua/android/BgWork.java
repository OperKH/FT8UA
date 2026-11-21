package ua.ft8ua.android;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;

/**
 * Робота у фоні: Android «не оптимізувати батарею» (системне вікно) + екрани виробників, які глушать фон додатково
 * (Xiaomi/Redmi/POCO — «Без обмежень» і автозапуск, Samsung — «Не призупиняти», Huawei/Honor, OPPO/realme/OnePlus, vivo).
 * Програма сама нічого не змінює — лише відкриває потрібне вікно, людина підтверджує.
 */
final class BgWork {
    private BgWork() { }

    static boolean ignoring(Context c) {
        try { PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE); return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName()); }
        catch (Throwable e) { return true; }
    }

    static String maker() { return (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(java.util.Locale.ROOT); }

    static boolean xiaomi() { String m = maker(); return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco"); }

    /** Крок 1 — системне вікно Android; true, якщо відкрито. */
    static boolean askAndroid(Activity a) {
        if (ignoring(a)) return false;
        try {
            a.startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:" + a.getPackageName())));
            return true;
        } catch (Throwable e) { return false; }
    }

    /** Крок 2 — екран виробника (або «Про застосунок» → Батарея). */
    static String openMaker(Activity a) {
        String pkg = a.getPackageName();
        String m = maker();
        Intent[] tries;
        if (xiaomi()) {
            Intent hidden = new Intent().setComponent(new ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                    .putExtra("package_name", pkg).putExtra("package_label", "FT8UA");
            Intent auto = new Intent().setComponent(new ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"));
            tries = new Intent[]{hidden, auto};
        } else if (m.contains("samsung")) {
            tries = new Intent[]{new Intent().setComponent(new ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"))};
        } else if (m.contains("huawei") || m.contains("honor")) {
            tries = new Intent[]{new Intent().setComponent(new ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
                    new Intent().setComponent(new ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"))};
        } else if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) {
            tries = new Intent[]{new Intent().setComponent(new ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
                    new Intent().setComponent(new ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"))};
        } else if (m.contains("vivo")) {
            tries = new Intent[]{new Intent().setComponent(new ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"))};
        } else tries = new Intent[0];
        for (Intent i : tries) {
            try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return hint(); } catch (Throwable ignored) { } // цей виробник не має такого екрана — пробуємо наступний
        }
        try {
            a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:" + pkg)));
            return "Відкрийте «Батарея» і виберіть «Без обмежень».";
        } catch (Throwable e) { return "Відкрийте Налаштування → Застосунки → FT8UA → Батарея → «Без обмежень»."; }
    }

    static String hint() {
        if (xiaomi()) return "Xiaomi: виберіть «Без обмежень» і увімкніть автозапуск для FT8UA.";
        String m = maker();
        if (m.contains("samsung")) return "Samsung: Обмеження у фоні → додайте FT8UA до «Програм, які ніколи не переходять у режим сну».";
        if (m.contains("huawei") || m.contains("honor")) return "Huawei: для FT8UA вимкніть «Керувати автоматично» і дозвольте роботу у фоні.";
        return "Дозвольте FT8UA роботу у фоні без обмежень.";
    }

    /** Кнопка «Робота у фоні»: спершу Android, далі (наступне натискання) — екран виробника. */
    static String fix(Activity a) {
        if (askAndroid(a)) return "Підтвердіть «Дозволити» — FT8UA працюватиме у фоні без обмежень.";
        return openMaker(a);
    }
}
