import { $, bar, make, write } from './dom.js';
import { Scene } from './scene.js';
import { portrait } from './sprites.js';

const RESULTS = { WON: 'Vitória! O chefe caiu.', LOST: 'O chefe venceu desta vez.' };
const MAX_NEWS = 80;

/** What is the same in a live battle and in a recorded one: the scene, the heroes and the news. */
export class Arena {
  #classes;
  #scene = new Scene($('scene'));
  #away = [];
  #moment = null;
  #you = 0;

  constructor(classes) {
    this.#classes = classes;
  }

  /** Shows a moment, and plays its events when `lively`. */
  show(moment, you, lively) {
    this.#moment = moment;
    this.#you = you;
    if (!lively) this.#scene.clear();
    this.#scene.show(moment, you, lively ? moment.events : []);
    $('boss-bar').style.width = `${(100 * moment.bossLife) / moment.bossMaxLife}%`;
    $('boss-life').textContent = `${write(moment.bossLife)} de ${write(moment.bossMaxLife)}`;
    $('result').hidden = !RESULTS[moment.phase];
    $('result').textContent = RESULTS[moment.phase] ?? '';
    this.#showHeroes();
  }

  setAway(away) {
    this.#away = away;
    if (this.#moment) this.#showHeroes();
  }

  clearNews() {
    $('news').replaceChildren();
  }

  addNews(events) {
    $('news').prepend(...events.map(({ type, text }) => make('li', { className: type }, text)).reverse());
    while ($('news').children.length > MAX_NEWS) $('news').lastChild.remove();
  }

  #showHeroes() {
    const { heroes } = this.#moment;
    $('heroes').replaceChildren(
      ...heroes.map(hero => {
        const type = this.#classes[hero.class];
        const notes = [
          type.label,
          hero.id === this.#you && 'você',
          hero.ally && 'aliado do servidor',
          this.#away.includes(hero.id) && 'sem conexão',
          !hero.life && 'caiu',
        ].filter(Boolean);
        return make(
          'li',
          { className: hero.life ? '' : 'down' },
          portrait(hero.class),
          make(
            'div',
            {},
            make('strong', {}, hero.name),
            make('small', {}, notes.join(', ')),
            bar('life', hero.life, type.life),
            make('span', { className: 'number' }, `${write(hero.life)} de ${write(type.life)}`),
          ),
        );
      }),
    );
    if (!heroes.length) $('heroes').append(make('li', {}, 'Ninguém na sala ainda.'));
  }
}
