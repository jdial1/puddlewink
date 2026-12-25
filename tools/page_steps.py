"""Do simple test steps in the page, in a muted browser with fixed test data. python page_steps.py steps.json [project folder]
The file holds a list of tests: [{"name": "...", "steps": [["tap", "Settings"], ["see", "PIN"]]}]. The result is one JSON line for each test.
python page_steps.py --help-model shows the text that tells a model how to write the steps."""
import sys, re, json, pathlib, mimetypes, datetime; sys.stdout.reconfigure(encoding='utf-8')
HELP = """The test data, in the order as added: first the show "Pond" with the videos "Seen one" (watched, 5 MB), "Half two" (started, 60 MB) and "Fresh three" (new, 20 MB), then the show "Alpha" with the videos "Fresh four" and "Fresh five" (new, 20 MB each). Each video is 10 minutes long.
In Manage, the tab "Shows" has one row for each show, with only the sum of its sizes (Pond 85 MB, Alpha 40 MB). The size and the state of one video are only on the screen that ["manage show", "Pond"] opens.
At first there is no video time limit, and no video time runs. To let it run: ["manage", "Settings"], ["tap", "15 minutes"], then ["play", "Fresh three"]. After that, ["wait", 840] leaves 1 minute.
Each test starts with a new app at the home screen of the child, at 12:00. The steps:
["show", "Pond"]             go to the home screen and open a show, as the child does. After it, the screen has only the videos of this show.
["manage", "Settings"]       go in as the parent and open a tab of Manage: "Shows", "Download" or "Settings", or a new tab from the task.
["manage show", "Pond"]      go in as the parent and open the episode list of a show. All episode rows are open.
["remove", "Seen one"]       go in as the parent and remove this video, or this show with all its videos.
["home"]                     start the app again. It opens the home screen of the child. Saved settings and data stay. Use it after a change by the parent, to see what the child sees.
["pin", "correct"] ["pin", "wrong"]   open the PIN screen if it is not open, and type the correct PIN or a wrong PIN one time. The correct PIN opens Manage. A wrong PIN stays on the PIN screen.
["close pin"]                close the PIN screen.
["tap", "text"]              tap a button that has exactly this text or label. ["tap", "text", "Seen one"] taps the button in the row of this video. A button that asks for a second tap needs the step two times.
["play", "Fresh three"]      as the child, start this video.
["check", "label"] ["uncheck", "label"]   change a checkbox. ["check", "label", "Seen one"] changes the checkbox with this label in the row of this video.
["type", "label", "text"]    write text into a field. A time is "19:00".
["clock", "22:00"]           set the time of day and start the app again. Use it before the other steps.
["wait", 30]                 let this number of seconds go by.
["see", "text"] ["not see", "text"]       the text must be, or must not be, on the screen that is open.
["before", "text 1", "text 2"]            text 1 must be above or before text 2 on the screen. If a text is there more than one time, its last place counts.
["saved", "limit", 30]       the saved setting must have this value. For a list, give the number of its items.
["call", "file.js", "name", ["a", 2], 5]   call the exported function name of a file next to app.js with these arguments. The result must be equal to the last value. Use it only if the request names the file and the function, and only with results that follow from the request without doubt. A date is written as "date:2026-05-04T12:00:00"."""
if __name__ == '__main__' and sys.argv[1:] == ['--help-model']: print(HELP); sys.exit()
from playwright.sync_api import sync_playwright
ROOT = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else pathlib.Path(__file__).resolve().parent.parent
W = ROOT / 'app/src/main/assets/www'; PIN = re.search(r"pin: '(\d{4})'", (W/'app.js').read_text(encoding='utf-8'))[1]
HOST = """window.lib = JSON.parse(localStorage.lib ?? 'null') ?? { shows: [ { id: 's1', name: 'Pond', videos: [
 { id: 'v1', title: 'Seen one', duration: 600000, position: 600000, opened: true, size: 5e6 }, { id: 'v2', title: 'Half two', duration: 600000, position: 300000, opened: true, size: 6e7, played: 5 },
 { id: 'v3', title: 'Fresh three', duration: 600000, position: 0, size: 2e7 }] },
 { id: 's2', name: 'Alpha', videos: [{ id: 'v4', title: 'Fresh four', duration: 600000, position: 0, size: 2e7 }, { id: 'v5', title: 'Fresh five', duration: 600000, position: 0, size: 2e7 }] }] };
const keep = () => { localStorage.lib = JSON.stringify(lib); };
window.Host = new Proxy({ insets: () => '0,0', library: () => JSON.stringify(lib), freeSpace: () => '32000000000', play: () => {},
 removeVideo: id => { for (const s of lib.shows) s.videos = s.videos.filter(v => v.id !== id); keep(); }, removeShow: id => { lib.shows = lib.shows.filter(s => s.id !== id); keep(); },
 patchShow: (id, p) => { for (const s of lib.shows) if (s.id === id) Object.assign(s, JSON.parse(p)); keep(); },
 patchVideo: (id, p) => { for (const s of lib.shows) for (const v of s.videos) if (v.id === id) Object.assign(v, JSON.parse(p)); keep(); } }, { get: (t, k) => t[k] ?? (() => {}) });"""
class Miss(Exception): pass      # the step cannot be done, for example there is no such button
class Wrong(Exception): pass     # the page shows something else than the test expects

def serve(route):
    p = route.request.url.split('/', 3)[3].split('?')[0] or 'index.html'; f = W/p
    route.fulfill(body=f.read_bytes(), content_type=mimetypes.guess_type(p)[0] or 'text/plain') if f.is_file() else route.fulfill(status=404, body='')

def do(pg, step):
    act, args = str(step[0]).lower(), step[1:]
    def screen():  # the text, and also the values in the fields
        root = pg.locator('#gate') if pg.locator('#gate').is_visible() else pg.locator('#view')
        return root.inner_text() + '\n' + '\n'.join(root.locator('input:not([type=checkbox]), textarea').evaluate_all('all => all.map(e => e.value)'))
    flat = lambda t: ' '.join(str(t).split()).lower()
    def one(loc, what):
        if not loc.count(): raise Miss(f'there is no {what}')
        return loc.first
    tap = lambda loc, what: one(loc, what).dispatch_event('click')
    def load(): pg.goto('https://app.test/'); pg.wait_for_selector('#view > *')
    def parent(tab):
        load(); tap(pg.get_by_label('Grown-ups').or_(pg.get_by_text('Grown-ups', exact=True)), 'button Grown-ups')
        for k in PIN: tap(pg.locator('.keys button', has_text=k), f'key {k}')
        tap(pg.get_by_role('button', name=tab, exact=True), f'tab {tab}')
    asleep = lambda: pg.locator('.sleep').count() > 0  # the child can open nothing now, and the next step can look at this screen
    def gate():
        if pg.locator('#gate').is_visible(): return
        if not pg.get_by_label('Grown-ups').or_(pg.get_by_text('Grown-ups', exact=True)).count(): load()  # a new start would clear what the app holds in memory
        tap(pg.get_by_label('Grown-ups').or_(pg.get_by_text('Grown-ups', exact=True)), 'button Grown-ups')
    def show(name):
        if not pg.locator('.boat').count() or not pg.locator('.fleet').count(): load()
        if not asleep(): tap(pg.locator('.boat', has_text=name), f'boat {name}')
    def field(label, row=None):
        root = one(pg.locator('details, .line, .video', has_text=row), f'row {row}') if row else pg
        return one(root.get_by_label(label, exact=True).or_(root.get_by_label(label)), f'field with the label "{label}"' + (f' in the row {row}' if row else ''))
    if act == 'home': load()
    elif act == 'show': show(args[0])
    elif act == 'pin':
        gate()
        for k in {'correct': PIN, 'wrong': '1111' if PIN != '1111' else '2222'}.get(str(args[0]), str(args[0])): tap(pg.locator('.keys button', has_text=k), f'key {k}')
        pg.clock.run_for(500)  # a person needs some time
    elif act == 'close pin': tap(pg.locator('#gate button', has_text='Close'), 'button Close'); pg.clock.run_for(500)
    elif act == 'manage': parent(args[0] if args else 'Shows')
    elif act == 'manage show':
        parent('Shows'); tap(pg.locator('.line', has_text=args[0]).get_by_role('button', name='Open'), f'show {args[0]}'); pg.evaluate("document.querySelectorAll('details').forEach(d => d.open = true)")
    elif act == 'remove':
        owner = pg.evaluate("t => lib.shows.find(s => s.name === t || s.videos.some(v => v.title === t))?.name", args[0])
        if not owner: raise Miss(f'there is no show or video {args[0]}')
        do(pg, ['manage show', owner])
        for _ in 1, 2: do(pg, ['tap', 'Remove', 'Remove the show' if owner == args[0] else args[0]])
        if pg.evaluate("t => lib.shows.some(s => s.name === t || s.videos.some(v => v.title === t))", args[0]): raise Wrong(f'"{args[0]}" is still there after two taps on Remove')
    elif act == 'tap':
        root = pg.locator('details, .line, .video', has_text=args[1]).first if len(args) > 1 else pg.locator('#gate') if pg.locator('#gate').is_visible() else pg
        opened = pg.evaluate("[...document.querySelectorAll('details')].map(d => d.open)")
        again = root.locator('button', has_text='Tap again')
        target = root.get_by_role('button', name=args[0], exact=True).or_(root.locator('button', has_text=re.compile(f'^\\s*{re.escape(args[0])}\\s*$')))
        tap(target if target.count() or not again.count() else again, f'button "{args[0]}"')
        if any(opened): pg.evaluate("document.querySelectorAll('details').forEach(d => d.open = true)")
    elif act == 'play':
        if not pg.locator('.shelf .video', has_text=args[0]).count():
            owner = pg.evaluate("t => lib.shows.find(s => s.videos.some(v => v.title === t))?.name", args[0])
            if not owner: raise Miss(f'there is no video {args[0]}')
            show(owner)
        if not asleep(): tap(pg.locator('.shelf .video', has_text=args[0]), f'video card {args[0]}')
    elif act in ('check', 'uncheck'): field(*args[:2]).set_checked(act == 'check')
    elif act == 'type': f = field(args[0]); f.fill(str(args[1])); f.dispatch_event('change')
    elif act == 'clock': h, m = map(int, args[0].split(':')); pg.clock.set_system_time(datetime.datetime(2026, 5, 4, h, m)); load()
    elif act == 'wait': pg.clock.run_for(int(float(args[0]) * 1000))
    elif act == 'see':
        if flat(args[0]) not in flat(screen()): raise Wrong(f'the screen must show "{args[0]}"')
    elif act == 'not see':
        if flat(args[0]) in flat(screen()): raise Wrong(f'the screen must not show "{args[0]}"')
    elif act == 'before':
        t = flat(screen()); a, b = t.rfind(flat(args[0])), t.rfind(flat(args[1]))  # the home screen shows a video in "Keep watching" and then the boats
        if a < 0 or b < 0 or a > b: raise Wrong(f'"{args[0]}" must come before "{args[1]}"')
    elif act == 'saved':
        v = pg.evaluate("JSON.parse(localStorage.settings ?? '{}')").get(args[0])
        if isinstance(v, list) and type(args[1]) is int: v = len(v)
        if v != args[1]: raise Wrong(f'the saved setting {args[0]} must be {json.dumps(args[1])}, but it is {json.dumps(v)}')
    elif act == 'call':
        file, name, values, want = str(args[0]).split('/')[-1], str(args[1]), args[2] if isinstance(args[2], list) else [args[2]], args[3]
        r = pg.evaluate("""async ([file, name, values]) => {
          let m; try { m = await import('/' + file); } catch (e) { return { miss: `the file ${file} does not load: ${e.message}` }; }
          if (typeof m[name] !== 'function') return { miss: `${file} does not export a function ${name}` };
          const real = v => typeof v === 'string' && v.startsWith('date:') ? new Date(v.slice(5)) : v;
          try { return { value: JSON.parse(JSON.stringify((await m[name](...values.map(real))) ?? null)) }; } catch (e) { return { wrong: `the function stops with the error: ${e.message}` }; }
        }""", [file, name, values])
        if 'miss' in r: raise Miss(r['miss'])
        call = f'{name}({", ".join(json.dumps(v, ensure_ascii=False) for v in values)})'
        if 'wrong' in r: raise Wrong(f'{call}: {r["wrong"]}')
        number = lambda v: isinstance(v, (int, float)) and not isinstance(v, bool)
        if not (abs(r['value'] - want) < 1e-6 if number(want) and number(r['value']) else r['value'] == want): raise Wrong(f'{call} must give {json.dumps(want, ensure_ascii=False)}, but it gives {json.dumps(r["value"], ensure_ascii=False)[:300]}')
    else: raise Miss(f'the step "{act}" does not exist')

def main():
    tests = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding='utf-8'))
    with sync_playwright() as p:
        b = p.chromium.launch(args=['--mute-audio'])
        for t in tests:
            ctx = b.new_context(viewport={'width': 412, 'height': 915}); pg = ctx.new_page(); pg.set_default_timeout(4000); errors = []; pg.on('pageerror', lambda e: errors.append(str(e)))
            pg.clock.install(time=datetime.datetime(2026, 5, 4, 12, 0)); pg.add_init_script(HOST); pg.route('**/*', serve); out = dict(name=t.get('name', ''), result='pass')
            step = ['home']
            try:
                do(pg, step)
                for step in t['steps']: do(pg, step)
            except Miss as e: out |= dict(result='miss', why=str(e))
            except Wrong as e: out |= dict(result='wrong', why=str(e))
            except Exception as e: out |= dict(result='miss', why=str(e).split('Call log')[0].strip()[:200])
            if errors: out |= dict(result='error', why='the page has an error: ' + errors[0][:300])
            if out['result'] != 'pass':
                out['step'] = step
                try: out['screen'] = ' | '.join(pg.locator('#gate' if pg.locator('#gate').is_visible() else '#view').inner_text(timeout=1000).split('\n'))[:900]
                except Exception: out['screen'] = ''
            print(json.dumps(out, ensure_ascii=False), flush=True); ctx.close()
        b.close()
if __name__ == '__main__': main()
