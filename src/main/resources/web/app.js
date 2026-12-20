'use strict';

const FACES = {
  GUERREIRO: '⚔️', LADRAO: '🗡️', MAGO: '🔮', PALADINO: '🛡️',
  ANIMAL: '🐺', TROLL: '👹', DRAGAO: '🐉', ZUMBI: '🧟',
};
const STATS = [
  ['life', 'vida'], ['mana', 'mana'], ['strength', 'força'], ['magic', 'magia'],
  ['armor', 'armadura'], ['resistance', 'resistência'], ['agility', 'agilidade'],
];
const RESULTS = { WON: 'Chefe derrotado! Vitória dos heróis.', LOST: 'Todos caíram. O chefe venceu.' };
const MAX_NEWS = 100;

const $ = id => document.getElementById(id);
let classes = {};
let battle = null;
let events = null;
let waiting = false;

/** Creates an element. Text is never read as HTML, so names from other players are harmless. */
function make(tag, props = {}, ...children) {
  const element = Object.assign(document.createElement(tag), props);
  element.append(...children);
  return element;
}

function bar(kind, value, max) {
  const fill = make('div');
  fill.style.width = `${100 * value / max}%`;
  return make('div', { className: `bar ${kind}` }, fill);
}

async function send(path, fields) {
  $('error').textContent = '';
  try {
    const response = await fetch(path, { method: 'POST', body: new URLSearchParams(fields) });
    if (response.ok) return true;
    $('error').textContent = (await response.json()).error;
  } catch {
    $('error').textContent = 'Sem conexão com o servidor.';
  }
  return false;
}

async function act(action, option = '') {
  if (waiting) return;
  waiting = true;
  show();
  if (await send('/api/actions', { action, option })) {
    await new Promise(done => setTimeout(done, battle.turnMillis));
  }
  waiting = false;
  show();
}

function connect() {
  events?.close();
  events = new EventSource('/api/events');
  events.onopen = () => { $('connection').hidden = true; };
  events.onerror = () => {
    $('connection').hidden = false;
    // The browser retries by itself, except after an error page.
    if (events.readyState === EventSource.CLOSED) setTimeout(connect, 3000);
  };
  events.onmessage = message => {
    const before = battle;
    battle = JSON.parse(message.data);
    if (before && battle.bossLife < before.bossLife) shake();
    for (const line of battle.news) {
      $('news').prepend(make('li', { textContent: line }));
    }
    while ($('news').children.length > MAX_NEWS) $('news').lastChild.remove();
    show();
  };
}

function shake() {
  const face = $('boss-face');
  face.classList.remove('hit');
  void face.offsetWidth; // Restarts the animation.
  face.classList.add('hit');
}

function show() {
  if (!battle) return;
  const me = battle.heroes.find(hero => hero.id === battle.you);
  const fighting = battle.phase === 'FIGHTING';

  $('boss-bar').style.width = `${100 * battle.bossLife / battle.bossMaxLife}%`;
  $('boss-life').textContent = `${battle.bossLife} / ${battle.bossMaxLife} de vida`;
  $('result').hidden = !RESULTS[battle.phase];
  $('result').textContent = RESULTS[battle.phase] ?? '';
  $('result').className = `banner ${battle.phase === 'WON' ? 'good' : ''}`;
  $('join').hidden = fighting && Boolean(me);
  $('hero').hidden = !(fighting && me);
  if (fighting && me) showHero(me);

  $('heroes').replaceChildren(...battle.heroes.map(hero => {
    const type = classes[hero.class];
    return make('li', { className: hero.life ? '' : 'down' },
      make('span', { textContent: FACES[hero.class], ariaHidden: 'true' }),
      make('div', { className: 'grow' },
        make('strong', { textContent: hero.name }),
        ` ${type.label}${hero === me ? ' (você)' : ''}${hero.life ? '' : ', caiu'}`,
        bar('life', hero.life, type.life)));
  }));
  if (!battle.heroes.length) {
    $('heroes').append(make('li', { textContent: 'Ninguém ainda. Seja o primeiro!' }));
  }
}

function showHero(me) {
  const type = classes[me.class];
  const weapon = type.weapons.find(w => w.id === me.weapon);
  $('hero-status').replaceChildren(
    make('h2', { textContent: `${FACES[me.class]} ${me.name}, ${type.label}` }),
    bar('life', me.life, type.life),
    make('p', { className: 'numbers', textContent: `${me.life} / ${type.life} de vida` }),
    bar('mana', me.mana, type.mana),
    make('p', { className: 'numbers', textContent: `${me.mana} / ${type.mana} de mana` }));

  $('actions').hidden = !me.life;
  $('fallen').hidden = Boolean(me.life);
  $('attack').textContent = `Atacar com ${weapon.label}`;
  $('legendary').hidden = !me.legendary;
  $('weapon-group').hidden = type.weapons.length < 2;
  for (const button of $('spells').children) {
    button.ariaDisabled = String(waiting || me.mana < Number(button.dataset.cost));
  }
  for (const button of $('weapons').children) {
    button.ariaDisabled = String(waiting || button.dataset.id === me.weapon);
  }
  $('attack').ariaDisabled = $('legendary').ariaDisabled = String(waiting);
  if ($('actions').dataset.class !== me.class) {
    $('actions').dataset.class = me.class;
    $('spells').replaceChildren(...type.spells.map(spell => {
      const effect = spell.healing
        ? `cura ${spell.power}` : `dano ${spell.power + Math.trunc(spell.power * type.magic / 100)}`;
      return option('cast', spell, `${effect}, ${spell.cost} de mana`);
    }));
    $('weapons').replaceChildren(...type.weapons.map(w =>
      option('equip', w, `dano ${w.min} a ${w.max}`)));
    showHero(me);
  }
}

/** aria-disabled instead of disabled, so that the keyboard does not lose its place each turn. */
function option(action, item, detail) {
  const button = make('button', {}, item.label, make('small', { textContent: detail }));
  button.dataset.id = item.id;
  button.dataset.cost = item.cost ?? 0;
  button.onclick = () => button.ariaDisabled !== 'true' && act(action, item.id);
  return button;
}

$('attack').onclick = () => act('attack');
$('legendary').onclick = () => act('legendary');
$('join').onsubmit = async event => {
  event.preventDefault();
  // A new connection, so that the server knows which hero this page shows.
  if (await send('/api/heroes', new FormData(event.target))) connect();
};

async function start() {
  try {
    const list = await (await fetch('/api/classes')).json();
    classes = Object.fromEntries(list.map(type => [type.id, type]));
  } catch {
    $('connection').hidden = false;
    setTimeout(start, 3000);
    return;
  }
  $('classes').replaceChildren(...Object.values(classes).map((type, i) =>
    make('label', { className: 'class' },
      make('input', { type: 'radio', name: 'class', value: type.id, defaultChecked: i === 0 }),
      make('span', { className: 'face', textContent: FACES[type.id], ariaHidden: 'true' }),
      make('strong', { textContent: type.label }),
      make('small', { textContent: STATS.map(([key, label]) => `${label} ${type[key]}`).join(' · ') }))));
  connect();
}

start();
