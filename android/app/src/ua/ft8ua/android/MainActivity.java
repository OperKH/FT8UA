package ua.ft8ua.android;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Екран FT8UA 2.0: той самий web/ua2.html, що й на Windows, у WebView; ядро працює у фоновій службі. */
public final class MainActivity extends Activity {
    WebView wv;
    android.webkit.ValueCallback<Uri[]> fileCb;

    @Override protected void onActivityResult(int rq, int rc, Intent d) {
        if (rq == 41 && fileCb != null) { fileCb.onReceiveValue(rc == RESULT_OK && d != null && d.getData() != null ? new Uri[]{d.getData()} : null); fileCb = null; return; }
        super.onActivityResult(rq, rc, d);
    }
    final Handler h = new Handler(Looper.getMainLooper());

    /** Для запиту дозволу на геолокацію, коли користувач просить «Час по GPS». */
    static volatile MainActivity last;

    static int wvTries; // спроби створити WebView після force-stop

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);
        last = this;
        h.postDelayed(new Runnable() { public void run() { // як 1.0: раз на добу, поки не дозволено, — системне вікно «не оптимізувати батарею»
            try {
                android.content.SharedPreferences p = getSharedPreferences("ft8ua", MODE_PRIVATE);
                long now = System.currentTimeMillis();
                if (!BgWork.ignoring(MainActivity.this) && now - p.getLong("bg_asked", 0) > 24L * 3600 * 1000) { p.edit().putLong("bg_asked", now).apply(); BgWork.askAndroid(MainActivity.this); }
            } catch (Throwable e) { ua.ft8ua.core.Report.err("запит роботи у фоні", e); }
        } }, 6000);
        getWindow().setStatusBarColor(Color.parseColor("#151515"));
        try { wv = new WebView(this); wvTries = 0; }
        catch (RuntimeException e) { // 24.11: запуск одразу після force-stop — замок теки WebView ще тримає старий процес; чекаємо до ~7 с
            if (++wvTries > 10) throw e;
            ua.ft8ua.core.Report.ev("WebView зайнятий старим процесом — повтор " + wvTries);
            h.postDelayed(new Runnable() { public void run() { recreate(); } }, 700);
            return;
        }
        quitAsk(getIntent()); // огляд 27.11: після WebView — інакше при повторі (recreate) дія «Вимкнути» губилась
        wv.setBackgroundColor(Color.parseColor("#151515"));
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100); // розмір шрифту системи передаємо сторінці (?fz=) — як sp у 1.0
        wv.setWebChromeClient(new WebChromeClient() {
            /** «Імпорт журналу (ADI) → Вибрати файл»: системний вибір файлу. */
            @Override public boolean onShowFileChooser(WebView v, android.webkit.ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "Файл ADI"), 41); } catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        wv.addJavascriptInterface(new Object() {
            /** «Не гасити екран під час роботи» (1.0 keep_screen). */
            @android.webkit.JavascriptInterface public void keep(final boolean on) {
                h.post(new Runnable() { public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } });
            }
            /** «Робота у фоні»: системне вікно Android, далі — екран виробника (Xiaomi, Samsung …). */
            @android.webkit.JavascriptInterface public void bgwork() {
                h.post(new Runnable() { public void run() {
                    String m = BgWork.fix(MainActivity.this);
                    if (m != null && !m.isEmpty()) Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show();
                } });
            }
            @android.webkit.JavascriptInterface public boolean bgok() { return BgWork.ignoring(MainActivity.this); }
            /** 21.11 (автор, 2а): ключ власника для запитів екрана; інші програми через 127.0.0.1 його не мають. */
            @android.webkit.JavascriptInterface public String key() { String k = Ft8Service.uiKey; return k == null ? "" : k; }
            /** Скопіювати текст (адреса веб-версії), як 1.0: «Адресу скопійовано». */
            @android.webkit.JavascriptInterface public void copy(final String t) {
                h.post(new Runnable() { public void run() {
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("FT8UA", t));
                        Toast.makeText(MainActivity.this, "Скопійовано", Toast.LENGTH_SHORT).show();
                    } catch (Throwable e) { ua.ft8ua.core.Report.err("копіювання адреси", e); }
                } });
            }
        }, "ua2");
        wv.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView v, android.webkit.WebResourceRequest r, android.webkit.WebResourceError e) {
                // сервер ще не готовий (перший запуск, перенесення бази) — повторити
                if (r.isForMainFrame()) h.postDelayed(new Runnable() { public void run() { loadWhenReady(0); } }, 700);
            }

            /* 14.11 (автор: чорний екран після згортання): система вбила процес відтворення WebView у фоні — створити екран заново */
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                ua.ft8ua.core.Report.ev("екран: процес WebView зупинено системою — перезапуск екрана");
                try { if (wv != null) { wv.destroy(); wv = null; } } catch (Throwable e) { ua.ft8ua.core.Report.err("знищення WebView", e); }
                recreate();
                return true;
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("127.0.0.1".equals(u.getHost()) && u.getPort() == Ft8Service.PORT && "http".equals(u.getScheme())) return false; // лише свій сервер, не інший локальний порт
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { } // Telegram, сайти — зовнішній браузер
                return true;
            }
        });
        wv.setDownloadListener(new DownloadListener() {
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                Uri u = Uri.parse(url); // аудит 20.11: завантаження — лише зі свого сервера (як і перехід сторінки)
                if ("127.0.0.1".equals(u.getHost()) && u.getPort() == Ft8Service.PORT && "http".equals(u.getScheme())) download(url, cd);
            }
        });
        setContentView(wv);
        askPermissions();
        startService();
        loadWhenReady(0);
    }

    void askPermissions() {
        List<String> p = new ArrayList<String>();
        p.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 31) p.add(Manifest.permission.BLUETOOTH_CONNECT);
        List<String> need = new ArrayList<String>();
        for (String x : p) if (checkSelfPermission(x) != PackageManager.PERMISSION_GRANTED) need.add(x);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        // дозвіл на мікрофон щойно дали — оновити тип служби (мікрофон) і перезапустити запис
        try { Intent i = new Intent(this, Ft8Service.class).setAction("fg"); if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); } catch (Throwable e) { ua.ft8ua.core.Report.err("перезапуск служби після дозволу", e); }
        Ft8Service s = Ft8Service.self;
        if (s != null && s.app != null) new Thread(new Runnable() { public void run() { Ft8Service x = Ft8Service.self; if (x != null) x.openSound(); } }).start();
    }

    void startService() {
        Intent i = new Intent(this, Ft8Service.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    void loadWhenReady(final int n) {
        Ft8Service s = Ft8Service.self;
        if (wv == null) return;
        if (s != null && Ft8Service.ready) {
            wv.loadUrl("http://127.0.0.1:" + Ft8Service.PORT + "/?fz=" + getResources().getConfiguration().fontScale);
            h.postDelayed(new Runnable() { public void run() { pageAlive(0); } }, 3000); // 14.11: чорний екран на старті — перевірити й за потреби перезавантажити
            return;
        }
        // loadDataWithBaseURL: «#» у кольорах не обрізає сторінку (у data:-адресі це початок фрагмента); текст помилки — екранований
        if (n == 0) wv.loadDataWithBaseURL(null, "<body style='background:#151515;color:#9E9E9E;font:16px sans-serif;display:flex;align-items:center;justify-content:center;height:90vh;margin:0'>FT8UA2.0 · запуск…</body>", "text/html", "UTF-8", null);
        if (n > 300 || (Ft8Service.startError != null && !Ft8Service.startError.isEmpty())) { wv.loadDataWithBaseURL(null, "<body style='background:#151515;color:#eee;font:16px sans-serif;padding:24px'>FT8UA не запустився: " + android.text.TextUtils.htmlEncode(String.valueOf(Ft8Service.startError)) + "</body>", "text/html", "UTF-8", null); return; }
        h.postDelayed(new Runnable() { public void run() { loadWhenReady(n + 1); } }, 200);
    }

    /** Справжнє ім'я збереженого файлу (Android додає « (1)», якщо ім'я зайняте). */
    String nameOf(Uri u, String fn) {
        try (android.database.Cursor q = getContentResolver().query(u, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            return q != null && q.moveToFirst() ? q.getString(0) : fn;
        } catch (Throwable e) { return fn; }
    }

    /** Завантаження з локального сервера (журнал ADI тощо) — у «Завантаження/FT8UA». */
    void download(final String url, final String cd) {
        new Thread(new Runnable() {
            public void run() {
                String name = "ft8ua_log.adi";
                if (cd != null && cd.contains("filename=")) {
                    String x = cd.substring(cd.indexOf("filename=") + 9);
                    int sc = x.indexOf(';');
                    if (sc >= 0) x = x.substring(0, sc); // інші параметри заголовка — не в ім'я файлу
                    x = x.replace("\"", "").replace('/', '_').replace('\\', '_').trim();
                    if (!x.isEmpty()) name = x;
                }
                final String fn = name;
                String msg;
                HttpURLConnection c = null;
                InputStream in = null;
                OutputStream o = null;
                Uri u = null;
                boolean ok = false;
                try {
                    c = (HttpURLConnection) new URL(url).openConnection();
                    in = c.getInputStream();
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, fn);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/FT8UA");
                    try { u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v); }
                    catch (IllegalStateException e) { // 24.11: «Failed to build unique file» — 32 копії з таким ім'ям уже є
                        int dot = fn.lastIndexOf('.');
                        v.put(MediaStore.MediaColumns.DISPLAY_NAME, (dot < 0 ? fn : fn.substring(0, dot)) + new java.text.SimpleDateFormat("_yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(new java.util.Date()) + (dot < 0 ? "" : fn.substring(dot)));
                        u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    }
                    if (u == null) throw new java.io.IOException("немає доступу до «Завантажень»");
                    o = getContentResolver().openOutputStream(u);
                    if (o == null) throw new java.io.IOException("немає доступу до файлу");
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    o.close();
                    o = null;
                    ok = true;
                    msg = "Збережено: Завантаження/FT8UA/" + nameOf(u, fn);
                    if (fn.startsWith("ft8ua2_zvit")) { shareToTelegram(u); msg = null; }
                } catch (Throwable e) {
                    msg = "Не вдалося зберегти: " + e.getMessage();
                } finally { // усе закрито й на помилці; частковий файл у «Завантаженнях» не лишається
                    if (o != null) try { o.close(); } catch (Throwable ignored) { }
                    if (in != null) try { in.close(); } catch (Throwable ignored) { }
                    if (c != null) c.disconnect();
                    if (!ok && u != null) try { getContentResolver().delete(u, null, null); } catch (Throwable ignored) { }
                }
                final String m = msg;
                if (m != null) h.post(new Runnable() { public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); } });
            }
        }).start();
    }

    /** «Надіслати звіт» як 1.0: Telegram з готовим файлом (оберіть UT3UTX); немає Telegram — вибір програми. */
    void shareToTelegram(final Uri u) {
        h.post(new Runnable() {
            public void run() {
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/plain");
                s.putExtra(Intent.EXTRA_STREAM, u);
                s.putExtra(Intent.EXTRA_TEXT, "FT8UA2.0 — звіт для UT3UTX");
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    Intent t = new Intent(s);
                    t.setPackage("org.telegram.messenger");
                    startActivity(t);
                } catch (Exception e) {
                    try { startActivity(Intent.createChooser(s, "Надіслати звіт")); } catch (Exception e2) { ua.ft8ua.core.Report.err("надіслати звіт: немає застосунку", e2); }
                }
            }
        });
    }

    /* 14.11 (автор: чорний екран / мікрофризи після згортання й на старті): WebView теж «засинає» й «прокидається»;
       після повернення перевіряємо, що сторінка жива (є розмітка екрана), інакше — перезавантажуємо */
    int reloads;

    /** Екран програми видно. */
    static volatile boolean shown;
    @Override protected void onPause() { super.onPause(); shown = false; reloads = 0; try { if (wv != null) wv.onPause(); } catch (Throwable e) { ua.ft8ua.core.Report.err("WebView onPause", e); } }

    @Override protected void onResume() {
        super.onResume();
        shown = true;
        Ft8Service sv = Ft8Service.self;
        if (sv != null && sv.app != null) sv.app.touched(); // 24.11: відкрив програму — автовимкнення відкладено
        try { if (wv != null) { wv.onResume(); wv.resumeTimers(); } } catch (Throwable e) { ua.ft8ua.core.Report.err("WebView onResume", e); }
        h.postDelayed(new Runnable() { public void run() { pageAlive(0); } }, 600);
    }

    /** Сторінка жива, якщо ua2.html намальовано (є нижнє меню) і JS відповідає; ні — до 2 спроб, далі перезавантаження. */
    void pageAlive(final int n) {
        if (wv == null || !Ft8Service.ready || reloads >= 3) return; // не більше 3 перезавантажень за раз — без нескінченного кола
        String u = wv.getUrl();
        if (u == null || !u.startsWith("http://127.0.0.1:")) { // заставка «запуск…», а сервер уже готовий — завантажити екран (не лишати заставку назавжди)
            if (n == 0) { reloads++; ua.ft8ua.core.Report.ev("екран: заставка при готовому сервері — завантаження"); loadWhenReady(1); }
            return;
        }
        final boolean[] got = {false};
        try {
            wv.evaluateJavascript("(document.querySelector('.nav')&&document.body.offsetHeight>0)?1:0", new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String v) {
                    got[0] = true;
                    if (!"1".equals(v)) { reloads++; ua.ft8ua.core.Report.ev("екран: сторінка порожня — перезавантаження"); loadWhenReady(1); }
                }
            });
        } catch (Throwable e) { ua.ft8ua.core.Report.err("перевірка екрана", e); }
        h.postDelayed(new Runnable() { public void run() {
            if (got[0]) return;
            if (n < 2) { pageAlive(n + 1); return; }
            reloads++;
            ua.ft8ua.core.Report.ev("екран: JS не відповідає — перезавантаження");
            loadWhenReady(1);
        } }, 1500);
    }

    @Override public void onBackPressed() {
        if (wv == null) { moveTaskToBack(true); return; }
        // як 1.0: «Назад» спершу закриває відкрите вікно (діалог), і лише потім програма йде у фон (працює далі)
        try {
            wv.evaluateJavascript("(window.uaBack&&uaBack())?1:0", new android.webkit.ValueCallback<String>() {
                // 18.11 (test47, Android 14): без wv.goBack() — в історії WebView заставка «запуск…», і «Назад» лишав програму на ній назавжди.
                // Екран один (ua2.html), тож «Назад» на корені = «Додому»: програма йде у фон і працює далі.
                public void onReceiveValue(String v) { if (!"1".equals(v)) moveTaskToBack(true); }
            });
        } catch (Throwable e) { moveTaskToBack(true); }
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); quitAsk(i); }

    /** З шторки «Вимкнути»: показати вікно підтвердження (сторінка може ще вантажитись — кілька спроб). */
    void quitAsk(Intent i) {
        if (i == null || !"quitask".equals(i.getAction())) return;
        i.setAction(null);
        for (int k = 0; k < 6; k++) h.postDelayed(new Runnable() { public void run() {
            if (wv != null) wv.evaluateJavascript("(function(){if(window.openQuit&&!(window.__qa&&Date.now()-window.__qa<6000)){window.__qa=Date.now();openQuit()}})()", null);
        } }, 300 + k * 700L);
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null); // відкладені loadWhenReady / повтори — не на знищений WebView
        if (wv != null) {
            wv.setVisibility(View.GONE);
            if (wv.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) wv.getParent()).removeView(wv);
            wv.destroy();
        }
        super.onDestroy();
    }
}
