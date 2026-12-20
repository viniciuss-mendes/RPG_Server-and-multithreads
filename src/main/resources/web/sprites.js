// Pixel art seen from the front. Each row is the left half of a drawing; the right half mirrors it.

const COLORS = {
  k: '#17121f', w: '#f4efe4', g: '#a3acba', G: '#626b7c', s: '#e9b68d', S: '#b97f5b',
  r: '#c9453f', R: '#86292f', y: '#f1c253', Y: '#a8742a', n: '#7d5230', N: '#4c3021',
  p: '#8152b8', P: '#4c2d74', l: '#79b356', L: '#437339', b: '#4a78cc', B: '#294782',
  c: '#86d7dd', z: '#a9bd93', Z: '#6d8560', o: '#ee7d31',
};

const DRAWINGS = {
  GUERREIRO: [
    '......rr',
    '.....krr',
    '....kkgg',
    '...kGggg',
    '...kGggg',
    '...kGkkk',
    '...kGksk',
    '...kkkss',
    '..kGkkgg',
    '.kGGkrrr',
    '.kggkrrr',
    '.kGkkyyy',
    '.kskkrrr',
    '..kkkGkk',
    '...kkGk.',
    '...kNNk.',
  ],
  LADRAO: [
    '........',
    '.....kkk',
    '....kLLL',
    '...kLLll',
    '...kLlkk',
    '...kLksk',
    '...kLkss',
    '....kLkk',
    '...kLLll',
    '..kLkLll',
    '..kLkNNN',
    '..kskLyL',
    '...kkLLL',
    '....kNNk',
    '....kNk.',
    '...kkkk.',
  ],
  MAGO: [
    '.......k',
    '......kp',
    '......kp',
    '.....kPp',
    '.....kPy',
    '...kkPpp',
    '..kkkkkk',
    '....ksks',
    '....ksss',
    '...kkwww',
    '..kPkwww',
    '.kPpkPww',
    '.kskkPpp',
    '..kkPPpp',
    '...kPPpp',
    '...kkkkk',
  ],
  PALADINO: [
    '......ky',
    '....kkyy',
    '...kwwww',
    '...kwwyw',
    '...kwkkk',
    '...kwkbk',
    '...kkwyw',
    '..kykkww',
    '.kyykwwy',
    '.kwwkwyy',
    '.kwgkwwy',
    '.kskkyyy',
    '..kkkwww',
    '....kwgk',
    '....kgk.',
    '...kYYk.',
  ],
  ANIMAL: [
    '..kk....',
    '..kGk...',
    '..kGGkkk',
    '..kGGGgg',
    '..kGgggg',
    '..kGykgg',
    '..kGgggw',
    '...kggwk',
    '....kwwr',
    '..kkGkww',
    '.kGGGggw',
    '.kGgkGgw',
    '.kwkkGgw',
    '..kkGGgg',
    '...kGGk.',
    '..kwwwk.',
  ],
  TROLL: [
    '........',
    '.....kkk',
    '.k..kLll',
    '.kLkLlll',
    '..kkLkkl',
    '...kLryl',
    '...kLlll',
    '..kkLkwk',
    '.kLLkLll',
    'kLLlkLll',
    'kLlkkLll',
    'kLlkkNNN',
    'kllknnnn',
    '.kk.kNnn',
    '....kLlk',
    '...kLLLk',
  ],
  DRAGAO: [
    '..k.....',
    '..kYk...',
    '...kYkkk',
    '...kRRrr',
    '..kRrrrr',
    '..kRykrr',
    '...kRrrr',
    'k...krkr',
    'kRk.kkyy',
    'kRRkRryy',
    '.kRkRrYY',
    '..kkRryy',
    '...kRrYY',
    '...kRryy',
    '...kRRkk',
    '..kwwwk.',
  ],
  ZUMBI: [
    '........',
    '....kkkk',
    '...kNNNN',
    '...kZNNz',
    '...kZzzz',
    '...kZkkz',
    '...kZkrz',
    '....kZzk',
    '...kkZwk',
    '..kBkbbz',
    '.kZzkbbb',
    '.kzkkBbb',
    'kzzk.kbz',
    '.kk.kNNN',
    '....kNkk',
    '...kzzk.',
  ],
  CHEFE: [
    '....k...........',
    '....kY..........',
    '....kYk.........',
    '.....kYk....kkkk',
    '.....kyYk.kkPPPP',
    'k.....kyYkPPpppp',
    'kk.....kkPPppppp',
    'kPk.....kPpppppp',
    'kPPk....kPkkpppp',
    'kPPPk..kPPkykppp',
    'kPpPPk.kPPkyrkpp',
    'kPppPPkkPPpkkppp',
    'kPpppPPkPPpppppp',
    '.kPppPPkkPPppkpp',
    '.kPpppPPkPPpppkp',
    '.kPpkpPPkkPPPPPP',
    '..kkkppPPkkwkwkw',
    '..k..kpPPkRkrrrr',
    '.....kkpPkRrrrrr',
    '.......kPkkwkwkw',
    '.......kkPPkPPPP',
    '......kPPPPPkkkk',
    '.....kPPpppPPyyy',
    '....kPPppppPyyYY',
    '....kPppkppPyyyy',
    '....kPpkkPpPyyYY',
    '...kkPpk.kPPyyyy',
    '..kwkwkwkkPPkyYY',
    '..kkkkkkkPPPPkkk',
    '........kwkwkwk.',
  ],
};

/** The size of a drawing, in its own pixels. */
export const SIZE = { hero: { width: 16, height: 16 }, boss: { width: 32, height: 30 } };

const ready = new Map();

/** A canvas with the drawing, one pixel for each pixel. `flat` paints it all in one colour. */
export function sprite(name, flat = null) {
  const key = `${name} ${flat}`;
  if (!ready.has(key)) {
    const half = DRAWINGS[name];
    const width = half[0].length * 2;
    const canvas = Object.assign(document.createElement('canvas'), { width, height: half.length });
    const context = canvas.getContext('2d');
    half.forEach((row, y) => {
      [...row].forEach((letter, x) => {
        if (letter === '.') return;
        context.fillStyle = flat ?? COLORS[letter];
        context.fillRect(x, y, 1, 1);
        context.fillRect(width - 1 - x, y, 1, 1);
      });
    });
    ready.set(key, canvas);
  }
  return ready.get(key);
}

/** A picture of a class for the page, enlarged by the style sheet. */
export function portrait(name) {
  const source = sprite(name);
  const canvas = Object.assign(document.createElement('canvas'), {
    width: source.width, height: source.height, className: 'portrait',
  });
  canvas.ariaHidden = 'true';
  canvas.getContext('2d').drawImage(source, 0, 0);
  return canvas;
}
