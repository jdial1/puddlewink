import { el } from './dom.js';

// Each game fills a board. A game has no score and no end. A wrong tap has no penalty.
const SOUNDS = { dog: 'woof', cat: 'meow', cow: 'moo', pig: 'oink', frog: 'ribbit', lion: 'roar', duck: 'quack', sheep: 'baa', horse: 'neigh', owl: 'hoo hoo',
  chicken: 'cluck cluck', mouse: 'squeak', monkey: 'ooh ooh, ah ah', bee: 'buzz', tiger: 'grr', bear: 'growl', elephant: '', giraffe: '', panda: '', penguin: '', rabbit: '', fish: '' };
const ANIMALS = Object.keys(SOUNDS);
const FOODS = ['apple', 'banana', 'strawberry', 'carrot', 'watermelon', 'corn', 'cheese', 'cookie', 'bread', 'grapes'];
const THINGS = ['balloon', 'gift', 'star', 'car', 'train', 'ball', 'rocket', 'flower', 'sun'];
// These have shapes that a child can tell apart.
const SHAPES = ['duck', 'elephant', 'fish', 'rabbit', 'giraffe', 'penguin', 'horse', 'car', 'train', 'star', 'banana', 'balloon', 'rocket', 'carrot', 'gift', 'apple'];
const COLORS = [['Red', 0], ['Blue', 210], ['Green', 115], ['Purple', 275], ['Orange', 25, 1.45]];

const random = n => Math.floor(Math.random() * n);
const mix = list => list.map(x => [Math.random(), x]).sort((a, b) => a[0] - b[0]).map(([, x]) => x);
const pick = (list, n, not = []) => mix(list.filter(x => !not.includes(x))).slice(0, n);
const say = text => Host.say(text);
const talk = animal => SOUNDS[animal] ? `The ${animal} says ${SOUNDS[animal]}!` : `${animal}!`;
export const pic = (name, className = '') => el('img', { src: `/games/${name}.webp`, alt: '', draggable: false, className });
const tile = (name, onclick, className = '') => el('button', { className: `tile ${className}`, ariaLabel: name, onclick }, pic(name));

// Starts a short animation again, also when it runs now.
function move(node, className) {
  node.classList.remove(className);
  void node.offsetWidth;
  node.classList.add(className);
}

// Runs later, but only if the child is still in the same game.
const later = (board, ms, run) => setTimeout(() => { if (board.isConnected) run(); }, ms);

function cheer(board, text, next) {
  say(text);
  board.append(el('div', { className: 'cheer' }, pic('party')));
  later(board, 2000, next);
}

// ---------- Age 2 ----------
function balloons(board) {
  let popped = 0;
  say('Pop the balloons!');
  const add = (lane, wait) => {
    const [color, turn, light = 1] = COLORS[random(COLORS.length)];
    const b = el('button', { className: 'balloon', ariaLabel: `${color} balloon`,
      style: `left:${lane * 22 + random(4)}%; --rest:${random(60)}%; animation-duration:${7 + random(5)}s; animation-delay:${-wait}s` }, pic('balloon'));
    b.firstChild.style.filter = `hue-rotate(${turn}deg) brightness(${light})`;
    b.onanimationend = e => { if (e.target === b) { b.remove(); add(lane, 0); } };
    // The balloon moves, so the first touch counts, not the full tap.
    b.onpointerdown = b.onclick = () => {
      if (b.classList.contains('popped')) return;
      b.style.top = `${b.offsetTop + new DOMMatrix(getComputedStyle(b).transform).m42}px`;
      b.onanimationend = null;
      b.classList.add('popped');
      b.replaceChildren(pic('star'));
      popped++;
      say(popped % 10 ? `Pop! ${color}!` : `Pop! ${popped} balloons!`);
      later(board, 600, () => { b.remove(); add(lane, 0); });
    };
    board.append(b);
  };
  [0, 1, 2, 3].forEach(lane => add(lane, lane * 1.5));
}

function friends(board, last = []) {
  const names = pick(ANIMALS, 6, last), left = new Set(names);
  if (!last.length) say('Tap an animal!');
  board.replaceChildren(el('div', { className: 'six' }, ...names.map(name => tile(name, e => {
    move(e.currentTarget, 'hop');
    say(talk(name));
    if (left.delete(name) && !left.size) later(board, 2800, () => cheer(board, 'Hooray! New friends!', () => friends(board, names)));
  }))));
}

function peekaboo(board, last = []) {
  const names = pick(ANIMALS, 4, last), left = new Set(names);
  if (!last.length) say('Who is in the gift?');
  board.replaceChildren(el('div', { className: 'four' }, ...names.map(name => {
    const b = tile('gift', () => {
      if (left.delete(name)) {
        b.replaceChildren(pic(name));
        b.ariaLabel = name;
        if (!left.size) later(board, 3200, () => peekaboo(board, names));
      }
      move(b, 'hop');
      say(`Peekaboo! ${talk(name)}`);
    });
    return b;
  })));
}

function feed(board, last = []) {
  const [animal] = pick(ANIMALS, 1, last), mouth = el('div', { className: 'big' }, pic(animal)), foods = pick(FOODS, 3);
  let eaten = 0;
  say(`The ${animal} is hungry!`);
  const plate = i => tile(foods[i], e => {
    const b = e.currentTarget, from = b.getBoundingClientRect(), to = mouth.getBoundingClientRect();
    if (eaten === 5 || b.classList.contains('eaten')) return;
    eaten++;
    b.classList.add('eaten');
    b.firstChild.style.transform = `translate(${to.x + to.width / 2 - from.x - from.width / 2}px, ${to.y + to.height * 0.65 - from.y - from.height / 2}px) scale(.2)`;
    say(`Yum! ${foods[i]}!`);
    later(board, 500, () => {
      move(mouth, 'hop');
      foods[i] = pick(FOODS, 1, foods)[0];
      b.replaceWith(plate(i));
      if (eaten === 5) later(board, 1200, () => cheer(board, `The ${animal} is full. Thank you!`, () => feed(board, [animal])));
    });
  });
  board.replaceChildren(el('div', { className: 'ask' }, mouth, el('div', { className: 'row' }, plate(0), plate(1), plate(2))));
}

// ---------- Age 4 ----------
function memory(board, level = 0) {
  const pairs = [2, 3, 4, 6][Math.min(level, 3)], cards = mix(pick([...ANIMALS, ...THINGS], pairs).flatMap(n => [n, n]));
  let open = [], found = 0;
  if (!level) say('Find two the same!');
  board.replaceChildren(el('div', { className: `cards of${cards.length}` }, ...cards.map(name => {
    const b = el('button', { className: 'tile closed', ariaLabel: 'Card', onclick: () => {
      if (!b.classList.contains('closed') || open.length === 2) return;
      b.classList.remove('closed');
      b.ariaLabel = name;
      say(name);
      open.push(b);
      if (open.length < 2) return;
      const [one, two] = open;
      if (one.ariaLabel === two.ariaLabel) {
        open = [];
        found++;
        [one, two].forEach(c => move(c, 'hop'));
        say(`Two! ${name}!`);
        if (found === pairs) later(board, 1400, () => cheer(board, 'You found them all!', () => memory(board, level + 1)));
      } else later(board, 1200, () => { open.forEach(c => { c.classList.add('closed'); c.ariaLabel = 'Card'; }); open = []; });
    } }, pic(name));
    return b;
  })));
}

// Shows choices. A wrong choice shakes, and the child can try again.
function choices(names, answer, make, wrong, right) {
  let done = false;
  return el('div', { className: 'row' }, ...names.map(name => make(name, e => {
    if (done) return;
    if (name === answer) { done = true; move(e.currentTarget, 'hop'); right(); } else { move(e.currentTarget, 'shake'); wrong(name); }
  })));
}

// Every fifth correct answer gets a party.
const onward = (board, wins, text, next) => { say(text); later(board, 1900, () => wins % 5 ? next() : cheer(board, 'Hooray! Well done!', next)); };

function shadow(board, wins = 0, last = []) {
  const names = pick(SHAPES, wins < 5 ? 3 : 4, last), answer = names[random(names.length)], dark = pic(answer, 'dark');
  say('Who made this shadow?');
  board.replaceChildren(el('div', { className: 'ask' }, el('div', { className: 'big' }, dark), choices(names, answer, tile,
    name => say(`That is the ${name}. Try again!`),
    () => { dark.classList.remove('dark'); onward(board, wins + 1, `Yes! The ${answer}!`, () => shadow(board, wins + 1, [answer])); })));
}

function count(board, wins = 0, last = 0) {
  const most = wins < 5 ? 5 : 10, all = Array.from({ length: most }, (_, i) => i + 1), n = pick(all, 1, [last])[0];
  const near = pick(all.filter(x => Math.abs(x - n) < 4), 2, [n]), numbers = [n, ...near].sort((a, b) => a - b), [thing] = pick([...FOODS, ...THINGS, ...ANIMALS], 1);
  let counted = 0;
  say('How many?');
  const items = all.slice(0, n).map(() => el('button', { className: 'item', ariaLabel: thing, onclick: e => {
    const b = e.currentTarget;
    if (b.dataset.n) return;
    b.dataset.n = ++counted;
    b.append(el('b', { textContent: counted }));
    move(b, 'hop');
    say(String(counted));
  } }, pic(thing)));
  board.replaceChildren(el('div', { className: 'ask' }, el('div', { className: `pile ${n > 5 ? 'many' : ''}` }, ...items),
    choices(numbers, n, (x, onclick) => el('button', { className: 'tile number', textContent: x, onclick }),
      x => say(`That is ${x}. Try again!`), () => onward(board, wins + 1, `Yes! ${n}!`, () => count(board, wins + 1, n)))));
}

function pattern(board, wins = 0) {
  const kinds = wins < 5 ? ['ababa'] : ['ababa', 'aabaa', 'abbab', 'abcab'], rule = kinds[random(kinds.length)];
  const next = { ababa: 'b', aabaa: 'b', abbab: 'b', abcab: 'c' }[rule], [a, b, c] = pick([...FOODS, ...THINGS, ...ANIMALS], 3), name = { a, b, c };
  const gap = el('div', { className: 'gap', textContent: '?' });
  say('What comes next?');
  board.replaceChildren(el('div', { className: 'ask' }, el('div', { className: 'line-up' }, ...[...rule].map(k => pic(name[k])), gap),
    choices(mix([a, b, c]), name[next], tile, () => say('Look again!'),
      () => { gap.replaceChildren(pic(name[next])); move(gap, 'hop'); onward(board, wins + 1, `Yes! ${name[next]}!`, () => pattern(board, wins + 1)); })));
}

export const GAMES = [
  { id: 'balloons', age: 2, name: 'Pop the balloons', cover: ['balloon'], start: balloons },
  { id: 'friends', age: 2, name: 'Animal friends', cover: ['cow'], start: friends },
  { id: 'peekaboo', age: 2, name: 'Peekaboo', cover: ['gift'], start: peekaboo },
  { id: 'feed', age: 2, name: 'Feed the animals', cover: ['rabbit', 'carrot'], start: feed },
  { id: 'memory', age: 4, name: 'Memory pairs', cover: ['panda', 'panda'], start: memory },
  { id: 'shadow', age: 4, name: 'Find the shadow', cover: ['duck dark', 'duck'], start: shadow },
  { id: 'count', age: 4, name: 'Count', cover: ['star', 'star', 'star'], start: count },
  { id: 'pattern', age: 4, name: 'What comes next?', cover: ['apple', 'banana', 'apple'], start: pattern },
];
export const cover = names => el('div', { className: 'cover' }, ...names.map(n => pic(...n.split(' '))));
