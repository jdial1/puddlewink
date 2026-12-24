"""Test the page in a muted headless browser, with a stand-in for the Android Host. Needs: pip install playwright"""
import re, sys, pathlib, mimetypes; sys.stdout.reconfigure(encoding='utf-8')
from playwright.sync_api import sync_playwright
W = pathlib.Path(__file__).resolve().parent.parent / 'app/src/main/assets/www'
PIN = re.search(r"pin: '(\d{4})'", (W/'app.js').read_text(encoding='utf-8'))[1]  # the default PIN of the app
HOST = """window.Host = new Proxy({ insets: () => '0,0', library: () => JSON.stringify({ shows: [{ id: 's1', name: 'Test show', videos: [
 { id: '11111111-1111-1111-1111-111111111111', title: 'Episode 1', duration: 600000, position: 0, size: 5e6 }] }] }), freeSpace: () => '32000000000',
 play: (ids, deadline) => { window.played = [ids, deadline]; } }, { get: (t, k) => t[k] ?? (() => {}) });"""
def serve(route):
    p = route.request.url.split('/', 3)[3].split('?')[0] or 'index.html'; f = W/p
    route.fulfill(body=f.read_bytes(), content_type=mimetypes.guess_type(p)[0] or 'text/plain') if f.is_file() else route.fulfill(status=404, body='')
with sync_playwright() as p:
    b = p.chromium.launch(args=['--mute-audio']); pg = b.new_page(viewport={'width': 412, 'height': 915}, device_scale_factor=2)
    errors = []; pg.on('pageerror', lambda e: errors.append(str(e)))
    pg.add_init_script(HOST); pg.route('**/*', serve); pg.goto('https://app.test/'); pg.wait_for_timeout(1200)
    pg.get_by_label('Grown-ups').first.click()
    for k in PIN: pg.locator('.keys button', has_text=k).first.click()
    pg.get_by_role('button', name='Settings').click()
    choices = pg.locator('section', has_text='Video time').locator('.seg').first.locator('button').all_inner_texts()
    limits = [int(c) for c in choices if c != 'Off']
    saved = []
    for m in limits:
        pg.get_by_label(f'{m} minutes', exact=True).click()
        saved.append(pg.evaluate('JSON.parse(localStorage.settings).limit'))
    pg.get_by_label('Back to the shows').click()
    pg.get_by_label('Test show').first.dispatch_event('click')  # the boat moves, so a normal click waits forever
    pg.locator('.pill', has_text='Play').click()
    minutes = pg.evaluate('Math.round((+played[1] - Date.now()) / 60000)')
    pg.goto('https://app.test/'); pg.wait_for_timeout(1200)  # open Settings again while the time runs
    pg.get_by_label('Grown-ups').first.click()
    for k in PIN: pg.locator('.keys button', has_text=k).first.click()
    pg.get_by_role('button', name='Settings').click(); pg.wait_for_timeout(300)
    left = pg.locator('section p', has_text='minutes are left').count()
    b.close()
checks = {'the page has no errors': not errors, 'the time limit has Off and some minutes': choices[:1] == ['Off'] and limits == sorted(set(limits)) and limits != [],
          'each limit is saved': saved == limits, 'the player gets the limit': limits != [] and minutes == limits[-1],
          'Settings shows the time that is left': left == 1}
for name, ok in checks.items(): print('ok  ' if ok else 'FAIL', name)
if errors: print(*errors, sep='\n')
sys.exit(0 if all(checks.values()) else 1)
