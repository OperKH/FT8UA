/* FT8UA 2.0 · ua2_core.js — Основа: стан, запити, переклад, навігація, список повідомлень, малювання екрана. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* 21.11 (автор, 2а): ключ власника — лише в екрані програми (міст Android ua2.key, скрипт вікна ПК FT8UA_KEY, «#k=» від програми в режимі браузера).
   Кожен запит на свій сервер несе X-FT8UA-Key; без нього 127.0.0.1 має права локальної мережі (інша програма на тому ж пристрої). */
var FKEY = (function () {
  var k = '';
  try {
    var m = /[#&]k=([A-Za-z0-9_-]{16,64})/.exec(location.hash);
    if (m) {
      k = m[1];
      try { sessionStorage.ft8uaKey = k; } catch (e) {}
      history.replaceState(null, '', location.pathname + location.search);
    } else {
      try { k = sessionStorage.ft8uaKey || ''; } catch (e) {}
    }
  } catch (e) {}
  return k;
})();
function ukey() {
  if (FKEY) return FKEY;
  if (window.FT8UA_KEY) return (FKEY = window.FT8UA_KEY);
  try {
    if (window.ua2 && ua2.key) FKEY = ua2.key() || '';
  } catch (e) {}
  return FKEY;
}
(function () {
  var own = function (u) {
    u = String(u);
    return !/^[a-z][a-z0-9+.-]*:/i.test(u) || u.indexOf(location.origin + '/') === 0;
  };
  var op = XMLHttpRequest.prototype.open,
    sd = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function (m, u) {
    this._fk = own(u);
    return op.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function () {
    var k = this._fk && ukey();
    if (k) this.setRequestHeader('X-FT8UA-Key', k);
    return sd.apply(this, arguments);
  };
  if (window.fetch) {
    var f0 = window.fetch;
    window.fetch = function (u, o) {
      var k = typeof u === 'string' && own(u) && ukey();
      if (k) {
        o = o || {};
        var h = new Headers(o.headers || {});
        h.set('X-FT8UA-Key', k);
        o = Object.assign({}, o, { headers: h });
      }
      return f0.call(window, u, o);
    };
  }
})();
var S = {},
  $ = function (i) {
    return document.getElementById(i);
  },
  cur = 'air';
/* Піктограми (13.11): один стиль — контур 2 px, круглі кінці, колір — currentColor; замість емодзі, що різні на кожному телефоні */
var IC = {
  search: 'M10.5,4a6.5,6.5 0 1,0 0,13a6.5,6.5 0 1,0 0,-13M15.5,15.5L20,20',
  mail: 'M3.5,6h17v12h-17zM3.5,6.5l8.5,6.5 8.5,-6.5',
  globe:
    'M12,3a9,9 0 1,0 0,18a9,9 0 1,0 0,-18M3,12h18M12,3c2.5,2.5 3.8,5.5 3.8,9s-1.3,6.5 -3.8,9M12,3c-2.5,2.5 -3.8,5.5 -3.8,9s1.3,6.5 3.8,9',
  card: 'M3,6h18v12h-18zM6.5,10h6M6.5,13.5h4M15.5,9.5h2.5v3h-2.5z',
  pen: 'M4,20l1,-4.5L15.5,5a2.1,2.1 0 0,1 3,3L8,18.5zM13.5,7l3,3',
  map: 'M3,6.5l6,-2.5 6,2.5 6,-2.5v13.5l-6,2.5 -6,-2.5 -6,2.5zM9,4v13.5M15,6.5v13.5',
  sat: 'M7.5,7.5l3,-3 3,3 -3,3zM10.5,10.5l3,3M13.5,13.5l3,-3 3,3 -3,3zM4,4l3,3M17,17l3,3M5,15a4,4 0 0,0 4,4M5,11.5a7.5,7.5 0 0,0 7.5,7.5',
  erase: 'M8,20h12M5.5,14.5l8,-8 5,5 -6,6H9z',
  flag: 'M5,21V4M5,4h12l-2.5,4 2.5,4H5',
  ant: 'M12,11v10M9,21h6M12,11a1.5,1.5 0 1,0 0,-0.01M8.5,7.5a5,5 0 0,0 0,7M15.5,7.5a5,5 0 0,1 0,7M5.6,4.6a9,9 0 0,0 0,12.8M18.4,4.6a9,9 0 0,1 0,12.8'
};
function ic(n, c) {
  return '<svg class="ic' + (c ? ' ' + c : '') + '" viewBox="0 0 24 24" aria-hidden="true"><path d="' + IC[n] + '"/></svg>';
}
function h(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
    return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
  });
}
function relogin(gone) {
  if (location.pathname.indexOf('/d/') === 0 && !relogin.d) {
    relogin.d = 1;
    location.replace(gone ? '/' : '/?e=session'); // 401 — вхід закінчився (сторінка входу пояснює); gone — станція зникла надовго
  }
}
/* віддалено: станція не відповідає 3 хв — на сторінку входу. 21.11 (автор: «вибиває»): було 30 с — коротке перепідключення станції
   викидало на вхід, хоча сесія жива; тепер чекаємо (рядок «Перепідключаюсь… N с»), сторінка сама продовжить */ var LIVE_OK = Date.now();
/* W2: стан зв'язку зі станцією: ok — свіжий стан (у браузері — зелена крапка), re — немає відповіді понад 6 с («Перепідключаюсь…»),
   st — відповідь є, але час станції не йде понад 10 с («Дані застарілі»: програма на станції зависла чи спить) */
var LV = { utc: 0, utcAt: Date.now() };
function liveState() {
  var now = Date.now();
  if (now - LIVE_OK > 6000) return 're';
  if (S.utc && now - LV.utcAt > 10000) return 'st';
  return 'ok';
}
function liveShow() {
  var e = document.getElementById('live');
  if (!e) return;
  var st = liveState(),
    t =
      st === 're'
        ? 'Перепідключаюсь до станції… ' + Math.round((Date.now() - LIVE_OK) / 1000) + ' с'
        : st === 'st'
          ? 'Дані застарілі: станція не оновлюється ' + Math.round((Date.now() - LV.utcAt) / 1000) + ' с'
          : "Станція на зв'язку";
  e.className = st;
  e.style.display = st === 'ok' && !S.web ? 'none' : 'flex';
  e.title = T(t);
  var sp = e.querySelector('span');
  if (sp.textContent !== T(t)) sp.textContent = T(t);
}
setInterval(liveShow, 1000);
function liveBad() {
  if (Date.now() - LIVE_OK > 180000) relogin(true);
}
/* S3: дії (команди, налаштування) — лише POST; GET — тільки читання */
function chg(u) {
  return /^api\/(cmd|mapclear|qslbg|impstop|openurl)\b/.test(u) || /^api\/dev\?.*\b(on|rec|reply)=/.test(u) || /^api\/logsum\?.*\bftset=/.test(u);
}
// Зовнішня адреса однаково на всіх платформах: окремо від екрана програми, щоб завжди було куди повернутися.
// ПК — системний браузер (у вікні програми немає «Назад»); телефон — оболонка відкриває браузер сама; веб і сайт — нова вкладка.
function extOpen(u) {
  if (S.plat === 'desk') api('api/openurl?u=' + encodeURIComponent(u), function (r) { if (r && r.ok === false) toast(r.msg || 'Не вдалося відкрити браузер'); });
  else if (S.plat === 'phone') location.href = u;
  else window.open(u, '_blank', 'noopener');
}
function api(u, cb, tmo) {
  var x = new XMLHttpRequest();
  x.open(chg(u) ? 'POST' : 'GET', u);
  x.timeout = tmo || 15000; // 27.11: «Тест CAT» з перебором швидкостей — довше

  x.onerror = x.ontimeout = liveBad;
  x.onload = function () {
    if (x.status === 401) {
      relogin();
      return;
    }
    if (x.status >= 500 || x.status === 0) {
      liveBad();
      return;
    }
    LIVE_OK = Date.now();
    if (x.status === 403) {
      // аудит UX 17.11: з сайту TX/АВТО/CQ без дозволу мовчки не спрацьовували (тіло — текст, не JSON)
      toast(
        /^tx/.test(x.responseText)
          ? 'Передачу з інтернету не дозволено — власник вмикає її на станції: Опції → Віддалений доступ'
          : 'Через мережу недоступно — лише на самій станції'
      );
      return;
    }
    try {
      cb && cb(JSON.parse(x.responseText));
    } catch (e) {}
  };
  x.send();
}
// ---- English (1.0 «Мова інтерфейсу»): словник ua2_en.json; перекладається все, що з'являється на екрані
var L10N = null,
  L10N_RE = /[А-Яа-яЇїІіЄєҐґ]/,
  L10N_FLAG = /^((?:\uD83C[\uDDE6-\uDDFF]){2}\s*)([\s\S]+)$/;
function tr1(t) {
  var x = L10N.x[t];
  if (x != null) return x;
  var c = L10N.c[t];
  if (c) return c;
  var cn = t.match(/^(\S[\s\S]*?)(\s+\d+(?:\s*…)?)$/); // «Німеччина 16», «Болгарія 6 …» (рядок «Чують за 15 хв»)
  if (cn && L10N.c[cn[1]]) return L10N.c[cn[1]] + cn[2];
  var cl = t.match(/^(\*?[A-Z0-9/<>]+) викликає ([A-Z0-9/<>]+(?: \S+)?)$/); // «*DL3MIB викликає SP1PMS JN57» (ефір)
  if (cl && L10N.x['викликає']) return cl[1] + ' ' + L10N.x['викликає'] + ' ' + cl[2];
  var f = t.match(L10N_FLAG);
  if (f) {
    var r = tr1(f[2]);
    return r == null ? null : f[1] + r;
  }
  var g = t.match(/^([⚠✓✗●]\s*)([\s\S]+)$/);
  if (g) {
    var r1 = tr1(g[2]);
    return r1 == null ? null : g[1] + r1;
  }
  var nums = t.match(/\d+(?:[.,]\d+)?/g);
  if (nums) {
    var v = L10N.t[t.replace(/\d+(?:[.,]\d+)?/g, '#')];
    if (v != null) {
      var i = 0;
      return v.replace(/#/g, function () {
        return nums[i++] || '';
      });
    }
  }
  if (/[:.]$/.test(t)) {
    var r2 = tr1(t.slice(0, -1));
    if (r2 != null) return r2 + t.slice(-1);
  } else {
    var r3 = L10N.x[t + ':'];
    if (r3 != null) return r3.replace(/:$/, '');
    r3 = L10N.x[t + '.'];
    if (r3 != null) return r3.replace(/\.$/, '');
  }
  var o = t.match(/^(.+?)(ська|цька|зька) обл\.?$/);
  if (o) return lat(o[1] + o[2]) + ' obl.';
  return null;
}
function lat(s) {
  var m = {
    'а': 'a',
    'б': 'b',
    'в': 'v',
    'г': 'h',
    'ґ': 'g',
    'д': 'd',
    'е': 'e',
    'є': 'ie',
    'ж': 'zh',
    'з': 'z',
    'и': 'y',
    'і': 'i',
    'ї': 'i',
    'й': 'i',
    'к': 'k',
    'л': 'l',
    'м': 'm',
    'н': 'n',
    'о': 'o',
    'п': 'p',
    'р': 'r',
    'с': 's',
    'т': 't',
    'у': 'u',
    'ф': 'f',
    'х': 'kh',
    'ц': 'ts',
    'ч': 'ch',
    'ш': 'sh',
    'щ': 'shch',
    'ь': '',
    'ю': 'iu',
    'я': 'ia',
    "'": ''
  };
  return s.replace(/[\s\S]/g, function (c) {
    var l = c.toLowerCase(),
      r = m[l];
    if (r == null) return c;
    return c !== l && r ? r.charAt(0).toUpperCase() + r.slice(1) : r;
  });
}
var L10N_PRE = null;
function T(s, d) {
  if (!L10N || s == null) return s;
  s = String(s);
  if (!L10N_RE.test(s)) return s;
  var t = s.trim(),
    i = s.indexOf(t),
    lead = s.slice(0, i),
    tail = s.slice(i + t.length);
  var r = tr1(t);
  if (r != null) return lead + r + tail;
  d = d || 0;
  if (d > 8) return s;
  var g = t.match(/^([\s\S]*?)(\s+[›▾ⓘ])$/);
  if (g) return lead + T(g[1], d + 1) + g[2] + tail;
  if (!L10N_PRE) {
    L10N_PRE = Object.keys(L10N.x)
      .filter(function (k) {
        return k.length > 6 && /[:.]$/.test(k);
      })
      .sort(function (a, b) {
        return b.length - a.length;
      });
  }
  for (var k = 0; k < L10N_PRE.length; k++) {
    var q = L10N_PRE[k];
    if (t.length > q.length && t.lastIndexOf(q, 0) === 0 && /\s/.test(t.charAt(q.length)))
      return lead + L10N.x[q] + T(t.slice(q.length), d + 1) + tail;
  }
  var SEPS = [/(\s*·\s*)/, /(\n+)/, /(\s+—\s+)/, /(→\s+)/, /(\.\s+)/, /(:\s+)/, /(,\s+)/, /(\s*\(\s*|\s*\)\s*)/, /(«|»)/],
    p = [t];
  for (var z = 0; z < SEPS.length && p.length < 2; z++) p = t.split(SEPS[z]);
  if (p.length < 2) return s; // лише цілі фрази: без перекладу слово за словом (K15)
  return (
    lead +
    p
      .map(function (x, j) {
        return j % 2 ? x : T(x, d + 1);
      })
      .join('') +
    tail
  );
}
function trNode(n) {
  if (n.nodeType === 3) {
    var v = n.nodeValue;
    if (n._tr === v || !L10N_RE.test(v)) return;
    var r = T(v);
    n._tr = r;
    if (r !== v) n.nodeValue = r;
    return;
  }
  if (n.nodeType !== 1 || n.tagName === 'SCRIPT' || n.tagName === 'STYLE' || n.tagName === 'TEXTAREA') return;
  if (n.placeholder && L10N_RE.test(n.placeholder)) n.placeholder = T(n.placeholder);
  if (n.title && L10N_RE.test(n.title)) n.title = T(n.title);
  if (n.tagName === 'INPUT' && n.readOnly && L10N_RE.test(n.value)) n.value = T(n.value);
  for (var c = n.firstChild; c; c = c.nextSibling) trNode(c);
}
function l10nOn() {
  if (L10N || window._l10nLoading) return;
  window._l10nLoading = 1;
  api('ua2_en.json', function (d) {
    L10N = d;
    document.documentElement.lang = 'en';
    trNode(document.body);
    new MutationObserver(function (ms) {
      ms.forEach(function (m) {
        if (m.type === 'characterData') trNode(m.target);
        else if (m.type === 'attributes') {
          var e = m.target, v = e.getAttribute(m.attributeName); // підказки, змінені після показу (напр. «Пароль QRZ (збережено)»)
          var r = v && L10N_RE.test(v) ? T(v) : v;
          if (r !== v) e.setAttribute(m.attributeName, r); // без перекладу — не чіпаємо (інакше нескінченний цикл)
        } else m.addedNodes.forEach(trNode);
      });
    }).observe(document.body, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ['placeholder', 'title'] });
    var ft = CanvasRenderingContext2D.prototype.fillText;
    CanvasRenderingContext2D.prototype.fillText = function (t) {
      arguments[0] = T(t);
      return ft.apply(this, arguments);
    };
    var mt = CanvasRenderingContext2D.prototype.measureText;
    CanvasRenderingContext2D.prototype.measureText = function (t) {
      return mt.call(this, T(t));
    };
    var cf = window.confirm;
    window.confirm = function (t) {
      return cf(T(t));
    };
  });
}
function saveBlob(b, name) {
  var a = document.createElement('a');
  a.href = URL.createObjectURL(b);
  a.download = name;
  document.body.appendChild(a);
  a.click();
  setTimeout(function () {
    URL.revokeObjectURL(a.href);
    a.remove();
  }, 1000);
  toast('Завантажено: ' + name);
}
function toast(t) {
  if (!t) return;
  t = T(t);
  var e = $('toast');
  e.textContent = t;
  e.classList.toggle('up', !!document.querySelector('.dim.on')); // 21.11 (автор): відкрите вікно — сповіщення вгорі, не поверх його кнопок
  e.style.display = 'block';
  clearTimeout(e._t);
  e._t = setTimeout(function () {
    e.style.display = 'none';
  }, 2500);
}
function cmd(c, q) {
  api('api/cmd?c=' + c + (q || ''), function (r) {
    if (r && r.msg) toast(r.msg);
    if (r && r.url) location.href = r.url; // 29.11: файл (Cabrillo) — браузер завантажує
    poll();
  });
}
function uaBack() {
  var o = [].filter.call(document.querySelectorAll('.dim'), function (d) {
    return d.classList.contains('on');
  });
  if (!o.length) return false;
  var z = o.sort(function (a, b) {
    return (+getComputedStyle(b).zIndex || 0) - (+getComputedStyle(a).zIndex || 0);
  })[0];
  if (z.id === 'dQuit') {
    quitCancel();
    return true;
  }
  if (z.id === 'dQd') {
    qdDone();
    return true;
  }
  if (z.id === 'dTune') {
    tuneStop();
    return true;
  }
  if (z.id === 'dQc') {
    qbStop();
    return true;
  }
  z.classList.remove('on');
  return true;
}
function close_() {
  document.querySelectorAll('.dim').forEach(function (d) {
    d.classList.remove('on');
  });
}
var WIDE = false;
function vis(x) {
  return cur === x || (WIDE && (x === 'air' || x === 'call') && (cur === 'air' || cur === 'call'));
}
function navSync() {
  document.body.classList.toggle('pair', WIDE && (cur === 'air' || cur === 'call'));
  document.querySelectorAll('.nav a').forEach(function (x) {
    x.classList.toggle('on', vis(x.dataset.s));
  });
  document.querySelectorAll('.scr').forEach(function (x) {
    x.classList.toggle('on', vis(x.id.slice(2)));
  });
}
// ПК (широкий екран): ОДИН спільний верх над «Ефіром» і «Викликом» — як на телефоні, лише ширше (рішення автора 13.11):
// верх «Виклику» виноситься над обома колонками, у нього переходить кнопка RX; смітник чистить обидва списки. На телефоні — як було.
var UNI = null;
function uniTop() {
  var app = $('app'),
    c = $('s-call'),
    rx = $('rx'),
    au = $('auto');
  if (!UNI) UNI = c.querySelector('.top');
  if (!UNI) return;
  var tr = UNI.querySelector('.cb');
  if (WIDE) {
    if (UNI.parentNode !== app) {
      app.insertBefore(UNI, $('s-air'));
      UNI.classList.add('uni');
      au.parentNode.insertBefore(rx, au);
      tr.onclick = function () {
        cmd('clear');
        cmd('clearmine');
      };
    }
  } else if (UNI.parentNode === app) {
    c.insertBefore(UNI, c.firstChild);
    UNI.classList.remove('uni');
    $('s-air').querySelector('.top .row').appendChild(rx);
    tr.onclick = function () {
      cmd('clearmine');
    };
  }
}
function wideChk() {
  var sc = window.screen ? Math.max(screen.width || 0, screen.height || 0) : 0;
  var w = window.innerWidth > 900 && (!sc || sc > 900); // ширше 900 px — широка розкладка (рішення автора 15.11, 09:51); вигляд елементів — як на телефоні
  // 19.11: Chrome «Версія для ПК» на телефоні дає вікно ~980 px — екран телефона вузький, тож розкладка лишається телефонна
  if (w === WIDE) return;
  WIDE = w;
  document.body.classList.toggle('wide', w);
  navSync();
  uniTop();
  if (cur === 'opt' && OPT && OPT.sections) renderOpts();
  if (S.utc) render();
}
window.addEventListener('resize', wideChk);
document.querySelectorAll('.nav a').forEach(function (a) {
  a.onclick = function () {
    cur = a.dataset.s;
    navSync();
    document.querySelectorAll('.band').forEach(function (b) {
      b._f = false;
    });
    if (cur === 'opt') loadOpts();
    if (cur === 'log') logLoad();
    if (cur === 'map') setTimeout(showMap, 30);
    render();
  };
});
function bandHtml() {
  var b = (S.band || '').split(' ');
  if (b.length < 3) return h(S.band || '—');
  var m = b[0].replace('m', ' м').replace('c м', ' см');
  return '<b>' + h(m) + '</b><span class="fq">' + h(b[1].replace('.', ',').slice(0, 6) + ' ' + b[2]) + '</span><i>▼</i>';
}
function fit(b) {
  if (!b.offsetWidth) return false;
  var f = 16;
  b.style.fontSize = 'calc(' + f + 'px*var(--fz))';
  while (b.scrollWidth > b.clientWidth && f > 10) {
    f -= 0.5;
    b.style.fontSize = 'calc(' + f + 'px*var(--fz))';
  }
  return true;
}
window.addEventListener('resize', function () {
  document.querySelectorAll('.band').forEach(fit);
});
function levelText() {
  return S.lvl == null ? 'Рівень входу: немає звуку' : 'Рівень входу: ' + S.lvl + ' дБ';
}
function devOff() {
  if (confirm('Вимкнути тестовий ефір? Тестові QSO буде видалено з журналу.'))
    api('api/dev?on=0', function () {
      toast('Тестовий ефір вимкнено');
      poll();
    });
}
function infoTap() {
  if (S.vox) {
    openVox();
    return;
  }
  openLamp();
}
var LC = { 0: 'var(--ok)', 1: 'var(--ac)', 2: 'var(--errtx)' }; // лампа: кольори з палітри теми (ua2.css)
// колір діапазону, читабельний на тлі теми (WCAG ≥ 4,5:1): c — #RRGGBB, base — тло, a — домішка c у тлі, tg — потрібний контраст (4,5); темніше в Полі, світліше в Шеку
function rdC(c, base, a, tg) {
  var P = function (x) {
      return [parseInt(x.substr(1, 2), 16), parseInt(x.substr(3, 2), 16), parseInt(x.substr(5, 2), 16)];
    },
    Lu = function (v) {
      return v.reduce(function (s, x, i) {
        x /= 255;
        x = x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
        return s + x * [0.2126, 0.7152, 0.0722][i];
      }, 0);
    };
  if (!/^#[0-9a-f]{6}$/i.test(c || '')) return c;
  var f = P(c),
    b0 = P(base),
    bg = b0.map(function (x, i) {
      return x * (1 - (a || 0)) + f[i] * (a || 0);
    }),
    lb = Lu(bg),
    to = lb > 0.18 ? 0 : 255,
    k = 0,
    g = f;
  for (; k <= 1; k += 0.05) {
    g = f.map(function (x) {
      return Math.round(x + (to - x) * k);
    });
    var l = Lu(g);
    if ((Math.max(l, lb) + 0.05) / (Math.min(l, lb) + 0.05) >= (tg || 4.5)) break;
  }
  return k ? 'rgb(' + g.join(',') + ')' : c;
}
function isPole() {
  return document.documentElement.dataset.theme === 'pole';
}
function cssV(n) {
  return getComputedStyle(document.documentElement).getPropertyValue(n).trim();
}
function lampHtml() {
  var L = S.lamp || { lv: 0, t: '' };
  if (!L.lv || !L.t || lampLv() < L.lv) return '<span class="ld" style="color:' + LC[lampLv()] + '">●</span>  '; // «без трансивера»: лампа не червоніє через трансивер і звук
  var blink = L.lv == 2 && Math.floor(Date.now() / 1000) % 2 == 1;
  return '<span class="lp lv' + (L.lv == 2 ? 2 : 1) + (blink ? ' bl' : '') + '">⚠ ' + h(L.t) + '</span>  ';
}
function lineBg() {
  var L = { lv: lampLv() };
  return L.lv == 2 ? 'var(--errbg)' : L.lv == 1 ? 'var(--acbg)' : '';
}
function plural(n) {
  var a = n % 100,
    b = n % 10;
  if (a >= 11 && a <= 14) return 'станцій';
  if (b == 1) return 'станція';
  if (b >= 2 && b <= 4) return 'станції';
  return 'станцій';
  return 'повідомлень';
}
function localT() {
  var d = new Date();
  return 'Місцевий ' + d.toTimeString().substr(0, 8);
}
function openLamp() {
  var L = S.lamp || { chk: [] };
  $('lampB').innerHTML = (L.chk || [])
    .map(function (k) {
      return (
        '<div class="lk2"><span style="color:' +
        LC[k[0]] +
        '">' +
        (k[0] == 0 ? '✓' : '●') +
        '</span>  ' +
        h(k[1]) +
        ': <span' +
        (k[0] > 0 ? ' style="color:' + LC[k[0]] + '"' : '') +
        '>' +
        h(k[2]) +
        '</span>' +
        (k[1] === 'Робота у фоні' && k[0] > 0 && window.ua2 && ua2.bgwork
          ? ' <button class="lkb" onclick="close_();bgWork()">Дозволити</button>'
          : '') +
        '</div>'
      );
    })
    .join('') +
    ((L.chk || []).some(function (k) { return k[0] > 0; })
      ? '<div class="lk2"><button class="lkb" onclick="close_();openGuide([\'Не декодує\', \'Not decoding\'])">Що робити — довідка</button></div>'
      : '');
  $('dLamp').classList.add('on');
}
var voxSeen = -1,
  voxB = 0;
try { // 19.11: перезавантаження сторінки (зміна мови) — не питати VOX удруге за той самий запит
  if (sessionStorage.voxSeen) voxSeen = +sessionStorage.voxSeen;
} catch (e) {}
function openVox() {
  if (!S.vox) return;
  voxB = S.vox.b;
  $('voxT').textContent = S.vox.t;
  var b = $('voxOk');
  b.disabled = true;
  setTimeout(function () {
    b.disabled = false;
  }, 2000);
  $('dVox').classList.add('on');
}
var crashSeen = 0;
function crashAns(v) {
  close_();
  api('api/cmd?c=crash&v=' + v, function (r) {
    if (r && r.msg) toast(r.msg);
  });
}
function voxOk() {
  close_();
  api('api/cmd?c=vox&b=' + voxB, function () {
    poll();
  });
}
function utc(ms) {
  var d = new Date(ms);
  return d.toISOString().substr(11, 8);
}
function row(m) {
  var cls = 'm' + (m.me ? ' me' : m.cq ? ' cq' : '');
  var db =
    m.snr >= -10
      ? 'color:var(--ac);font-weight:700'
      : m.snr >= -17
        ? 'color:var(--tx);font-weight:700'
        : 'color:var(--mut);font-weight:700';
  var tx = h(m.fr || m.txt),
    tc = (m.me ? ' hi' : m.own ? ' b own' : m.mine ? ' b' : '') + (m.cq && (m.tagA == 'вже є' || m.tagA == 'ПОВТОР') && !m.mine ? ' wkd' : ''); // 1.0: CQ станції, з якою вже є QSO на цьому діапазоні, — закреслено
  var a = m.ac ? (m.af ? h(m.af) + ' ' : '') + h(m.ac) + (m.ao ? ' <span class="ob">· ' + h(m.ao) + '</span>' : '') : '';
  var b = m.bc ? (m.bf ? h(m.bf) + ' ' : '') + h(m.bc) + (m.bo ? ' <span class="ob">· ' + h(m.bo) + '</span>' : '') : '';
  var tg = m.tagA
    ? '  <span class="tg' +
      (m.tagA == 'вже є' ? ' dup' : m.tagA == 'ПОВТОР' ? ' cdup' : m.tagA == 'сьогодні ще ні' ? ' tgdim' : m.tagA == 'нова країна' ? ' tgnew' : '') +
      '" title="' + h(T(m.tagA)) + '">' +
      h(m.tagA) +
      '</span>'
    : '';
  var ct = a && b ? (S.raw ? b + '  ·  ' + a + tg : a + tg + '  →  ' + b) : (a || b) + tg; // 22.11: «як в ефірі» — країни в порядку тексту (кого, хто)
  if (m.hm) ct += '<span class="hm" title="' + h(T(m.hm)) + '">● ' + h(m.hm) + '</span>'; // ПК: лише «●», текст — підказкою
  var lt = m.ms ? new Date(m.ms).toTimeString().substr(0, 8) : '';
  var hz = String(Math.round(m.hz));
  while (hz.length < 4) hz = '0' + hz;
  return (
    '<div class="' +
    cls +
    '" data-k="' +
    h(m.k) +
    '" data-c="' +
    h(m.from || '') +
    '"><span class="sq">' +
    (m.sq == null ? '' : h(m.sq)) +
    '</span><span class="db" style="' +
    db +
    '">' +
    h(m.snr) +
    '</span><span class="dt">' +
    h(m.dt) +
    '</span><span class="fq">' +
    hz +
    '</span><span class="tx' +
    tc +
    '">' +
    tx +
    (m._n > 1 ? ' <span class="rep">×' + +m._n + '</span>' : '') +
    '</span>' +
    '<div class="l2"><span class="ut" title="' + h(lt) + '">' +
    h(m.t) +
    '<small>' +
    lt +
    '</small></span><span class="ct">' +
    ct +
    '</span><span class="ds">' +
    (m.dist && m.dist != '0 км' ? h(m.dist) : '') +
    '</span></div></div>'
  );
}
// 1.0 BandSep: між повідомленнями різних частот — лінія з написом «40 м · 7,074 FT8» над першим повідомленням нової частоти
function bandSep(m) {
  var mhz = (m.bh / 1e6).toFixed(m.bh % 1000 ? 4 : 3).replace('.', ',');
  return '<div class="bsep"><span>' + h(String(m.bd || '').replace('m', ' м')) + ' · ' + mhz + '</span></div>';
}
function list(id, a) {
  var e = $(id);
  a = a || [];
  if (id == 'listC') {
    var b = [];
    a.forEach(function (m) {
      var p = b[b.length - 1];
      if (p && p.mine && m.mine && p.txt === m.txt && p.bh === m.bh) {
        p._n = (p._n || 1) + 1;
      } else b.push(Object.assign({}, m));
    });
    a = b;
  } // свої однакові передачі підряд — один рядок «×N»
  var html = '';
  for (var i = 0; i < a.length; i++) {
    html += row(a[i]);
    var nx = a[i + 1];
    if (nx && a[i].bh && nx.bh && a[i].bh !== nx.bh) html += bandSep(a[i]);
  }
  if (e._h !== html) {
    var at = e.scrollTop;
    e.innerHTML = html;
    e._h = html;
    e.scrollTop = at;
  }
}
// Вибір цілі: на сенсорному екрані — лише свайп вправо по рядку (випадковий дотик під час гортання не кличе станцію); мишею — клік
var TMV = 0,
  TM0 = null;
document.addEventListener(
  'touchstart',
  function (e) {
    var t = e.touches[0];
    TM0 = [t.clientX, t.clientY];
  },
  { passive: true, capture: true }
);
document.addEventListener(
  'touchmove',
  function (e) {
    if (!TM0) return;
    var t = e.touches[0];
    if (Math.abs(t.clientX - TM0[0]) > 10 || Math.abs(t.clientY - TM0[1]) > 10) TMV = Date.now();
  },
  { passive: true, capture: true }
);
function tapMoved() {
  return Date.now() - TMV < 600;
} // палець рухався (гортання) — це не вибір
var SW = null,
  SWT = 0;
document.addEventListener(
  'touchstart',
  function (ev) {
    var r = ev.target.closest('.m');
    SWT = Date.now();
    if (!r || !r.closest('#listA,#listC') || ev.touches.length !== 1) {
      SW = null;
      return;
    }
    var t = ev.touches[0];
    SW = { r: r, x: t.clientX, y: t.clientY, t: Date.now(), h: false };
  },
  { passive: true }
);
document.addEventListener(
  'touchmove',
  function (ev) {
    if (!SW) return;
    var t = ev.touches[0],
      dx = t.clientX - SW.x,
      dy = t.clientY - SW.y;
    if (!SW.h && Math.abs(dy) > 14 && Math.abs(dy) > Math.abs(dx)) {
      SW.r.style.transform = '';
      SW = null;
      return;
    }
    if (dx > 8 && Math.abs(dx) > Math.abs(dy)) {
      SW.h = true;
      SW.r.style.transition = 'none';
      SW.r.style.transform = 'translateX(' + Math.min(dx, 120) + 'px)';
      SW.r.style.boxShadow = dx > 70 ? 'inset 4px 0 0 var(--ac)' : '';
    }
  },
  { passive: true }
);
document.addEventListener(
  'touchend',
  function (ev) {
    SWT = Date.now();
    if (!SW) return;
    var r = SW.r,
      t = ev.changedTouches[0],
      dx = t.clientX - SW.x,
      dy = t.clientY - SW.y,
      ok = SW.h && dx > 70 && Math.abs(dy) < 45;
    r.style.transition = 'transform .18s';
    r.style.transform = '';
    r.style.boxShadow = '';
    if (ok) cmd('call', '&k=' + encodeURIComponent(r.dataset.k));
    else if (!SW.h && Math.abs(dx) < 10 && Math.abs(dy) < 10 && Date.now() - SW.t < 500) toast('Щоб викликати — проведіть по рядку вправо');
    SW = null;
  },
  { passive: true }
);
// 27.11 (тестер): текст не виділяється — позивний копіюємо правою кнопкою (на телефоні — довгим дотиком)
document.addEventListener('contextmenu', function (ev) {
  var r = ev.target.closest && ev.target.closest('[data-c]');
  if (!r || !r.dataset.c) return;
  ev.preventDefault();
  copyText(r.dataset.c, 'Скопійовано: ' + r.dataset.c);
});
document.addEventListener('click', function (ev) {
  if (Date.now() - SWT < 900) return;
  var r = ev.target.closest('.m');
  if (r && r.closest('#listA,#listC')) cmd('call', '&k=' + encodeURIComponent(r.dataset.k));
});
function render() {
  if (!S.utc) return;
  openShow();
  document.querySelectorAll('.band').forEach(function (b) {
    var t = bandHtml();
    if (b._t !== t || !b._f) {
      b._t = t;
      b.innerHTML = t;
      b._f = fit(b);
    }
  });
  var lv = S.lvl == null ? 0 : Math.max(0, Math.min(100, (S.lvl + 60) * 1.7));
  document.querySelectorAll('.lvl i').forEach(function (i) {
    i.style.height = lv + '%';
  });
  $('rx').className = 'pill' + (S.rx ? ' on' : '');
  $('auto').className = 'pill' + (S.auto ? (S.act ? ' on' : ' half') : ''); // Ж1: АВТО без передачі — лише рамка, не «світиться» як робота
  $('tx').className = 'pill' + (S.tx ? ' tx' : S.act ? ' ready' : '');
  document.body.classList.toggle('dev', !!S.dev);
  if (window.ua2 && S.ks !== window._ks) {
    window._ks = S.ks;
    try {
      ua2.keep(!!S.ks);
    } catch (e) {}
  }
  var lh = lampHtml(),
    ew = S.dev ? 'ТЕСТОВИЙ ЕФІР  ·  ' : '',
    bg = lineBg();
  var tail = S.dec ? 'декодування…' : S.rx ? 'прийом' : 'прийом вимкнено';
  if (S.ndec > 0) tail += '  ·  ' + S.ndec + ' ' + plural(S.ndec) + ' у циклі';
  $('infoA').style.background = bg;
  $('infoC').style.background = bg;
  // 1.0 TopBar: у «Ефірі» другий рядок — місцевий час; у «Виклику» — місцевий час і підсумок доби (видно, скільки вміщається)
  $('infoA').innerHTML = lh + ew + 'UTC ' + utc(S.utc) + (S.ndec > 0 ? '  ·  Сер. зсув: ' + h(S.cdt) + ' с' : '') + '  ·  ' + tail;
  $('infoC').innerHTML =
    lh +
    ew +
    '<span class="nw">UTC ' + // 19.11 (автор): «UTC … · передача в циклі N» не рветься посеред фрази — переходить на рядок цілим
    utc(S.utc) +
    '  ·  передача в циклі ' +
    S.seq +
    '</span>' +
    (WIDE ? '  ·  ' + tail : '') +
    '<br>' +
    localT() +
    (S.dl ? '  ·  ' + h(S.dl) : '');
  // веб-версія (локальна мережа чи сайт): як 1.0 — смужка «Встановлено» без вікна; трансивер може бути далеко, програма не наполягає
  document.body.classList.toggle('voxw', !!(S.web && S.vox));
  if (S.web && S.vox) $('voxwT').innerHTML = '<b>VOX</b> · трансивер на <span>' + h(S.vox.t.replace(/\s+·\s+USB$/, '')) + '</span>?';
  if (S.vox && S.vox.seq !== voxSeen) {
    var first = voxSeen < 0 && S.vox.seq == 0;
    voxSeen = S.vox.seq;
    try { sessionStorage.voxSeen = voxSeen; } catch (e) {}
    if (!S.web && (!first || S.vox.seq > 0)) openVox();
  }
  /* передреліз, п. 1: минулий запуск упав — один раз спитати згоду на автозвіт (лише на самому пристрої) */
  if (S.crashAsk && S.crashAsk !== crashSeen && !S.web) {
    crashSeen = S.crashAsk;
    $('dCrash').classList.add('on');
  }
  cycDraw(); // колір і фаза смужки циклу — cycDraw (ua2_live.js): за слотом, а не за поточним PTT
  $('cntA').textContent = S.msgs && S.msgs.length ? 'У циклі ' + (S.ndec || 0) + ' · усього ' + S.msgs.length : 'Текст';
  if (cur == 'log' && S.qs !== window._lqs) {
    window._lqs = S.qs;
    logLoad();
  }
  if (vis('air')) list('listA', S.msgs);
  if (vis('call')) list('listC', S.mycall);
  var txl = S.tx ? 'ПЕРЕДАЧА' : S.act ? 'НАСТУПНА ПЕРЕДАЧА' : 'ПЕРЕДАЧУ ВИМКНЕНО',
    txc = S.target && S.target != 'CQ' && S.tc ? '<span class="txc">' + h(S.tf || '') + ' ' + h(S.tc) + '</span>' : '';
  if (S.ct) txc += '<span class="ctb">' + ic('flag') + ' ' + h(S.ct) + '</span>';
  /* змагання: «UKR · № 0013 · 12 QSO» */ if ($('txs')._v !== txl + txc) {
    $('txs')._v = txl + txc;
    $('txs').innerHTML = h(txl) + txc;
  } // дрібно країна й прапор кореспондента$('txs').style.color=S.tx?'var(--red)':'';
  var tw = $('txw'), tt = S.target && S.target != 'CQ' ? S.target : 'загальний виклик';
  tw.textContent = tt + ' · ' + S.txhz + ' Гц';
  if (tw.scrollWidth > tw.clientWidth + 1 && !(S.target && S.target != 'CQ')) tw.textContent = 'CQ · ' + S.txhz + ' Гц'; // великий шрифт: коротко, без обрізання
  var f = S.fn || [],
    c = f.filter(function (x) {
      return x.cur;
    })[0];
  $('txm').textContent = c ? c.m : f[0] ? f[0].m : '—';
  var names = { 6: 'Виклик', 1: 'Локатор', 2: 'Рапорт', 3: 'R+рапорт', 4: 'RR73', 5: '73' },
    o = [6, 1, 2, 3, 4, 5];
  $('steps').innerHTML = o
    .map(function (k) {
      return (
        '<button class="' +
        (S.order == k || (c && c.o == k) ? 'on' : '') +
        '" title="F' +
        (o.indexOf(k) + 1) +
        "\" onclick=\"cmd('fn','&o=" +
        k +
        '\')">' +
        names[k] +
        '</button>'
      );
    })
    .join('');
  $('spU').textContent = 'UTC ' + utc(S.utc);
  $('spD').textContent = 'Декодування: ' + (S.decMs != null ? S.decMs + ' мс' : '—');
  $('spF').textContent =
    (S.bandHz / 1e6).toFixed(S.bandHz % 1000 ? 4 : 3).replace('.', ',') + ' МГц (' + (S.band || '').split(' ')[0].replace('m', ' м') + ')';
}

/* F1: швидкі клавіші (ПК, веб) як у WSJT-X: Esc — стоп передачі (і автопілота; відкрите вікно — спершу закрити), F1–F6 — крок передачі
   (F1 Виклик, F2 Локатор, F3 Рапорт, F4 R+рапорт, F5 RR73, F6 73 — у порядку кнопок кроків). Під час введення тексту — не діють. */
var FKEYS = { F1: 6, F2: 1, F3: 2, F4: 3, F5: 4, F6: 5 };
document.addEventListener('keydown', function (e) {
  var t = e.target,
    typing = t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.isContentEditable);
  if (e.key === 'Escape') {
    if (uaBack()) return;
    e.preventDefault();
    cmd('stop');
    return;
  }
  if (
    !typing &&
    (e.key === 'Enter' || e.key === ' ') &&
    t &&
    t.tagName !== 'BUTTON' &&
    t.tagName !== 'A' &&
    t !== document.body &&
    t.onclick
  ) {
    e.preventDefault();
    t.click();
    return;
  } // клавіатура: Enter/пробіл — як дотик
  if (!typing && (e.key === 'Enter' || e.key === ' ') && t && t.matches && t.matches('.nav a')) {
    e.preventDefault();
    t.click();
    return;
  }
  if (typing || e.ctrlKey || e.altKey || e.metaKey) return;
  var o = FKEYS[e.key];
  if (o == null) return;
  e.preventDefault();
  cmd('fn', '&o=' + o);
}); // те саме, що кнопка кроку
/* C2: рядок «Чують за 15 хв: …» (з ядра, S.open) */
function openShow() {
  var t = S.open || '';
  ['openA', 'openC'].forEach(function (id) {
    var e = $(id);
    if (!e) return;
    e.classList.toggle('on', !!t);
    if (e._t !== t) {
      e._t = t;
      e.innerHTML = t ? ic('ant') + ' ' + h(T(t)) : '';
    }
  });
}
function openGo() {
  try {
    MAP.heard = true;
    localStorage.setItem('ua_heard', '1');
  } catch (e) {}
  var a = document.querySelector('.nav a[data-s=map]');
  a && a.click();
}
