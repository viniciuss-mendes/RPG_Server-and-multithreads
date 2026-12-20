import { $, bar, make, send, write } from './dom.js';

/** A live battle: receives what happens and sends the moves of the player. */
export class RoomView {
  #classes;
  #arena;
  #code;
  #onClosed;
  #stream = null;
  #retry = 0;
  #you = 0;
  #turnMillis = 0;
  #moment = null;
  #waiting = false;

  /**
   * @param onClosed called when the room no longer exists
   */
  constructor(classes, arena, code, onClosed) {
    this.#classes = classes;
    this.#arena = arena;
    this.#code = code;
    this.#onClosed = onClosed;
    $('room-code').textContent = code;
    $('attack').onclick = () => this.#act('attack');
    $('legendary').onclick = () => this.#act('legendary');
    delete $('actions').dataset.class;
    this.connect();
  }

  get playing() {
    return this.#moment?.phase === 'FIGHTING' && Boolean(this.#me);
  }

  get #me() {
    return this.#moment.heroes.find(hero => hero.id === this.#you);
  }

  /** Also used after entering, so that the server knows which hero this page shows. */
  connect() {
    this.close();
    this.#stream = new EventSource(`api/events?room=${this.#code}`);
    this.#stream.onopen = () => ($('connection').hidden = true);
    this.#stream.onerror = () => {
      $('connection').hidden = false;
      // The browser retries by itself, except after an error page.
      if (this.#stream.readyState === EventSource.CLOSED) this.#check();
    };
    this.#stream.addEventListener('hello', ({ data }) => {
      const { you, turnMillis, people, moment } = JSON.parse(data);
      this.#you = you;
      this.#turnMillis = turnMillis;
      this.#showPeople(people);
      this.#arena.clearNews();
      this.#show(moment, false);
    });
    this.#stream.addEventListener('people', ({ data }) => this.#showPeople(JSON.parse(data)));
    this.#stream.onmessage = ({ data }) => this.#show(JSON.parse(data), !document.hidden);
  }

  close() {
    this.#stream?.close();
    clearTimeout(this.#retry);
    $('connection').hidden = true;
  }

  /** An EventSource does not say why it failed. */
  async #check() {
    const stream = this.#stream;
    const request = new AbortController();
    const status = await fetch(stream.url, { signal: request.signal }).then(
      response => response.status,
      () => 0,
    );
    request.abort();
    if (stream !== this.#stream) return;
    if (status === 404) {
      this.close();
      this.#onClosed();
    } else {
      this.#retry = setTimeout(() => this.connect(), 3_000);
    }
  }

  #show(moment, lively) {
    this.#moment = moment;
    this.#arena.show(moment, this.#you, lively);
    this.#arena.addNews(moment.events);
    this.#showControls();
  }

  #showPeople({ watching, away }) {
    this.#arena.setAway(away);
    $('watching').textContent = watching ? `${watching} assistindo` : '';
  }

  async #act(action, option = '') {
    if (this.#waiting) return;
    this.#waiting = true;
    this.#showControls();
    if (await send('api/actions', { action, option })) {
      $('turn').animate([{ width: '0%' }, { width: '100%' }], this.#turnMillis);
      await new Promise(done => setTimeout(done, this.#turnMillis));
    }
    this.#waiting = false;
    this.#showControls();
  }

  #showControls() {
    $('hero').hidden = !this.playing;
    $('join').hidden = this.playing;
    if (!this.playing) return;
    const me = this.#me;
    const type = this.#classes[me.class];
    if ($('actions').dataset.class !== me.class) this.#listOptions(type);

    $('hero-title').textContent = `${me.name}, ${type.label}`;
    $('hero-status').replaceChildren(
      make('span', {}, 'Vida'),
      bar('life', me.life, type.life),
      make('span', { className: 'number' }, `${write(me.life)} de ${write(type.life)}`),
      make('span', {}, 'Mana'),
      bar('mana', me.mana, type.mana),
      make('span', { className: 'number' }, `${me.mana} de ${type.mana}`),
    );
    $('actions').hidden = !me.life;
    $('fallen').hidden = Boolean(me.life);
    $('attack').textContent = `Atacar com ${type.weapons.find(weapon => weapon.id === me.weapon).label}`;
    $('legendary').hidden = !me.legendary;
    // aria-disabled instead of disabled, so that the keyboard does not lose its place each turn.
    const allow = (button, allowed) => (button.ariaDisabled = String(this.#waiting || !allowed));
    allow($('attack'), true);
    allow($('legendary'), true);
    for (const button of $('spells').children) allow(button, me.mana >= Number(button.dataset.cost));
    for (const button of $('weapons').children) allow(button, button.dataset.id !== me.weapon);
  }

  #listOptions(type) {
    const option = (action, { id, label, cost = 0 }, detail) => {
      const button = make('button', { type: 'button' }, label, make('small', {}, detail));
      Object.assign(button.dataset, { id, cost });
      button.onclick = () => button.ariaDisabled !== 'true' && this.#act(action, id);
      return button;
    };
    $('actions').dataset.class = type.id;
    $('spells').replaceChildren(
      ...type.spells.map(spell => option('cast', spell, describeSpell(spell, type))),
    );
    $('weapons').replaceChildren(
      ...type.weapons.map(weapon => option('equip', weapon, `dano ${weapon.min} a ${weapon.max}`)),
    );
    $('weapon-group').hidden = type.weapons.length < 2;
  }
}

/** The damage already counts the magic of the class, as the server does. */
export function describeSpell({ healing, power, cost }, { magic }) {
  const effect = healing ? `cura ${power}` : `dano ${power + Math.trunc((power * magic) / 100)}`;
  return `${effect}, ${cost} de mana`;
}
