/* FT8UA 2.0 · ua2_live.js — Живе: звуки, опитування стану, лінія циклу, спектр, вікна ?view=, сесія, вимкнення. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* ---- звуки (1.0 веб: ті самі 5 наборів) — на телефоні не звучать, як 1.0 */
var AC = null,
  lastCs = -1,
  lastQs = -1,
  lastQl = -1;
function ac() {
  if (!AC) AC = new (window.AudioContext || window.webkitAudioContext)();
  if (AC.state == 'suspended') AC.resume();
  return AC;
}
function tn(t0, f, d, v, bell, f2) {
  var a = ac(),
    o = a.createOscillator(),
    g = a.createGain();
  o.type = 'sine';
  o.frequency.setValueAtTime(f, t0);
  if (f2) o.frequency.linearRampToValueAtTime(f2, t0 + d);
  g.gain.setValueAtTime(0.0001, t0);
  g.gain.exponentialRampToValueAtTime(v, t0 + 0.008);
  g.gain.exponentialRampToValueAtTime(0.0001, t0 + (bell ? d : d - 0.004));
  o.connect(g);
  g.connect(a.destination);
  o.start(t0);
  o.stop(t0 + d + 0.02);
}
// ті самі 5 наборів, що й у додатку; ev 0 — мене кличуть, 1 — QSO
function playSnd(set, ev) {
  try {
    if (!set) return;
    var t = ac().currentTime + 0.02,
      q = ev == 1;
    if (set == 1) {
      if (q) {
        tn(t, 880, 0.12, 0.25);
        tn(t + 0.15, 1320, 0.18, 0.25);
      } else {
        tn(t, 1320, 0.1, 0.25);
        tn(t + 0.13, 880, 0.1, 0.25);
      }
    } else if (set == 2) {
      if (q) {
        tn(t, 660, 0.09, 0.22, 0, 990);
        tn(t + 0.11, 990, 0.16, 0.22, 0, 1480);
      } else {
        tn(t, 1180, 0.12, 0.22, 0, 780);
        tn(t + 0.16, 1180, 0.12, 0.22, 0, 780);
      }
    } else if (set == 3) {
      var dit = 0.06,
        code = q ? '- ..-' : '..--..',
        p = 0;
      for (var i = 0; i < code.length; i++) {
        var ch = code[i];
        if (ch == ' ') {
          p += dit * 2;
          continue;
        }
        var d = ch == '-' ? dit * 3 : dit;
        tn(t + p, 700, d, 0.22);
        p += d + dit;
      }
    } else if (set == 4) {
      if (q) {
        tn(t, 1046, 0.6, 0.25, 1);
        tn(t + 0.14, 1568, 0.6, 0.2, 1);
      } else tn(t, 1568, 0.5, 0.25, 1);
    } else {
      tn(t, q ? 1800 : 1400, 0.025, 0.18);
      if (q) tn(t + 0.07, 2200, 0.025, 0.15);
    }
  } catch (e) {}
}
document.addEventListener(
  'click',
  function () {
    try {
      if (!window.ua2) ac();
    } catch (e) {}
  },
  { once: true }
);
function alerts(s) {
  if (s.cs != null) {
    if (lastCs >= 0 && s.cs > lastCs && s.wb) {
      playSnd(s.snd, 0);
      toast((s.cf ? s.cf + ' — ' : '') + 'вас кличуть');
    }
    lastCs = s.cs;
  }
  if (s.qs != null) {
    if (lastQl >= 0 && s.ql > lastQl && s.wb) {
      playSnd(s.snd, 1);
      toast('QSO записано в журнал');
    }
    if (s.ql != null) lastQl = s.ql;
    if (lastQs >= 0 && s.qs > lastQs) {
      if (cur == 'map' && MAP.data) loadMapData();
    }
    lastQs = s.qs;
  }
}

/* ---- дії журналу в опціях (1.0: утримання 2 с для небезпечних дій) */
function openDxcc() {
  api('api/dxcc', function (r) {
    if (!r) return;
    var x =
      '<div class="big">Країн: ' +
      +r.worked +
      ' · підтверджено: ' +
      +r.conf +
      '</div><div class="nt">Для диплома DXCC потрібно 100 підтверджених країн' +
      (r.ver ? '\nДовідник префіксів cty.dat: ' + h(r.ver) : '') +
      '</div><div class="rw h"><span>Діапазон</span><span>країн</span><span>підтв.</span></div>';
    (r.bands || []).forEach(function (b) {
      x += '<div class="rw"><span>' + h(b.b) + '</span><span>' + +b.w + '</span><span>' + +b.c + '</span></div>';
    });
    if ((r.un || []).length)
      x += '<div class="uh">Ще не підтверджено (' + r.un.length + '):</div><div class="ul">' + r.un.map(h).join(', ') + '</div>';
    var dh = document.querySelector('#dDx h3');
    if (dh && dh.dataset.t0) dh.textContent = dh.dataset.t0;
    $('dxB').innerHTML = x;
    close_();
    $('dDx').classList.add('on');
  });
}
function openPin() {
  $('pinA').value = '';
  $('pinB').value = '';
  $('pinS').checked = false;
  pinShow(false);
  pinChk();
  $('dPin').classList.add('on');
}
// 21.11 (автор: дизайн вікна пароля): підписи полів, одне «показати» на обидва, перевірка наживо, «Зберегти» — лише коли все виконано
function pinShow(on) {
  $('pinA').type = $('pinB').type = on ? 'text' : 'password';
}
function pinChk() {
  var a = $('pinA').value,
    b = $('pinB').value,
    l = a.length >= 8 && a.length <= 64 && a.trim() === a,
    m = l && a === b;
  $('pinL').className = l ? 'ok' : '';
  $('pinL').textContent = (l ? '✓ ' : '○ ') + T('Від 8 символів');
  $('pinM').className = m ? 'ok' : '';
  $('pinM').textContent = (m ? '✓ ' : '○ ') + T('Паролі збігаються');
  $('pinOk').disabled = !m;
}
function pinSave() {
  var a = $('pinA').value,
    b = $('pinB').value;
  if (a.length < 8 || a.length > 64 || a.trim() !== a) {
    toast('Пароль — від 8 до 64 символів, без пробілів на початку й у кінці');
    return;
  }
  if (a !== b) {
    toast('Паролі не збігаються');
    return;
  }
  $('pinA').value = '';
  $('pinB').value = '';
  $('dPin').classList.remove('on');
  var x = new XMLHttpRequest();
  x.open('POST', 'api/remote/pin');
  x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
  x.onload = function () {
    try {
      var r = JSON.parse(x.responseText);
      if (r.msg) toast(r.msg);
    } catch (e) {}
    if ($('dDev').classList.contains('on')) openDev();
    else loadOpts();
  };
  x.send('pin=' + encodeURIComponent(a));
}
function openQrz() {
  api('api/qrz', function (r) {
    if (!r || !r.ok) {
      toast((r && r.msg) || 'QRZ недоступний');
      return;
    }
    $('qU').value = r.u || '';
    $('qP').value = '';
    $('qP').placeholder = r.hp ? 'Пароль QRZ (збережено)' : 'Пароль QRZ';
    $('qK').value = '';
    $('qK').placeholder = r.hk ? 'Ключ API логбука (збережено …' + r.kt + ')' : "Ключ API логбука (необов'язково)";
    $('dQrz').classList.add('on');
  });
}
function qrzPost(b) {
  var x = new XMLHttpRequest();
  x.open('POST', 'api/qrz');
  x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
  x.onload = function () {
    try {
      var r = JSON.parse(x.responseText);
      if (r.msg) toast(r.msg);
    } catch (e) {}
    loadOpts();
    setTimeout(loadOpts, 4000);
    setTimeout(loadOpts, 12000);
  };
  x.send(b);
}
function qrzSave() {
  var b =
    'u=' +
    encodeURIComponent($('qU').value.trim()) +
    '&p=' +
    encodeURIComponent($('qP').value) +
    '&k=' +
    encodeURIComponent($('qK').value.trim());
  $('qP').value = '';
  $('qK').value = '';
  close_();
  qrzPost(b);
}
function qrzOff() {
  $('qP').value = '';
  $('qK').value = '';
  close_();
  qrzPost('a=off');
}
function optCmd(k) {
  api('api/cmd?c=' + k, function (r) {
    if (r && r.ask) {
      holdConfirm(r.ask, r.text, r.btn, function () {
        api('api/cmd?c=' + k + '&go=1', function (x) {
          if (x && x.msg) toast(x.msg);
          loadOpts();
        });
      });
    } else {
      if (r && r.msg) toast(r.msg);
      if (r && r.ok && /^contest(show|hide)$/.test(k)) {
        if (k === 'contestshow') secTogOpen('contest');
        if ($('dDev').classList.contains('on')) openDev();
        loadOpts();
      }
    }
  });
} /* змагання: показати/сховати розділ — одразу оновити Опції */
function holdConfirm(t, txt, btn, act) {
  $('hdT').textContent = t;
  $('hdB').textContent = txt;
  var b = $('hdGo'),
    tm = null;
  b.textContent = btn + ' — утримайте';
  b.style.opacity = 1;
  function down(e) {
    e.preventDefault();
    b.style.opacity = 0.5;
    tm = setTimeout(function () {
      close_();
      act();
    }, 2000);
  }
  function up() {
    b.style.opacity = 1;
    if (tm) {
      clearTimeout(tm);
      tm = null;
    }
  }
  b.onmousedown = down;
  b.ontouchstart = down;
  b.onmouseup = b.onmouseleave = b.ontouchend = b.ontouchcancel = up;
  b.onclick = function () {
    if (!tm) toast('Утримайте кнопку 2 с');
  };
  $('dHold').classList.add('on');
}
function impUp(inp) {
  var f = inp.files[0];
  if (!f) return;
  var fd = new FormData();
  fd.append('file1', f);
  toast('Імпортую ' + f.name + '…');
  var x = new XMLHttpRequest();
  x.open('POST', 'importLogData');
  x.onload = function () {
    toast(x.responseText.replace(/<[^>]*>/g, '').slice(0, 160));
    inp.value = '';
    impWatch();
  };
  x.send(fd);
}
function impWatch() {
  var t = setInterval(function () {
    if (S.impPct >= 100 || S.impPct < 0) {
      clearInterval(t);
      if (S.impMsg) toast(S.impMsg);
      if (cur === 'log') logLoad();
    } else toast('Імпорт: ' + S.impPct + '%');
  }, 1500);
}
// лінія циклу — крок 1 с (17.11). Плавна (linear) на телефоні тримала ~1 ядро:
// WebView перемальовує кожен кадр (S24: 103 % ядра проти 29 % з кроком 1 с і ~20 % без смужки).
// Положення ставить таймер на межі кроку прямо від годинника станції (не CSS-анімація з від'ємною затримкою: коли смужка
// ховалась — display:none при перемиканні вкладок, — браузер скасовував анімацію, а після показу запускав її з тією самою
// затримкою, тобто зі старою фазою; смужка відставала на час, поки була схована).
// Колір — за слотом, а не за PTT: слот передачі червоний від 0 до 100 %, а не лише поки звучить сигнал
// (FT8 ~12,6 с з 15, FT4 ~5 с з 7,5 — далі смужка ставала синьою ще до кінця слоту).
var CYC = { off: null, slot: 0, txN: null, n: null, pred: false, t: 0 };
function cycSync() {
  try {
    if (!S || !S.utc || !S.slot) return;
    var off = S.utc - (S._at || Date.now());
    if (CYC.off === null || CYC.slot !== S.slot || (Math.abs(off - CYC.off) >= 250 && !(S._rtt > 1500))) { // Н5: повільна відповідь (сайт) — оцінка неточна, лишаємо попередню
      CYC.off = off;
      CYC.slot = S.slot;
    }
    if (S.tx) CYC.txN = Math.floor((Date.now() + CYC.off) / CYC.slot); // PTT у цьому слоті — слот червоний до кінця
    cycDraw();
  } catch (e) {}
}
function cycDraw() {
  if (typeof CYC === 'undefined' || !CYC.slot) return; // ще не було відповіді стану
  clearTimeout(CYC.t);
  var now = Date.now() + CYC.off,
    n = Math.floor(now / CYC.slot),
    ph = now - n * CYC.slot,
    st = Math.max(1, Math.round(CYC.slot / 1000)), // кроків на слот: FT8 — 15 по 1 с, FT4 — 8 по ~0,94 с
    sm = CYC.slot / st,
    k = Math.min(st - 1, Math.floor(ph / sm)),
    tx;
  if (CYC.n !== n) { // новий слот: «це слот передачі» (TX увімкнено і парність слоту = S.seq) — фіксуємо на початку; TX, увімкнений посеред слоту, вже початий слот не фарбує
    CYC.n = n;
    CYC.pred = !!(S && S.act && S.seq != null && n % 2 === +S.seq);
  }
  tx = !!((CYC.pred && S.act) || CYC.txN === n); // TX вимкнули до початку сигналу — синій; PTT у цьому слоті — червоний до кінця
  var x = 'translateX(' + ((k / st) * 100 - 100).toFixed(3) + '%)';
  ['cycA', 'cycC'].forEach(function (id) {
    var e = $(id),
      i = e && e.querySelector('i');
    if (!i) return;
    if (i._x !== x) {
      i.style.transform = x;
      i._x = x;
    }
    e.classList.toggle('tx', tx);
  });
  CYC.t = setTimeout(cycDraw, (k + 1) * sm - ph + 15); // наступна межа кроку
}
document.addEventListener('visibilitychange', function () {
  if (!document.hidden) cycDraw(); // фонова вкладка: таймери пригальмовані — при поверненні одразу правильна фаза
});
var lgShown = 0;
var noteSeen = -1,
  PLB = 0,
  THP = null;
/* людина торкалась екрана — для «Вимикати, якщо нікого не чути» */
var TOUCH = 0;
['pointerdown', 'keydown', 'wheel'].forEach(function (e) {
  window.addEventListener(
    e,
    function () {
      TOUCH = 1;
    },
    { passive: true, capture: true }
  );
});
function poll() {
  if (PLB && Date.now() - PLB < 3000) return;
  PLB = Date.now();
  var t0 = PLB;
  var tu = TOUCH;
  TOUCH = 0;
  api('api/state?v=' + (document.hidden ? 0 : 1) + (tu ? '&u=1' : ''), function (s) { // 29.11: v — екран видно (сповіщення ОС на ПК — лише коли не видно)
    PLB = 0;
    var t1 = Date.now();
    s._rtt = t1 - t0;
    s._at = Math.round((t0 + t1) / 2); // Н5 (23.11): час ядра — на середину запиту, а не на прихід відповіді (через сайт затримка до секунд)
    if (s.utc !== LV.utc) {
      LV.utc = s.utc;
      LV.utcAt = Date.now();
    }
    S = s;
    cycSync();
    document.body.classList.toggle('web', !!s.web);
    if (s.plat && document.body.dataset.plat !== s.plat) document.body.dataset.plat = s.plat;
    if (s.lgMiss > 0 && !lgShown && !s.web) {
      lgShown = 1;
      $('lgB').textContent =
        'В автокопії «Завантаження/FT8UA/<позивний>/ft8ua_log.adi» на ' +
        s.lgMiss +
        " зв'язків більше, ніж у журналі. Автокопію не перезаписано. Повернути відсутні зв'язки з неї? Записи, які вже є в журналі, не дублюються.";
      $('dLg').classList.add('on');
    }
    if (s.en) l10nOn();
    var tp = !!s.pole;
    /* програма — своя тема; веб — тема вебу станції */ if (tp !== THP) {
      THP = tp;
      document.documentElement.dataset.theme = tp ? 'pole' : '';
      try {
        localStorage.setItem('ua2_theme', tp ? 'pole' : '');
      } catch (x) {}
    }
    if (UAV && !UAV.done) setTimeout(uaViewGo, 600);
    try {
      sessCheck(s);
    } catch (x) {}
    if (noteSeen < 0) noteSeen = s.noteSeq || 0;
    else if ((s.noteSeq || 0) > noteSeen) {
      noteSeen = s.noteSeq;
      toast(s.note);
    }
    alerts(s);
    render();
  });
}
wideChk();
setInterval(poll, 500);
poll();
function volShow(v) {
  $('volH').textContent = 'Рівень вихідного сигналу ' + v + ' %';
  wedge(v);
}
function openVol() {
  var v = S.vol == null ? 50 : S.vol;
  $('volR').value = v;
  volShow(v);
  $('dVol').classList.add('on');
}
function wedge(v) {
  v = +v;
  $('volW').setAttribute('points', '0,10 ' + v + ',' + (10 - v / 10) + ' ' + v + ',10'); // клин росте вправо: більше — вище
  var r = $('volR');
  r.style.background = 'linear-gradient(90deg,var(--ac) 0,var(--ac) ' + v + '%,#5A5A5A ' + v + '%,#5A5A5A 100%)';
}
$('volR').addEventListener('input', function () {
  volShow(this.value);
});
function bandName(b) {
  return b.replace('cm', ' см').replace('m', ' м');
}
function openBands() {
  api('api/bands', function (r) {
    var html = '',
      last = null,
      p = r.prop || {},
      dl = cssV('--dlg');
    html +=
      '<div class="prop" onclick="propInfo(this.dataset.x)" data-x="' +
      h(p.explain || '') +
      '"><b style="color:' +
      h(rdC(p.col, dl, 0, 5.2)) +
      '">' +
      h(p.title) +
      '  ⓘ</b>' +
      (p.now ? '<div class="l1">' + h(p.now) + '</div>' : '') +
      (p.solar ? '<div class="l2">' + h(p.solar) + '</div>' : '') +
      (p.more ? '<div class="l2">' + h(p.more) + '</div>' : '') +
      '</div>';
    r.list.forEach(function (x) {
      if (x.band !== last) {
        last = x.band;
        var dc = x.qq == 2 ? 'var(--ac)' : x.qq == 1 ? 'var(--tx2)' : 'var(--mut)';
        html +=
          '<div class="bg"><b style="color:' +
          h(rdC(x.col, dl)) +
          ';min-width:64px">● ' +
          h(bandName(x.band)) +
          '</b>' +
          (x.q
            ? '<span class="q2" style="color:' +
              (x.qq == 2 ? 'var(--ac)' : 'var(--tx)') +
              '"><span style="color:' +
              dc +
              '">●</span> ' +
              h(x.q) +
              '</span>'
            : '') +
          '<span class="n">' +
          h(x.cnt || '') +
          '</span></div>';
      }
      var cur = x.hz == r.cur;
      html +=
        '<div class="bi' +
        (cur ? ' cur' : '') +
        "\" onclick=\"if(tapMoved())return;cmd('band','&i=" +
        +x.i +
        '\');close_()">' +
        (x.hz / 1e6).toFixed(x.hz % 1000 ? 4 : 3).replace('.', ',') +
        ' МГц<span class="md">' +
        h(x.mode) +
        '</span>' +
        (x.ct ? '<span class="md">змагання</span>' : '') +
        (x.main ? '<span class="st">★</span>' : '') +
        '</div>';
    });
    html += '<div class="src">' + h(r.src || '').replace(/\n/g, '<br>') + '</div>';
    $('bandB').innerHTML = html;
    $('bandB').scrollTop = 0;
    $('dBand').classList.add('on');
  });
} // 1.0: список відкривається згори, з підсумком прохідності
function propInfo(x) {
  $('piB').textContent = x;
  $('dPi').classList.add('on');
} // 1.0 BandDialog: «Сонце й магнітне поле», OK
function openSteps() {
  var f = S.fn || [];
  $('stepB').innerHTML =
    f
      .map(function (x) {
        return '<div class="bi' + (x.cur ? ' cur' : '') + "\" onclick=\"cmd('fn','&o=" + +x.o + '\');close_()">' + h(x.m) + '</div>';
      })
      .join('') || '—';
  $('dSteps').classList.add('on');
}
// водоспад
var wf = $('wf'),
  wx = wf.getContext('2d'),
  wseq = 0,
  pal = [];
(function () {
  for (var i = 0; i < 256; i++) {
    var t = i / 255,
      r,
      g,
      b;
    if (t < 0.25) {
      r = 0;
      g = 0;
      b = Math.round(255 * t * 4 * 0.6);
    } else if (t < 0.5) {
      r = 0;
      g = Math.round(255 * (t - 0.25) * 4);
      b = Math.round(153 + 102 * (t - 0.25) * 4);
    } else if (t < 0.75) {
      r = Math.round(255 * (t - 0.5) * 4);
      g = 255;
      b = Math.round(255 * (1 - (t - 0.5) * 4));
    } else {
      r = 255;
      g = Math.round(255 * (1 - (t - 0.75) * 4));
      b = 0;
    }
    pal.push([r, g, b]);
  }
})();
var WFT = [], WFTw = 0, WFTh = 0; /* Д1w: часи намальованих рядків водоспаду, зверху вниз */
var WFL = null,
  SPL = null,
  SPA = null;
/* 1.0: над водоспадом шкала 0…3000 Гц і крива спектра (жовта з заливкою) */
function spDraw(s) {
  var c = $('spc'),
    dpr = window.devicePixelRatio || 1;
  if (c.width !== Math.round(c.clientWidth * dpr)) {
    c.width = Math.round(c.clientWidth * dpr);
    c.height = Math.round(c.clientHeight * dpr);
  }
  var g = c.getContext('2d'),
    W = c.width,
    H = c.height,
    n = s.length;
  g.fillStyle = '#000';
  g.fillRect(0, 0, W, H);
  if (!SPA || SPA.length !== n) {
    SPA = new Float32Array(n);
    for (var i = 0; i < n; i++) SPA[i] = s.charCodeAt(i);
  } else for (i = 0; i < n; i++) SPA[i] = SPA[i] * 0.6 + s.charCodeAt(i) * 0.4;
  var top = H * 0.36,
    fl = WFL || 0;
  g.font = Math.round(11.5 * dpr * (window.FZ || 1)) + 'px sans-serif';
  g.fillStyle = '#9E9E9E';
  g.strokeStyle = '#5A5A5A';
  g.lineWidth = dpr;
  g.textBaseline = 'alphabetic';
  for (var f = 0; f <= 3000; f += 500) {
    var x = (f / 3000) * W,
      t = f == 3000 ? '3000 Гц' : '' + f;
    g.textAlign = f == 0 ? 'left' : f == 3000 ? 'right' : 'center';
    g.fillText(t, f == 0 ? x + 2 * dpr : f == 3000 ? W - 2 * dpr : x, top - 8 * dpr);
    g.beginPath();
    g.moveTo(x, top - 5 * dpr);
    g.lineTo(x, top - 1 * dpr);
    g.stroke();
  }
  g.beginPath();
  g.moveTo(0, H);
  for (i = 0; i < n; i++) {
    var y = H - 1 * dpr - Math.max(0, Math.min(1, (SPA[i] - fl + 2) / 28)) * (H - top);
    g.lineTo((i / (n - 1)) * W, y);
  }
  g.lineTo(W, H);
  g.closePath();
  g.fillStyle = 'rgba(245,184,58,0.18)';
  g.fill();
  g.beginPath();
  for (i = 0; i < n; i++) {
    y = H - 1 * dpr - Math.max(0, Math.min(1, (SPA[i] - fl + 2) / 28)) * (H - top);
    i ? g.lineTo((i / (n - 1)) * W, y) : g.moveTo(0, y);
  }
  g.strokeStyle = '#F5B83A';
  g.lineWidth = 1.6 * dpr;
  g.stroke();
  // як у WSJT-X: червоні «ворота» частоти передачі на шкалі (ширина сигналу FT8 50 Гц / FT4 83 Гц), без лінії через водоспад
  var th = (window.S && S.txhz) || 0;
  if (th > 0) {
    var bw = /FT4/.test(S.band || '') ? 83 : 50,
      x1 = (th / 3000) * W,
      x2 = ((th + bw) / 3000) * W,
      yb = top + 2 * dpr,
      yh = yb + 7 * dpr;
    g.strokeStyle = '#FF3B30';
    g.lineWidth = 2 * dpr;
    g.beginPath();
    g.moveTo(x1, yh);
    g.lineTo(x1, yb);
    g.lineTo(x2, yb);
    g.lineTo(x2, yh);
    g.stroke();
  }
}
/* один запит за раз: через сайт відповідь іде 0,1–0,3 с, нові запити не накопичуються і рядки не дублюються */ var WFB = 0;
function wfTap(e) {
  var el = e.currentTarget,
    r = el.getBoundingClientRect();
  if (!r.width) return;
  var hz = Math.round((((e.clientX - r.left) / r.width) * 3000) / 5) * 5;
  hz = Math.max(200, Math.min(2900, hz));
  api('api/cmd?c=txhz&hz=' + hz, function (x) {
    if (x && x.ok) {
      S.txhz = hz;
      toast('Частота передачі ' + hz + ' Гц');
      try {
        if (SPL) spDraw(SPL);
      } catch (_) {}
    } else if (x && x.msg) toast(x.msg);
  });
} // 1.0: торкнутися спектра/водоспаду — частота передачі
setTimeout(function () {
  ['spc', 'wf'].forEach(function (id) {
    var c = $(id);
    if (c && !c._tap) {
      c._tap = 1;
      c.addEventListener('click', wfTap);
    }
  });
}, 0);
function wfPoll() {
  if (cur != 'spec') return;
  if (WFB && Date.now() - WFB < 3000) return;
  WFB = Date.now();
  api('api/spec?since=' + wseq, function (r) {
    WFB = 0;
    if (wseq > 0 && r.seq != null && r.seq < wseq) {
      WFT = [];
      wseq = 0; /* програму перезапущено (лічильник рядків знову з 0) — наступний запит з початку, інакше водоспад стоїть, доки новий лічильник не дожене старий */
      return;
    }
    if (wf.width !== wf.clientWidth || wf.height !== wf.clientHeight) {
      wf.width = wf.clientWidth;
      wf.height = wf.clientHeight;
      /* 14.11: порожнє поле — кольором тла шуму (як у WSJT-X), а не чорним */
      var p0 = pal[17];
      wx.fillStyle = 'rgb(' + p0[0] + ',' + p0[1] + ',' + p0[2] + ')';
      wx.fillRect(0, 0, wf.width, wf.height);
    }
    var W = wf.width,
      H = wf.height;
    if (!W || !H) return; /* поле згорнуто (поворот, прихована панель) — не малюємо, без помилок canvas кожні 100 мс */
    if (wf.width !== WFTw || wf.height !== WFTh) { WFT = []; WFTw = wf.width; WFTh = wf.height; } /* полотно очищено — часи рядків теж */
    (r.rows || []).forEach(function (b64, ri) {
      var s = atob(b64),
        a = [];
      for (var i = 0; i < s.length; i += 4) a.push(s.charCodeAt(i));
      a.sort(function (p, q) {
        return p - q;
      });
      /* 14.11 (автор: «синева плаває», чорна смуга, червоні смуги): рядки без звуку (рівні, без шуму — програма у фоні, пауза)
         не малюємо і не даємо їм збивати рівень тла — інакше після паузи кілька секунд усе червоне */
      if (!a.length || a[a.length - 1] - a[0] < 3) return;
      wx.drawImage(wf, 0, 1);
      var img = wx.createImageData(W, 1);
      var fl = a[Math.floor(a.length * 0.3)];
      WFL = WFL == null ? fl : WFL * 0.95 + fl * 0.05; // 14.11: рівень тла — плавніше, без «плавання» кольорів
      for (var x = 0; x < W; x++) {
        var k = Math.floor((x * s.length) / W),
          v = s.charCodeAt(k) - WFL,
          c = Math.max(0, Math.min(255, Math.round((v + 2) * 8.5)));
        var p = pal[c];
        img.data[x * 4] = p[0];
        img.data[x * 4 + 1] = p[1];
        img.data[x * 4 + 2] = p[2];
        img.data[x * 4 + 3] = 255;
      }
      wx.putImageData(img, 0, 0);
      SPL = s;
      if (r.rt && r.rt[ri]) { WFT.unshift(r.rt[ri]); if (WFT.length > H) WFT.length = H; } /* Д1w: час намальованого рядка (зверху — новіший) */
    });
    WFR = { seq: r.seq, now: r.now, sl: r.sl, at: Date.now(), marks: r.marks || [] };
    wfOver();
    if (false) {
      wx.font = Math.round(10.5 * (window.FZ || 1)) + 'px sans-serif';
      wx.textBaseline = 'middle';
      var lh = Math.round(13 * (window.FZ || 1)),
        box = [];
      r.marks
        .filter(function (m) {
          return !(m.s < wseq && wseq > 0);
        })
        .sort(function (a, b) {
          return a.hz - b.hz;
        })
        .forEach(function (m) {
          var y0 = r.seq - m.s,
            x = Math.max(2, Math.min(W - 4, (m.hz / 3000) * W));
          if (y0 < 0 || y0 > H) return;
          var t = m.t,
            tw = wx.measureText(t).width;
          if (x + tw > W) x = W - tw - 2;
          var y = y0,
            k = 0;
          while (
            k < 12 &&
            box.some(function (q) {
              return x < q[0] + q[2] + 4 && q[0] < x + tw + 4 && Math.abs(q[1] - y) < lh;
            })
          ) {
            y += lh;
            k++;
          }
          box.push([x, y, tw]);
          wx.lineWidth = 3;
          wx.strokeStyle = 'rgba(0,0,0,.75)';
          wx.strokeText(t, x, y + 6);
          wx.fillStyle = m.k == 2 ? '#FF6B6B' : m.k == 1 ? '#9CFF7A' : '#FFFFFF';
          wx.fillText(t, x, y + 6);
        });
    }
    wseq = r.seq;
    if (SPL) spDraw(SPL);
  });
}
setInterval(wfPoll, 100);
/* Робота у фоні (телефон): системне вікно Android, далі — екран виробника; через 3 с оновити Опції */
function bgWork() {
  try {
    if (window.ua2 && ua2.bgwork) {
      ua2.bgwork();
      setTimeout(function () {
        loadOpts();
      }, 3000);
      setTimeout(function () {
        loadOpts();
      }, 12000);
      return;
    }
  } catch (e) {}
  toast('Налаштовується лише на самому телефоні');
}

/* 1.0 Session: позивний змінили на інший — питання «Змінити позивний?» (Ні — повернути; Змінити — нова сесія) */
var SESS_ASKED = '';
function sessCheck(s) {
  if (!s.sess || s.web) {
    if (!s.sess) SESS_ASKED = '';
    return;
  }
  if (SESS_ASKED === s.sess) return;
  SESS_ASKED = s.sess;
  $('sessT').textContent = s.sessAsk || s.sess;
  close_();
  $('dSess').classList.add('on');
}
function sessNo() {
  $('dSess').classList.remove('on');
  api('api/cmd?c=sessno', function (r) {
    if (r && r.msg) toast(r.msg);
    loadOpts && loadOpts();
  });
}
function sessYes() {
  $('dSess').classList.remove('on');
  api('api/cmd?c=sessadopt&now=1', function (r) {
    if (r && r.msg) toast(r.msg);
  });
}

/* ?view=day|qsl|qslday|dxcc|sum|… — пряме посилання на одне вікно 2.0 (без екрана) */
var UAV = (function () {
  try {
    var q = {};
    location.search
      .replace(/^\?/, '')
      .split('&')
      .forEach(function (p) {
        var k = p.split('=');
        if (k[0]) q[decodeURIComponent(k[0])] = decodeURIComponent(k[1] || '');
      });
    return q.view ? q : null;
  } catch (e) {
    return null;
  }
})();
if (UAV) {
  document.body.classList.add('vo');
  ['dDay', 'dQsl', 'dDx', 'dQnt', 'dHold', 'dCal'].forEach(function (i) {
    var e = $(i);
    if (e) e.classList.add('vok');
  });
  var voSeen = 0;
  setInterval(function () {
    var on = !!document.querySelector('.dim.on');
    if (on) {
      voSeen = 1;
      $('voE').classList.remove('on');
    } else if (voSeen && !$('voE').classList.contains('on')) {
      $('voE').classList.add('on');
      try {
        window.close();
      } catch (e) {}
    }
  }, 400);
}
function uaViewGo() {
  if (!UAV || UAV.done) return;
  UAV.done = 1;
  var v = UAV.view,
    d = /^\d{8}$/.test(UAV.d || '') ? UAV.d : new Date().toISOString().slice(0, 10).replace(/-/g, '');
  if (v === 'day') openDay(d);
  else if (v === 'qsl' || v === 'qslday') {
    api('api/log?' + (v === 'qsl' ? 'id=' + (+UAV.id || 0) : 'd=' + d), function (r) {
      LOG = (r && r.list) || [];
      if (!LOG.length) {
        toast(v === 'qsl' ? 'Цього QSO в журналі немає' : 'За ' + fmtD(d) + ' QSO в журналі немає');
        return;
      }
      if (v === 'qsl') logQsl(LOG[0].id);
      else qslDay(LOG, d);
    });
  } else if (v === 'qslprev') qslPreview();
  else if (v === 'dxcc') openDxcc();
  else if (v === 'sum') openSum(UAV.ft8 === '1' ? 1 : 0);
  else if (v === 'qslbg') qslBgChooser();
  else if (v === 'report') openHelp();
}
/* 1.0 «QSL-картки за день»: усі картки доби одна під одною; торкання — відкрити картку для збереження */
function qslDay(L, d) {
  qslInfo(function (I) {
    if (!QBGI) {
      toast('Спершу оберіть шаблон QSL-картки');
      return;
    }
    var o = '';
    L.slice()
      .reverse()
      .forEach(function (q, i) {
        var c = qslRender(
          I,
          { call: q.call, date: q.date, time: q.time, freq: q.freq, mode: q.mode, sent: q.sent, band: q.band, test: q.cm === 'ТЕСТ' },
          QBGI
        );
        o +=
          '<div style="margin:0 0 14px"><img data-id="' +
          q.id +
          '" src="' +
          c.toDataURL('image/jpeg', 0.85) +
          '" style="width:100%;border-radius:10px;display:block;cursor:pointer"><div style="padding:6px 2px;color:var(--mut)"><b style="color:var(--tx)">' +
          h(q.call) +
          '</b> · ' +
          h(q.band || '') +
          '</div></div>';
      });
    var dh = document.querySelector('#dDx h3');
    if (dh) {
      dh.dataset.t0 = dh.dataset.t0 || dh.textContent;
      dh.textContent = 'QSL-картки за ' + fmtD(d) + ' (' + L.length + ')';
    }
    $('dxB').innerHTML = o;
    close_();
    $('dDx').classList.add('on');
    [].forEach.call($('dxB').querySelectorAll('img[data-id]'), function (im) {
      im.onclick = function () {
        logQsl(+im.dataset.id);
      };
    });
  });
}

/* «Вимкнути FT8UA» — лише утриманням кнопки 1,5 с (захист від випадкового натискання) */
var QT = null,
  QA = 0;
function openQuit() {
  $('quitN').textContent =
    S && S.web
      ? 'Програма на станції повністю вимкнеться: прийом, передача і віддалений доступ зупиняться. Увімкнути знову можна лише на самому пристрої.'
      : 'Прийом і передача зупиняться, програма повністю закриється і не працюватиме у фоні.';
  quitReset();
  $('dQuit').classList.add('on');
}
function quitReset() {
  if (QT) {
    cancelAnimationFrame(QT);
    QT = null;
  }
  QA = 0;
  $('quitP').style.width = '0';
}
function quitCancel() {
  quitReset();
  $('dQuit').classList.remove('on');
}
function quitStep() {
  var k = (Date.now() - QA) / 1500;
  $('quitP').style.width = Math.min(100, k * 100) + '%';
  if (k >= 1) {
    QT = null;
    $('quitH').querySelector('b').textContent = 'Вимикаю…';
    api('api/cmd?c=quit', function (r) {
      if (r && r.msg) toast(r.msg);
    });
    setTimeout(function () {
      document.body.innerHTML =
        '<div style="display:flex;height:100vh;align-items:center;justify-content:center;color:var(--tx2);font:16px sans-serif">FT8UA вимкнено</div>';
    }, 800);
    return;
  }
  QT = requestAnimationFrame(quitStep);
}
(function () {
  var b = document.getElementById('quitH');
  if (!b) return;
  function dn(e) {
    e.preventDefault();
    if (QT) return;
    QA = Date.now();
    QT = requestAnimationFrame(quitStep);
  }
  function up() {
    if (QT) quitReset();
  }
  b.addEventListener('pointerdown', dn);
  ['pointerup', 'pointerleave', 'pointercancel'].forEach(function (t) {
    b.addEventListener(t, up);
  });
  b.addEventListener('contextmenu', function (e) {
    e.preventDefault();
  });
})();
