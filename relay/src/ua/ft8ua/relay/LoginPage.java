package ua.ft8ua.relay;

import ua.ft8ua.core.web.Http;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Сторінка входу ретранслятора: позивний + пароль; інший пристрій того ж позивного — за прямою адресою ?call=…&dev=… (прихований dev). пароль не повертається в сторінку. */
final class LoginPage {
    private LoginPage() { }

    static String h(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static Map<String, String> form(byte[] body) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        try {
            for (String kv : new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8).split("&")) {
                int e = kv.indexOf('=');
                if (e > 0) m.put(URLDecoder.decode(kv.substring(0, e), "UTF-8"), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            }
        } catch (Exception ignored) { } // зіпсований %-код у формі — поле пропускається
        return m;
    }

    static Http.Response page(String prefix, String call, String dev, String err) { return page(prefix, call, dev, err, null); }

    /** Короткий знак пристрою для попередження: останні 4 символи id (у програмі — у прямій адресі, Опції → Віддалений доступ). */
    static String tail(String dev) { return dev == null ? "" : dev.length() <= 4 ? dev : dev.substring(dev.length() - 4); }

    /** warn — пряма адреса (?dev=) веде НЕ на основний пристрій позивного: фішингове посилання могло підсунути чужий пристрій. */
    static Http.Response page(String prefix, String call, String dev, String err, String warn) {
        StringBuilder b = new StringBuilder();
        head(b, prefix);
        b.append("<main class=\"wrap g").append(err != null || warn != null ? " f" : "").append("\"><section><h1>FT8UA</h1><p class=lead>FT8 і FT4 для радіоаматорів. Android, Windows, Linux — один інтерфейс.</p>")
         .append("<ul class=pts><li>Глибоке декодування слабких сигналів</li><li>Автопілот QSO, журнал ADIF, QRZ, eQSL</li><li>Доступ до своєї станції з браузера</li></ul>")
         .append("<a class=dl href=\"/download/\">Завантажити FT8UA</a></section>")
         .append("<section class=c><h2>Вхід на станцію</h2><p>Позивний і пароль, який власник задав у програмі.</p>")
         .append(warn == null ? "" : "<div class=w id=warn>" + h(warn) + "</div>")
         .append("<form method=post action=\"").append(h(prefix)).append("/login\" autocomplete=off>")
         .append("<label for=call>Позивний</label><input id=call name=call required autocapitalize=characters spellcheck=false value=\"").append(h(call)).append("\">");
        if (dev != null && !dev.isEmpty()) b.append("<input type=hidden name=dev value=\"").append(h(dev)).append("\">"); // пряма адреса пристрою (?dev=…)
        b.append("<label for=pin>Пароль</label><input id=pin name=pin type=password autocomplete=current-password required>");
        if (err != null) b.append("<div class=e role=alert>").append(h(err)).append("</div>");
        b.append("<button type=submit>Увійти</button></form></section></main>")
         .append("<footer><div class=wrap>FT8UA — вільне ПЗ (GPLv3).<br>ГО «Оператори аматорських радіостанцій України»</div></footer></body></html>");
        Http.Response r = Http.Response.text(200, b.toString());
        r.type = "text/html; charset=utf-8";
        r.headers.put("Cache-Control", "no-store");
        r.headers.put("X-Frame-Options", "DENY");
        r.headers.put("Referrer-Policy", "no-referrer");
        return r;
    }

    /** Початок сторінки сайту: стиль (як tools/site/site.css, вбудований — не залежить від файлів сайту) і шапка. */
    static void head(StringBuilder b, String prefix) {
        // Стиль — як у tools/site/site.css (сторінка /download/), вбудований: сторінка не залежить від файлів сайту.
        b.append("<!doctype html><html lang=uk><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><link rel=icon href=\"/download/favicon.ico?v=k3\" sizes=\"16x16 32x32 48x48\"><link rel=icon href=\"/download/logo.svg?v=k3\" type=\"image/svg+xml\"><link rel=apple-touch-icon href=\"/download/apple-touch-icon.png?v=k3\">")
         .append("<title>FT8UA</title><meta name=description content=\"FT8UA — програма FT8 і FT4 для радіоаматорів.\">")
         .append("<meta name=color-scheme content=\"dark light\"><style>")
         .append(":root{--bg:#0F1114;--card:#171B21;--card2:#1D232B;--line:#2A323C;--tx:#ECEEF1;--tx2:#A6AEB8;--ac:#F2C12E;--ac-tx:#F2C12E;--on-ac:#16181B;--err:#FF7A7A}")
         .append("@media (prefers-color-scheme:light){:root{--bg:#F4F5F7;--card:#FFF;--card2:#F0F2F5;--line:#DCE0E5;--tx:#15181C;--tx2:#545C66;--ac-tx:#805C00;--err:#B3261E}}")
         .append("*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--tx);font:16px/1.5 system-ui,-apple-system,'Segoe UI',Roboto,Ubuntu,sans-serif}")
         .append("a{color:var(--ac-tx)}.wrap{max-width:1040px;margin:0 auto;padding:0 16px}")
         .append(".top{border-bottom:1px solid var(--line);background:var(--card)}.top .wrap{display:flex;align-items:center;gap:4px;min-height:56px}")
         .append(".brand{display:flex;align-items:center;gap:8px;font-weight:800;font-size:19px;color:var(--tx);text-decoration:none;margin-right:auto;min-height:44px}")
         .append(".brand img{width:36px;height:36px;display:block}.brand b{color:inherit}")
         .append("nav{display:flex;gap:2px}nav a{display:flex;align-items:center;min-height:44px;padding:0 12px;border-radius:10px;color:var(--tx2);text-decoration:none;font-size:15px;font-weight:600}")
         .append("nav a:hover,nav a[aria-current]{color:var(--tx);background:var(--card2)}")
         .append(".g{display:grid;grid-template-columns:1fr minmax(0,400px);gap:24px 48px;align-items:start;padding-top:40px;padding-bottom:40px}")
         .append("h1{margin:0;font-size:clamp(28px,6vw,40px);line-height:1.15}.lead{margin:10px 0 0;font-size:18px;color:var(--tx2)}")
         .append(".pts{margin:20px 0 0;padding:0;list-style:none;color:var(--tx2)}.pts li{padding-left:20px;position:relative;margin:6px 0}.pts li::before{content:'';position:absolute;left:2px;top:.6em;width:7px;height:7px;border-radius:50%;background:var(--ac)}")
         .append(".dl{display:inline-flex;align-items:center;justify-content:center;min-height:48px;margin-top:24px;padding:0 22px;border-radius:12px;background:var(--ac);color:var(--on-ac);font-weight:700;text-decoration:none}")
         .append(".c{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:22px}.c h2{margin:0;font-size:21px}.c p{margin:4px 0 6px;color:var(--tx2);font-size:14px}")
         .append("label{display:block;font-size:14px;color:var(--tx2);margin:14px 0 6px}input{width:100%;font:inherit;font-size:18px;min-height:48px;padding:10px 12px;border-radius:10px;border:1px solid var(--line);background:var(--bg);color:var(--tx)}")
         .append("input:focus{outline:2px solid var(--ac);outline-offset:1px;border-color:transparent}")
         .append("button{width:100%;min-height:50px;margin-top:20px;font:inherit;font-weight:700;font-size:17px;border:0;border-radius:12px;background:var(--ac);color:var(--on-ac);cursor:pointer}")
         .append(".e{color:var(--err);font-size:15px;margin-top:12px}.w{border:1px solid var(--err);border-radius:10px;padding:10px 12px;margin:12px 0 0;font-size:14px}")
         .append("footer{border-top:1px solid var(--line);padding:20px 0 32px;font-size:13px;color:var(--tx2);text-align:center}")
         .append("@media (max-width:760px){.g{grid-template-columns:1fr;padding-top:24px;padding-bottom:32px}.f .c{order:-1}.lead{font-size:17px}}@media (max-width:480px){nav a{padding:0 9px;font-size:14px}.brand{font-size:18px}}")
         .append("</style></head><body><header class=top><div class=wrap><a class=brand href=\"/\" aria-label=\"FT8UA — головна\">")
         .append("<img src=\"/download/logo.svg\" width=36 height=36 alt=\"\">")
         .append("<span>FT8<b>UA</b></span></a><nav aria-label=Розділи><a href=\"/download/\">Завантажити</a><a href=\"/download/testeram.html\">Тестерам</a><a href=\"").append(h(prefix)).append("/\" aria-current=page>Вхід</a></nav></div></header>");
    }

    /** 21.11: станція не відповіла / не на зв'язку — сторінка в стилі сайту замість голого тексту. retry — та сама адреса. */
    static Http.Response offline(String prefix, String retry, boolean notConnected) {
        StringBuilder b = new StringBuilder();
        head(b, prefix);
        b.append("<main class=\"wrap g f\"><section class=c><h2>").append(notConnected ? "Станція не на зв'язку" : "Станція не відповідає").append("</h2>")
         .append("<p>").append(notConnected ? "Програма на станції вимкнена, без інтернету або «Доступ через інтернет» вимкнено." : "Станція перепідключається до сайту. Зачекайте кілька секунд.").append("</p>")
         .append("<a class=dl href=\"").append(h(retry)).append("\">Спробувати ще раз</a> <a href=\"").append(h(prefix)).append("/\" style=\"margin-left:16px\">Увійти знову</a></section></main>")
         .append("<footer><div class=wrap>FT8UA — вільне ПЗ (GPLv3).<br>ГО «Оператори аматорських радіостанцій України»</div></footer></body></html>");
        Http.Response r = Http.Response.text(503, b.toString());
        r.type = "text/html; charset=utf-8";
        r.headers.put("Cache-Control", "no-store");
        r.headers.put("X-Frame-Options", "DENY");
        r.headers.put("Referrer-Policy", "no-referrer");
        r.headers.put("Retry-After", "5");
        return r;
    }

    /** Текст відповіді (короткі службові відповіді ретранслятора). */
    static String body(Http.Response r) { return r == null || r.body == null ? "" : new String(r.body, java.nio.charset.StandardCharsets.UTF_8); }
}
