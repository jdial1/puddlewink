// Original pictures for the sails. Each show gets a symbol and a pattern.
const SYMBOLS = {
  fish: '<path d="M18 50q22-30 48 0q-26 30-48 0zM62 50l22-17v34z"/><circle cx="32" cy="46" r="4" class="hole"/>',
  leaf: '<path d="M22 78q-8-50 56-58q2 62-46 54l-8 10z"/><path d="M30 72q12-24 34-38" class="cut"/>',
  moon: '<path d="M62 16a36 36 0 1 0 20 52a30 30 0 0 1-20-52z"/><circle cx="76" cy="30" r="5"/>',
  kite: '<path d="M50 10l26 32-26 34-26-34z"/><path d="M50 10v66M24 42h52" class="cut"/><path d="M50 76q-12 6-2 11t-2 10" class="string"/>',
  shell: '<path d="M50 82l-34-34a34 34 0 0 1 68 0z"/><path d="M50 82l-20-54M50 82V20M50 82l20-54" class="cut"/>',
  cloud: '<path d="M26 72a17 17 0 0 1 0-34a24 24 0 0 1 46-4a19 19 0 0 1 2 38z"/>',
  drop: '<path d="M50 12q30 36 30 48a30 30 0 0 1-60 0q0-12 30-48z"/><path d="M36 62a15 15 0 0 0 12 14" class="cut"/>',
  sprout: '<path d="M46 88V56q-30 2-32-28q32-2 34 20q4-28 38-28q0 34-32 36v32z"/>',
};
export const NAMES = Object.keys(SYMBOLS);

// Shows get different symbols in order, unless the parent selected one.
export const symbolFor = (show, index) => show.art || NAMES[index % NAMES.length];

export function drawArt(name) {
  const t = document.createElement('template');
  t.innerHTML = `<svg class="art" viewBox="0 0 160 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
    <rect width="160" height="100" class="back"/><circle cx="80" cy="50" r="62" class="ring"/><circle cx="80" cy="50" r="44" class="ring"/>
    <g transform="translate(30)" class="symbol">${SYMBOLS[name]}</g></svg>`;
  return t.content.firstChild;
}
