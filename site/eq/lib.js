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

const SVG = 'http://www.w3.org/2000/svg';
/**
 * The goose for the upvote button: head and neck, two bead eyes, a beak and its headphones. Drawn with currentColor so it takes the
 * site's colours; filled when the profile is upvoted, an outline when not. Decoration only: the button keeps its own label.
 */
export function gooseIcon(filled) {
  const svg = document.createElementNS(SVG, 'svg');
  for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', width: '16', height: '16', 'aria-hidden': 'true', focusable: 'false', class: 'goose' })) svg.setAttribute(k, v);
  const add = (tag, attrs) => { const el = document.createElementNS(SVG, tag); for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v); svg.append(el); return el; };
  const line = { stroke: 'currentColor', 'stroke-width': '1.6', 'stroke-linecap': 'round', 'stroke-linejoin': 'round' };
  add('path', { d: 'M7.2 21.6 8 8.6c0-2.6 1.7-4 4-4s4 1.4 4 4l.8 13Z', fill: filled ? 'currentColor' : 'none', ...line });
  add('path', { d: 'M5.4 8.9a6.6 7 0 0 1 13.2 0', fill: 'none', ...line });
  for (const x of ['4', '17.4']) add('rect', { x, y: '7.6', width: '2.6', height: '5.4', rx: '1.3', fill: 'currentColor' });
  const face = filled ? 'var(--bg, #fff)' : 'currentColor';
  for (const cx of ['10.4', '13.6']) add('circle', { cx, cy: '8.4', r: '1', fill: face });
  add('path', { d: 'M10 11.2q2-1.3 4 0-.3 4-2 4.4-1.7-.4-2-4.4Z', fill: face });
  return svg;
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

export function forgetVote(id) {
  const set = votedIds(); set.delete(id);
  store((s) => s.setItem('ruru-voted', JSON.stringify([...set])));
}

/** The words people can tag a profile with (the server holds the same list). */
export const SOUND_TAGS = Object.freeze(['bass', 'neutral', 'warm', 'bright', 'vocals', 'gaming', 'films', 'podcasts']);
/** The kinds of music the goose has a dance for. Their names are the same in every language. */
export const MUSIC = Object.freeze({ disco: 'Disco', hardstyle: 'Hardstyle', pop: 'Pop', metal: 'Metal', hiphop: 'Hip hop', house: 'House', lofi: 'Lo-fi', dnb: 'Drum and bass' });
export const MUSIC_TAGS = Object.freeze([...Object.keys(MUSIC), 'other']);
export const TAGS = Object.freeze([...SOUND_TAGS, ...MUSIC_TAGS]);
export const tagName = (tag) => MUSIC[tag] || t('js.tag.' + tag);

/** The nickname this browser remembers for sharing ("" when none). */
export function savedName() { return store((s) => s.getItem('ruru-name')) || ''; }
export function saveName(name) { store((s) => (name ? s.setItem('ruru-name', name) : s.removeItem('ruru-name'))); }

const OWNER_KEY = /^[A-Za-z0-9_-]{43}$/;
/** The key that proves a profile is yours: 32 random bytes this browser makes up once. The server keeps only a scrambled form of it. */
export function ownerKey() {
  let k = store((s) => s.getItem('ruru-owner-key'));
  if (!k || !OWNER_KEY.test(k)) {
    const bytes = crypto.getRandomValues(new Uint8Array(32));
    k = btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    store((s) => s.setItem('ruru-owner-key', k));
  }
  return k;
}
/** Takes the key the app handed over (it only replaces this browser's own key when it is well formed). */
export function adoptOwnerKey(k) {
  if (!OWNER_KEY.test(k || '')) return false;
  store((s) => s.setItem('ruru-owner-key', k));
  return true;
}

export const shareUrl = (id) => location.origin + location.pathname.replace(/index\.html$/, '') + '#p=' + encodeURIComponent(id);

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
