// Картинка до Telegram-поста «запрошення тестувальників» (1280×720, PNG).
// node tools/tg_post.js [версія]   → docs/vypusky/tg/zaproshennia.png
// Логотип — assets/logo/ft8ua_znachok.svg; знімок екрана — assets/tg/efir.png (тестові дані UT0TST, test/ui/designer.js).
// Текст поста — docs/vypusky/tg-zaproshennia.md.
const pw = require('playwright'), fs = require('fs'), path = require('path');
const R = path.resolve(__dirname, '..');
const ver = process.argv[2] || fs.readFileSync(path.join(R, 'docs/vypusky/tg-zaproshennia.md'), 'utf8').match(/Версія:\s*`([0-9.]+)`/)[1];
const logo = fs.readFileSync(path.join(R, 'assets/logo/ft8ua_znachok.svg'), 'utf8').replace(/<svg /, '<svg class="logo" ');
const shot = 'data:image/png;base64,' + fs.readFileSync(path.join(R, 'assets/tg/efir.png')).toString('base64');
const OUT = path.join(R, 'docs/vypusky/tg/zaproshennia.png');

const html = `<!doctype html><html lang=uk><head><meta charset=utf-8><style>
*{box-sizing:border-box;margin:0}
body{width:1280px;height:720px;overflow:hidden;background:#0F1114;color:#ECEEF1;font-family:'Ubuntu','Noto Sans',system-ui,sans-serif;
  background-image:radial-gradient(900px 600px at 78% 50%,rgba(46,123,214,.22),transparent 70%)}
.l{position:absolute;left:80px;top:72px;width:640px}
.brand{display:flex;align-items:center;gap:20px}
.logo{width:96px;height:96px}
.brand b{font-size:52px;font-weight:800;letter-spacing:.5px}
.tag{display:inline-block;margin-top:52px;padding:6px 16px;border:2px solid #F2C12E;border-radius:999px;color:#F2C12E;font-size:22px;font-weight:700}
h1{margin-top:20px;font-size:68px;line-height:1.08;font-weight:800}
p{margin-top:24px;font-size:28px;line-height:1.4;color:#A6AEB8}
.url{position:absolute;left:80px;bottom:72px;font-size:30px;font-weight:700;color:#F2C12E}
.ph{position:absolute;right:96px;top:34px;width:432px;height:686px;border-radius:44px 44px 0 0;background:#1D232B;padding:14px 14px 0;
  border:2px solid #2A323C;border-bottom:0;box-shadow:0 30px 80px rgba(0,0,0,.55)}
.ph img{display:block;width:400px;border-radius:32px 32px 0 0}
</style></head><body>
<div class=l>
  <div class=brand>${logo}<b>FT8UA</b></div>
  <div class=tag>Альфа ${ver}</div>
  <h1>Шукаємо<br>тестувальників</h1>
  <p>FT8 і FT4 для радіоаматорів.<br>Android, Windows, Linux.</p>
</div>
<div class=url>ft8ua.uaro.org.ua</div>
<div class=ph><img src="${shot}"></div>
</body></html>`;

(async () => {
  const b = await pw.chromium.launch();
  const p = await b.newPage({ viewport: { width: 1280, height: 720 } });
  await p.setContent(html);
  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  await p.screenshot({ path: OUT });
  await b.close();
  console.log(OUT);
})();
