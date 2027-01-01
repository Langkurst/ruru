// The library page: filters, search, sort tabs, tag filter, the cards, and one profile on its own (#p=<id>).
import { parse, toFileText } from './eqcore.js';
import { sourceParts } from './cardtext.js';
import { t, h, upIcon, api, installId, votedIds, rememberVote, forgetVote, TAGS, SOUND_TAGS, MUSIC_TAGS, tagName, shareUrl, curveSvg, copyText, fileName, download, initLanguageMenu } from './lib.js';

const $ = (id) => document.getElementById(id);
const grid = $('eq-grid'), statusEl = $('eq-status'), moreBtn = $('eq-more');
const fMaker = $('f-maker'), fModel = $('f-model'), fGen = $('f-generation'), fTag = $('f-tag'), fQ = $('f-q');
const tabs = [...document.querySelectorAll('#eq-tabs .tab')], music = [...document.querySelectorAll('#eq-music .tab')];
const loadingText = statusEl.textContent;
const SORTS = ['top', 'trending', 'new', 'week'];
let tree = [], next = null, ticket = 0, voted = votedIds(), sort = 'top', single = '';

initLanguageMenu();

function fillSelect(select, values, keep) {
  const first = select.options[0];
  select.replaceChildren(first, ...values.map((v) => h('option', { value: v }, v)));
  select.value = values.includes(keep) ? keep : '';
  select.disabled = values.length === 0;
}

/** Only the tags in [list] are offered: a tag nothing in the library has would only open an empty page. */
function fillTags(keep, list) {
  const first = fTag.options[0], has = (v) => list.includes(v);
  const groups = [[t('js.tags.sound'), SOUND_TAGS.filter(has)], [t('js.tags.music'), MUSIC_TAGS.filter(has)]].filter(([, tags]) => tags.length);
  fTag.replaceChildren(first, ...groups.map(([label, tags]) => h('optgroup', { label }, tags.map((v) => h('option', { value: v }, tagName(v))))));
  fTag.value = has(keep) ? keep : '';
  for (const b of music) b.hidden = !has(b.dataset.music);
  $('eq-music').hidden = music.every((b) => b.hidden);
  $('f-tag-field').hidden = !groups.length;
  markMusic();
}

/** The tags of the whole library, learnt from a list with no filter that fits on one page. A longer or filtered list can't say, so it offers them all. */
let tagsKnown = false;
function learnTags(params, body, append) {
  const whole = !append && !body.next && ![...params.keys()].some((k) => k !== 'sort') && sort !== 'week';
  if (whole) { tagsKnown = true; fillTags('', TAGS.filter((x) => body.profiles.some((p) => (p.tags || []).includes(x)))); }
  else if (!tagsKnown) { tagsKnown = true; fillTags(fTag.value, TAGS); }
}

/** The row of music buttons is the same choice as the Tag list, so the two always agree. */
function markMusic() { for (const b of music) b.setAttribute('aria-pressed', String(b.dataset.music === fTag.value)); }

function syncFilters(keep = {}) {
  const maker = tree.find((m) => m.maker === fMaker.value);
  fillSelect(fModel, maker ? maker.models.map((m) => m.model) : [], keep.model);
  const model = maker && maker.models.find((m) => m.model === fModel.value);
  fillSelect(fGen, model ? model.generations : [], keep.generation);
}

function setSort(value) {
  sort = SORTS.includes(value) ? value : 'top';
  for (const b of tabs) b.setAttribute('aria-pressed', String(b.dataset.sort === sort));
}

function paramsNow() {
  const p = new URLSearchParams();
  if (fMaker.value) p.set('maker', fMaker.value);
  if (fModel.value) p.set('model', fModel.value);
  if (fGen.value) p.set('generation', fGen.value);
  if (fTag.value) p.set('tag', fTag.value);
  if (fQ.value.trim()) p.set('q', fQ.value.trim());
  if (sort !== 'top') p.set('sort', sort);
  return p;
}

function card(p) {
  const profile = parse(p.code);
  // The general ones are filed under maker "Any", model "All headphones". They were made on no pair in particular, so they have no such line.
  const made = p.maker === 'Any' && p.model === 'All headphones' ? '' : [p.maker, p.model, p.generation].filter(Boolean).join(' ');
  const countEl = h('span', { class: 'count' }, String(p.votes));
  const label = h('span', {}, voted.has(p.id) ? t('js.eq.upvoted') : t('js.eq.upvote'));
  const up = h('button', { type: 'button', class: 'file up', 'aria-pressed': voted.has(p.id) }, upIcon(voted.has(p.id)), label, countEl);
  up.setAttribute('aria-label', t('js.eq.votes', { n: p.votes }));
  const showVote = (on, n) => {
    countEl.textContent = String(n);
    label.textContent = on ? t('js.eq.upvoted') : t('js.eq.upvote');
    up.setAttribute('aria-pressed', String(on));
    up.firstChild.replaceWith(upIcon(on));
    up.setAttribute('aria-label', on ? t('js.eq.takeBack') + ' (' + t('js.eq.votes', { n }) + ')' : t('js.eq.votes', { n }));
  };
  if (voted.has(p.id)) showVote(true, p.votes);
  // One tap votes; a second tap takes it back (the server removes it with /api/unvote).
  up.addEventListener('click', async () => {
    const was = voted.has(p.id);
    up.disabled = true;
    const r = await api(was ? '/api/unvote' : '/api/vote', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ id: p.id, install: installId() }) });
    up.disabled = false;
    if (r.ok) {
      if (was) { forgetVote(p.id); voted.delete(p.id); } else { rememberVote(p.id); voted.add(p.id); }
      showVote(!was, r.body.votes);
    } else {
      note.textContent = r.status === 429 ? t('js.eq.rateLimited') : t('js.eq.voteError');
    }
  });

  const copy = h('button', { type: 'button', class: 'file' }, t('js.eq.copy'));
  copy.addEventListener('click', async () => {
    if (await copyText(p.code)) { copy.textContent = t('js.eq.copied'); setTimeout(() => { copy.textContent = t('js.eq.copy'); }, 1800); }
  });
  const file = h('button', { type: 'button', class: 'file' }, t('js.eq.download'));
  file.addEventListener('click', () => { if (profile.ok) download(fileName(p.title), toFileText(profile.profile)); });
  const open = h('a', { class: 'file', href: 'ruru://eq/import?code=' + encodeURIComponent(p.code) }, t('js.eq.open'));
  const link = h('button', { type: 'button', class: 'file' }, t('js.eq.shareLink'));
  link.addEventListener('click', async () => {
    if (await copyText(shareUrl(p.id))) { link.textContent = t('js.eq.linkCopied'); setTimeout(() => { link.textContent = t('js.eq.shareLink'); }, 1800); }
  });

  const note = h('p', { class: 'small eq-note' }, p.note || '');
  return h('li', { class: 'eq-card' },
    h('h3', {}, p.title),
    made ? h('p', { class: 'small eq-made' }, made) : null,
    curveSvg(p.code, 160, 48),
    p.tags && p.tags.length ? h('p', { class: 'eq-tags' }, p.tags.map((x) => h('span', { class: 'tag' }, tagName(x)))) : null,
    h('p', { class: 'small eq-source' }, sourceParts(p, t).map((x) => (x.href ? h('a', { href: x.href, rel: 'noopener' }, x.text) : x.text))),
    note,
    h('div', { class: 'eq-actions' }, up, open, copy, file, link));
}

async function load(append) {
  const mine = ++ticket;
  const params = paramsNow();
  if (!append) { statusEl.textContent = loadingText; statusEl.hidden = false; moreBtn.hidden = true; }
  const q = new URLSearchParams(params);
  if (append && next) q.set('cursor', next);
  q.set('limit', '24');
  const r = await api('/api/library?' + q.toString()).catch(() => ({ ok: false }));
  if (mine !== ticket) return;
  if (!r.ok) { statusEl.textContent = t('js.eq.error'); statusEl.hidden = false; return; }
  learnTags(params, r.body, append);
  if (!append) grid.replaceChildren();
  for (const p of r.body.profiles) grid.append(card(p));
  next = r.body.next;
  moreBtn.hidden = !next;
  statusEl.hidden = grid.children.length > 0;
  if (!grid.children.length) statusEl.textContent = t('js.eq.empty');
}

/** One profile from a share link (#p=<id>), with a way back to the whole list. */
async function showOne(id) {
  const mine = ++ticket;
  single = id;
  statusEl.textContent = loadingText; statusEl.hidden = false; moreBtn.hidden = true; grid.replaceChildren();
  const r = await api('/api/library?ids=' + encodeURIComponent(id)).catch(() => ({ ok: false }));
  if (mine !== ticket) return;
  if (!r.ok) { statusEl.textContent = t('js.eq.error'); return; }
  const p = r.body.profiles[0];
  const back = h('button', { type: 'button', class: 'file', id: 'eq-all' }, t('js.eq.showAll'));
  back.addEventListener('click', () => { history.replaceState(null, '', location.pathname + location.search); single = ''; load(false); });
  if (!p) { statusEl.textContent = t('js.eq.notFound'); grid.replaceChildren(h('li', {}, back)); return; }
  statusEl.hidden = true;
  grid.replaceChildren(card(p), h('li', { class: 'eq-all' }, back));
}

function refresh() {
  const qs = paramsNow().toString();
  history.replaceState(null, '', location.pathname + (qs ? '?' + qs : ''));
  single = '';
  load(false);
}

const wanted = () => { const m = /^#p=([A-Za-z0-9_-]{1,64})$/.exec(location.hash); return m ? m[1] : ''; };

let timer = 0;
fQ.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(refresh, 250); });
fTag.addEventListener('change', () => { markMusic(); refresh(); });
for (const b of music) b.addEventListener('click', () => { fTag.value = fTag.value === b.dataset.music ? '' : b.dataset.music; markMusic(); refresh(); });
for (const b of tabs) b.addEventListener('click', () => { setSort(b.dataset.sort); refresh(); });
fMaker.addEventListener('change', () => { syncFilters(); refresh(); });
fModel.addEventListener('change', () => { syncFilters({ model: fModel.value }); refresh(); });
fGen.addEventListener('change', refresh);
moreBtn.addEventListener('click', () => load(true));
window.addEventListener('hashchange', () => { const id = wanted(); if (id) showOne(id); else if (single) { single = ''; load(false); } });

(async function start() {
  const want = new URLSearchParams(location.search);
  const r = await api('/api/library/makers').catch(() => ({ ok: false }));
  if (r.ok) {
    tree = r.body.makers;
    fillSelect(fMaker, tree.map((m) => m.maker), want.get('maker') || '');
    syncFilters({ model: want.get('model') || '', generation: want.get('generation') || '' });
    if (want.get('model') && fModel.value !== want.get('model')) syncFilters();
  }
  // A link with a tag in it needs the tag in the list before the first load. Otherwise the first load says which tags there are.
  if (TAGS.includes(want.get('tag'))) fillTags(want.get('tag'), TAGS);
  fQ.value = want.get('q') || '';
  setSort(want.get('sort') === 'votes' ? 'top' : want.get('sort')); // the old address ?sort=votes still works
  const id = wanted();
  if (id) showOne(id); else load(false);
})();
