import { readFeed, feedOf, pbsShows } from './feed.js';
import { drawArt, symbolFor, NAMES } from './art.js';
import { el } from './dom.js';
import { GAMES, cover } from './games.js';

const $ = id => document.getElementById(id);
const ICONS = {
  play: 'M8 5v14l11-7z', back: 'M15 4l3 3-5 5 5 5-3 3-8-8z',
  lock: 'M7 10V7.500a5 5 0 0 1 10 0V10h1.500v11h-13V10zm2.500 0h5V7.500a2.500 2.500 0 0 0-5 0z',
  star: 'M12 2.500l2.900 6.200 6.700.8-5 4.600 1.400 6.700-6-3.400-6 3.400 1.400-6.700-5-4.600 6.700-.8z',
};
const icon = (name, className = '') => {
  const t = document.createElement('template');
  t.innerHTML = `<svg viewBox="0 0 24 24" class="${className}" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`;
  return t.content.firstChild;
};
const BOATS = ['#c8452a', '#7a4a86', '#2f7a4d', '#a8641a', '#355f9e', '#a33a5e'];
const MINUTE = 60000, WATCHED = 0.95;

// ---------- State ----------
const settings = { limit: 0, deadline: 0, pin: '2560', sources: [], pbsBoat: true, games: true, ...JSON.parse(localStorage.getItem('settings') ?? '{}') };
const save = () => localStorage.setItem('settings', JSON.stringify(settings));
let shows = [];
let view = { name: 'home' };
let downloads = [], poll = null, workNote = '';
let pbsList = null, pbsLoading = false, pbsLoadAllowed = true;

const readLibrary = () => { shows = JSON.parse(Host.library()).shows; };
const color = show => BOATS[shows.indexOf(show) % BOATS.length];
const byTitle = (a, b) => a.title.localeCompare(b.title, undefined, { numeric: true });
const watched = v => v.duration > 0 && v.position / v.duration > WATCHED;
const asleep = () => settings.deadline > 0 && Date.now() >= settings.deadline;

const picture = v => v?.picture ? [el('img', { src: `/thumb/${v.id}?${v.picture}`, alt: '', draggable: false })] : [];

function go(name, extra = {}) {
  if (view.name === 'game') Host.say(''); // stop the voice
  view = { name, ...extra };
  pbsLoadAllowed = true;
  draw();
  $('view').scrollTop = 0;
}

const isManage = () => view.name.startsWith('manage');

function draw() {
  const name = asleep() && !isManage() ? 'sleep' : view.name;
  document.body.className = name === 'sleep' ? 'night' : isManage() ? 'parent' : name === 'game' ? 'game' : '';
  $('view').replaceChildren(...{ home, show, games, game, sleep, manage, manageShow }[name]());
  if (name === 'game') GAMES.find(g => g.id === view.id).start(document.querySelector('.board'));
  clearInterval(poll);
  if (isManage()) poll = setInterval(() => Host.updateDownloads(), 2000);
}

// ---------- Child screens ----------
const parentButton = () => el('button', { className: 'round small', ariaLabel: 'Grown-ups', onclick: () => gate(() => go('manage')) }, icon('lock'));
const started = v => v.position > 0 && !watched(v);
const isNew = v => !v.opened;
// Continue comes first, then the first video that the child did not finish.
const nextOf = videos => videos.filter(started).sort((a, b) => (b.played ?? 0) - (a.played ?? 0))[0] ?? videos.find(v => !watched(v)) ?? videos[0];
const queueFrom = (s, v) => { const list = [...s.videos].sort(byTitle); return list.slice(list.indexOf(v)); };
const minutesLeft = v => Math.max(1, Math.round((v.duration - v.position) / MINUTE));

function videoCard(s, v, detail = '') {
  const shot = el('div', { className: 'shot' }, ...picture(v), el('span', { className: 'go' }, icon('play')));
  let tag = null;
  if (watched(v)) tag = el('span', { className: 'tag done' }, icon('star'), 'Watched');
  else if (started(v)) {
    tag = el('span', { className: 'tag more', textContent: `Continue, ${minutesLeft(v)} min` });
    shot.append(el('i', { className: 'seen', style: `width:${v.position / v.duration * 100}%` }));
  } else if (isNew(v)) tag = el('span', { className: 'tag new', textContent: 'New' });
  if (tag) shot.append(tag);
  const text = detail || v.description;
  return el('button', { className: 'video', style: `--boat:${color(s)}`, onclick: () => play(queueFrom(s, v)) }, shot,
    el('p', { textContent: v.title }), text ? el('small', { textContent: text }) : '');
}

// The boat shows the picture of the first episode, unless the parent selected a drawing.
const firstPicture = s => picture([...s.videos].sort(byTitle).find(v => v.picture));
function boatArt(s) {
  const drawing = drawArt(symbolFor(s, shows.indexOf(s))), [shot] = s.art ? [] : firstPicture(s);
  if (!shot) return drawing;
  shot.onerror = () => shot.replaceWith(drawing);
  return shot;
}

// This boat opens a different app, so it uses a plain symbol and the app name.
const pbsBoat = () => el('button', { className: 'boat', style: '--boat:#2b6f78', ariaLabel: 'Open the PBS KIDS Video app', onclick: () => Host.openPbsKids() },
  el('div', { className: 'sail' }, drawArt('kite')), el('div', { className: 'hull' }, el('span', { textContent: 'PBS KIDS app' })));

const gamesBoat = () => el('button', { className: 'boat', style: '--boat:#355f9e', ariaLabel: 'Games', onclick: () => go('games') },
  el('div', { className: 'sail', style: '--boat:#cfe9e6' }, cover(['balloon', 'dog', 'star'])), el('div', { className: 'hull' }, el('span', { textContent: 'Games' })));

function home() {
  const full = shows.filter(s => s.videos.length);
  const bar = el('div', { className: 'bar' }, el('h1', { textContent: full.length || settings.games ? 'Pick a boat' : 'Puddlewink' }), parentButton());
  if (!full.length && !settings.pbsBoat && !settings.games) {
    return [bar, el('div', { className: 'empty' }, el('p', { textContent: 'The pond is empty. Ask a grown-up to add some shows.' }),
      el('button', { className: 'pill', textContent: 'I am a grown-up', onclick: () => gate(() => go('manage')) }))];
  }
  const going = full.flatMap(s => s.videos.filter(started).map(v => ({ s, v }))).sort((a, b) => (b.v.played ?? 0) - (a.v.played ?? 0)).slice(0, 6);
  return [bar,
    ...(going.length ? [el('h2', { textContent: 'Keep watching' }), el('div', { className: 'reel' }, ...going.map(({ s, v }) => videoCard(s, v, s.name)))] : []),
    el('div', { className: 'fleet' }, ...full.map(s => {
      const fresh = s.videos.filter(isNew).length;
      return el('button', { className: 'boat', style: `--boat:${color(s)}`, ariaLabel: fresh ? `${s.name}, ${fresh} new` : s.name, onclick: () => go('show', { id: s.id }) },
        el('div', { className: 'sail' }, boatArt(s), fresh ? el('span', { className: 'tag new', textContent: `${fresh} new` }) : ''),
        el('div', { className: 'hull' }, el('span', { textContent: s.name })));
    }), ...(settings.games ? [gamesBoat()] : []), ...(settings.pbsBoat ? [pbsBoat()] : []))];
}

function show() {
  const s = shows.find(x => x.id === view.id), videos = [...s.videos].sort(byTitle), next = nextOf(videos);
  return [
    el('div', { className: 'bar' },
      el('button', { className: 'round', ariaLabel: 'Back', onclick: () => go('home') }, icon('back')),
      el('h1', { textContent: s.name }),
      el('button', { className: 'pill', textContent: started(next) ? 'Continue' : 'Play', onclick: () => play(queueFrom(s, next)) })),
    el('div', { className: 'shelf' }, ...videos.map(v => videoCard(s, v))),
  ];
}

const backTo = (name, label) => el('button', { className: 'round', ariaLabel: label, onclick: () => go(name) }, icon('back'));

function games() {
  const group = age => el('div', { className: 'menu' }, ...GAMES.filter(g => g.age === age).map(g =>
    el('button', { onclick: () => { startClock(); go('game', { id: g.id }); } }, cover(g.cover), g.name)));
  return [el('div', { className: 'bar' }, backTo('home', 'Back'), el('h1', { textContent: 'Games' })),
    el('h2', { textContent: 'Age 2 and up' }), group(2), el('h2', { textContent: 'Age 4 and up' }), group(4)];
}

const game = () => [el('div', { className: 'bar' }, backTo('games', 'Back to the games'), el('h1', { textContent: GAMES.find(g => g.id === view.id).name })), el('div', { className: 'board' })];

function startClock() {
  if (!settings.limit || settings.deadline) return;
  settings.deadline = Date.now() + settings.limit * MINUTE;
  save();
}

function play(queue) {
  startClock();
  Host.play(JSON.stringify(queue.map(v => v.id)), String(settings.deadline));
}

function sleep() {
  return [el('div', { className: 'sleep' }, el('h1', { textContent: 'The boats are asleep' }),
    el('p', { textContent: 'Video time is over. See you soon!' }),
    el('button', { className: 'pill quiet', textContent: 'Grown-ups', onclick: () => gate(() => go('manage')) }))];
}

// ---------- PIN ----------
function gate(open) {
  let typed = '';
  const dots = el('p', { className: 'dots' });
  const write = () => dots.replaceChildren(...[0, 1, 2, 3].map(i => el('i', { className: i < typed.length ? 'full' : '' })));
  const press = k => {
    dots.classList.remove('wrong');
    typed = k === '←' ? typed.slice(0, -1) : typed + k;
    if (typed.length === 4) {
      if (typed === settings.pin) { closeGate(); open(); return; }
      typed = '';
      dots.classList.add('wrong');
    }
    write();
  };
  write();
  $('gate').replaceChildren(el('div', { className: 'card' }, el('p', { textContent: 'Grown-ups: type the PIN' }), dots,
    el('div', { className: 'keys' }, ...['1', '2', '3', '4', '5', '6', '7', '8', '9', '←', '0', 'Close'].map(k =>
      el('button', { textContent: k, ariaLabel: k === '←' ? 'Delete' : k, style: k === 'Close' ? 'font-size:17px' : '', onclick: () => k === 'Close' ? closeGate() : press(k) })))));
  $('gate').hidden = false;
}
function closeGate() { $('gate').hidden = true; $('gate').replaceChildren(); }

// ---------- Manage ----------
const TABS = [['shows', 'Shows'], ['download', 'Download'], ['settings', 'Settings']];
const LAST = 10;
// PBS KIDS shows, as text only. A show with a directory id has an official video podcast.
// The other shows open in the PBS KIDS Video app.
const PBS_SHOWS = [
  { name: "Daniel Tiger's Neighborhood" }, { name: 'Sesame Street', directoryId: 264537349 },
  ...["Alma's Way", 'Carl the Collector', 'Count on June Bug', 'Curious George', 'Dinosaur Train', 'Elinor Wonders Why', 'Lyla in the Loop',
    'Odd Squad', 'Phoebe & Jay', "Rosie's Rules", 'Weather Hunters', 'Wild Kratts', 'Work It Out Wombats!'].map(name => ({ name })),
];
const form = { search: '', find: '', feed: null, picked: new Set(), note: '', busy: '', pin: '', kind: 'episode' };
const button = (textContent, onclick, quiet = false) => el('button', { className: quiet ? 'pill quiet' : 'pill', textContent, onclick });
const input = (label, key, props = {}) => el('label', {}, label, el('input', { value: form[key], oninput: e => { form[key] = e.target.value; }, ...props }));
const megabytes = n => n >= 1e9 ? `${(n / 1e9).toFixed(1)} GB` : `${Math.round(n / 1e6)} MB`;
const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`;
const sizeOf = videos => videos.reduce((sum, v) => sum + (v.size ?? 0), 0);
const line = (text, detail, ...buttons) => el('div', { className: 'line' }, el('div', {}, text, el('small', { textContent: detail })), ...buttons);
const patchVideo = (v, patch) => { Host.patchVideo(v.id, JSON.stringify(patch)); readLibrary(); };
// The first tap asks. The second tap does the work.
const twice = (textContent, run) => el('button', { textContent, onclick: e => {
  if (e.target.dataset.sure) run(); else { e.target.dataset.sure = 1; e.target.textContent = 'Tap again'; }
} });
const problem = v => v.health && v.health !== 'ok' ? v.health : v.slow >= 3 ? `Slow: ${v.slow} stops in the last play` : '';

function manage() {
  const tab = view.tab ?? 'shows';
  return [el('div', { className: 'settings' },
    el('div', { className: 'bar' }, el('button', { className: 'round', ariaLabel: 'Back to the shows', onclick: () => go('home') }, icon('back')), el('h1', { textContent: 'Manage' })),
    el('div', { className: 'seg' }, ...TABS.map(([id, text]) => el('button', { textContent: text, className: id === tab ? 'on' : '', onclick: () => go('manage', { tab: id }) }))),
    el('p', { className: 'note', id: 'work-note', textContent: workNote }),
    ...{ shows: showsTab, download: downloadTab, settings: settingsTab }[tab]())];
}

function showsTab() {
  const all = shows.flatMap(s => s.videos), bad = all.filter(problem);
  return [
    el('section', {}, el('h2', { textContent: 'Quick actions' }),
      el('p', { textContent: `${plural(all.length, 'video')}, ${megabytes(sizeOf(all))}. Free space: ${megabytes(+Host.freeSpace())}.` }),
      el('div', { className: 'actions' }, button('Add a folder', () => Host.addFolder()), button('Look for new files', () => Host.refreshFolders(), true),
        ...(settings.sources.length ? [button('Get new episodes', getNew, true)] : []))),
    ...(bad.length ? [el('section', {}, el('h2', { textContent: 'Videos with a problem' }), ...bad.map(v => line(v.title, problem(v), twice('Remove', () => { Host.removeVideo(v.id); readLibrary(); redraw(); }))))] : []),
    el('section', {}, el('h2', { textContent: 'Shows' }), ...(shows.length ? shows.map(s => line(s.name,
      `${plural(s.videos.length, 'video')}, ${s.videos.filter(watched).length} watched, ${megabytes(sizeOf(s.videos))}`,
      el('button', { className: 'get', textContent: 'Open', onclick: () => go('manageShow', { id: s.id }) }))) : [el('p', { textContent: 'There are no shows. Add a folder, or open Download.' })])),
  ];
}

const artButton = (s, art, ariaLabel, on, content) => el('button', { style: `--boat:${color(s)}`, className: on ? 'on' : '', ariaLabel,
  onclick: () => { Host.patchShow(s.id, JSON.stringify({ art })); readLibrary(); redraw(); } }, content);

function manageShow() {
  const s = shows.find(x => x.id === view.id), videos = [...s.videos].sort(byTitle);
  const setAll = patch => { for (const v of videos) Host.patchVideo(v.id, JSON.stringify(patch(v))); readLibrary(); redraw(); };
  const removeMany = list => { for (const v of list) Host.removeVideo(v.id); readLibrary(); redraw(); };
  const frame = el('input', { type: 'number', min: 0, max: 600, value: s.frameAt ?? 45, inputMode: 'numeric' });
  return [el('div', { className: 'settings' },
    el('div', { className: 'bar' }, el('button', { className: 'round', ariaLabel: 'Back to Manage', onclick: () => go('manage') }, icon('back')), el('h1', { textContent: s.name })),
    el('p', { className: 'note', id: 'work-note', textContent: workNote }),
    el('section', {}, el('h2', { textContent: 'Show picture' }),
      el('div', { className: 'arts' }, ...(firstPicture(s).length ? [artButton(s, '', 'Picture of the first episode', !s.art, firstPicture(s)[0])] : []),
        ...NAMES.map(n => artButton(s, n, n, s.art ? n === s.art : !firstPicture(s).length && n === symbolFor(s, shows.indexOf(s)), drawArt(n))))),
    el('section', {}, el('h2', { textContent: 'Episode pictures' }),
      el('label', {}, 'Take the picture at this second. Use a later second to skip the intro.', frame),
      el('div', { className: 'actions' }, button('Make new pictures', () => Host.newPictures(s.id, Math.max(0, Math.round(+frame.value))), true))),
    el('section', {}, el('h2', { textContent: 'All episodes' }), el('div', { className: 'actions' },
      button('Mark as watched', () => setAll(v => ({ opened: true, position: v.duration })), true),
      button('Mark as new', () => setAll(() => ({ opened: false, position: 0 })), true)),
      el('div', { className: 'line' }, el('div', { textContent: 'Remove watched episodes' }), twice('Remove', () => removeMany(videos.filter(watched)))),
      el('div', { className: 'line' }, el('div', { textContent: 'Remove the show' }), twice('Remove', () => { Host.removeShow(s.id); readLibrary(); go('manage'); })),
      el('p', { textContent: 'The app deletes only files that it downloaded. Files in your own folders stay.' })),
    el('section', {}, el('h2', { textContent: plural(videos.length, 'episode') }), ...videos.map(v => episodeRow(v)))) ];
}

function episodeRow(v) {
  const status = watched(v) ? 'Watched' : started(v) ? `${minutesLeft(v)} min left` : isNew(v) ? 'New' : 'Opened';
  const facts = [status, v.quality, v.size ? megabytes(v.size) : '', v.captions ? 'Captions' : '', problem(v) || 'Good file'].filter(Boolean).join(', ');
  const text = el('textarea', { value: v.description ?? '', placeholder: 'Description', rows: 3 });
  return el('details', { className: 'episode' }, el('summary', {}, v.title, el('small', { textContent: facts })),
    text, el('div', { className: 'actions' },
      button('Save description', e => { patchVideo(v, { description: text.value.trim() }); e.target.textContent = 'Saved'; }),
      button(watched(v) ? 'Mark as new' : 'Mark as watched', () => { patchVideo(v, watched(v) ? { opened: false, position: 0 } : { opened: true, position: v.duration }); redraw(); }, true),
      el('span', { className: 'line' }, twice('Remove', () => { Host.removeVideo(v.id); readLibrary(); redraw(); }))));
}

// ---------- Downloads ----------
const have = from => downloads.some(d => d.from === from && d.state !== 'failed') || shows.some(s => s.videos.some(v => v.from === from));

function startDownloads(feed, episodes) {
  const wanted = episodes.filter(e => !have(e.from));
  for (const { title, description, from } of wanted) Host.download(JSON.stringify({ show: feed.name, title, description, from }));
  downloads = [...downloads, ...wanted.map(e => ({ id: '', from: e.from, title: e.title, show: feed.name, state: 'waiting' }))];
  if (!settings.sources.some(s => s.url === feed.url)) { settings.sources.push({ name: feed.name, url: feed.url }); save(); }
  Host.updateDownloads();
  return wanted.length;
}

async function busy(text, run) {
  Object.assign(form, { busy: text, note: '' });
  redraw();
  try { await run(); } catch (e) { form.note = e.message; }
  form.busy = '';
  if (view.name === 'manage') redraw();
}

const openPodcast = show => busy(`Open ${show.name}…`, async () => { form.feed = await feedOf(show.directoryId); form.picked = new Set(); form.kind = 'episode'; form.find = ''; });

const getNew = () => {
  go('manage', { tab: 'download' });
  busy('Look for new episodes…', async () => {
    let count = 0;
    const failed = [];
    for (const { name, url } of settings.sources) {
      try {
        const feed = await readFeed(url);
        const episodes = feed.episodes.filter(e => e.kind !== 'clip');
        const known = episodes.findIndex(e => have(e.from)); // everything above the newest one on the phone
        count += startDownloads(feed, episodes.slice(0, known < 0 ? LAST : known));
      } catch { failed.push(name); }
    }
    throw new Error(`${plural(count, 'new episode')} started.${failed.length ? ` These feeds did not open: ${failed.join(', ')}.` : ''}`);
  });
};

function feedList() {
  const { feed, picked } = form, open = feed.episodes.filter(e => !have(e.from));
  const kinds = new Set(feed.episodes.map(e => e.kind));
  const shown = feed.episodes.filter(e => kinds.size === 1 ? true : form.kind === 'clip' ? e.kind === 'clip' : e.kind !== 'clip');
  const seg = kinds.has('clip') && kinds.size > 1 ? el('div', { className: 'seg' },
    ...['episode', 'clip'].map(kind => el('button', { textContent: kind === 'episode' ? 'Episodes' : 'Clips', className: form.kind === kind ? 'on' : '', onclick: () => { form.kind = kind; redraw(); } }))) : null;
  const start = list => { const n = startDownloads(feed, list); form.picked = new Set(); form.note = `${plural(n, 'download')} started.`; redraw(); };
  const rows = found => found.map(e => el('label', { className: 'pick' }, el('input', { type: 'checkbox', checked: picked.has(e.from), disabled: have(e.from), onchange: ev => {
    if (ev.target.checked) picked.add(e.from); else picked.delete(e.from);
    redraw();
  } }), el('div', {}, e.title, el('small', { textContent: [have(e.from) ? 'Saved or in the list' : '', e.seconds ? `${Math.ceil(e.seconds / 60)} min` : '', e.expires ? `Until ${new Date(e.expires).toLocaleDateString()}` : '', e.date ? new Date(e.date).toLocaleDateString() : '', e.size ? megabytes(e.size) : '', e.description.slice(0, 110)].filter(Boolean).join('. ') }))))
  ;
  const list = el('div');
  const filter = () => {
    const found = shown.filter(e => e.title.toLowerCase().includes(form.find.trim().toLowerCase()));
    list.replaceChildren(...(found.length ? rows(found) : [el('p', { textContent: 'No video has this name.' })]));
  };
  filter();
  return [el('h2', { textContent: feed.name, style: 'margin-top:18px' }),
    el('p', { textContent: `${feed.episodes.length} video episodes. ${feed.episodes.length - open.length} are saved or in the download list.` }),
    ...(seg ? [seg] : []),
    el('label', {}, 'Find a video', el('input', { type: 'search', value: form.find, oninput: e => { form.find = e.target.value; filter(); } })),
    el('div', { className: 'actions' }, button(`Last ${LAST}`, () => start(shown.slice(0, LAST))),
      button(picked.size ? `Download ${picked.size} selected` : 'Select episodes below', () => start(open.filter(e => picked.has(e.from))), true)),
    list];
}

const showRow = show => line(show.name, show.url ? 'Videos to save on this phone'
  : show.directoryId ? 'Video podcast from Sesame Workshop, saved here' : 'Watch in the PBS KIDS Video app',
  ...(show.url ? [el('button', { className: 'get', textContent: 'Episodes', onclick: () => busy(`Open ${show.name}…`, async () => { form.feed = await readFeed(show.url); form.picked = new Set(); form.kind = 'episode'; form.find = ''; }) })] : []),
  ...(show.directoryId ? [el('button', { className: 'get', textContent: 'Podcast', onclick: () => openPodcast(show) })] : []),
  el('button', { className: 'get', textContent: 'Open app', onclick: () => Host.openPbsKids() }));

function downloadTab() {
  if (form.feed) return [el('section', {}, button('Back to the shows', () => { form.feed = null; form.note = ''; redraw(); }, true),
    el('p', { className: 'note', textContent: form.busy || form.note }), ...feedList()), el('section', { id: 'downloads' }, ...downloadRows())];
  if (pbsList === null && !pbsLoading && pbsLoadAllowed) {
    pbsLoading = true;
    pbsLoadAllowed = false;
    pbsShows().then(list => { pbsList = list.map(s => { const match = PBS_SHOWS.find(p => p.name === s.name); return match && match.directoryId ? { ...s, directoryId: match.directoryId } : s; }); pbsLoading = false; form.note = ''; if (view.name === 'manage') redraw(); })
      .catch(() => { pbsLoading = false; form.note = 'The PBS KIDS list did not open. Look at the internet connection.'; if (view.name === 'manage') redraw(); });
  }
  const list = el('div');
  const filter = () => {
    const found = (pbsList ?? PBS_SHOWS).filter(s => s.name.toLowerCase().includes(form.search.trim().toLowerCase()));
    list.replaceChildren(...(found.length ? found.map(showRow) : [el('p', { textContent: 'This list has no show with that name. The PBS KIDS Video app can have more shows.' })]));
  };
  filter();
  return [
    el('section', {}, el('h2', { textContent: 'PBS KIDS shows' }),
      el('p', { textContent: 'Open a show to save its episodes on this phone. PBS changes its list of episodes from time to time.' }),
      el('label', {}, 'Show name', el('input', { type: 'search', value: form.search, oninput: e => { form.search = e.target.value; filter(); } })),
      el('p', { className: 'note', textContent: form.busy || form.note }), list),
    el('section', { id: 'downloads' }, ...downloadRows()),
    el('section', {}, el('h2', { textContent: 'Home screen' }),
      el('label', { className: 'pick' }, el('input', { type: 'checkbox', checked: settings.pbsBoat, onchange: e => { settings.pbsBoat = e.target.checked; save(); } }),
        el('div', {}, 'Show a boat that opens the PBS KIDS Video app', el('small', { textContent: 'The video time limit and the pinned screen do not include that app.' })))),
  ];
}

const downloadState = d => d.state === 'failed' ? d.error : d.state === 'waiting' ? 'Waiting'
  : `${d.state === 'paused' ? 'Wait for the network. ' : ''}${megabytes(d.done)}${d.total > 0 ? ` of ${megabytes(d.total)}` : ''}${d.speed > 0 ? `, ${(d.speed / 1e6).toFixed(1)} MB/s` : ''}`;
const downloadRows = () => downloads.length ? [el('h2', { textContent: `Downloads (${downloads.length})` }),
  ...(downloads.length > 1 ? [el('div', { className: 'actions' }, button('Stop all', () => { downloads.forEach(d => d.id && Host.cancelDownload(d.id)); Host.updateDownloads(); }, true))] : []),
  ...downloads.map(d => el('div', { className: 'line' },
  el('div', {}, d.title, el('small', { textContent: `${d.show ? `${d.show}. ` : ''}${downloadState(d)}` }),
    d.state === 'failed' || d.state === 'waiting' ? '' : el('progress', { max: 1, ...(d.total > 0 ? { value: d.done / d.total } : {}) })),
  ...(d.state === 'failed' ? [el('button', { textContent: 'Try again', onclick: () => { Host.cancelDownload(d.id); Host.download(JSON.stringify({ show: d.show, title: d.title, description: d.description, from: d.from })); Host.updateDownloads(); } })] : []),
  el('button', { textContent: d.state === 'failed' ? 'Clear' : 'Stop', disabled: !d.id, onclick: () => { Host.cancelDownload(d.id); Host.updateDownloads(); } })))] : [];

function settingsTab() {
  const minutes = settings.deadline ? Math.ceil((settings.deadline - Date.now()) / MINUTE) : 0;
  return [
    el('section', {}, el('h2', { textContent: 'Video time' }),
      el('p', { textContent: !settings.limit ? 'There is no limit.' : !settings.deadline ? 'The time starts with the next video or game.' : minutes > 0 ? `${minutes} minutes are left.` : 'The time is over.' }),
      el('div', { className: 'seg' }, ...[[0, 'Off'], [15, '15'], [30, '30'], [45, '45'], [60, '60'], [90, '90']].map(([m, text]) =>
        el('button', { textContent: text, ariaLabel: m ? `${m} minutes` : 'Off', className: m === settings.limit ? 'on' : '', onclick: () => { settings.limit = m; settings.deadline = 0; save(); redraw(); } }))),
      settings.deadline ? el('div', { className: 'actions' }, button('Start the time again', () => { settings.deadline = 0; save(); redraw(); }, true)) : ''),
    el('section', {}, el('h2', { textContent: 'Games' }),
      el('label', { className: 'pick' }, el('input', { type: 'checkbox', checked: settings.games, onchange: e => { settings.games = e.target.checked; save(); } }),
        el('div', {}, 'Show the boat with the games', el('small', { textContent: 'Game time counts in the video time.' })))),
    el('section', {}, el('h2', { textContent: 'Keep my child in this app' }),
      el('p', { textContent: 'Android pins the app to the screen. To leave, hold Back and Overview, or swipe up and hold.' }),
      el('div', { className: 'actions' }, button('Pin the app', () => { go('home'); Host.pinScreen(); }, true))),
    el('section', {}, el('h2', { textContent: 'PIN' }), input('New PIN, 4 digits', 'pin', { inputMode: 'numeric', maxLength: 4 }),
      el('div', { className: 'actions' }, button('Change the PIN', e => {
        const good = /^\d{4}$/.test(form.pin);
        if (good) { settings.pin = form.pin; form.pin = ''; save(); }
        e.target.textContent = good ? 'The PIN changed' : 'Type 4 digits';
      }, true))),
  ];
}

function redraw() {
  if (view.name === 'game' && !asleep()) return; // do not start the game again
  const at = $('view').scrollTop, open = [...document.querySelectorAll('details')].map(d => d.open), focus = document.activeElement?.closest?.('input, textarea') ? [...document.querySelectorAll('input, textarea')].indexOf(document.activeElement) : -1;
  draw();
  document.querySelectorAll('details').forEach((d, i) => { d.open = !!open[i]; });
  $('view').scrollTop = at;
  if (focus >= 0) document.querySelectorAll('input, textarea')[focus]?.focus();
}

// ---------- Calls from MainActivity ----------
window.downloadsChanged = list => {
  const finished = downloads.some(d => d.id && !list.some(x => x.id === d.id));
  downloads = list;
  if (finished) { readLibrary(); if (!isManage()) redraw(); }
  $('downloads')?.replaceChildren(...downloadRows());
};
const setWork = text => { workNote = text; if ($('work-note')) $('work-note').textContent = text; };
window.workStarted = () => setWork('Read the videos. This can take some minutes.');
window.workDone = error => { setWork(error); readLibrary(); redraw(); };
window.playerClosed = failed => {
  readLibrary();
  redraw();
  if (failed) $('view').prepend(el('p', { className: 'pill quiet', style: 'padding:14px 20px', textContent: 'This video does not play on this device.' }));
};
window.setInsets = (top, bottom) => {
  document.documentElement.style.setProperty('--top', `${top}px`);
  document.documentElement.style.setProperty('--bottom', `${bottom}px`);
};
window.onBack = () => {
  if (!$('gate').hidden) { closeGate(); return true; }
  if (view.name === 'manageShow') { go('manage'); return true; }
  if (view.name === 'game') { go('games'); return true; }
  if (view.name !== 'home') { go('home'); return true; }
  return false;
};

window.setInsets(...Host.insets().split(',').map(Number));
readLibrary();
draw();
Host.updateDownloads();
setInterval(() => { if (asleep() && !isManage() && !document.body.classList.contains('night')) draw(); }, 1000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) { Host.updateDownloads(); } });
