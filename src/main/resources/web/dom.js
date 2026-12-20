export const $ = id => document.getElementById(id);

/** Creates an element. Text is never read as HTML, so names from other players are harmless. */
export function make(tag, props = {}, ...children) {
  const element = Object.assign(document.createElement(tag), props);
  element.append(...children);
  return element;
}

export function bar(kind, value, max) {
  const fill = make('i');
  fill.style.width = `${(100 * value) / max}%`;
  return make('span', { className: `bar ${kind}` }, fill);
}

export const write = number => number.toLocaleString('pt-BR');

export async function get(path) {
  const response = await fetch(path);
  if (!response.ok) throw new Error((await response.json()).error);
  return response.json();
}

/** Sends a form and returns the answer, or shows why it was refused and returns null. */
export async function send(path, fields = {}) {
  $('error').textContent = '';
  try {
    const response = await fetch(path, { method: 'POST', body: new URLSearchParams(fields) });
    const answer = await response.json();
    if (response.ok) return answer;
    $('error').textContent = answer.error;
  } catch {
    $('error').textContent = 'Sem conexão com o servidor.';
  }
  return null;
}
