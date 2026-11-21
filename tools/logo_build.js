// FT8UA — усі значки з оригіналів assets/logo/*.svg (логотип К3 «Тихий ореол», рішення автора 21.11).
// node tools/logo_build.js   (з кореня репозиторію; потрібні playwright і python3 з PIL)
// Оригінали: ft8ua_napys.svg (з написом: сайт, установник), ft8ua_znachok.svg (значок ≥ 48 px), ft8ua_32.svg, ft8ua_24.svg,
// ft8ua_16.svg (піксель-точні малі), ft8ua_spovishchennia.svg (білий силует — сповіщення Android).
// Результат: desk/res/ft8ua.ico (16…256), desk/res/ft8ua_tray.png, desk/linux/ft8ua.png, tools/site/logo.svg,
// web/ua2.html (значок вкладки), android/app/proj/res/… (значок програми, адаптивний передній план, сповіщення).
const pw = require('playwright'), fs = require('fs'), path = require('path'), cp = require('child_process');
const R = path.resolve(__dirname, '..'), A = path.join(R, 'assets/logo'), T = fs.mkdtempSync('/tmp/ft8ua_logo_');
const svg = n => fs.readFileSync(path.join(A, n), 'utf8');
// передній план адаптивного значка Android — без підкладки і зменшений до 84 %: маска (коло, «squircle») не ріже кутів сітки
const noBg = s => s.replace(/<rect width="1024" height="1024" rx="[0-9.]+" fill="#061a33"\/>/, '').replace('</defs>', '</defs><g transform="translate(82 82) scale(0.84)">').replace(/<\/svg>\s*$/, '</g></svg>');

(async () => {
  const b = await pw.chromium.launch();
  const p = await b.newPage();
  async function png(s, size, out, pixel) {
    await p.setViewportSize({ width: size, height: size });
    const body = s.replace(/<svg /, '<svg style="display:block;width:' + size + 'px;height:' + size + 'px' + (pixel ? ';image-rendering:pixelated' : '') + '" ');
    await p.setContent('<html><body style="margin:0;background:transparent">' + body + '</body></html>');
    await p.screenshot({ path: out, omitBackground: true });
  }
  const pick = s => (s <= 16 ? 'ft8ua_16.svg' : s <= 24 ? 'ft8ua_24.svg' : s <= 32 ? 'ft8ua_32.svg' : 'ft8ua_znachok.svg');
  const ico = [16, 24, 32, 48, 64, 128, 256];
  for (const s of ico) await png(svg(pick(s)), s, path.join(T, 'i' + s + '.png'));
  await png(svg('ft8ua_16.svg'), 64, path.join(T, 'tray.png'), true); // трей показує 16–24 px — крупні квадрати не розсипаються
  await png(svg('ft8ua_znachok.svg'), 256, path.join(R, 'desk/linux/ft8ua.png'));
  await png(svg('ft8ua_znachok.svg'), 512, path.join(R, 'android/app/proj/res/drawable/ft8cn_icon.png'));
  for (const [d, s] of [['xxhdpi', 324], ['xxxhdpi', 432]]) await png(noBg(svg('ft8ua_znachok.svg')), s, path.join(R, 'android/app/proj/res/drawable-' + d + '/ua_icon_fg.png'));
  for (const [d, s] of [['mdpi', 24], ['hdpi', 36], ['xhdpi', 48], ['xxhdpi', 72], ['xxxhdpi', 96]])
    await png(svg('ft8ua_spovishchennia.svg'), s, path.join(R, 'android/app/proj/res/drawable-' + d + '/ic_stat_ft8ua.png'), true);
  await png(svg('ft8ua_znachok.svg'), 180, path.join(R, 'tools/site/apple-touch-icon.png')); // значок сайту на домашньому екрані телефона
  await b.close();
  cp.execFileSync('python3', ['-c', `
from PIL import Image
S=${JSON.stringify(ico)}
im={s:Image.open('${T}/i%d.png'%s).convert('RGBA') for s in S}
im[256].save('${R}/desk/res/ft8ua.ico',sizes=[(s,s) for s in S],append_images=[im[s] for s in S[:-1]])
im[48].save('${R}/tools/site/favicon.ico',sizes=[(16,16),(32,32),(48,48)],append_images=[im[16],im[32]])
Image.open('${T}/tray.png').convert('RGBA').save('${R}/desk/res/ft8ua_tray.png')
`]);
  fs.writeFileSync(path.join(R, 'tools/site/logo.svg'), svg('ft8ua_32.svg'));
  // значок вкладки — піксель-точний 16 (вкладка 16–32 px), як data: URL у ua2.html
  const fav = 'data:image/svg+xml,' + encodeURIComponent(svg('ft8ua_16.svg')).replace(/%20/g, ' ').replace(/%3D/g, '=').replace(/%3A/g, ':').replace(/%2F/g, '/').replace(/%22/g, "'");
  const hp = path.join(R, 'web/ua2.html'), h = fs.readFileSync(hp, 'utf8');
  const h2 = h.replace(/(<link rel="icon" type="image\/svg\+xml" href=")[^"]+"/, (m, a) => a + fav + '"');
  if (!/<link rel="icon" type="image\/svg\+xml" href="/.test(h)) throw new Error('ua2.html: значок вкладки не знайдено');
  fs.writeFileSync(hp, h2);
  fs.rmSync(T, { recursive: true });
  console.log('Значки FT8UA: ico, трей, Linux, Android (значок, передній план, сповіщення), сайт, вкладка — готово');
})();
