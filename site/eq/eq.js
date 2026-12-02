// The library page: filters, search, sort and the cards.
import { parse, toFileText } from './eqcore.js';
import { t, h, api, installId, votedIds, rememberVote, curveSvg, copyText, fileName, download, initLanguageMenu } from './lib.js';

const $ = (id) => document.getElementById(id);
const grid = $('eq-grid'), statusEl = $('eq-status'), moreBtn = $('eq-more');
const fMaker = $('f-maker'), fModel = $('f-model'), fGen = $('f-generation'), fSort = $('f-sort'), fQ = $('f-q');
const loadingText = statusEl.textContent;
let tree = [], next = null, ticket = 0, voted = votedIds();

initLanguageMenu();

function fillSelect(select, values, keep) {
  const first = select.options[0];
  select.replaceChildren(first, ...values.map((v) => h('option', { value: v }, v)));
  select.value = values.includes(keep) ? keep : '';
  select.disabled = values.length === 0;
}

function syncFilters(keep = {}) {
  const maker = tree.find((m) => m.maker === fMaker.value);
  fillSelect(fModel, maker ? maker.models.map((m) => m.model) : [], keep.model);
  const model = maker && maker.models.find((m) => m.model === fModel.value);
  fillSelect(fGen, model ? model.generations : [], keep.generation);
}

function paramsNow() {
  const p = new URLSearchParams();
  if (fMaker.value) p.set('maker', fMaker.value);
  if (fModel.value) p.set('model', fModel.value);
  if (fGen.value) p.set('generation', fGen.value);
  if (fQ.value.trim()) p.set('q', fQ.value.trim());
  if (fSort.value !== 'votes') p.set('sort', fSort.value);
  return p;
}

function card(p) {
  const profile = parse(p.code);
  const made = [p.maker, p.model, p.generation].filter(Boolean).join(' ');
  const countEl = h('span', { class: 'count' }, String(p.votes));
  const up = h('button', { type: 'button', class: 'file up', 'aria-pressed': voted.has(p.id) }, h('span', { 'aria-hidden': 'true' }, '▲'), h('span', {}, voted.has(p.id) ? t('js.eq.upvoted') : t('js.eq.upvote')), countEl);
  up.setAttribute('aria-label', t('js.eq.votes', { n: p.votes }));
  if (voted.has(p.id)) up.disabled = true;
  up.addEventListener('click', async () => {
    up.disabled = true;
    const r = await api('/api/vote', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ id: p.id, install: installId() }) });
    if (r.ok) {
      rememberVote(p.id); voted.add(p.id);
      countEl.textContent = String(r.body.votes);
      up.firstChild.nextSibling.textContent = t('js.eq.upvoted');
      up.setAttribute('aria-pressed', 'true');
      up.setAttribute('aria-label', t('js.eq.votes', { n: r.body.votes }));
    } else {
      up.disabled = false;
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

  const note = h('p', { class: 'small eq-note' }, p.note || '');
  const source = p.source === 'autoeq' ? t('js.eq.sourceAutoeq') : t('js.eq.sourceCommunity');
  return h('li', { class: 'eq-card' },
    h('h3', {}, p.title),
    h('p', { class: 'small eq-made' }, made),
    curveSvg(p.code, 160, 48),
    h('p', { class: 'small eq-source' }, source + (p.credit ? ' · ' + t('js.eq.credit', { credit: p.credit }) : '')),
    note,
    h('div', { class: 'eq-actions' }, up, open, copy, file));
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
  if (!append) grid.replaceChildren();
  for (const p of r.body.profiles) grid.append(card(p));
  next = r.body.next;
  moreBtn.hidden = !next;
  statusEl.hidden = grid.children.length > 0;
  if (!grid.children.length) statusEl.textContent = t('js.eq.empty');
}

function refresh() {
  const qs = paramsNow().toString();
  history.replaceState(null, '', location.pathname + (qs ? '?' + qs : ''));
  load(false);
}

let timer = 0;
fQ.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(refresh, 250); });
fSort.addEventListener('change', refresh);
fMaker.addEventListener('change', () => { syncFilters(); refresh(); });
fModel.addEventListener('change', () => { syncFilters({ model: fModel.value }); refresh(); });
fGen.addEventListener('change', refresh);
moreBtn.addEventListener('click', () => load(true));

(async function start() {
  const want = new URLSearchParams(location.search);
  const r = await api('/api/library/makers').catch(() => ({ ok: false }));
  if (r.ok) {
    tree = r.body.makers;
    fillSelect(fMaker, tree.map((m) => m.maker), want.get('maker') || '');
    syncFilters({ model: want.get('model') || '', generation: want.get('generation') || '' });
    if (want.get('model') && fModel.value !== want.get('model')) syncFilters();
  }
  fQ.value = want.get('q') || '';
  fSort.value = want.get('sort') === 'new' ? 'new' : 'votes';
  load(false);
})();
