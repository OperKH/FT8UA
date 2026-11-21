/* FT8UA 2.0 · ua2_wf.js — Водоспад: межі циклів і мітки повідомлень. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* 1.0 UaWaterfall: межі циклів з часом UTC праворуч, повний текст повідомлень вертикально від верху циклу над сигналом;
   кольори: мені рожевий, CQ жовтий, інші бірюзові; уже в журналі — закреслено; текст не виходить за свій цикл */
var WFR = null;
function wfOver() {
  var o = $('wfo');
  if (!WFR || !o) return;
  var p = wf.parentElement;
  if (getComputedStyle(p).position === 'static') p.style.position = 'relative';
  var dpr = window.devicePixelRatio || 1,
    cw = wf.clientWidth,
    ch = wf.clientHeight;
  o.style.left = wf.offsetLeft + 'px';
  o.style.top = wf.offsetTop + 'px';
  o.style.width = cw + 'px';
  o.style.height = ch + 'px';
  if (o.width !== Math.round(cw * dpr) || o.height !== Math.round(ch * dpr)) {
    o.width = Math.round(cw * dpr);
    o.height = Math.round(ch * dpr);
  }
  var g = o.getContext('2d');
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  g.clearRect(0, 0, cw, ch);
  var rp = ch / wf.height,
    fz = window.FZ || 1;
  var y = function (t) {
    /* Д1w: рядок з цим часом (рядки без звуку не малюються, таймер буває повільніший за 10/с) — підпис над своїм сигналом */
    var n = WFT.length;
    if (!n) return ((WFR.now - t) / 100) * rp;
    if (t >= WFT[0]) return ((WFT[0] - t) / 100) * rp;
    var lo = 0, hi = n - 1;
    if (t < WFT[hi]) return (hi + (WFT[hi] - t) / 100) * rp;
    while (hi - lo > 1) {
      var mid = (lo + hi) >> 1;
      if (WFT[mid] > t) lo = mid;
      else hi = mid;
    }
    return hi * rp;
  };
  var sl = WFR.sl,
    c0 = Math.floor(WFR.now / sl) * sl;
  g.font = Math.round(10 * fz) + 'px sans-serif';
  g.textBaseline = 'alphabetic';
  var lh = Math.round(10 * fz) + 4;
  var marks = $('swM').classList.contains('on');
  for (var u = c0; u > c0 - sl * 40; u -= sl) {
    var yb = y(u),
      yt = y(u + sl);
    if (yt > ch) break;
    if (yb < 0) continue;
    if (
      !WFR.marks.some(function (m) {
        return m.u === u;
      })
    )
      continue; // 1.0 WfHist: цикл з'являється з першою розшифровкою
    g.fillStyle = 'rgba(255,255,255,0.35)';
    g.fillRect(0, yb, cw, 1);
    var d = new Date(u),
      ts = ('0' + d.getUTCHours()).slice(-2) + ':' + ('0' + d.getUTCMinutes()).slice(-2) + ':' + ('0' + d.getUTCSeconds()).slice(-2);
    g.font = Math.round(10 * fz) + 'px sans-serif';
    var tw = g.measureText(ts).width;
    g.fillStyle = 'rgba(0,0,0,0.6)';
    g.fillRect(cw - tw - 8, yb - lh, tw + 6, lh - 1);
    g.fillStyle = '#9E9E9E';
    g.fillText(ts, cw - tw - 5, yb - 4);
    if (!marks) continue;
    g.save();
    g.beginPath();
    g.rect(0, Math.max(0, yt), cw, yb - Math.max(0, yt));
    g.clip();
    g.font = 'bold ' + Math.round(11 * fz) + 'px sans-serif';
    // 21.11 (дизайн 0.1.2 №2): мітки на близьких частотах не накладаються — наступна йде нижче попередньої; мене (k=2) — першою
    var cyc = WFR.marks.filter(function (m) {
        return m.u === u;
      }),
      put = [],
      gap = 13 * fz;
    cyc.sort(function (p, q) {
      return (q.k == 2 ? 1 : 0) - (p.k == 2 ? 1 : 0);
    });
    cyc.forEach(function (m) {
      var x = (m.hz / 3000) * cw,
        col = m.k == 2 ? '#FFB2B2' : m.k == 1 ? '#EEEE00' : '#00FFFF',
        y0 = yt + 2,
        tw = g.measureText(m.t).width;
      for (var i = 0; i < put.length; i++) if (Math.abs(put[i].x - x) < gap && put[i].y1 + 6 > y0) y0 = put[i].y1 + 6;
      put.push({ x: x, y1: y0 + tw });
      g.save();
      g.translate(x, y0);
      g.rotate(Math.PI / 2);
      g.lineWidth = 3;
      g.lineJoin = 'round';
      g.strokeStyle = 'rgba(0,0,0,0.9)';
      g.strokeText(m.t, 0, 0);
      g.fillStyle = col;
      g.fillText(m.t, 0, 0);
      if (m.w) g.fillRect(0, -Math.round(4 * fz), tw, 1);
      g.restore();
    });
    g.restore();
  }
}
try {
  var fz = /[?&]fz=([0-9.]+)/.exec(location.search);
  if (fz) document.documentElement.style.setProperty('--fz', fz[1]);
} catch (e) {}
try {
  var th = localStorage.getItem('ua2_theme');
  if (th) document.documentElement.dataset.theme = th;
} catch (e) {}
/* WebView < 84 (Android 8 без оновлень): gap у flex не діє — кнопки злипаються. Замість gap — поля дочірніх елементів (той самий відступ). ?nofg=1 — примусово (перевірка в новому браузері) */
try {
  (function () {
    var t = document.createElement('div');
    t.style.cssText = 'display:flex;flex-direction:column;row-gap:1px;position:absolute;visibility:hidden';
    t.appendChild(document.createElement('div'));
    t.appendChild(document.createElement('div'));
    document.body.appendChild(t);
    var ok = t.scrollHeight === 1;
    document.body.removeChild(t);
    if (ok && !/[?&]nofg=1/.test(location.search)) return;
    var css = '';
    var walk = function (rules) {
      var out = '';
      for (var i = 0; i < rules.length; i++) {
        var r = rules[i];
        if (r.cssRules && r.media) {
          var sub = walk(r.cssRules);
          if (sub) out += '@media ' + r.media.mediaText + '{' + sub + '}';
          continue;
        }
        if (!r.style || !r.selectorText) continue;
        var cg = r.style.columnGap, rg = r.style.rowGap;
        if (!/[1-9]/.test(cg) && !/[1-9]/.test(rg)) continue;
        var el = null;
        try {
          el = document.querySelector(r.selectorText);
        } catch (e) {}
        var s = el ? getComputedStyle(el) : r.style;
        if (!/flex/.test(s.display)) continue;
        var col = /column/.test(s.flexDirection), wrap = /wrap/.test(s.flexWrap) && !/nowrap/.test(s.flexWrap);
        var sel = r.selectorText.split(','), d = '', side = col ? 'marginTop' : 'marginLeft';
        // елементи з власним полем (напр. індикатор рівня з від'ємним) — не чіпати
        try {
          var cs = document.querySelectorAll(r.selectorText);
          for (var c = 0; c < cs.length; c++)
            for (var ch = cs[c].firstElementChild; ch; ch = ch.nextElementSibling) if (parseFloat(getComputedStyle(ch)[side])) ch.classList.add('fgk');
        } catch (e) {}
        if (col) d = '>*+*:not(.fgk){margin-top:' + (rg || 0) + '}';
        else d = '>*+*:not(.fgk){margin-left:' + (cg || 0) + '}';
        for (var j = 0; j < sel.length; j++) {
          var q = sel[j].trim();
          out += q + '{column-gap:0;row-gap:0}' + q + d;
          if (wrap) out += q + '>*{margin-bottom:' + (rg || 0) + '}';
        }
      }
      return out;
    };
    for (var k = 0; k < document.styleSheets.length; k++) {
      try {
        css += walk(document.styleSheets[k].cssRules);
      } catch (e) {}
    }
    var st = document.createElement('style');
    st.textContent = css;
    document.head.insertBefore(st, document.head.firstChild); // перед стилями: власні поля елементів (рівна вага) не перетираються
  })();
} catch (e) {}
