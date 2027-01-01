// Follow-ups from the round 2 review: one trend roll a day however many readers arrive together, the tag filter on This week,
// the owner list without its index, the hold leaving hidden profiles hidden, and two phrases the word filter let through.
// Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import { route } from '../src/api.mjs';
import { toCode } from '../src/eqcore.mjs';
import { hasProfanity } from '../src/text.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const ADMIN = 'a'.repeat(40);
const T0 = Date.UTC(2026, 11, 3, 12, 0, 0);
const DAY_MS = 86400 * 1000;
const KEY_A = 'A'.repeat(43);
const OWNER_A = '6312a15e4c9a121713378c308e766213'; // the shared test vector for KEY_A

const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const nth = (i) => toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp: -5 - (i % 40) * 0.1, bands: [pk(1000 + (i % 15000), 4), pk(100, -2)] } });
const inst = (i) => ('voter' + String(i).padStart(14, '0')).slice(0, 24);
const j = async (res) => JSON.parse(await res.text());

/** Every query waits 1 to 6 ms, as over a network, so parallel requests interleave between queries. */
function slow(DB) {
  const nap = () => new Promise((r) => setTimeout(r, 1 + Math.random() * 5));
  const wrap = (st) => ({ _st: st, bind: (...a) => wrap(st.bind(...a)), first: async () => { await nap(); return st.first(); }, all: async () => { await nap(); return st.all(); }, run: async () => { await nap(); return st.run(); }, _run: () => st._run() });
  return { raw: DB.raw, prepare: (sql) => wrap(DB.prepare(sql)), batch: async (list) => { await nap(); return DB.batch(list.map((x) => x._st || x)); } };
}

function setup({ hold, latency = false } = {}) {
  const base = fakeD1();
  const DB = latency ? slow(base) : base;
  const env = { DB, TURNSTILE_SITEKEY: '1x00000000000000000000AA', LIBRARY_SECRET: 'test-library-secret-0123456789', TURNSTILE_SECRET: 'ts-secret', ADMIN_TOKEN: ADMIN };
  if (hold !== undefined) env.LIBRARY_HOLD = hold;
  let clock = T0, n = 0;
  const deps = { now: () => clock, cache: null, fetch: async () => ({ json: async () => ({ success: true, hostname: 'ruru.test' }) }) };
  const call = (method, path, { body, headers = {}, ip } = {}) => route(
    new Request(ORIGIN + path, { method, headers: { ...(body ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip || `198.51.${Math.floor(++n / 250)}.${n % 250}`, ...headers }, body: body === undefined ? undefined : JSON.stringify(body) }),
    env, deps);
  const admin = (path, body) => call(body ? 'POST' : 'GET', path, { body, headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.250' });
  return { env, raw: base.raw, call, admin, advance: (ms) => { clock += ms; } };
}
async function upload(s, i, extra = {}) {
  const r = await s.call('POST', '/api/submit', { body: { title: `Profile ${i}`, maker: 'Sony', model: 'WH-1000XM5', generation: '', note: '', code: nth(i), turnstile: 'good-token', ...extra } });
  assert.equal(r.status, 201, await r.clone().text());
  return (await j(r)).id;
}
const one = (s, sql, ...a) => s.raw.prepare(sql).get(...a);
const isRoll = (list) => list.some((x) => /SET trend = COALESCE/.test((x._st || x).sql));

// ---------------------------------------------------------------- the daily trend roll

test('ten first Trending reads of a day at once roll the trends once, not ten times', async () => {
  const s = setup({ latency: true });
  await upload(s, 1);
  s.advance(DAY_MS); // a new day: its first Trending read rolls
  let rolls = 0;
  const batch = s.env.DB.batch;
  s.env.DB.batch = (list) => { if (isRoll(list)) rolls++; return batch(list); };
  const answers = await Promise.all(Array.from({ length: 10 }, () => s.call('GET', '/api/library?sort=trending')));
  assert.deepEqual(answers.map((r) => r.status), Array(10).fill(200));
  assert.equal(rolls, 1);
});

test('a roll that fails gives the day back, so the next Trending read rolls', async () => {
  const s = setup();
  await upload(s, 1);
  s.advance(DAY_MS);
  let rolls = 0, failNext = true;
  const batch = s.env.DB.batch;
  s.env.DB.batch = async (list) => {
    if (isRoll(list)) { rolls++; if (failNext) { failNext = false; throw new Error('D1 was busy'); } }
    return batch(list);
  };
  assert.equal((await s.call('GET', '/api/library?sort=trending')).status, 500);
  assert.equal((await s.call('GET', '/api/library?sort=trending')).status, 200);
  assert.equal(rolls, 2);
  assert.equal((await s.call('GET', '/api/library?sort=trending')).status, 200);
  assert.equal(rolls, 2, 'once it has rolled, the rest of the day reads without rolling');
});

// ---------------------------------------------------------------- tag + This week

test('This week with a tag lists exactly the tagged profiles of the last seven days, most votes first', async () => {
  const s = setup();
  const old = await upload(s, 1, { tags: ['bass'] });
  s.advance(8 * DAY_MS); // `old` is now outside the week
  const a = await upload(s, 2, { tags: ['bass', 'gaming'] });
  s.advance(DAY_MS);
  const b = await upload(s, 3, { tags: ['neutral'] });
  const c = await upload(s, 4, { tags: ['bass'] });
  await s.call('POST', '/api/vote', { body: { id: c, install: inst(1) } });
  const r = await j(await s.call('GET', '/api/library?sort=week&tag=bass'));
  assert.deepEqual(r.profiles.map((p) => p.id), [c, a]);
  assert.ok(![old, b].some((id) => r.profiles.some((p) => p.id === id)));
});

test('the This week query with a tag looks the tag up per row, not by reading the whole tag list each day', () => {
  const s = setup();
  const plan = s.raw.prepare(
    "EXPLAIN QUERY PLAN SELECT p.id FROM profiles p WHERE p.status = 'approved' AND EXISTS (SELECT 1 FROM profile_tags pt WHERE pt.tag = 'bass' AND pt.profile_id = p.id) AND p.cday = 1 ORDER BY p.votes DESC, p.created_at DESC, p.id DESC LIMIT 21",
  ).all().map((r) => r.detail).join(' | ');
  assert.match(plan, /SEARCH pt (EXISTS )?USING (COVERING INDEX|PRIMARY KEY|INDEX) \S+ \(profile_id=\? AND tag=\?\)/, plan);
  assert.doesNotMatch(plan, /LIST SUBQUERY/, plan);
});

// ---------------------------------------------------------------- owner list without its index

test('the uploader list still answers if the owner index is missing', async () => {
  const s = setup();
  const id = await upload(s, 1, { ownerKey: KEY_A, name: 'Kiri' });
  s.raw.exec('DROP INDEX profiles_by_owner');
  for (const sort of ['top', 'new', 'trending']) {
    const r = await s.call('GET', `/api/library?from=${id}&sort=${sort}`);
    assert.equal(r.status, 200, `${sort}: ${await r.clone().text()}`);
    assert.deepEqual((await j(r)).profiles.map((p) => p.id), [id]);
  }
});

// ---------------------------------------------------------------- the hold and hidden profiles

async function hiddenProfile(s) {
  const id = await upload(s, 7, { ownerKey: KEY_A });
  if (one(s, 'SELECT status FROM profiles WHERE id = ?', id).status === 'pending') {
    assert.equal((await s.admin('/api/admin/decide', { id, action: 'approve' })).status, 200);
  }
  for (let k = 0; k < 3; k++) await s.call('POST', '/api/report', { body: { id, install: inst(50 + k), reason: 'name' }, ip: `203.0.113.${k + 1}` });
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'hidden');
  return id;
}

test('with the hold on, editing a hidden profile leaves it hidden (it stays in the reports queue)', async () => {
  const s = setup({ hold: '1' });
  const id = await hiddenProfile(s);
  const r = await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, title: 'A new title' } });
  assert.equal(r.status, 200, await r.clone().text());
  assert.equal((await j(r)).status, 'hidden');
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'hidden');
});

test('with the hold on, a new version of a hidden profile leaves it hidden', async () => {
  const s = setup({ hold: '1' });
  const id = await hiddenProfile(s);
  const r = await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(99) } });
  assert.equal(r.status, 200, await r.clone().text());
  assert.equal((await j(r)).status, 'hidden');
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'hidden');
});

test('with the hold on, editing a listed profile still sends it back for approval', async () => {
  const s = setup({ hold: '1' });
  const id = await upload(s, 8, { ownerKey: KEY_A });
  await s.admin('/api/admin/decide', { id, action: 'approve' });
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'approved');
  await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, title: 'A new title' } });
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'pending');
});

// ---------------------------------------------------------------- word filter

test('the two phrases the review found are refused; ordinary titles near them still pass', () => {
  for (const t of ['suck my dick', 'Suck my cock', 'Allahu akbar kill infidels', 'kill all the kafirs', 'death to unbelievers']) {
    assert.equal(hasProfanity(t), true, t);
  }
  // round 4 of the review: run together, spaced out, and two spellings
  for (const t of ['suckmydick', 's u c k my dick', 'suck ma dick', 'go suck a dick']) {
    assert.equal(hasProfanity(t), true, t);
  }
  for (const t of ['Infidel bass', 'Kill bill soundtrack', 'Suck it up', 'Moby Dick audiobook', 'Heretics podcast', 'Philip K. Dick', 'Sucker Punch', 'Bass that does not suck', 'Suckerberg mix', 'Honeysuckle']) {
    assert.equal(hasProfanity(t), false, t);
  }
});
