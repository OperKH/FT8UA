// Інфографіка випуску для Telegram (1080×1350, PNG): node tools/tg_017.js → docs/vypusky/tg/0.1.7.png
const pw = require('playwright'), fs = require('fs'), path = require('path');
const R = path.resolve(__dirname, '..'), OUT = path.join(R, 'docs/vypusky/tg/0.1.7.png');
const logo = fs.readFileSync(path.join(R, 'assets/logo/ft8ua_znachok.svg'), 'utf8').replace(/<svg /, '<svg class="logo" ');
const C = [
  ['CAT', '#5BA4F0', ['Hamlib rigctld — і на телефоні (через мережу)', 'OmniRig (Windows)', '«Тест CAT» сам підбирає швидкість', 'Icom: адреса CI-V з відповіді', 'Новий: ICOM IC-821']],
  ['Для SDR', '#F2C12E', ['Своя смуга TX: 100–3000 Гц', 'Прийом від 100 Гц', 'Звук: трансивер окремо від HDMI', 'Модель сама ставить CAT і порт']],
  ['Однаково всюди', '#4CC38A', ['ПК: USB-GPS — час і локатор', 'ПК: сповіщення, коли кличуть', 'Ноутбук: стоп АВТО при низькому заряді', 'Телефон: звуки програми, тема системи', 'Cabrillo — файлом на всіх']],
  ['QSO і установка', '#E58BB5', ['«Після QSO»: далі CQ або стоп', 'Рівно N викликів, видно «k/N»', 'Фільтр: кілька країн підряд', 'Windows: вибір теки', 'macOS: показує нову версію']],
];
const html = `<!doctype html><html lang=uk><meta charset=utf-8><style>
*{box-sizing:border-box;margin:0}
body{width:1080px;height:1350px;background:#0F1114;color:#ECEEF1;font-family:'Ubuntu','Noto Sans',system-ui,sans-serif;background-image:radial-gradient(900px 700px at 85% 8%,rgba(46,123,214,.22),transparent 70%);padding:34px 60px 28px;display:flex;flex-direction:column}
.brand{display:flex;align-items:center;gap:18px}.logo{width:72px;height:72px}.brand b{font-size:40px}
.tag{margin-left:auto;padding:6px 16px;border:2px solid #F2C12E;border-radius:999px;color:#F2C12E;font-size:22px;font-weight:700}
h1{margin-top:20px;font-size:76px;line-height:1;font-weight:800}.sub{margin-top:10px;font-size:28px;color:#A6AEB8}
.g{flex:1;display:grid;grid-template-columns:1fr 1fr;gap:18px;margin:22px 0 18px}
.c{background:#171C22;border:2px solid #232B34;border-radius:24px;padding:18px 26px}
.t{font-size:31px;font-weight:800;margin-bottom:6px}
li{list-style:none;font-size:23px;line-height:1.22;padding-left:26px;position:relative;margin-top:10px}ul{padding:0}
li:before{content:'';position:absolute;left:0;top:10px;width:12px;height:12px;border-radius:4px;background:var(--c)}
.w{background:#2A2412;border:2px solid #F2C12E;border-radius:20px;padding:15px 26px;font-size:24px;line-height:1.35}
.m{background:#1B1F26;border-color:#8B96A5;margin-top:16px;font-size:23px}.f{margin-top:20px;display:flex;justify-content:space-between;font-size:28px}.f b{color:#F2C12E}
</style><div class=brand>${logo}<b>FT8UA</b><span class=tag>Альфа</span></div>
<h1>0.1.7</h1><div class=sub>29 листопада 2026 · що нового</div>
<div class=g>${C.map(c => `<div class=c style="--c:${c[1]}"><div class=t style="color:${c[1]}">${c[0]}</div><ul>${c[2].map(x => `<li>${x}</li>`).join('')}</ul></div>`).join('')}</div>
<div class=w style="border-color:#F48FB1;background:#2A1A22"><b style="color:#F48FB1">Підтримати розробку:</b> Опції → «Підтримати розробку FT8UA» — банка monobank. Дякуємо!</div>
<div class="w m"><b>macOS — тестова збірка.</b> Apple Silicon і Intel, окремі файли. Без підпису Apple: перший запуск — Системні параметри → Конфіденційність і безпека → «Все одно відкрити». Нову версію програма покаже, .dmg ставиться вручну.</div>
<div class=f><span>Android · Windows · Linux · macOS (тест)<br><small style="font-size:21px;color:#A6AEB8">Відкритий код: github.com/uaro-radio/FT8UA</small></span><b>ft8ua.uaro.org.ua</b></div></html>`;
(async () => { const b = await pw.chromium.launch(), p = await b.newPage({ viewport: { width: 1080, height: 1350 } }); await p.setContent(html);
  console.log(await p.evaluate(() => document.documentElement.scrollHeight)); await p.screenshot({ path: OUT }); await b.close(); console.log(OUT); })();
