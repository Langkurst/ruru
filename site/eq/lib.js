// Shared by the library pages: the page's words, small DOM helpers, the install id, the curve drawing and the language menu.
// Nothing is ever written as HTML: everything that came from the network goes in as text.
import { parse, previewPath } from './eqcore.js';

let S = {};
try { S = JSON.parse(document.getElementById('strings').textContent) || {}; } catch (e) { S = {}; }

/** A word or sentence of the page, with {name} values filled in. */
export function t(key, vars) {
  const k = key.replace(/^js\./, ''); // build.mjs writes the js.* texts without the prefix
  const text = S[k] === undefined ? key : S[k];
  return text.replace(/\{(\w+)\}/g, (m, n) => (vars && n in vars ? String(vars[n]) : m));
}

/** h('a', {href: '...', class: 'x'}, 'text', childNode) */
export function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) if (v !== undefined && v !== null && v !== false) el.setAttribute(k, v === true ? '' : String(v));
  for (const kid of kids.flat()) if (kid !== null && kid !== undefined && kid !== false) el.append(kid);
  return el;
}

function store(fn) { try { return fn(window.localStorage); } catch (e) { return null; } }

/** A random id this browser makes up once. The server keeps only a scrambled form of it. */
export function installId() {
  let id = store((s) => s.getItem('ruru-install'));
  if (!id || !/^[A-Za-z0-9_-]{16,64}$/.test(id)) {
    const bytes = crypto.getRandomValues(new Uint8Array(18));
    id = btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    store((s) => s.setItem('ruru-install', id));
  }
  return id;
}

export function votedIds() {
  try { const v = JSON.parse(store((s) => s.getItem('ruru-voted')) || '[]'); return new Set(Array.isArray(v) ? v : []); } catch (e) { return new Set(); }
}
export function rememberVote(id) {
  const set = votedIds(); set.add(id);
  store((s) => s.setItem('ruru-voted', JSON.stringify([...set].slice(-2000))));
}

const SVG = 'http://www.w3.org/2000/svg';
/** A small picture of the curve (preamp included), drawn from the code itself. Returns null if the code does not read. */
export function curveSvg(code, width, height) {
  const r = parse(code);
  if (!r.ok) return null;
  const { d, zeroY } = previewPath(r.profile.curve, width, height);
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('viewBox', `0 0 ${width} ${height}`);
  svg.setAttribute('class', 'eq-curve');
  svg.setAttribute('role', 'img');
  svg.setAttribute('aria-label', t('js.eq.curve'));
  const zero = document.createElementNS(SVG, 'path');
  zero.setAttribute('d', `M0 ${zeroY}H${width}`); zero.setAttribute('class', 'zero');
  const line = document.createElementNS(SVG, 'path');
  line.setAttribute('d', d); line.setAttribute('class', 'line');
  svg.append(zero, line);
  return svg;
}

export async function copyText(text) {
  try { await navigator.clipboard.writeText(text); return true; } catch (e) { /* fall through */ }
  const ta = h('textarea', { 'aria-hidden': 'true', tabindex: '-1' });
  ta.value = text; ta.className = 'offscreen';
  document.body.append(ta); ta.select();
  let ok = false;
  try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
  ta.remove();
  return ok;
}

export function fileName(title) {
  const base = String(title || 'profile').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 48) || 'profile';
  return base + '.ruru-eq';
}

export function download(name, text) {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
  const a = h('a', { href: url, download: name });
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}

/** The language menu in the header: go to that language's version of this page and remember the choice. */
export function initLanguageMenu() {
  const menu = document.getElementById('lang');
  if (!menu) return;
  menu.addEventListener('change', () => {
    const option = menu.options[menu.selectedIndex];
    if (!option) return;
    store((s) => s.setItem('ruru-lang', option.lang));
    window.location.href = option.value + window.location.search + window.location.hash;
  });
}

export async function api(path, init) {
  const res = await fetch(path, init);
  let body = null;
  try { body = await res.json(); } catch (e) { body = null; }
  return { status: res.status, ok: res.ok, body };
}
