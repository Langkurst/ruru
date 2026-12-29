// The headphones list: puts the latest counts beside each model and filters the list as you type. Without this script the page
// still shows every model. It asks this site only, once per visit, and sends nothing about the visitor.
import { t, h, initLanguageMenu } from '/eq/lib.js';

const $ = (id) => document.getElementById(id);
const rows = new Map([...document.querySelectorAll('.ht-row')].map((r) => [r.dataset.key, r]));
const query = $('ht-q');

initLanguageMenu();

/** One name however it is typed: "wh 1000 xm5", "Sony WH-1000XM5", "qc ultra". */
const plain = (s) => s.toLowerCase().replace(/quietcomfort/g, 'qc').replace(/[^a-z0-9+]/g, '');

function filter() {
  const words = query.value.trim().split(/\s+/).map(plain).filter(Boolean);
  let left = 0;
  for (const group of document.querySelectorAll('.ht-maker')) {
    let here = 0;
    for (const row of group.querySelectorAll('.ht-row')) {
      const name = plain(group.dataset.maker + row.querySelector('.ht-name').textContent);
      const fits = words.every((w) => name.includes(w)) || name.includes(words.join(''));
      row.hidden = !fits;
      if (fits) here++;
    }
    group.hidden = here === 0;
    left += here;
  }
  $('ht-missing').hidden = left > 0;
}

function fill(m, needed) {
  let row = rows.get(m.key);
  if (!row) { // a model that was added after this page was built
    const list = document.querySelector(`.ht-maker[data-maker="${CSS.escape(m.maker)}"] .ht-list`);
    if (!list) return;
    row = h('li', { class: 'ht-row', 'data-key': m.key }, h('span', { class: 'ht-name' }, m.model),
      h('span', { class: 'ht-lights', 'aria-hidden': 'true' }, Array.from({ length: needed }, () => h('i'))), h('span', { class: 'ht-state' }));
    list.append(row); rows.set(m.key, row);
  }
  row.dataset.state = m.state;
  [...row.querySelectorAll('.ht-lights i')].forEach((light, i) => light.classList.toggle('on', i < m.testers));
  const people = t('js.ht.count', { n: Math.min(m.testers, needed), needed });
  const words = { reads: t('js.ht.reads'), works: t('js.ht.works'), mixed: t('js.ht.mixed') }[m.state] || (m.testers >= needed ? t('js.ht.check', { n: m.testers }) : people);
  const state = row.querySelector('.ht-state');
  const more = m.state === 'reads' && m.tried > 0 ? t('js.ht.tried', { n: Math.min(m.worked, needed), needed }) : '';
  const own = row.classList.contains('mine') ? state.textContent : '';
  state.textContent = [own, words, more].filter(Boolean).join(' · ');
}

async function load() {
  let data = null;
  try { const r = await fetch('/api/tests'); if (r.ok) data = await r.json(); } catch (e) { data = null; }
  if (!data || !Array.isArray(data.models)) { $('ht-note').textContent = t('js.ht.error'); return; }
  for (const m of data.models) fill(m, data.needed);
  // The models with the most testers come first in each maker's list; the one tested by the maker of the app stays on top.
  const count = new Map(data.models.map((m) => [m.key, m.testers]));
  for (const list of document.querySelectorAll('.ht-list')) {
    const at = (r) => (r.classList.contains('mine') ? Infinity : count.get(r.dataset.key) || 0);
    list.append(...[...list.children].map((r, i) => [r, i]).sort((a, b) => (at(b[0]) === at(a[0]) ? a[1] - b[1] : at(b[0]) - at(a[0]))).map(([r]) => r));
  }
  filter();
}

query.addEventListener('input', filter);
if (query.value) filter();
load();
