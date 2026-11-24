#!/usr/bin/env python3
"""FT8UA — генерує сторінку завантаження сайту (/download/) з опису latest.txt і файлів у теці.

python3 tools/site/site_page.py <latest.txt> <тека з файлами | опис файлів> <тека виходу> [testeram.md]
→ <вихід>/index.html, site.css (+ testeram.html, якщо дано інструкцію тестерам). Викликає tools/publish_site.sh.
Опис файлів (замість теки, для --page-only) — рядки «sha256 розмір назва» про файли, що вже лежать на сервері.
APK і setup.exe віддає ретранслятор (/update/files/…, SHA-256 і розмір — з latest.txt);
tar.gz — nginx зі сторінки (/download/files/…, SHA-256 і розмір — рахуються тут).
"""
import hashlib, html, os, re, shutil, sys

HERE = os.path.dirname(os.path.abspath(__file__))


def parse_latest(path):
    kv, notes, body = {}, [], False
    with open(path, encoding='utf-8') as f:
        lines = f.read().split('\n')
    for ln in lines[1:]:
        if body:
            notes.append(ln)
        elif ln.strip() == '':
            body = True
        elif '=' in ln:
            k, v = ln.split('=', 1)
            kv[k.strip()] = v.strip()
    return kv, '\n'.join(notes).strip()


def inline(s):
    s = html.escape(s, quote=False)
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = re.sub(r'`([^`]+)`', r'<code>\1</code>', s)
    s = re.sub(r'\[([^\]]+)\]\((https?://[^)\s]+)\)', r'<a href="\2">\1</a>', s)
    return s


def md(text, skip_h1=True):
    """Простий Markdown: заголовки, списки (- і 1.), вкладені списки, абзаци, **жирний**, `код`, [посилання](https://…)."""
    out, stack, para = [], [], []

    def flush_para():
        if para:
            out.append('<p>' + inline(' '.join(para)) + '</p>')
            del para[:]

    def close_to(level):
        while len(stack) > level:
            tag = stack.pop()
            out.append('</li></%s>' % tag)

    for ln in text.split('\n'):
        m = re.match(r'^(\s*)([-*]|\d+\.)\s+(.*)$', ln)
        if m:
            flush_para()
            level = len(m.group(1)) // 2 + 1
            tag = 'ol' if m.group(2)[0].isdigit() else 'ul'
            if len(stack) < level:
                stack.append(tag)
                out.append('<%s><li>' % tag)
            else:
                close_to(level)
                out.append('</li><li>')
            out.append(inline(m.group(3)))
            continue
        if stack and ln.startswith('   ') and ln.strip():
            ind = len(ln) - len(ln.lstrip())
            if len(stack) > max(1, (ind + 1) // 3):
                close_to(max(1, (ind + 1) // 3))
                out.append('<br>')
            out.append(' ' + inline(ln.strip()))
            continue
        close_to(0)
        h = re.match(r'^(#{1,3})\s+(.*)$', ln)
        if h:
            flush_para()
            if len(h.group(1)) == 1 and skip_h1:
                continue
            n = len(h.group(1)) + 1
            out.append('<h%d>%s</h%d>' % (n, inline(h.group(2)), n))
        elif ln.strip() == '':
            flush_para()
        else:
            para.append(ln.strip())
    flush_para()
    close_to(0)
    return '\n'.join(out)


def sha_file(p):
    h = hashlib.sha256()
    with open(p, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()


def size_h(n):
    n = int(n)
    if n >= 1000 * 1000:
        return ('%.1f МБ' % (n / 1e6)).replace('.', ',')
    return '%d КБ' % round(n / 1e3)


def sha_box(name, sha):
    return ('<details class="sha"><summary>Файл і SHA-256</summary><p>%s</p><code>%s</code></details>'
            % (html.escape(name), html.escape(sha)))


def card(title, sub, url, name, size, sha, button, steps):
    return ('<section class="c"><h3>%s</h3><p class="sub">%s</p>'
            '<a class="b" href="%s" download>%s<small>%s</small></a>'
            '<ol class="steps">%s</ol>%s</section>'
            % (title, sub, html.escape(url), button, size_h(size),
               ''.join('<li>%s</li>' % s for s in steps), sha_box(name, sha)))


def local_files(src):
    """{назва: (sha256, розмір)}: тека з файлами або опис «sha256 розмір назва» (рядок на файл — файли на сервері)."""
    res = {}
    if os.path.isdir(src):
        for n in os.listdir(src):
            p = os.path.join(src, n)
            if os.path.isfile(p):
                res[n] = (lambda p=p: sha_file(p), os.path.getsize(p))
    else:
        for ln in open(src, encoding='utf-8'):
            f = ln.split()
            if len(f) == 3:
                res[f[2]] = (lambda v=f[0]: v, int(f[1]))
    return res


def nav(cur, testeram):
    items = [('/download/', 'Завантажити', 'index')]
    if testeram:
        items.append(('/download/testeram.html', 'Тестерам', 'testeram'))
    items.append(('/', 'Вхід', 'vhid'))
    return ''.join('<a href="%s"%s>%s</a>' % (u, ' aria-current="page"' if k == cur else '', t) for u, t, k in items)


def main(a):
    if len(a) < 3:
        print(__doc__)
        return 2
    latest, src, out = a[0], a[1], a[2]
    testeram = a[3] if len(a) > 3 and a[3] and os.path.isfile(a[3]) else None
    kv, notes = parse_latest(latest)
    ver = kv['version']
    y, mo, d = kv.get('date', '').split('-') if kv.get('date') else ('', '', '')
    date = '%s.%s.%s' % (d, mo, y) if y else ''
    files = local_files(src)

    cards = []
    if kv.get('android.file'):
        n = kv['android.file']
        cards.append(card('Android', 'Телефон і планшет, Android 8+', '/update/files/' + n, n,
                          kv['android.size'], kv['android.sha256'], 'Завантажити APK', [
                              'Відкрийте завантажений файл.',
                              'Якщо телефон спитає — дозвольте встановлення з цього джерела.',
                              '«Встановити» → «Відкрити». Далі програма оновлюється сама.']))
    wz = 'FT8UA-%s-windows-setup.zip' % ver
    if kv.get('win.file') and wz in files:  # 18.11 (автор): головна кнопка — zip лише з установником
        n = kv['win.file']
        zsha, zsize = files[wz]
        cards.append(card('Windows', 'Установник для Windows 11 x64', '/download/files/' + wz, wz, zsize, zsha(),
                          'Завантажити ZIP', [
                              'Розпакуйте zip і запустіть <code>%s</code> (або <a href="/update/files/%s" download>setup.exe напряму</a>).'
                              % (html.escape(n), html.escape(n)),
                              'SmartScreen: «Докладніше» → «Все одно запустити» (установник без підпису).',
                              'Пройдіть установник. Java він ставить сам, оновлення — автоматично.']))
    elif kv.get('win.file'):
        n = kv['win.file']
        cards.append(card('Windows', 'Установник для Windows 11 x64', '/update/files/' + n, n,
                          kv['win.size'], kv['win.sha256'], 'Завантажити setup.exe', [
                              'Запустіть завантажений файл.',
                              'SmartScreen: «Докладніше» → «Все одно запустити» (установник без підпису).',
                              'Пройдіть установник. Java він ставить сам, оновлення — автоматично.']))
    t = 'FT8UA-%s-linux-x64.tar.gz' % ver
    if t in files:
        sha, size = files[t]
        cards.append(card('Linux', 'Ubuntu 24.04+, x64, Java всередині', '/download/files/' + t, t, size, sha(),
                          'Завантажити tar.gz', [
                              'Розпакуйте: <code>tar xzf %s</code>' % html.escape(t),
                              'Один раз: <code>sudo apt install libwebkit2gtk-4.1-0</code>; для CAT — '
                              '<code>sudo usermod -aG dialout $USER</code> і перезайти.',
                              'Запуск: <code>./FT8UA/ft8ua.sh</code>. Ярлик у меню — див. FT8UA/README.txt.']))

    for arch, name in (('arm64', 'Apple Silicon'), ('x64', 'Intel')):  # 24.11: тестова збірка, без підпису Apple
        t = 'FT8UA-%s-macos-%s.dmg' % (ver, arch)
        if t in files:
            sha, size = files[t]
            cards.append(card('macOS · ' + name, 'Тестова збірка, без підпису Apple. Звук, CAT і PTT на справжньому Mac не перевірено.', '/download/files/' + t, t, size, sha(),
                              'Завантажити DMG', [
                                  'Перетягніть FT8UA у «Програми».',
                                  'Перший запуск macOS заблокує: Системні параметри → Конфіденційність і безпека → «Все одно відкрити».',
                                  'Дозвольте доступ до мікрофона — інакше звуку з трансивера немає.',
                                  'Автооновлення немає: нова версія — новий DMG. Хрестик вимикає програму без запитання, навіть під час передачі.']))

    tpl = open(os.path.join(HERE, 'download.html'), encoding='utf-8').read()
    shell, rest = tpl.split('<!--СТОРІНКА:index-->')
    body_index, body_test = rest.split('<!--СТОРІНКА:testeram-->')
    css = open(os.path.join(HERE, 'site.css'), 'rb').read()
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, 'site.css'), 'wb') as f:
        f.write(css)
    for x in ('favicon.ico', 'apple-touch-icon.png'):  # значок вкладки: Chrome на Android погано бере SVG (автор 21.11)
        shutil.copyfile(os.path.join(HERE, x), os.path.join(out, x))
    shutil.copyfile(os.path.join(HERE, 'logo.svg'), os.path.join(out, 'logo.svg'))  # логотип програми (ромб «FT8UA», як ft8ua.ico; автор 21.11 — варіант А)
    v = html.escape(ver)

    def render(title, cur, body):
        return (shell.replace('{{BODY}}', body.strip()).replace('{{NAV}}', nav(cur, testeram))
                .replace('{{TITLE}}', html.escape(title)).replace('{{CSSV}}', hashlib.sha256(css).hexdigest()[:10])
                .replace('{{VERSION}}', v).replace('{{DATE}}', date))

    tst = ''
    if testeram:
        doc = '\n'.join(l for l in open(testeram, encoding='utf-8').read().split('\n') if 'ЗАГЛУШКА' not in l)
        page = render('FT8UA %s — інструкція тестерам' % ver, 'testeram', body_test.replace('{{DOC}}', md(doc)))
        with open(os.path.join(out, 'testeram.html'), 'w', encoding='utf-8') as f:
            f.write(page)
        tst = ('<p>Що перевірити й що вказати у звіті — <a href="testeram.html">інструкція тестерам</a>. '
               'Якщо з програми не виходить — напишіть автору в <a href="https://t.me/UT3UTX">Telegram</a>.</p>')
    else:
        tst = '<p>Якщо з програми не виходить — напишіть автору в <a href="https://t.me/UT3UTX">Telegram</a>.</p>'
    body = (body_index.replace('{{CARDS}}', '\n'.join(cards)).replace('{{NOTES}}', md(notes) or '<p>—</p>')
            .replace('{{TESTERAM}}', tst))
    with open(os.path.join(out, 'index.html'), 'w', encoding='utf-8') as f:
        f.write(render('Завантажити FT8UA %s' % ver, 'index', body))
    print('сторінка: %s (%d платформ)' % (os.path.join(out, 'index.html'), len(cards)))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
