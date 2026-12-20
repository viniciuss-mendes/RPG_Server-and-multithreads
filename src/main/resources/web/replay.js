import { $ } from './dom.js';

const SPEEDS = [1, 2, 4];
/** Long waits between two moves are shortened. */
const MAX_PAUSE = 2_000;

/** A recorded battle, with the controls of a video. */
export class ReplayView {
  #arena;
  #moments;
  #index = 0;
  #speed = 0;
  #timer = 0;

  constructor(arena, { moments }) {
    this.#arena = arena;
    this.#moments = moments;
    Object.assign($('position'), { max: moments.length - 1, value: 0 });
    $('position').oninput = event => {
      this.#pause();
      this.#jump(Number(event.target.value));
    };
    $('play').onclick = () => (this.#timer ? this.#pause() : this.#play());
    $('speed').onclick = () => {
      this.#speed = (this.#speed + 1) % SPEEDS.length;
      this.#label();
    };
    this.#jump(0);
    this.#play();
  }

  close() {
    this.#pause();
  }

  #play() {
    if (this.#index === this.#moments.length - 1) this.#jump(0);
    this.#next();
    this.#label();
  }

  #pause() {
    clearTimeout(this.#timer);
    this.#timer = 0;
    this.#label();
  }

  #next() {
    const wait = this.#moments[this.#index + 1].at - this.#moments[this.#index].at;
    this.#timer = setTimeout(() => {
      this.#index++;
      const moment = this.#moments[this.#index];
      this.#arena.show(moment, 0, true);
      this.#arena.addNews(moment.events);
      this.#place();
      if (this.#index < this.#moments.length - 1) this.#next();
      else this.#pause();
    }, Math.min(wait, MAX_PAUSE) / SPEEDS[this.#speed]);
  }

  #jump(index) {
    this.#index = index;
    this.#arena.show(this.#moments[index], 0, false);
    this.#arena.clearNews();
    this.#moments.slice(0, index + 1).forEach(({ events }) => this.#arena.addNews(events));
    this.#place();
  }

  #place() {
    const clock = ({ at }) => {
      const seconds = Math.floor(at / 1_000);
      return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
    };
    $('position').value = this.#index;
    $('clock').textContent = `${clock(this.#moments[this.#index])} de ${clock(this.#moments.at(-1))}`;
    $('position').ariaValueText = $('clock').textContent;
  }

  #label() {
    $('play').textContent = this.#timer ? 'Pausar' : 'Reproduzir';
    $('speed').textContent = `Velocidade ${SPEEDS[this.#speed]}×`;
  }
}
