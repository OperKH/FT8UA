// Знімки екрана «до/після» на знімку справжніх даних: node shots.js <тека> <html> <ширина> <висота> [мітка]
// Обходить усі розділи: .nav a[data-s] (екран 2.0) або #tabs a[data-t] (старий веб) — по картинці на розділ.
const { chromium } = require('playwright');
const path = require('path'), fs = require('fs');
const { page } = require('./fxpage');
const [out, html, w, h, tag] = [process.argv[2] || 'shots', process.argv[3], +(process.argv[4] || 384), +(process.argv[5] || 800), process.argv[6] || ''];
(async () => {
  fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch();
  const { p, errs } = await page(b, path.resolve(html), w, h);
  const secs = await p.evaluate(() => [...document.querySelectorAll('.nav a[data-s]')].map(a => 's:' + a.dataset.s)
    .concat([...document.querySelectorAll('#tabs a[data-t]')].map(a => 't:' + a.dataset.t)));
  for (const s of secs) {
    await p.evaluate(s => { const [k, v] = s.split(':'); const a = document.querySelector(k === 's' ? '.nav a[data-s="' + v + '"]' : '#tabs a[data-t="' + v + '"]'); a && a.click(); }, s);
    await p.waitForTimeout(/map/.test(s) ? 4000 : 1500); // карта: докладні контури (api/atlas) підвантажуються після грубих
    const f = path.join(out, (tag ? tag + '_' : '') + w + '_' + s.split(':')[1] + '.png');
    await p.screenshot({ path: f }); console.log(f);
  }
  if (errs.length) console.log('Помилки JS:', errs.slice(0, 3));
  await b.close();
})();
