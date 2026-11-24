/* FT8UA, вікно ПК (Window.deskJs → setInitScript): поводитись як програма, а не сторінка в браузері.
   Лише у вікні ПК (WebView2 / WebKitGTK) — телефон, сайт і звичайний браузер цей файл не отримують.
   Без контекстного меню (крім полів вводу), без клавіш браузера (оновлення, друк, пошук, масштаб, інструменти розробника,
   назад/вперед), без масштабу Ctrl+колесо, без перетягування картинок/посилань і файлів у вікно; посилання назовні — у системний браузер.
   Клавіші програми (Esc, F1–F6 — кроки передачі) лишаються: тут лише preventDefault, без stopPropagation. */
(function () {
  'use strict';
  function field(t) {
    return !!(t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable));
  }
  document.addEventListener('contextmenu', function (e) {
    if (!field(e.target)) e.preventDefault();
  }, true);
  document.addEventListener('keydown', function (e) {
    var k = (e.key || '').toLowerCase(), c = e.ctrlKey || e.metaKey;
    if (k === 'f5' || k === 'f7' || k === 'f12' || k === 'f3' || k === 'browserback' || k === 'browserforward' || k === 'browserrefresh') { e.preventDefault(); return; } // F5 — крок передачі в ua2_core.js, лише без перезавантаження
    if (e.altKey && (k === 'arrowleft' || k === 'arrowright' || k === 'home')) { e.preventDefault(); return; }
    if (!c) return;
    if (field(e.target) && !e.shiftKey && 'acvxzy'.indexOf(k) >= 0) return; // копіювати/вставити/скасувати в полях
    if (e.metaKey && k === 'h') return; // macOS: ⌘H — сховати
    if ('rpfgusohjdnt+=-_0'.indexOf(k) >= 0 || (e.shiftKey && 'icj'.indexOf(k) >= 0)) e.preventDefault();
  }, true);
  window.addEventListener('wheel', function (e) {
    if (e.ctrlKey) e.preventDefault(); // масштаб сторінки (і щипок тачпада)
  }, { passive: false, capture: true });
  document.addEventListener('dragstart', function (e) {
    if (!field(e.target)) e.preventDefault();
  }, true);
  document.addEventListener('dragover', function (e) { e.preventDefault(); }, true);
  document.addEventListener('drop', function (e) { if (!field(e.target)) e.preventDefault(); }, true); // файл у вікно відкрився б замість програми
  function ext(u) {
    return /^https?:/i.test(u) && u.indexOf(location.origin + '/') !== 0;
  }
  function link(e) {
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
    if (!a) return;
    var u = a.href;
    if (/^(blob|data):/i.test(u) && a.hasAttribute('download')) return; // збереження файлу
    if (e.type === 'auxclick' || e.ctrlKey || e.shiftKey || e.metaKey || ext(u) || a.target === '_blank') {
      e.preventDefault();
      if (ext(u) && typeof window.extOpen === 'function') window.extOpen(u);
    }
  }
  document.addEventListener('click', link, true);
  document.addEventListener('auxclick', link, true);
  function theme() {
    var t = document.documentElement.getAttribute('data-theme') || '';
    if (typeof window.ft8uaTheme === 'function') window.ft8uaTheme(t);
  }
  document.addEventListener('DOMContentLoaded', function () {
    var st = document.createElement('style');
    st.textContent = 'img,a{-webkit-user-drag:none;user-drag:none}';
    document.head.appendChild(st);
    new MutationObserver(theme).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
    theme();
  });
})();
