import { SIZE, sprite } from './sprites.js';

// The drawing is 320×160 and the canvas is three times that, so that the numbers are sharp.
const WIDTH = 320;
const HEIGHT = 160;
const ZOOM = 3;
const FLOOR = 112;
const BOSS = { x: WIDTH / 2, y: 60, scale: 3 };
const HERO = { y: 134, scale: 2, gap: 38 };
const HIT_MILLIS = 260;

const SHOTS = {
  TEMPESTADE: '#f1e37a', INTOXICACAO: '#8fd15a', HALITO: '#ee7d31', FLAMA: '#86d7dd', BIO: '#5fd08a',
  LEGENDARY: '#ffe9a8', FOGO: '#ee7d31', FURIA: '#c97bff', CHICOTE: '#c97bff',
};
const PLAIN_SHOT = '#f4efe4';
const still = matchMedia('(prefers-reduced-motion: reduce)');

/** Draws a battle on a canvas and plays what happens in it. */
export class Scene {
  #canvas;
  #context;
  #room = paintRoom();
  #heroes = [];
  #you = 0;
  #phase = 'WAITING';
  #phaseSince = 0;
  #effects = [];
  #flashes = new Map();
  #blows = 0;

  constructor(canvas) {
    this.#canvas = Object.assign(canvas, { width: WIDTH * ZOOM, height: HEIGHT * ZOOM });
    this.#context = canvas.getContext('2d');
    const frame = now => {
      if (canvas.offsetParent) this.#draw(now);
      requestAnimationFrame(frame);
    };
    requestAnimationFrame(frame);
  }

  /** Shows a moment. With `events`, it also plays what led to it. */
  show({ heroes, phase }, you, events = []) {
    const now = performance.now();
    if (phase !== this.#phase) this.#phaseSince = now;
    this.#heroes = heroes;
    this.#phase = phase;
    this.#you = you;
    this.#play(events, now);
  }

  clear() {
    this.#effects = [];
    this.#flashes.clear();
  }

  #play(events, now) {
    let at = now;
    for (const { type, hero, with: means, amount, critical } of events) {
      const place = this.#place(hero);
      const number = `${amount}${critical ? '!' : ''}`;
      if (/^BOSS_(HURT|DODGE)$/.test(type) && place) {
        const hit = type === 'BOSS_HURT';
        this.#shoot(at, place, BOSS, SHOTS[means] ?? PLAIN_SHOT);
        at += HIT_MILLIS;
        // Never more than two flashes a second, however many people attack.
        if (hit && at - (this.#flashes.get('boss') ?? -Infinity) > 500) this.#flashes.set('boss', at);
        // Blows that come together are written side by side.
        const beside = { x: BOSS.x + [0, -44, 44][this.#blows++ % 3], y: BOSS.y };
        this.#say(at, beside, hit ? number : 'esquivou', hit ? '#ffffff' : '#b6adc6', critical);
        at += 220;
      } else if (type === 'BOSS_HEAL') {
        this.#say(at, { x: BOSS.x + 70, y: BOSS.y + 24 }, `+${amount}`, '#8fe388');
        at += 160;
      } else if (/^HERO_(HURT|DODGE|CURSED)$/.test(type) && place) {
        const hit = type === 'HERO_HURT';
        this.#shoot(at, BOSS, place, SHOTS[means] ?? '#c97bff');
        at += HIT_MILLIS;
        if (hit) this.#flashes.set(hero, at);
        const text = { HERO_HURT: number, HERO_DODGE: 'esquivou', HERO_CURSED: 'fraqueza' }[type];
        this.#say(at, place, text, hit ? '#ff8f86' : '#b6adc6', critical);
      } else if (type === 'HERO_HEAL' && place) {
        this.#say(at, place, `+${amount}`, '#8fe388');
        at += 220;
      }
    }
  }

  #place(id) {
    const index = this.#heroes.findIndex(hero => hero.id === id);
    if (index < 0) return null;
    return { x: WIDTH / 2 + (index - (this.#heroes.length - 1) / 2) * HERO.gap, y: HERO.y };
  }

  #shoot(start, from, to, colour) {
    if (still.matches) return;
    this.#effects.push({ start, length: HIT_MILLIS, draw: (context, share) => {
      // A tail of squares, the oldest the smallest.
      for (let i = 0; i < 5; i++) {
        const at = share - i * 0.07;
        if (at < 0) continue;
        const size = 6 - i;
        const x = from.x + (to.x - from.x) * at;
        const y = from.y + (to.y - from.y) * at;
        context.globalAlpha = 1 - i * 0.17;
        context.fillStyle = colour;
        context.fillRect(Math.round(x - size / 2), Math.round(y - size / 2), size, size);
      }
    } });
  }

  #say(start, { x, y }, text, colour, big = false) {
    // Numbers keep a readable size on a small screen.
    const size = Math.max(10, (13 * HEIGHT) / this.#canvas.clientHeight) * (big ? 1.4 : 1);
    this.#effects.push({ start, length: 1_100, draw: (context, share) => {
      context.globalAlpha = Math.min(1, 3 * (1 - share));
      context.font = `700 ${size}px system-ui, sans-serif`;
      context.textAlign = 'center';
      context.lineWidth = size / 4;
      context.lineJoin = 'round';
      context.strokeStyle = '#17121f';
      const at = y - 10 - (still.matches ? 0 : 16 * share);
      context.strokeText(text, x, at);
      context.fillStyle = colour;
      context.fillText(text, x, at);
    } });
  }

  #draw(now) {
    const context = this.#context;
    context.setTransform(ZOOM, 0, 0, ZOOM, 0, 0);
    context.imageSmoothingEnabled = false;
    context.globalAlpha = 1;
    context.drawImage(this.#room, 0, 0);
    this.#drawTorches(now);
    this.#drawBoss(now);
    this.#heroes.forEach((hero, i) => this.#drawHero(hero, i, now));
    this.#effects = this.#effects.filter(effect => now < effect.start + effect.length);
    for (const { start, length, draw } of this.#effects) {
      if (now < start) continue;
      context.save();
      draw(context, (now - start) / length);
      context.restore();
    }
  }

  #flashing(who, now) {
    const start = this.#flashes.get(who);
    return start !== undefined && now >= start && now < start + 120;
  }

  #drawBoss(now) {
    const { width, height } = SIZE.boss;
    const won = this.#phase === 'WON';
    const sunk = won ? Math.min(1, (now - this.#phaseSince) / 1_500) : 0;
    const breath = still.matches || won ? 0 : Math.round(Math.sin(now / 600));
    const shake = this.#flashing('boss', now) && !still.matches ? 3 : 0;
    if (sunk === 1) return;
    const shown = Math.round(height * (1 - sunk));
    const paint = drawing => this.#context.drawImage(
      drawing, 0, 0, width, shown, BOSS.x - (width * BOSS.scale) / 2 + shake,
      FLOOR - shown * BOSS.scale + breath, width * BOSS.scale, shown * BOSS.scale,
    );
    paint(sprite('CHEFE'));
    if (this.#flashing('boss', now)) {
      this.#context.globalAlpha = 0.45;
      paint(sprite('CHEFE', '#f4efe4'));
      this.#context.globalAlpha = 1;
    }
  }

  #drawHero(hero, i, now) {
    const context = this.#context;
    const { x, y } = this.#place(hero.id);
    const size = SIZE.hero.width * HERO.scale;
    const top = y - size / 2;
    context.fillStyle = '#0008';
    context.fillRect(x - 11, top + size - 2, 22, 3);
    if (!hero.life) {
      context.save();
      context.globalAlpha = 0.55;
      context.translate(x, y + 8);
      context.rotate(Math.PI / 2);
      context.drawImage(sprite(hero.class), -size / 2, -size / 2, size, size);
      context.restore();
      return;
    }
    const step = still.matches ? 0 : Math.round(Math.sin(now / 350 + i));
    context.drawImage(
      sprite(hero.class, this.#flashing(hero.id, now) ? '#ff6b61' : null),
      Math.round(x - size / 2), Math.round(top + step), size, size,
    );
    if (hero.id === this.#you) {
      context.fillStyle = '#f1c253';
      for (let row = 0; row < 4; row++) context.fillRect(Math.round(x) - 4 + row, top - 7 + row, 8 - 2 * row, 1);
    }
  }

  #drawTorches(now) {
    const context = this.#context;
    for (const x of [34, WIDTH - 38]) {
      const flicker = still.matches ? 0 : Math.round(Math.sin(now / 90 + x) + Math.sin(now / 61));
      context.fillStyle = '#4c3021';
      context.fillRect(x, 50, 4, 14);
      context.fillStyle = '#ee7d31';
      context.fillRect(x - 2, 42 - flicker, 8, 9 + flicker);
      context.fillStyle = '#f1c253';
      context.fillRect(x, 45, 4, 6);
      const glow = context.createRadialGradient(x + 2, 47, 4, x + 2, 47, 44 + flicker);
      glow.addColorStop(0, '#ee7d3150');
      glow.addColorStop(1, '#ee7d3100');
      context.fillStyle = glow;
      context.fillRect(x - 46, 0, 96, 96);
    }
  }
}

/** The stone wall and the floor, which never change. */
function paintRoom() {
  const canvas = Object.assign(document.createElement('canvas'), { width: WIDTH, height: HEIGHT });
  const context = canvas.getContext('2d');
  const shades = ['#2b2438', '#2f283d', '#272033'];
  // Always the same wall, without depending on luck.
  const shade = (row, column) => shades[(row * 7 + column * column * 3 + row * column) % shades.length];
  context.fillStyle = '#1c1726';
  context.fillRect(0, 0, WIDTH, HEIGHT);
  for (let row = 0; row * 14 < FLOOR; row++) {
    for (let column = -1; column < 12; column++) {
      context.fillStyle = shade(row, column + 1);
      context.fillRect(column * 28 + (row % 2) * 14, row * 14, 27, 13);
    }
  }
  context.fillStyle = '#3b3346';
  context.fillRect(0, FLOOR - 4, WIDTH, HEIGHT);
  context.fillStyle = '#4a4156';
  context.fillRect(0, FLOOR - 4, WIDTH, 2);
  context.fillStyle = '#332b3e';
  for (const y of [FLOOR + 6, FLOOR + 20]) context.fillRect(0, y, WIDTH, 1);
  for (let i = -8; i <= 8; i++) {
    for (let y = FLOOR; y < HEIGHT; y++) {
      context.fillRect(Math.round(WIDTH / 2 + i * (18 + (y - FLOOR) * 0.5)), y, 1, 1);
    }
  }
  return canvas;
}
