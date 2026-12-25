"""Play each game in a muted headless browser. Optional argument: a folder for screenshots."""
import sys, pathlib, mimetypes; sys.stdout.reconfigure(encoding='utf-8')
from playwright.sync_api import sync_playwright
W = pathlib.Path(__file__).resolve().parent.parent / 'app/src/main/assets/www'
OUT = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else None
HOST = """window.said = []; window.Host = new Proxy({ insets: () => '0,0', library: () => '{"shows":[]}', freeSpace: () => '1', say: t => said.push(t) }, { get: (t, k) => t[k] ?? (() => {}) });"""
# Measures how long the page does not answer.
HOST += "window.freeze = 0; { let last = performance.now(); setInterval(() => { const now = performance.now(); freeze = Math.max(freeze, now - last); last = now; }, 50); }"
bad, missing, errors = [], [], []
def check(name, ok, detail=''):
    if not ok: bad.append(name)
    print('ok  ' if ok else 'FAIL', name, '' if ok else f'-- {str(detail)[:400]}')
def serve(route):
    p = route.request.url.split('/', 3)[3].split('?')[0] or 'index.html'; f = W/p
    if f.is_file(): route.fulfill(body=f.read_bytes(), content_type='image/webp' if p.endswith('.webp') else mimetypes.guess_type(p)[0] or 'text/plain')
    else: missing.append(p); route.fulfill(status=404, body='')
NAMES = ['Pop the balloons', 'Animal friends', 'Peekaboo', 'Feed the animals', 'Memory pairs', 'Find the shadow', 'Count', 'What comes next?']
# Buttons that are not fully on the screen, or are smaller than a small finger needs. Balloons come from below the screen.
LAYOUT = """() => [...document.querySelectorAll('.board button:not(.balloon), .board .big, .board .line-up')].map(b => [b.className, b.getBoundingClientRect()])
  .filter(([c, r]) => r.left < 0 || r.top < 70 || r.right > innerWidth + 1 || r.bottom > innerHeight + 1 || r.width < 48 || r.height < 48).map(([c, r]) => c + ' ' + [r.left, r.top, r.width, r.height].map(Math.round))"""
OVERLAP = """() => { const r = [...document.querySelectorAll('.board button:not(.balloon)')].map(b => b.getBoundingClientRect()); return r.some((a, i) => r.some((b, j) => j > i && a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1)); }"""
with sync_playwright() as p:
    b = p.chromium.launch(args=['--mute-audio'])
    def page(w, h):
        pg = b.new_page(viewport={'width': w, 'height': h}); pg.set_default_timeout(6000); pg.on('pageerror', lambda e: errors.append(str(e)))
        pg.add_init_script(HOST); pg.route('**/*', serve); pg.goto('https://app.test/'); pg.wait_for_timeout(500); return pg
    js = lambda text: pg.evaluate(text)
    said = lambda: js('said.at(-1)')
    def tap(css, n=0): pg.evaluate('([c, n]) => document.querySelectorAll(c)[n].click()', [css, n])
    def open_game(name): js("() => { while (onBack()); }"); pg.locator('.boat', has_text='Games').dispatch_event('click'); pg.locator('.menu button', has_text=name).dispatch_event('click'); pg.wait_for_timeout(250)
    def shot(name):
        if OUT: pg.screenshot(path=OUT / f'{name}.png')
    src = "i => i.getAttribute('src').match(/games\\/(.*)\\.webp/)[1]"
    # Each game fits each screen, also in its hardest state.
    for w, h in ((412, 915), (360, 640), (915, 412), (800, 1280), (1280, 800)):
        pg = page(w, h); wrong = []
        for name in NAMES:
            for _ in range(3 if name in ('Count', 'Find the shadow') else 1):
                open_game(name); found = js(LAYOUT)
                if found or js(OVERLAP): wrong.append((name, found or 'overlap'))
        check(f'all games fit {w} x {h}', not wrong, wrong); pg.close()
    pg = page(412, 915)
    shot('0-home'); pg.locator('.boat', has_text='Games').dispatch_event('click'); pg.wait_for_timeout(300); shot('1-menu')
    open_game('Pop the balloons'); pg.wait_for_timeout(3000); shot('2-balloons')
    for _ in range(12):
        js("""() => { const b = [...document.querySelectorAll('.balloon:not(.popped)')].filter(b => { const r = b.getBoundingClientRect(); return r.top > 80 && r.top < innerHeight - 40; })[0]; b?.dispatchEvent(new PointerEvent('pointerdown')); }"""); pg.wait_for_timeout(700)
    check('balloons pop, and four stay in the game', js('said.filter(t => t.startsWith("Pop! ")).length') >= 8 and js("document.querySelectorAll('.balloon:not(.popped)').length") == 4, js('said'))
    open_game('Animal friends'); shot('3-friends'); one = js(f"[...document.querySelectorAll('.tile img')].map({src})")
    for i in range(6): tap('.six .tile', i)
    pg.wait_for_timeout(5300); two = js(f"[...document.querySelectorAll('.tile img')].map({src})")
    check('six new animals come after six taps', len(two) == 6 and not set(one) & set(two), (one, two))
    open_game('Peekaboo'); check('the gifts hide the animals', js(f"[...document.querySelectorAll('.tile img')].map({src})") == ['gift'] * 4)
    tap('.four .tile', 0); tap('.four .tile', 1); check('an animal comes out', said().startswith('Peekaboo! '), said()); pg.wait_for_timeout(300); shot('4-peekaboo')
    tap('.four .tile', 2); tap('.four .tile', 3); pg.wait_for_timeout(3500); check('new gifts come', js(f"[...document.querySelectorAll('.tile img')].map({src})") == ['gift'] * 4)
    open_game('Feed the animals'); shot('5-feed'); animal = js(f"({src})(document.querySelector('.big img'))")
    for _ in range(5): tap('.row .tile'); pg.wait_for_timeout(700)
    pg.wait_for_timeout(1200); full = said(); pg.wait_for_timeout(2300)
    check('after five foods the next animal comes', full == f'The {animal} is full. Thank you!' and js(f"({src})(document.querySelector('.big img'))") != animal, full)
    open_game('Memory pairs')
    cards = lambda: js(f"[...document.querySelectorAll('.cards .tile img')].map({src})"); closed = lambda: js("document.querySelectorAll('.closed').length")
    c = cards(); other = next(i for i in range(4) if c[i] != c[0]); tap('.cards .tile', 0); tap('.cards .tile', other); shot('6-memory')
    third = next(i for i in range(4) if i not in (0, other)); tap('.cards .tile', third); now = closed(); pg.wait_for_timeout(1400)
    check('two different cards close, and a third tap does nothing', (now, closed()) == (2, 4), (now, closed()))
    sizes = []
    for level in range(4):
        c = cards(); sizes.append(len(c)); wide = js(LAYOUT)
        if wide: check(f'{len(c)} cards fit', False, wide)
        if level == 3: shot('7-memory-12')
        for name in set(c):
            for i in [i for i, x in enumerate(c) if x == name]: tap('.cards .tile', i)
        pg.wait_for_timeout(3700)
    check('the memory game gets more cards', sizes == [4, 6, 8, 12], sizes)
    def win(name, answer, tiles, rounds, file):
        """Plays rounds with one wrong tap and one correct tap."""
        ok = True
        for n in range(rounds):
            want, all_ = answer(), tiles(); pg.wait_for_timeout(100)
            if n in (0, rounds - 1): shot(f'{file}-{n + 1}')
            lay = js(LAYOUT)
            tap('.row button', next(i for i, x in enumerate(all_) if x != want)); wrong = said(); tap('.row button', all_.index(want)); right = said(); more = len(all_)
            tap('.row button', all_.index(want))
            if lay or 'again' not in wrong or not right.startswith('Yes!'): ok = False; print('    ', n, lay, wrong, right)
            pg.wait_for_timeout(2100 + (2000 if n % 5 == 4 else 0))
        check(f'{name}: a wrong tap can try again, a correct tap continues, {rounds} rounds', ok); return more
    rows = lambda: js(f"[...document.querySelectorAll('.row img')].map({src})")
    open_game('Find the shadow'); more = win('Find the shadow', lambda: js(f"({src})(document.querySelector('.big img'))"), rows, 6, '8-shadow'); check('later rounds have four choices', more == 4, more)
    open_game('Count'); win('Count', lambda: str(js("document.querySelectorAll('.item').length")), lambda: js("[...document.querySelectorAll('.number')].map(b => b.textContent)"), 7, '9-count')
    n = js("document.querySelectorAll('.item').length")
    for i in range(n): tap('.item', i)
    tap('.item', 0); check('taps count the pictures aloud', said() == str(n), (said(), n)); shot('9-count-taps')
    def comes_next():
        r = js(f"[...document.querySelectorAll('.line-up img')].map({src})"); names = list(dict.fromkeys(r)); s = ''.join('abc'[names.index(x)] for x in r)
        return names['abc'.index({'ababa': 'b', 'aabaa': 'b', 'abbab': 'b', 'abcab': 'c'}[s])]
    open_game('What comes next?'); win('What comes next', comes_next, rows, 8, 'a-next')
    check('the page does not freeze', js('freeze') < 2000, js('freeze')); print('     longest pause:', round(js('freeze')), 'ms')
    # The parts around the games.
    before = js("document.querySelector('.line-up').innerHTML"); js("workDone('')"); check('a finished download does not start the game again', js("document.querySelector('.line-up').innerHTML") == before)
    check('Back goes to the games, then home', js("[onBack(), !!document.querySelector('.menu'), onBack(), !!document.querySelector('.fleet'), onBack()]") == [True, True, True, True, False]); check('the voice stops', said() == '', said())
    js("localStorage.settings = JSON.stringify({ limit: 15 })"); pg.goto('https://app.test/'); pg.wait_for_timeout(500); open_game('Count')
    left = js('JSON.parse(localStorage.settings).deadline - Date.now()'); check('a game starts the time limit', 14 * 60000 < left <= 15 * 60000, left)
    js("localStorage.settings = JSON.stringify({ limit: 15, deadline: Date.now() + 2500 })"); pg.goto('https://app.test/'); pg.wait_for_timeout(300); open_game('Count'); pg.wait_for_timeout(3600)
    check('the game stops when the time is over', 'asleep' in js('document.body.innerText'), js('document.body.innerText'))
    js("localStorage.settings = JSON.stringify({ games: false })"); pg.goto('https://app.test/'); pg.wait_for_timeout(500); check('a parent can hide the games', not pg.locator('.boat', has_text='Games').count())
    b.close()
check('all pictures are in the app', not missing, missing); check('the page has no errors', not errors, errors)
sys.exit(1 if bad else 0)
