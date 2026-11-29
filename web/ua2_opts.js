/* FT8UA 2.0 · ua2_opts.js — Опції: розділи, вибір, фільтри країн, перевірка трансивера, оформлення QSL-картки. Частина web/ua2.html: ядро вставляє файл на місце «#include» (порядок файлів = порядок виконання). */
/* ---- Опції */
// 29.11 (автор): кнопка під «Вимкнути FT8UA» — банка monobank
var DONATE = 'https://send.monobank.ua/jar/4Yi4WbL3bR';
var OPT = null;
function secOpen(id) {
  try {
    var v = localStorage.getItem('sec_' + id);
    return v == null ? id === 'station' : v === '1';
  } catch (e) {
    return id === 'station';
  }
}
var AT7 = [];
function autoTap7() {
  var t = Date.now();
  AT7 = AT7.filter(function (x) {
    return t - x < 4000;
  });
  AT7.push(t);
  if (AT7.length < 7) {
    if (AT7.length >= 4) toast('Ще ' + (7 - AT7.length));
    return;
  }
  AT7 = []; /* прихований розділ «Змагання»: 7 торкань по заголовку «Автопілот» (автор 13.11) */
  api('api/cmd?c=contestshow', function (r) {
    if (r && r.ok) {
      toast('Розділ «Змагання» відкрито — внизу Опцій');
      secTogOpen('contest');
      if (WIDE) {
        try {
          localStorage.setItem('osel', 'contest');
        } catch (e) {}
      }
      api('api/opts', function (o) {
        OPT = o;
        renderOpts();
        setTimeout(function () {
          var e = $('sb_contest');
          if (e) e.scrollIntoView({ block: 'center' });
        }, 100);
      });
    }
  });
}
function secTog(id) {
  if (
    id === 'auto' &&
    !(
      OPT &&
      OPT.sections.some(function (s) {
        return s.id === 'contest';
      })
    )
  )
    autoTap7();
  if (WIDE) {
    try {
      localStorage.setItem('osel', id);
    } catch (e) {}
    renderOpts();
    return;
  }
  var b = $('sb_' + id),
    on = !b.classList.contains('on');
  b.classList.toggle('on', on);
  $('sa_' + id).textContent = on ? '▾' : '▸';
  try {
    localStorage.setItem('sec_' + id, on ? '1' : '0');
  } catch (e) {}
  setTimeout(optScr, 0);
}
function optLabel(it) {
  var o = it.o || [];
  for (var i = 0; i < o.length; i++) if (String(o[i][0]) === String(it.v)) return o[i][1];
  return it.v || '—';
}
function optSet(k, v) {
  api('api/cmd?c=set&k=' + encodeURIComponent(k) + '&v=' + encodeURIComponent(v), function (r) {
    if (k === 'p.lang') {
      location.reload();
      return;
    }
    if (r && r.msg) toast(r.msg);
    if ($('dDev').classList.contains('on')) openDev();
    else loadOpts();
    poll();
  });
}
function optPick(si, ii) {
  var it = OPT.sections[si].items[ii],
    oo = it.o || [],
    big = oo.length > 40; // 21.11 (автор: «текст нерівномірно»): довгий список (трансивери) — пошук, групи за виробником, назва + протокол другим рядком
  $('chH').textContent = it.t;
  $('chD').classList.toggle('big', big);
  function row(o, j) {
    var m = /^(.*\S)\s+\(([^()]*)\)$/.exec(String(o[1])),
      n = m ? m[1] : String(o[1]);
    return (
      '<div class="bi' + (String(o[0]) === String(it.v) ? ' sel' : '') + (big ? ' b2' : '') + '" data-j="' + j + '"><span class="bn">' + h(n) + '</span>' +
      (big && m ? '<span class="bs">' + h(m[2]) + '</span>' : '') + '</div>'
    );
  }
  function draw(q) {
    q = (q || '').trim().toLowerCase();
    var out = '',
      grp = null;
    oo.forEach(function (o, j) {
      var t = String(o[1]);
      if (q && t.toLowerCase().indexOf(q) < 0) return;
      if (big) {
        var g = /^([A-Z0-9]{3,})\s/.exec(t),
          gn = g ? g[1] : grp === null ? '' : T('Інші'); // «Немає» на початку — без заголовка
        if (gn !== grp && !(gn === '' && grp === null)) {
          grp = gn;
          if (gn) out += '<div class="bh">' + h(gn) + '</div>';
        }
      }
      out += row(o, j);
    });
    $('chB').innerHTML = out || '<div class="bh">' + h(T('Нічого не знайдено')) + '</div>';
  }
  $('chQ').value = '';
  $('chQ').style.display = big ? '' : 'none';
  $('chQ').oninput = function () {
    draw(this.value);
  };
  draw('');
  $('chB').onclick = function (e) {
    var d = e.target.closest('.bi');
    if (!d) return;
    close_();
    optSet(it.k, it.o[+d.dataset.j][0]);
  };
  $('dCh').classList.add('on');
  var sel = $('chB').querySelector('.bi.sel');
  if (sel && sel.scrollIntoView) sel.scrollIntoView({ block: 'center' });
}
// Вибір кількох: приховані країни (як 1.0) і приховані континенти
var MC = null;
function openMc(si, ii) {
  var it = OPT.sections[si].items[ii];
  function go(list, sel, srch) {
    var cf = it.ty === 'cf',
      hu = it.k === 'x.hunt_dxcc';
    MC = { k: it.k, sep: cf ? '|' : ' ', list: list, sel: sel, cf: cf, hu: hu, was: Object.keys(sel).sort().join('|') };
    $('mcH').textContent = hu ? 'Полювання: країни' : cf ? 'Фільтр країн' : it.t;
    $('mcHint').style.display = hu ? 'none' : '';
    $('mcQ').value = '';
    $('mcQ').style.display = srch ? '' : 'none';
    $('mcCf').style.display = cf ? '' : 'none';
    $('mcR').style.display = cf ? 'none' : '';
    $('mcS').textContent = cf ? 'Готово' : 'Зберегти';
    mcDraw();
    $('dMc').classList.add('on');
  }
  if (it.ty === 'cf')
    api('api/countries' + (it.k === 'x.hunt_dxcc' ? '?k=hunt' : ''), function (r) {
      var s = {};
      (r.hidden || []).forEach(function (k) {
        s[k] = 1;
      });
      go(
        r.list
          .map(function (e) {
            return [e[0], (e[2] ? e[2] + '  ' : '') + e[1], e[3], e[1]];
          })
          .sort(function (a, b) {
            return (s[b[0]] ? 1 : 0) - (s[a[0]] ? 1 : 0) || a[3].localeCompare(b[3], 'uk'); // 29.11 (тестер): вибрані — на початку
          }),
        s,
        true
      );
    }); // 1.0: за абеткою (українською)
  else {
    var s = {};
    String(it.v || '')
      .split(/[ ,]+/)
      .forEach(function (k) {
        if (k) s[k] = 1;
      });
    go(
      (it.o || []).map(function (o) {
        return [o[0], o[1], o[0]];
      }),
      s,
      false
    );
  }
}
function mcDraw() {
  var q = ($('mcQ').value || '').toLowerCase(),
    o = '';
  if (MC.cf) $('mcN').textContent = (MC.hu ? 'Вибрано: ' : 'Приховано: ') + Object.keys(MC.sel).length;
  MC.list.forEach(function (e, j) {
    if (q && (e[1] + ' ' + e[2]).toLowerCase().indexOf(q) < 0) return;
    o +=
      '<div class="bi' +
      (MC.sel[e[0]] ? ' sel' : '') +
      '" data-j="' +
      j +
      '"><span>' +
      h(e[1]) +
      '</span><small>' +
      h(e[2]) +
      '</small></div>';
  });
  $('mcB').innerHTML = o || '<div style="opacity:.6;padding:8px">—</div>';
  $('mcB').onclick = function (ev) {
    var d = ev.target.closest('.bi');
    if (!d) return;
    var k = MC.list[+d.dataset.j][0];
    if (MC.sel[k]) delete MC.sel[k];
    else MC.sel[k] = 1;
    d.classList.toggle('sel', !!MC.sel[k]);
    if (MC.cf) $('mcN').textContent = (MC.hu ? 'Вибрано: ' : 'Приховано: ') + Object.keys(MC.sel).length;
    if ($('mcQ').value) { // 29.11 (тестер): після позначки з пошуку — пошук порожній і в фокусі, одразу наступна країна
      $('mcQ').value = '';
      mcDraw();
      $('mcQ').focus();
    }
  };
}
// 1.0 CountryFilter.showPrefixes: префікси через кому або пробіл
var PFK = 'x.prefixes';
function openPf(r, k) {
  PFK = k || 'x.prefixes';
  var hu = PFK === 'x.hunt_prefixes';
  $('pfH').textContent = hu ? 'Полювання: префікси' : 'Приховані префікси';
  $('pfT').textContent = hu
    ? 'Автопілот кличе й відповідає лише позивним із цими префіксами (і станціям вибраних країн). Через кому або пробіл.'
    : 'Позивні з цими префіксами не показуються, їх не кличуть і їм не відповідають. Через кому або пробіл.';
  $('pfI').value = r || '';
  $('dPf').classList.add('on');
  setTimeout(function () {
    try {
      $('pfI').focus();
    } catch (e) {}
  }, 50);
}
function pfSave(clear) {
  close_();
  optSet(PFK, clear ? '' : $('pfI').value);
}
function mcSave() {
  var v = MC.list
    .filter(function (e) {
      return MC.sel[e[0]];
    })
    .map(function (e) {
      return e[0];
    })
    .join(MC.sep);
  close_();
  optSet(MC.k, v);
}
function ctLabel(it) {
  var v = String(it.v || '').trim();
  return v ? 'Приховано: ' + v.split(/[ ,]+/).join(', ') : 'Не вибрано';
}
// Перевірка трансивера (1.0 RigTest): «Тест CAT», «PTT» — зелені/червоні; «Тон для налаштування» — вікно з відліком
/* 22.11 (тестер): кнопка «зависала» — api() не кличе відповідь при помилці/тайм-ауті; і червона не гасла. Тепер: 8 с без відповіді — «✗»,
   результат гасне через 10 с (можна натиснути ще раз) */
function rigTest(b, c, l) {
  if (b.disabled) return;
  b.disabled = true;
  b.textContent = l + ' …';
  b.className = '';
  clearTimeout(b._rt);
  var done = false,
    fin = function (ok, msg) {
      if (done) return;
      done = true;
      clearTimeout(b._rt);
      b.disabled = false;
      b.textContent = (ok ? '✓ ' : /^PTT через VOX/.test(msg || '') ? '' : '✗ ') + l;
      b.className = ok ? 'good' : /^PTT через VOX/.test(msg || '') ? '' : 'bad'; // VOX — не збій, а підказка: без червоного
      if (msg) toast(msg);
      b._rt = setTimeout(function () {
        b.textContent = l;
        b.className = '';
      }, 10000);
    };
  var wait = c === 'cattest' ? 30000 : 8000; // 27.11: «Тест CAT» без відповіді перебирає швидкості — до ~20 с
  b._rt = setTimeout(function () {
    fin(false, 'Немає відповіді від програми — перевірте порт і спробуйте ще раз');
  }, wait);
  api(
    'api/cmd?c=' + c,
    function (r) {
      fin(!!(r && r.ok), r && r.msg);
    },
    wait + 2000
  );
}
var TUNE = null;
function tuneOpen() {
  api('api/cmd?c=tune&v=1', function (r) {
    if (!r || !r.ok) {
      if (r && r.msg) toast(r.msg);
      return;
    }
    var vox = false;
    try {
      OPT.sections.forEach(function (s) {
        s.items.forEach(function (i) {
          if (i.k === 'w.ptt' && i.v === 'VOX') vox = true;
        });
      });
    } catch (e) {}
    TUNE = {
      end: Date.now() + 10000,
      vox:
        vox ||
        !OPT.sections.some(function (s) {
          return s.items.some(function (i) {
            return i.k === 'w.ptt';
          });
        })
    };
    $('tuH').textContent = 'Несуча ' + Math.round(S.txhz || 0) + ' Гц';
    $('dTune').classList.add('on');
    tuneTick();
  });
}
function tuneTick() {
  if (!TUNE) return;
  var left = Math.ceil((TUNE.end - Date.now()) / 1000);
  if (left <= 0) {
    tuneStop(true);
    return;
  }
  $('tuB').textContent =
    'Передача · ' +
    left +
    ' с\nГучність: ' +
    (S.vol == null ? '—' : S.vol) +
    '%\n\nВиставте гучність так, щоб ALC трансивера ледь ворушився, а потужність була потрібна.' +
    (TUNE.vox ? '\nPTT — VOX: передача вмикається від звуку.' : '');
  setTimeout(tuneTick, 250);
}
function tuneStop(done) {
  TUNE = null;
  $('dTune').classList.remove('on');
  if (!done) api('api/cmd?c=tune&v=0', function () {});
}
function copyLink(u) {
  copyText(u, 'Адресу скопійовано');
}
function copyText(u, msg) {
  if (!u) return;
  if (window.ua2 && ua2.copy) {
    ua2.copy(u);
    return;
  }
  try {
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(u).then(function () {
        toast(msg);
      });
      return;
    }
  } catch (e) {}
  var t = document.createElement('textarea');
  t.value = u;
  t.style.position = 'fixed';
  t.style.opacity = '0';
  document.body.appendChild(t);
  t.select();
  try {
    document.execCommand('copy');
    toast(msg);
  } catch (e) {
    toast(u);
  }
  document.body.removeChild(t);
}
var GPIN =
  '<svg class="gp" viewBox="0 0 24 24" onclick="cmd(\'gpsgrid\')"><path fill="#2F8CFF" d="M12 2a7 7 0 0 0-7 7c0 5.2 7 13 7 13s7-7.8 7-13a7 7 0 0 0-7-7zm0 9.5A2.5 2.5 0 1 1 12 6.5a2.5 2.5 0 0 1 0 5z"/></svg>';
function ibH(it) {
  return '<div class="ib" onclick="event.stopPropagation();helpDlg(this.dataset.h)" data-h="' + h(it.hl || it.h || it.t) + '">i</div>';
}
function helpDlg(t) {
  var p = String(t || '').split('\n'),
    hd = p.shift();
  while (p.length && !p[0].trim()) p.shift();
  $('hlpH').textContent = hd;
  $('hlpB').textContent = p.join('\n');
  $('dHlp').classList.add('on');
}
function rgOpts(k, v, o) {
  return (
    '<div class="rgx">' +
    o
      .map(function (x) {
        return (
          '<label onclick="event.stopPropagation();optSet(\'' +
          k +
          "','" +
          x[0] +
          '\')"><i class="rd' +
          (String(x[0]) === String(v) ? ' on' : '') +
          '"></i>' +
          h(x[1]) +
          '</label>'
        );
      })
      .join('') +
    '</div>'
  );
}
function optItem(it, si, ii) {
  if (it.k === 'w.in' && !it._p) return sndPairs() + optItem(Object.assign({}, it, { _p: 1 }), si, ii); // А3: пари пристроїв над окремими списками
  var hn = it.h ? '<div class="hn">' + h(it.h) + '</div>' : '';
  var a = 'data-s="' + si + '" data-i="' + ii + '"';
  if ((it.ty === 't' && (it.k === 'x.call' || it.k === 'x.grid')) || it.ty === 'n')
    return (
      '<div class="oc nr"><div class="t">' +
      h(it.t) +
      '</div><input ' +
      a +
      ' value="' +
      h(it.v) +
      '" placeholder="' +
      h(it.ph || '') +
      '" onchange="optSet(\'' +
      it.k +
      '\',this.value)"' +
      (it.ty === 'n' && it.k !== 'x.pttdelay' ? ' inputmode="numeric"' : '') +
      (it.k === 'x.call' || it.k === 'x.grid'
        ? ' autocapitalize="characters" oninput="var p=this.selectionStart;this.value=this.value.toUpperCase();this.setSelectionRange(p,p)"'
        : '') +
      '>' +
      (it.gps ? GPIN : '') +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 'rg')
    return '<div class="oc nr"><div class="t">' + h(it.t) + '</div>' + rgOpts(it.k, it.v, it.o || []) + ibH(it) + '</div>';
  if (it.ty === 'cb')
    return (
      '<div class="oc nr"><div class="t" style="min-width:0">CI-V</div><input style="width:62px" value="' +
      h(it.v) +
      '" autocapitalize="characters" onchange="optSet(\'w.civ\',this.value)"><div class="t" style="min-width:0;margin-left:14px">Бод</div><select style="width:112px" onchange="optSet(\'w.baud\',this.value)">' +
      [300, 600, 1200, 2400, 4800, 9600, 14400, 19200, 28800, 38400, 57600, 115200, 230400, 460800, 921600]
        .map(function (b) {
          return '<option' + (String(b) === String(it.v2) ? ' selected' : '') + '>' + b + '</option>';
        })
        .join('') +
      '</select>' +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 's' && it.row)
    return (
      '<div class="oc nr" onclick="optPick(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><input readonly style="width:auto;flex:1;max-width:190px;pointer-events:none;text-overflow:ellipsis" value="' +
      h(optLabel(it)) +
      '">' +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 'al')
    return (
      '<div class="oc nr" style="cursor:default"><div class="t">' +
      h(it.t) +
      '</div><div class="al"><span>КСХ</span><i class="tgl' +
      (it.v ? ' on' : '') +
      '" onclick="optSet(\'p.swr_alarm\',' +
      (it.v ? 0 : 1) +
      ')"></i><span>ALC</span><i class="tgl' +
      (it.v2 === '1' ? ' on' : '') +
      '" onclick="optSet(\'p.alc_alarm\',' +
      (it.v2 === '1' ? 0 : 1) +
      ')"></i></div>' +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 'ao')
    return (
      '<div class="oc ao" style="cursor:default"><div class="c"><div class="r"><div class="t">Розрядність</div>' +
      rgOpts('p.out_bits', it.v, [
        ['16', '16-біт ціле'],
        ['32', '32-біт float']
      ]) +
      '</div><div class="r"><div class="t">Аудіовихід<br>&nbsp;&nbsp;&nbsp;Частота</div>' +
      rgOpts('p.out_rate', it.v2, [
        ['12000', '12 кГц'],
        ['24000', '24 кГц'],
        ['48000', '48 кГц']
      ]) +
      '</div></div>' +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 's' && it.half)
    return (
      (it.half === '1' ? '<div class="ohalf">' : '') +
      '<div class="oc" onclick="optPick(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(optLabel(it)) +
      '  ›</div></div>' +
      (it.half === '2' ? '</div>' : '')
    );
  if (it.ty === 'cq')
    return (
      '<div class="oc" onclick="openCq(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.v ? 'CQ ' + it.v : optLabel(it)) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'qd')
    return (
      '<div class="oc" onclick="qslDesign()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + '  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'qp')
    return (
      '<div class="oc" onclick="qslPreview()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + '  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'mt')
    return (
      '<div class="oc" onclick="openMt(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.v) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 't')
    return (
      '<div class="oc"><div class="t">' +
      h(it.t) +
      '</div><div class="nr" style="padding:4px 0"><input style="width:100%;height:32px;background:var(--field);border:1px solid var(--rowb);border-radius:6px;color:var(--tx);font:inherit;font-size:calc(16px*var(--fz));padding:0 8px" value="' +
      h(it.v) +
      '" placeholder="' +
      h(it.ph || '') +
      '" onchange="optSet(\'' +
      it.k +
      '\',this.value)"></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 's' && it.k === 'x.utcdelay')
    return (
      '<div class="oc nr" onclick="optPick(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><input readonly style="width:100px;pointer-events:none" value="' +
      h(optLabel(it)) +
      '">' +
      ibH(it) +
      '</div>'
    );
  if (it.ty === 'ban') return '<div class="ban"><b>' + h(it.t) + '</b><br>' + h(it.h) + '</div>';
  if (it.ty === 'pf')
    return (
      '<div class="oc" onclick="openPf(this.dataset.r,this.dataset.k)" data-r="' +
      h(it.raw || '') +
      '" data-k="' +
      h(it.k) +
      '"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.v) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'cf' || it.ty === 'ct')
    return (
      '<div class="oc" onclick="openMc(' +
      si +
      ',' +
      ii +
      ')"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.ty === 'ct' ? ctLabel(it) : it.v) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if ((it.ty === 's' && !it.href) || it.ty === 'w')
    return (
      '<div class="oc" onclick="' +
      (it.o ? 'optPick(' + si + ',' + ii + ')' : it.ty === 'w' ? 'themeDlg()' : '') +
      '"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(
        it.ty === 's'
          ? optLabel(it)
          : it.v || it.bl || (it.ty === 'w' ? (document.documentElement.dataset.theme === 'pole' ? 'Поле — світла' : 'Шек — темна') : '')
      ) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'b')
    return (
      '<div class="oc osw" onclick="optSet(\'' +
      it.k +
      "'," +
      (it.v ? 0 : 1) +
      ')"><div class="t"><span>' +
      h(it.t) +
      '</span><i class="tgl' +
      (it.v ? ' on' : '') +
      '"></i></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'pin')
    return (
      '<div class="oc" onclick="openPin()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + '  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'img')
    return (
      '<div class="oc" onclick="qslPick()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + '  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'a' && it.k === 'qslbg')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="qslBgChooser()">' +
      h(it.bl) +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'a' && it.k === 'qslprev')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="qslPreview()">' +
      h(it.bl) +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'ta')
    return (
      '<div class="oc"><div class="t">' +
      h(it.t) +
      '</div><textarea rows="7" style="width:100%;margin-top:6px;background:var(--field);border:1px solid var(--rowb);border-radius:6px;color:var(--tx);font:inherit;font-size:calc(13px*var(--fz));padding:6px 8px" onchange="optSet(\'' +
      it.k +
      '\',this.value)">' +
      h(it.v) +
      '</textarea>' +
      hn +
      '</div>'
    );
  if (it.ty === 'qrz')
    return (
      '<div class="oc" onclick="openQrz()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + '  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'r')
    return (
      '<div class="oc" onclick="openVol()"><div class="t">' + h(it.t) + '</div><div class="v">' + h(it.v) + ' %  ›</div>' + hn + '</div>'
    );
  if (it.ty === 'snd')
    return (
      '<div class="oc"><div class="t">' +
      h(it.t) +
      '</div><div class="b2" style="padding:6px 0 2px"><button onclick="playSnd((S&&S.snd)||1,1)">▶ QSO</button><button onclick="playSnd((S&&S.snd)||1,0)">▶ Мене кличуть</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'lnk')
    return (
      '<div class="oc" onclick="copyLink(this.dataset.u)" data-u="' +
      h(it.url || '') +
      '"><div class="t">' +
      h(it.t) +
      '</div><div class="v" style="font-weight:700;color:var(--ac)">' +
      h(it.v) +
      (it.url ? '  ⧉' : '') +
      '</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'bg')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      ' · <b style="color:' +
      (it.v === 'дозволено' ? 'var(--ok)' : 'var(--red)') +
      '">' +
      h(it.v) +
      '</b></span><button onclick="bgWork()">' +
      (it.v === 'дозволено' ? 'Налаштувати' : 'Дозволити') +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'rt')
    return '<div class="b2"><button id="bCat" onclick="rigTest(this,\'cattest\',\'Тест CAT\')">Тест CAT</button><button id="bPtt" onclick="rigTest(this,\'ptttest\',\'PTT\')">PTT</button></div>';
  if (it.ty === 'c' && it.k === 'tune')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="tuneOpen()">' +
      h(it.bl) +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'c' && it.k === 'synctime')
    return (
      '<div class="b2"><button onclick="cmd(\'synctime\')">Синхронізувати час</button>' +
      (S.gps ? '<button onclick="cmd(\'gpstime\')">Час по GPS</button>' : '') +
      '</div>'
    );
  if (it.ty === 'imp')
    return (
      '<div class="oc" onclick="$(\'impF\').click()"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.bl) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 's' && it.href)
    return (
      '<div class="oc" onclick="location.href=\'' +
      it.href +
      '\'"><div class="t">' +
      h(it.t) +
      '</div><div class="v">' +
      h(it.bl) +
      '  ›</div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'c' && it.k === 'dxcc')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="openDxcc()">' +
      h(it.bl || 'Відкрити') +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'c' && (it.k === 'logsum' || it.k === 'qrzsum'))
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="openSum(' +
      (it.k === 'logsum' ? 1 : 0) +
      ')">' +
      h(it.bl || 'Відкрити') +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'c' && it.k !== 'synctime' && it.k !== 'vertap')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="optCmd(\'' +
      it.k +
      '\')">' +
      h(it.bl || 'Відкрити') +
      '</button></div>' +
      hn +
      '</div>'
    );
  if (it.ty === 'c' || it.ty === 'a')
    return (
      '<div class="oa"><div class="r"><span>' +
      h(it.t) +
      '</span><button onclick="' +
      (it.href ? "location.href='" + it.href + "'" : "cmd('" + it.k + "')") +
      '">' +
      h(it.bl || 'Відкрити') +
      '</button></div>' +
      hn +
      '</div>'
    );
  return (
    '<div class="oc"><div class="t">' +
    h(it.t) +
    '</div>' +
    (it.v ? '<div class="v" style="color:var(--tx2)">' + h(it.v) + '</div>' : '') +
    hn +
    '</div>'
  );
}
function optSel() {
  var l = (OPT.sections || []).filter(function (s) {
      return s.id !== 'help' && !(s.id === 'dev' && !(S && S.web));
    }),
    v = null;
  try {
    v = localStorage.getItem('osel');
  } catch (e) {}
  return l.some(function (s) {
    return s.id === v;
  })
    ? v
    : l[0] && l[0].id;
}
function renderOptsWide() {
  var sel = optSel(),
    m = '',
    b = '';
  (OPT.sections || []).forEach(function (s, si) {
    if (s.id === 'help' || (s.id === 'dev' && !(S && S.web))) return;
    m +=
      '<div class="sh' +
      (s.id === sel ? ' sel' : '') +
      '" tabindex="0" onclick="secTog(\'' +
      s.id +
      '\')"><b>' +
      h(s.t) +
      '</b><i id="sa_' +
      s.id +
      '">' +
      (s.id === sel ? '▸' : '') +
      '</i></div>';
    if (s.id === sel)
      b =
        '<h2>' +
        h(s.t) +
        '</h2><div class="sb on" id="sb_' +
        s.id +
        '">' +
        s.items
          .map(function (it, ii) {
            return optItem(it, si, ii);
          })
          .join('') +
        '</div>';
  });
  m +=
    '<button class="helpb" onclick="openGuide()">Довідка і звіт</button><button class="quitb" onclick="openQuit()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M12 3v9"/><path d="M6.3 6.8a8 8 0 1 0 11.4 0"/></svg>Вимкнути FT8UA</button><button class="quitb donb" onclick="extOpen(DONATE)"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20s-7-4.4-7-9.5A4 4 0 0 1 12 8a4 4 0 0 1 7 2.5C19 15.6 12 20 12 20z"/></svg>Підтримати розробку FT8UA</button>';
  if (
    S &&
    S.web &&
    !(OPT.sections || []).some(function (x) {
      return x.id === 'dev';
    })
  )
    m +=
      '<div class="ver" style="text-align:center;padding:10px 0 16px;opacity:.6;cursor:pointer;user-select:none" onclick="verTap8()">Версія ' +
      h(S.ver || '2.0') +
      '</div>';
  var ob = document.querySelector('#optB .obody'),
    at = ob ? ob.scrollTop : 0;
  $('optB').innerHTML = '<div class="omenu">' + m + '</div><div class="obody">' + b + '</div>';
  if (ob && ob.dataset.s === sel) document.querySelector('#optB .obody').scrollTop = at;
  document.querySelector('#optB .obody').dataset.s = sel;
}
function renderOpts() {
  if (WIDE) return renderOptsWide();
  var html = '';
  (OPT.sections || []).forEach(function (s, si) {
    if (s.id === 'help' || (s.id === 'dev' && !(S && S.web))) return;
    var on = secOpen(s.id);
    html +=
      '<div class="sh" tabindex="0" onclick="secTog(\'' +
      s.id +
      '\')"><b>' +
      h(s.t) +
      '</b><i id="sa_' +
      s.id +
      '">' +
      (on ? '▾' : '▸') +
      '</i></div><div class="sb' +
      (on ? ' on' : '') +
      '" id="sb_' +
      s.id +
      '">' +
      s.items
        .map(function (it, ii) {
          return optItem(it, si, ii);
        })
        .join('') +
      '</div>';
  });
  html += '<button class="helpb" onclick="openGuide()">Довідка і звіт</button>';
  html +=
    '<button class="quitb" onclick="openQuit()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M12 3v9"/><path d="M6.3 6.8a8 8 0 1 0 11.4 0"/></svg>Вимкнути FT8UA</button><button class="quitb donb" onclick="extOpen(DONATE)"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20s-7-4.4-7-9.5A4 4 0 0 1 12 8a4 4 0 0 1 7 2.5C19 15.6 12 20 12 20z"/></svg>Підтримати розробку FT8UA</button>';
  if (
    S &&
    S.web &&
    !(OPT.sections || []).some(function (x) {
      return x.id === 'dev';
    })
  )
    html +=
      '<div class="ver" style="text-align:center;padding:10px 0 16px;opacity:.6;cursor:pointer;user-select:none" onclick="verTap8()">Версія ' +
      h(S.ver || '2.0') +
      '</div>';
  var b = $('optB'),
    at = b.scrollTop;
  b.innerHTML = html;
  b.scrollTop = at;
  setTimeout(optScr, 0);
}
function themeDlg() {
  var p = document.documentElement.dataset.theme === 'pole';
  $('chH').textContent = 'Тема оформлення';
  $('chB').innerHTML = [
    ['', 'Шек — темна'],
    ['pole', 'Поле — світла']
  ]
    .map(function (o) {
      return '<div class="bi' + ((o[0] === 'pole') === p ? ' sel' : '') + '" data-v="' + o[0] + '">' + h(o[1]) + '</div>';
    })
    .join('');
  $('chB').onclick = function (e) {
    var d = e.target.closest('.bi');
    if (!d) return;
    close_();
    document.documentElement.dataset.theme = d.dataset.v;
    try {
      localStorage.setItem('ua2_theme', d.dataset.v);
    } catch (x) {}
    api('api/cmd?c=set&k=p.theme&v=' + (d.dataset.v === 'pole' ? 1 : 0));
    THP = d.dataset.v === 'pole';
    renderOpts();
  };
  $('dCh').classList.add('on');
}
function txAsk(t, note, v, ph, save) {
  $('txH').textContent = t;
  $('txN').textContent = note || '';
  var i = $('txI');
  i.value = v || '';
  i.placeholder = ph || '';
  $('txS').onclick = function () {
    save(i.value);
  };
  close_();
  $('dTx').classList.add('on');
  setTimeout(function () {
    i.focus();
  }, 50);
}
function openCq(si, ii) {
  var it = OPT.sections[si].items[ii],
    o = it.o || [],
    cur = it.v || '',
    sel = -1;
  o.forEach(function (x, j) {
    if (x[0] === cur && j < 12) sel = j;
  });
  $('chH').textContent = 'Модифікатор CQ';
  $('chB').innerHTML =
    o
      .slice(0, 12)
      .map(function (x, j) {
        return '<div class="bi' + (j === sel ? ' sel' : '') + '" data-j="' + j + '">' + h(x[1]) + '</div>';
      })
      .join('') +
    '<div class="bi' +
    (sel < 0 && cur ? ' sel' : '') +
    '" data-j="-1">Свій…' +
    (sel < 0 && cur ? '  (' + h(cur) + ')' : '') +
    '</div>';
  $('chB').onclick = function (e) {
    var d = e.target.closest('.bi');
    if (!d) return;
    var j = +d.dataset.j;
    close_();
    if (j >= 0) {
      optSet('x.cqmod', o[j][0]);
      return;
    }
    txAsk('Свій модифікатор CQ', '', cur, '1–4 літери або 3 цифри, напр. UR чи 160', function (v) {
      v = v.trim().toUpperCase();
      if (!/^([A-Z]{1,4}|[0-9]{3})$/.test(v)) {
        toast('Потрібно 1–4 латинські літери або 3 цифри');
        return;
      }
      close_();
      optSet('x.cqmod', v);
    });
    $('txI').oninput = function () {
      var p = this.selectionStart;
      this.value = this.value.toUpperCase();
      this.setSelectionRange(p, p);
    };
  };
  $('dCh').classList.add('on');
}
var MTD = '';
function openMt(si, ii) {
  var it = OPT.sections[si].items[ii];
  MTD = it.def || '';
  $('mtI').value = it.raw || '';
  close_();
  $('dMt').classList.add('on');
}
function mtSave(def) {
  var v = def ? MTD : $('mtI').value;
  if (def) {
    $('mtI').value = MTD;
  }
  close_();
  api('api/cmd?c=set&k=p.qsl_mail_tpl&v=' + encodeURIComponent(def ? '' : v), function (r) {
    toast(def ? 'Повернено типовий шаблон' : 'Шаблон збережено');
    loadOpts();
  });
}
/* ---- 1.0 QslCard.design: перегляд, фон, стиль, побажання, таблиця ---- */
var QD_TS = [
    'Класичний',
    'Золотий',
    'Контурний',
    'На плашках',
    'Ретро',
    'Елегантний',
    'Неон',
    'Мінімалістичний',
    'Масивний',
    'Друкарський'
  ],
  QD_SG = ['BEST 73!', '73!', 'VY 73!', 'TNX FER QSO! 73', 'GL ES 73!', 'PSE QSL TNX!', 'Без напису'];
function qdChips(k, list, cur) {
  return (
    '<div class="chp">' +
    list
      .map(function (x, i) {
        return '<b class="' + (i === cur ? 'on' : '') + '" onclick="qdSet(\'' + k + "'," + i + ')">' + h(x) + '</b>';
      })
      .join('') +
    '</div>'
  );
}
function qslDesign() {
  close_();
  $('qdB').innerHTML =
    '<img id="qdI" style="width:100%;display:block;border-radius:4px;min-height:60px;background:var(--btn)"><div class="hint">Умовні дані QSO. Ім\'я, QTH і таблицю програма додає сама.</div><div id="qdR"></div>';
  $('dQd').classList.add('on');
  qdRefresh();
}
function qdRefresh() {
  qslInfo(function (I) {
    var q = {
      call: 'UR5ABC',
      date: new Date().toISOString().slice(0, 10).replace(/-/g, ''),
      time: '123000',
      freq: '14.074',
      mode: 'FT8',
      sent: '-07',
      band: '20m',
      test: 1
    };
    if (QBGI) {
      try {
        $('qdI').src = qslRender(I, q, QBGI).toDataURL('image/jpeg', 0.85);
      } catch (e) {}
    } else $('qdI').removeAttribute('src');
    var g =
      '<div class="cap">Фон</div><div class="qdg"><div class="own' +
      (I.kind === 'img' ? ' on' : '') +
      '" onclick="qslPick(qdRefresh)">Своє<br>зображення</div>';
    for (var i = 0; i < 20; i++)
      g +=
        '<canvas data-i="' +
        i +
        '" width="240" height="160"' +
        (I.kind === 'gen' && I.gen === QBG.PRE[i][0] + ':' + qbgSeed(i) ? ' class="on"' : '') +
        '></canvas>';
    g += '</div>';
    var sg = -1;
    QD_SG.forEach(function (x, i) {
      if (x === I.sign) sg = i;
    });
    if (sg < 0) sg = QD_SG.length - 1;
    g +=
      '<div class="cap">Стиль написів</div>' +
      qdChips('p.qsl_text_style', QD_TS, I.ts || 0) +
      '<div class="cap">Побажання</div>' +
      qdChips('p.qsl_sign', QD_SG, sg) +
      '<div class="cap">Таблиця</div>' +
      qdChips('p.qsl_table_style', ['Класична (біла)', 'Темна напівпрозора'], I.tst === 1 ? 1 : 0) +
      '<div style="height:6px"></div>' +
      qdChips('p.qsl_table_tall', ['Звичайна висота', 'Велика висота'], I.tall ? 1 : 0);
    $('qdR').innerHTML = g;
    [].forEach.call($('qdR').querySelectorAll('canvas'), function (c) {
      var i = +c.dataset.i,
        k = QBG.PRE[i][0],
        x = c.getContext('2d');
      x.scale(240 / 1800, 160 / 1200);
      qbgPaint(new QG(x, 1800), k, qbgSeed(i), 1800, 1200);
      c.title = QBG.NAMES[k] || '';
      c.onclick = function () {
        toast(QBG.NAMES[k] || '');
        api('api/qslbg?k=' + k + '&s=' + qbgSeed(i), function () {
          qdRefresh();
        });
      };
    });
  });
}
function qdSet(k, v) {
  api('api/cmd?c=set&k=' + k + '&v=' + v, function () {
    qdRefresh();
  });
}
function qdDone() {
  $('dQd').classList.remove('on');
  loadOpts();
}
function optScr() {
  var b = $('optB');
  if (!b) return;
  var u = $('oscU'),
    d = $('oscD');
  if (!u) {
    u = document.createElement('div');
    u.id = 'oscU';
    u.className = 'oscr';
    u.textContent = '⌃';
    d = document.createElement('div');
    d.id = 'oscD';
    d.className = 'oscr';
    d.textContent = '⌄';
    b.parentNode.appendChild(u);
    b.parentNode.appendChild(d);
    b.addEventListener('scroll', optScr);
  }
  var r = b.getBoundingClientRect(),
    pr = b.parentNode.getBoundingClientRect();
  u.style.top = r.top - pr.top + 2 + 'px';
  d.style.top = r.bottom - pr.top - 20 + 'px';
  u.style.display = b.scrollTop > 4 ? '' : 'none';
  d.style.display = b.scrollTop + b.clientHeight < b.scrollHeight - 4 ? '' : 'none';
}
try {
  window.addEventListener('resize', function () {
    setTimeout(optScr, 50);
  });
} catch (e) {}
function loadOpts() {
  api('api/opts', function (r) {
    OPT = r;
    renderOpts();
  });
}

/* 14.11 (автор): довідка в програмі — web/dovidka.md (той самий файл, що в docs/), простий Markdown → HTML */
function mdHtml(md) {
  function inl(t) {
    return h(t)
      .replace(/`([^`]+)`/g, '<code>$1</code>')
      .replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>')
      .replace(/(^|[^*])\*([^*]+)\*/g, '$1<i>$2</i>');
  }
  var L = md.replace(/\r/g, '').split('\n'), o = [], i = 0, m;
  while (i < L.length) {
    var l = L[i];
    if (!l.trim()) { i++; continue; }
    if ((m = l.match(/^(#{1,4})\s+(.*)/))) { var n = Math.min(m[1].length + 1, 5); o.push('<h' + n + '>' + inl(m[2]) + '</h' + n + '>'); i++; continue; }
    if (/^\|/.test(l)) {
      var t = '<div class="mdt"><table>', r = 0;
      while (i < L.length && /^\|/.test(L[i])) {
        var c = L[i].replace(/^\||\|\s*$/g, '').split('|');
        if (!/^[\s|:-]+$/.test(L[i])) { var tg = r ? 'td' : 'th'; t += '<tr>' + c.map(function (x) { return '<' + tg + '>' + inl(x.trim()) + '</' + tg + '>'; }).join('') + '</tr>'; r++; }
        i++;
      }
      o.push(t + '</table></div>');
      continue;
    }
    if ((m = l.match(/^(\s*)([-*]|\d+\.)\s+/))) {
      var ol = /\d/.test(m[2]), x = ol ? '<ol>' : '<ul>';
      while (i < L.length && (m = L[i].match(/^(\s*)([-*]|\d+\.)\s+(.*)/))) { x += '<li' + (m[1].length ? ' class="sub"' : '') + '>' + inl(m[3]) + '</li>'; i++; }
      o.push(x + (ol ? '</ol>' : '</ul>'));
      continue;
    }
    var pp = [];
    while (i < L.length && L[i].trim() && !/^(#|\||\s*([-*]|\d+\.)\s)/.test(L[i])) pp.push(L[i++]);
    o.push('<p>' + inl(pp.join(' ')) + '</p>');
  }
  return o.join('');
}
/* 14.11 (автор): «Довідка» і «Надіслати звіт» — одна кнопка: угорі «Повідомити про проблему», нижче довідка, внизу версія */
function helpReport() {
  if (!S || S.web) return '';
  /* 18.11 (автор): кнопку «Надіслати лог» прибрано; в альфа-версії журнал іде автору сам (перемикач — вимкнути) */
  var k = S.test ? 'logAuto' : 'crashAuto',
    n = S.test ? 'Альфа-версія: журнал автору — автоматично' : 'Звіт про падіння — автоматично';
  return '<div class="oc osw" style="margin:0 0 12px" onclick="crashTgl()"><div class="t"><span>' + n + '</span><i class="tgl' + (S[k] ? ' on' : '') + '"></i></div></div>';
}
/* перемикач у «Довідка»: альфа (0.x) — x.autolog, випуск — x.crashauto (передреліз, п. 1) */
function crashTgl() {
  var k = S.test ? 'logAuto' : 'crashAuto';
  api('api/cmd?c=set&k=' + (S.test ? 'x.autolog' : 'x.crashauto') + '&v=' + (S[k] ? 0 : 1), function (r) {
    S[k] = !S[k];
    var t = document.querySelector('#helpB .osw .tgl');
    if (t) t.classList.toggle('on', !!S[k]);
    if (r && r.msg) toast(r.msg);
  });
}
function helpVer() {
  return (
    '<div style="font-size:calc(12px*var(--fz));opacity:.75;padding-top:8px">Звіт іде автору на сервер UARO. У ньому: версія, платформа, налаштування без паролів, PIN, ключів і e-mail, журнал подій, останні QSO і розшифровки.</div>' +
    '<div style="padding-top:10px;font-size:calc(14px*var(--fz))"><a style="color:var(--ac);cursor:pointer" onclick="openDoc(\'pryvatnist\')">Приватність</a>  ·  <a style="color:var(--ac);cursor:pointer" onclick="openDoc(\'pro_prohramu\')">Про програму</a></div>' +
    '<div class="ver" onclick="verTap()">Версія ' +
    h(S.ver || '2.0') +
    '</div>'
  );
}
/* sec — початок заголовка розділу, до якого прокрутити (лампа → «Не декодує…») */
function openGuide(sec) {
  $('helpT').textContent = 'Довідка';
  $('helpB').innerHTML = helpReport() + '<div class="md">Завантажую…</div>' + helpVer();
  $('dHelp').classList.add('on');
  /* англійський інтерфейс (S.en → l10nOn, словник L10N) — англійська довідка web/dovidka_en.md */
  fetch(L10N || (S && S.en) ? 'dovidka_en.md' : 'dovidka.md', { cache: 'no-cache' })
    .then(function (r) { if (!r.ok) throw 0; return r.text(); })
    .then(function (t) {
      $('helpB').innerHTML = helpReport() + '<div class="md">' + mdHtml(t) + '</div>' + helpVer();
      $('helpB').scrollTop = 0;
      if (sec) [].forEach.call($('helpB').querySelectorAll('h2,h3'), function (e) { if (sec.some(function (x) { return e.textContent.indexOf(x) === 0; }) && $('helpB').scrollTop === 0) $('helpB').scrollTop = e.getBoundingClientRect().top - $('helpB').getBoundingClientRect().top - 8; });
    })
    .catch(function () { $('helpB').innerHTML = helpReport() + '<div class="md">Довідку не вдалося відкрити.</div>' + helpVer(); });
}
/* передреліз, п. 3–4: «Приватність» і «Про програму» — у тому ж вікні довідки (web/<name>.md, англійською <name>_en.md) */
function openDoc(name) {
  var en = L10N || (S && S.en);
  $('helpT').textContent = name === 'pryvatnist' ? 'Приватність' : 'Про програму';
  var back = '<div style="padding:0 0 8px"><a style="color:var(--ac);cursor:pointer" onclick="openGuide()">‹ Довідка</a></div>';
  $('helpB').innerHTML = back + '<div class="md">Завантажую…</div>';
  fetch(name + (en ? '_en' : '') + '.md', { cache: 'no-cache' })
    .then(function (r) { if (!r.ok) throw 0; return r.text(); })
    .then(function (t) { $('helpB').innerHTML = back + '<div class="md">' + mdHtml(t) + '</div>'; $('helpB').scrollTop = 0; })
    .catch(function () { $('helpB').innerHTML = back + '<div class="md">Сторінку не вдалося відкрити.</div>'; });
}
function openHelp() {
  openGuide();
}
var VT8 = [];
function verTap8() {
  var t = Date.now();
  VT8 = VT8.filter(function (x) {
    return t - x < 5000;
  });
  VT8.push(t);
  if (VT8.length < 8) {
    if (VT8.length >= 4) toast('Ще ' + (8 - VT8.length));
    return;
  }
  VT8 = [];
  var n = 0,
    go = function () {
      api('api/cmd?c=vertap', function (r) {
        if (r && r.dev) {
          toast('Режим розробника відкрито — пункт «Розробник» у меню Опцій');
          api('api/opts', function (o) {
            OPT = o;
            secTogOpen('dev');
            renderOpts();
            setTimeout(function () {
              var e = $('sb_dev');
              if (e) e.scrollIntoView({ block: 'center' });
            }, 100);
          });
        } else if (++n < 10) go();
        else toast('Не вдалося відкрити режим розробника');
      });
    };
  go();
} // веб: 8 торкань по версії → пункт «Розробник» у меню
function secTogOpen(id) {
  try {
    localStorage.setItem('sec_' + id, '1');
  } catch (e) {}
}
function verTap() {
  api('api/cmd?c=vertap', function (r) {
    if (r && r.dev) {
      loadOpts();
      openDev();
    }
  });
}
function openDev() {
  api('api/opts', function (r) {
    OPT = r;
    var si = -1;
    r.sections.forEach(function (s, i) {
      if (s.id === 'dev') si = i;
    });
    if (si < 0) return;
    var s = r.sections[si];
    $('devB').innerHTML = s.items
      .filter(function (it) {
        return it.k !== 'devhide';
      })
      .map(function (it) {
        var x = optItem(it, si, s.items.indexOf(it));
        if (it.k === 'x.devrec' && it.h) {
          x = x.replace('<div class="hn">' + h(it.h) + '</div>', '') + '<div class="xh">' + h(it.h) + '</div>';
        }
        return x;
      })
      .join('');
    $('dDev').classList.add('on');
  });
}
// 29.11 (тестер): дотик повз вікно вибору країн не губить позначки — закриває лише без змін (є «Скасувати» і «Готово»)
function mcBack() {
  if (MC && Object.keys(MC.sel).sort().join('|') !== MC.was) return;
  close_();
}
