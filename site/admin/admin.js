// The owner's page: list what is waiting and approve or reject it with one tap. English only.
// The token is typed once per tab and kept in sessionStorage, so it is gone when the tab closes; every request sends it in a
// header. (localStorage would keep it on the computer with no end date.)
import { validateForLibrary } from '/eq/eqcore.js';
import { h, curveSvg } from '/eq/lib.js';
import { adminLines } from '/eq/cardtext.js';

const KEY = 'ruru-admin-token';
const $ = (id) => document.getElementById(id);
const msg = $('msg'), list = $('list'), login = $('login'), panel = $('panel');
let status = 'pending';

const getToken = () => { try { return sessionStorage.getItem(KEY) || ''; } catch (e) { return ''; } };
const setToken = (v) => { try { if (v) sessionStorage.setItem(KEY, v); else sessionStorage.removeItem(KEY); } catch (e) { /* no storage */ } };
// A token an older version of this page left in localStorage is removed.
try { localStorage.removeItem(KEY); } catch (e) { /* no storage */ }

async function call(path, init) {
  const res = await fetch(path, { ...init, headers: { ...(init && init.headers), 'X-Admin-Token': getToken() } });
  let body = null;
  try { body = await res.json(); } catch (e) { body = null; }
  return { status: res.status, ok: res.ok, body };
}

function signedOut(text) {
  setToken('');
  panel.hidden = true; login.hidden = false;
  msg.textContent = '';
  if (text) { const p = h('p', { class: 'problem', role: 'alert' }, text); login.querySelector('.problem')?.remove(); login.prepend(p); }
}

const DONE = { approve: 'Approved', reject: 'Rejected', restore: 'Restored', delete: 'Deleted' };

async function decide(id, action, row) {
  row.querySelectorAll('button').forEach((b) => { b.disabled = true; });
  const r = await call('/api/admin/decide', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ id, action }) });
  if (r.ok) { row.remove(); msg.textContent = `${DONE[action] || 'Done'}. ${list.children.length} left in this list.`; }
  else { row.querySelectorAll('button').forEach((b) => { b.disabled = false; }); msg.textContent = (r.body && r.body.message) || 'That did not work.'; if (r.status === 401) signedOut('That token is not right.'); }
}

function row(p) {
  const made = [p.maker, p.model, p.generation].filter(Boolean).join(' ');
  const v = validateForLibrary(p.code);
  const peak = v.ok ? `Peak ${v.peakDb.toFixed(1)} dB after preamp` : `Fails the safety rule (${v.error})`;
  const buttons = [];
  const li = h('li', { class: 'eq-card' });
  const add = (label, action, cls) => { const b = h('button', { type: 'button', class: 'decide ' + cls }, label); b.addEventListener('click', () => { if (action === 'delete' && !window.confirm('Delete this profile and its votes for good?')) return; decide(p.id, action, li); }); buttons.push(b); };
  if (status === 'hidden') add('Restore', 'restore', 'yes');
  else if (status !== 'approved') add('Approve', 'approve', 'yes');
  if (status !== 'rejected') add(status === 'approved' || status === 'hidden' ? 'Remove' : 'Reject', 'reject', 'no');
  if (status === 'rejected' || status === 'hidden') add('Delete for good', 'delete', 'no');
  const rep = p.reports || { open: 0, total: 0, reasons: {} };
  const reasons = Object.entries(rep.reasons || {}).filter(([, n]) => n > 0).map(([k, n]) => `${k} ${n}`).join(', ');
  const reported = rep.total ? `Reports: ${rep.open} open of ${rep.total}${reasons ? ' (' + reasons + ')' : ''}` : '';
  li.append(
    h('h3', {}, p.title), h('p', { class: 'small eq-made' }, made), curveSvg(p.code, 160, 48),
    ...adminLines(p, peak, reported).map((l) => h('p', { class: 'small' + (l.cls ? ' ' + l.cls : '') }, l.text)),
    h('div', { class: 'eq-actions' }, buttons));
  return li;
}

// ---- "Test my headphones". The public list says no more than a number until the owner agrees to the next step here.
const WHY = { new: 'A model that is not on the list yet', not_back: 'A setting was not put back', differs: 'Does not match what others got' };
const HEARD = { yes: 'heard it', no: 'heard nothing', skipped: 'skipped', refused: 'headphones refused' };
const STEP = { reads: 'Connects', works: 'Works', mixed: 'Mixed results' };
const line = (text) => h('p', { class: 'small' }, text);
const dayOf = (n) => new Date(n * 86400000).toISOString().slice(0, 10);
const nameOf = (m) => `${m.maker} ${m.model}`;
const countsOf = (m) => `${m.testers} testers. ${m.worked} of ${m.tried} heard a change in the second test`;
let openModel = null; // the model whose results are open, or null for the whole list

/** One button that sends one decision, then loads the list again: one answer can settle several rows. */
function testButton(li, label, cls, body, ask) {
  const b = h('button', { type: 'button', class: 'decide ' + cls }, label);
  b.addEventListener('click', async () => {
    if (ask && !window.confirm(ask)) return;
    li.querySelectorAll('button').forEach((x) => { x.disabled = true; });
    const res = await call('/api/admin/tests/decide', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    if (res.status === 401) return signedOut('That token is not right.');
    if (!res.ok) { li.querySelectorAll('button').forEach((x) => { x.disabled = false; }); msg.textContent = (res.body && res.body.message) || 'That did not work.'; return; }
    load();
  });
  return b;
}

function openButton(m, label) {
  const b = h('button', { type: 'button', class: 'decide' }, label);
  b.addEventListener('click', () => { openModel = m; load(); });
  return b;
}

function testRow(r) {
  const li = h('li', { class: 'eq-card' });
  li.append(
    h('h3', {}, nameOf(r)), h('p', { class: 'small eq-made' }, WHY[r.flag] || 'Matches or stands alone'),
    line(`${dayOf(r.day)}, ${r.system}, Ruru ${r.app}${r.firmware ? ', firmware ' + r.firmware : ''}`),
    line(`${r.answered} of ${r.reads} reads answered. Works: ${r.works.join(', ') || 'nothing'}. Not found: ${r.missing.join(', ') || 'nothing'}`),
    ...r.tries.map((t) => line(`Changed ${t.what}: ${HEARD[t.heard] || t.heard}, ${t.back ? 'put back' : 'NOT put back'}`)),
    h('div', { class: 'eq-actions' }, [
      r.flag ? testButton(li, r.flag === 'new' ? 'Add to the list' : 'Keep it', 'yes', { id: r.id, action: 'ok' }) : null,
      testButton(li, 'Remove this result', 'no', { id: r.id, action: 'remove' }, `Remove this result for ${nameOf(r)} for good?`),
      openModel ? null : openButton(r, 'See all results'),
    ].filter(Boolean)));
  return li;
}

function modelRow(m) {
  const li = h('li', { class: 'eq-card' });
  const blocked = m.status === 'blocked';
  const says = blocked ? 'Blocked. Not on the public list, and new results are not kept' : m.status === 'new' ? 'Not on the public list yet'
    : m.waiting ? `The counts now say "${STEP[m.waiting]}". The public list ${m.shown === 'reads' && m.waiting === 'works' ? 'stays at "Connects"' : 'shows only the number'} until you agree` : m.shown && m.state !== 'testing' ? `The public list says "${STEP[m.state]}"` : 'The public list shows only the number';
  li.append(
    h('h3', {}, nameOf(m)), h('p', { class: 'small eq-made' }, says), line(countsOf(m)),
    h('div', { class: 'eq-actions' }, [
      m.waiting ? testButton(li, `Show "${STEP[m.waiting]}"`, 'yes', { key: m.key, action: 'show', state: m.waiting }) : null,
      m.testers && !openModel ? openButton(m, 'See all results') : null,
      blocked ? testButton(li, 'Unblock', 'yes', { key: m.key, action: 'unblock' })
        : testButton(li, 'Block this model', 'no', { key: m.key, action: 'block' }, `Hide ${nameOf(m)} and keep no new results? You can undo this.`),
    ].filter(Boolean)));
  return li;
}

async function loadTests() {
  const all = await call('/api/admin/tests').catch(() => ({ status: 0, ok: false, body: null }));
  if (all.status === 401) return signedOut(getToken() ? 'That token is not right.' : '');
  const one = all.ok && openModel ? await call('/api/admin/tests?model=' + encodeURIComponent(openModel.key)).catch(() => ({ ok: false, body: null })) : null;
  if (!all.ok || (one && !one.ok)) { list.replaceChildren(); msg.textContent = (all.body && all.body.message) || 'The list could not be loaded.'; return; }
  login.hidden = true; panel.hidden = false;
  if (one) {
    const back = h('button', { type: 'button', class: 'decide' }, 'Back to every model');
    back.addEventListener('click', () => { openModel = null; load(); });
    const m = all.body.models.find((x) => x.key === openModel.key);
    list.replaceChildren(h('li', { class: 'eq-card' }, back), ...(m ? [modelRow(m)] : []), ...one.body.tests.map(testRow));
    msg.textContent = `${nameOf(openModel)}: ${one.body.tests.length} results. Several from the same day, system and version can be one person.`;
    return;
  }
  const waiting = all.body.models.filter((m) => m.waiting), rest = all.body.models.filter((m) => !m.waiting);
  list.replaceChildren(...waiting.map(modelRow), ...all.body.tests.map(testRow), ...rest.map(modelRow));
  const n = waiting.length + all.body.tests.length;
  msg.textContent = n ? `${n} to look at, at the top. Open a model's results before you agree to a step.` : 'Nothing to look at. Every tested model is below.';
}

async function load() {
  msg.textContent = 'Loading';
  if (status === 'tests') return loadTests();
  const r = await call('/api/admin/list?status=' + status).catch(() => ({ status: 0, ok: false, body: null }));
  if (r.status === 401) return signedOut(getToken() ? 'That token is not right.' : '');
  if (r.status === 429) return signedOut('Too many wrong tries. Please wait an hour.');
  if (!r.ok) { msg.textContent = (r.body && r.body.message) || 'The list could not be loaded.'; return; }
  login.hidden = true; panel.hidden = false;
  list.replaceChildren(...r.body.profiles.map(row));
  msg.textContent = r.body.profiles.length ? `${r.body.profiles.length} ${status}` : `Nothing ${status}.`;
}

login.addEventListener('submit', (e) => { e.preventDefault(); setToken($('token').value.trim()); $('token').value = ''; load(); });
$('signout').addEventListener('click', () => signedOut(''));
document.querySelectorAll('.tab[data-status]').forEach((b) => b.addEventListener('click', () => {
  status = b.dataset.status; openModel = null;
  document.querySelectorAll('.tab[data-status]').forEach((x) => x.setAttribute('aria-pressed', String(x === b)));
  load();
}));

if (getToken()) load(); else signedOut('');
