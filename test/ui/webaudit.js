const { chromium } = require('playwright');
const KEY = process.env.FT8UA_KEY ? '#k=' + process.env.FT8UA_KEY : ''; // 21.11 (2а): ключ власника — як у вікна ПК в режимі браузера
const port=process.argv[2], W=+process.argv[3]||1200;
(async () => {
  const b = await chromium.launch(); const p = await (await b.newContext({viewport:{width:W,height:900}})).newPage();
  const errs=[],bad=[];p.on('pageerror',e=>errs.push('PAGE '+String(e).slice(0,160)));p.on('response',r=>{if(r.status()>=400)bad.push(r.status()+' '+r.url().replace(/^https?:\/\/[^/]+/,''))});
  p.on('console',m=>{if(m.type()==='error'||/CBERR/.test(m.text()))errs.push(m.text().slice(0,220))});
  await p.addInitScript(()=>{window.addEventListener('DOMContentLoaded',()=>{const o=window.api;if(!o)return;window.api=function(u,cb){return o(u,function(r){try{cb&&cb(r)}catch(e){console.log('CBERR '+u.split('?')[0]+' : '+e)}})}})});
  await p.goto('http://127.0.0.1:'+port+'/' + KEY); await p.waitForTimeout(2500);
  // patch again in case api defined after DOMContentLoaded
  await p.evaluate(()=>{if(!window.__pt){window.__pt=1;const o=window.api;window.api=function(u,cb){return o(u,function(r){try{cb&&cb(r)}catch(e){console.log('CBERR '+u.split('?')[0]+' : '+e)}})}}});
  const out={};
  for (const t of ['Ефір','Виклик','Спектр','Карта','Журнал','Опції']) {
    await p.click('text='+t).catch(()=>{}); await p.waitForTimeout(t=='Карта'||t=='Журнал'?3000:2000);
    out[t]=await p.evaluate(()=>{const v=[...document.querySelectorAll('section,.page,.tabc,main>div')].filter(e=>e.offsetParent!==null);return (v[0]||document.body).innerText.replace(/\s+/g,' ').slice(0,260)});
  }
  // dialogs
  const dlg=[['bands','openBands()'],['cal','openCal()'],['lamp','lampPop()'],['vol','volPop()'],['quit','openQuit()']];
  for (const [n,js] of dlg){ await p.evaluate(js=>{try{(0,eval)(js)}catch(e){console.log('CBERR call '+js+' : '+e)}},js); await p.waitForTimeout(1500); out['dlg:'+n]=await p.evaluate(()=>{const m=[...document.querySelectorAll('body *')].filter(e=>e.offsetParent!==null&&getComputedStyle(e).position=='fixed'&&e.innerText&&e.innerText.length>20);return m.slice(-1).map(x=>x.innerText.replace(/\s+/g,' ').slice(0,220)).join(' | ')}); await p.keyboard.press('Escape'); await p.evaluate(()=>{try{closeModal()}catch(e){}document.querySelectorAll('.on').forEach(e=>{if(/modal|bands|pop/.test(e.className+e.id))e.classList.remove('on')})}); }
  for (const k in out) console.log('['+k+'] '+out[k]);
  console.log('ERRS',[...new Set(errs)].join('\n')); console.log('BAD',[...new Set(bad)].join('\n'));
  await b.close();
})();
