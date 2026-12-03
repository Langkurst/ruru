// The owner's page: list what is waiting and approve or reject it with one tap. English only.
// The token is typed once per tab and kept in sessionStorage, so it is gone when the tab closes; every request sends it in a
// header. (localStorage would keep it on the computer with no end date.)
import { validateForLibrary } from '/eq/eqcore.js';
import { h, curveSvg } from '/eq/lib.js';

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
  const who = [p.name ? 'by ' + p.name : '', (p.tags || []).join(', ')].filter(Boolean).join(' · ');
  li.append(
    h('h3', {}, p.title), h('p', { class: 'small eq-made' }, made), curveSvg(p.code, 160, 48),
    h('p', { class: 'small' }, `${peak} · ${p.votes} upvotes · ${p.source}`),
    who ? h('p', { class: 'small' }, who) : null,
    reported ? h('p', { class: 'small problem' }, reported) : null,
    h('p', { class: 'small eq-note' }, p.note || ''),
    h('div', { class: 'eq-actions' }, buttons));
  return li;
}

async function load() {
  msg.textContent = 'Loading';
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
  status = b.dataset.status;
  document.querySelectorAll('.tab[data-status]').forEach((x) => x.setAttribute('aria-pressed', String(x === b)));
  load();
}));

if (getToken()) load(); else signedOut('');
