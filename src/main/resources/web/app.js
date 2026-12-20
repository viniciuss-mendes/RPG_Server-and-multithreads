import { Arena } from './arena.js';
import { $, get, make, send, write } from './dom.js';
import { ReplayView } from './replay.js';
import { RoomView, describeSpell } from './room.js';
import { portrait } from './sprites.js';

const STATS = [
  ['life', 'Vida', 4000], ['mana', 'Mana', 100], ['strength', 'Força', 100], ['magic', 'Magia', 100],
  ['armor', 'Armadura', 100], ['resistance', 'Resistência', 100], ['agility', 'Agilidade', 100],
];
/** The published page has one recorded battle and no server. */
const RECORDED = 'recorded' in document.documentElement.dataset;
const REFRESH_MILLIS = 3_000;

const list = await wait(() => get(RECORDED ? 'classes.json' : 'api/classes'));
const classes = Object.fromEntries(list.map(type => [type.id, type]));
const arena = new Arena(classes);
let view = null;
let refresh = 0;

/** Tries again until the server answers. */
async function wait(work) {
  while (true) {
    try {
      const result = await work();
      $('connection').hidden = true;
      return result;
    } catch {
      $('connection').hidden = false;
      await new Promise(done => setTimeout(done, REFRESH_MILLIS));
    }
  }
}

/** The address says what to show: the rooms, `#sala/CODE` or `#batalha/ID`. */
async function route() {
  view?.close();
  view = null;
  clearInterval(refresh);
  $('error').textContent = '';
  const [kind, id] = RECORDED ? ['batalha', ''] : location.hash.slice(1).split('/');
  const name = { sala: 'room', batalha: 'replay' }[kind] ?? 'lobby';
  $('arena').hidden = name === 'lobby';
  $('join').hidden = name === 'replay';
  for (const part of document.querySelectorAll('[data-view]')) part.hidden = part.dataset.view !== name;
  $('hero').hidden = true;
  if (name === 'room') {
    view = new RoomView(classes, arena, id, () => goHome('Essa sala não existe mais.'));
  } else if (name === 'replay') {
    const asked = location.hash;
    try {
      const battle = await get(RECORDED ? 'battle.json' : `api/replay?id=${encodeURIComponent(id)}`);
      if (asked === location.hash) view = new ReplayView(arena, battle);
    } catch (error) {
      goHome(error.message);
    }
  } else {
    showLobby();
    refresh = setInterval(() => document.hidden || showLobby(), REFRESH_MILLIS);
  }
}

async function goHome(problem) {
  history.replaceState(null, '', location.pathname);
  await route();
  $('error').textContent = problem;
}

async function showLobby() {
  let lobby;
  try {
    lobby = await get('api/lobby');
    $('connection').hidden = true;
  } catch {
    $('connection').hidden = false;
    return;
  }
  const phases = { WAITING: 'esperando heróis', WON: 'batalha encerrada', LOST: 'batalha encerrada' };
  fill('rooms', 'Nenhuma sala aberta. Abra a primeira.', lobby.rooms, room => {
    const mine = room.code === lobby.yours;
    const state =
      phases[room.phase] ?? `chefe com ${write(Math.round((100 * room.bossLife) / room.bossMaxLife))}% da vida`;
    const enter = make('button', { type: 'button', onclick: () => join({ room: room.code }) }, 'Entrar');
    enter.ariaLabel = `Entrar na sala ${room.code}`;
    const watch = make('a', { href: `#sala/${room.code}` }, mine ? 'Voltar para ela' : 'Assistir');
    const full = room.phase === 'FIGHTING' && room.heroes === room.maxHeroes;
    return [
      make('div', {}, make('strong', {}, `Sala ${room.code}`),
        make('small', {}, `${room.heroes} de ${room.maxHeroes} heróis, ${state}`)),
      watch,
      ...(mine || full ? [] : [enter]),
    ];
  });
  fill('battles', 'As batalhas que terminarem aparecem aqui.', lobby.replays, battle => [
    make('div', {}, make('strong', {}, battle.won ? 'Vitória' : 'Derrota'),
      make('small', {}, `${battle.heroes.map(hero => hero.name).join(', ')}, em ${battle.seconds} s`)),
    make('a', { href: `#batalha/${battle.id}` }, 'Rever'),
  ]);
}

/** Redraws a list only when it changes, so that the keyboard does not lose its place. */
function fill(id, empty, items, describe) {
  const state = JSON.stringify(items);
  if ($(id).dataset.state === state) return;
  $(id).dataset.state = state;
  $(id).replaceChildren(...items.map(item => make('li', {}, ...describe(item))));
  if (!items.length) $(id).append(make('li', { className: 'empty' }, empty));
}

async function join(where) {
  if (!$('join').reportValidity()) return;
  const hero = Object.fromEntries(new FormData($('join')));
  const answer = await send('api/heroes', { ...hero, allies: $('allies').value, ...where });
  if (!answer) return;
  remember(hero);
  const address = `#sala/${answer.room}`;
  if (location.hash === address) view.connect();
  else location.hash = address;
}

function remember(hero) {
  try {
    localStorage.setItem('hero', JSON.stringify(hero));
  } catch {
    // Storage can be blocked. The form starts empty next time.
  }
}

function remembered() {
  try {
    return JSON.parse(localStorage.getItem('hero')) ?? {};
  } catch {
    return {};
  }
}

function showClass() {
  const type = classes[new FormData($('join')).get('class')];
  $('class-name').textContent = type.label;
  $('stats').replaceChildren(
    ...STATS.flatMap(([key, label, max]) => {
      const meter = make('i');
      meter.style.width = `${(100 * type[key]) / max}%`;
      return [
        make('dt', {}, label),
        make('dd', {}, make('span', { className: 'bar' }, meter), make('span', { className: 'number' }, write(type[key]))),
      ];
    }),
  );
  $('arsenal').replaceChildren(
    ...type.weapons.map(({ label, min, max }) => make('li', {}, `${label}: dano ${min} a ${max}`)),
    ...type.spells.map(spell => make('li', {}, `${spell.label}: ${describeSpell(spell, type)}`)),
  );
}

const last = remembered();
$('name').value = last.name ?? '';
$('classes').replaceChildren(
  ...list.map((type, i) => {
    const input = make('input', { type: 'radio', name: 'class', value: type.id });
    input.defaultChecked = last.class in classes ? type.id === last.class : i === 0;
    return make('label', {}, input, portrait(type.id), make('span', {}, type.label));
  }),
);
$('classes').onchange = showClass;
$('join').onsubmit = event => {
  event.preventDefault();
  join(view ? { room: location.hash.split('/')[1] } : {});
};
$('leave').onclick = async () => {
  if (view.playing) await send('api/leave');
  location.hash = '';
};
$('share').onclick = async () => {
  await navigator.clipboard.writeText(location.href).then(
    () => ($('share').textContent = 'Link copiado'),
    () => ($('share').textContent = 'Copie da barra de endereço'),
  );
  setTimeout(() => ($('share').textContent = 'Copiar link da sala'), 2_000);
};
showClass();
addEventListener('hashchange', route);
$('loading').hidden = true;
route();
