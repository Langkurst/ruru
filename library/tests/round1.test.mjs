// Fix round 1 after the independent review: concurrent requests, cheap sorts, owner index, hold on edits, the app field.
// Every test here failed on the code reviewed (b3a8234) and passes on the fix. Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import { route } from '../src/api.mjs';
import { toCode, validateForLibrary } from '../src/eqcore.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const SECRET = 'test-library-secret-0123456789';
const ADMIN = 'a'.repeat(40);
const T0 = Date.UTC(2026, 11, 3, 12, 0, 0);
const KEY_A = 'A'.repeat(43);

const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const code = (preamp = -5, bands = [pk(1000, 4), pk(100, -2)], app = null) =>
  toCode({ name: null, app, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });
const nth = (i) => code(-5 - (i % 40) * 0.1, [pk(1000 + (i % 15000), 4), pk(100, -2)]);
const inst = (i) => ('voter' + String(i).padStart(14, '0')).slice(0, 24);
const j = async (res) => JSON.parse(await res.text());
const form = (o = {}) => ({ title: 'Warm and clear', maker: 'Sony', model: 'WH-1000XM5', generation: '', note: '', code: code(), turnstile: 'good-token', ...o });

/** D1 answers over a network, so parallel requests interleave between queries: every query waits 1 to 6 ms (a batch is still one step). */
function slow(DB) {
  const nap = () => new Promise((r) => setTimeout(r, 1 + Math.random() * 5));
  const wrap = (st) => ({ _st: st, bind: (...a) => wrap(st.bind(...a)), first: async () => { await nap(); return st.first(); }, all: async () => { await nap(); return st.all(); }, run: async () => { await nap(); return st.run(); }, _run: () => st._run() });
  return { raw: DB.raw, prepare: (sql) => wrap(DB.prepare(sql)), batch: async (list) => { await nap(); return DB.batch(list.map((x) => x._st || x)); } };
}

function setup({ hold, latency = false, fixedIp = null } = {}) {
  const base = fakeD1();
  const DB = latency ? slow(base) : base;
  const env = { DB, TURNSTILE_SITEKEY: '1x00000000000000000000AA', LIBRARY_SECRET: SECRET, TURNSTILE_SECRET: 'ts-secret', ADMIN_TOKEN: ADMIN };
  if (hold !== undefined) env.LIBRARY_HOLD = hold;
  let clock = T0, n = 0;
  const deps = { now: () => clock, cache: null, fetch: async () => ({ json: async () => ({ success: true, hostname: 'ruru.test' }) }) };
  const call = (method, path, { body, headers = {}, ip } = {}) => route(
    new Request(ORIGIN + path, { method, headers: { ...(body ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip || fixedIp || `198.51.${Math.floor(++n / 250)}.${n % 250}`, ...headers }, body: body === undefined ? undefined : JSON.stringify(body) }),
    env, deps);
  const admin = (path, body) => call(body ? 'POST' : 'GET', path, { body, headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.250' });
  return { DB, raw: base.raw, env, deps, call, admin, advance: (ms) => { clock += ms; } };
}
async function upload(s, i, extra = {}) {
  const r = await s.call('POST', '/api/submit', { body: form({ title: `Profile ${i}`, code: nth(i), ...extra }) });
  assert.equal(r.status, 201, await r.clone().text());
  return (await j(r)).id;
}
const list = async (s, qs = '') => j(await s.call('GET', '/api/library' + qs));
const one = (s, sql, ...a) => s.raw.prepare(sql).get(...a);

// ---------------------------------------------------------------- 1. concurrent votes

test('30 parallel votes from one install: one vote, one counter step, one trend point', async () => {
  const s = setup({ latency: true, fixedIp: '203.0.113.50' });
  const id = await upload(s, 1);
  await Promise.all(Array.from({ length: 30 }, () => s.call('POST', '/api/vote', { body: { id, install: inst(1) } })));
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', id).votes, 1);
  assert.equal(one(s, 'SELECT COUNT(*) AS n FROM votes').n, 1);
  assert.equal(one(s, 'SELECT COALESCE(SUM(n), 0) AS n FROM vote_days WHERE profile_id = ?', id).n, 1, 'vote_days follows the votes table');
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', id).trend, 1);
});

test('parallel unvotes from one install take one vote off, once, and never below zero', async () => {
  const s = setup({ latency: true, fixedIp: '203.0.113.50' });
  const id = await upload(s, 1), other = await upload(s, 2);
  await s.call('POST', '/api/vote', { body: { id, install: inst(1) } });
  s.advance(1000); // the second vote comes from another address, so it counts
  await s.call('POST', '/api/vote', { body: { id, install: inst(2) }, ip: '203.0.113.99' });
  await s.call('POST', '/api/vote', { body: { id: other, install: inst(1) } });
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', id).votes, 2);
  await Promise.all(Array.from({ length: 10 }, () => s.call('POST', '/api/unvote', { body: { id, install: inst(1) } })));
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', id).votes, 1, 'one vote left, not zero');
  assert.equal(one(s, 'SELECT COALESCE(SUM(n), 0) AS n FROM vote_days WHERE profile_id = ?', id).n, 1);
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', id).trend, 1);
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', other).votes, 1, 'another profile is untouched');
});

test('one address, 20 made-up installs at once: one counted vote for that profile that day', async () => {
  const s = setup({ latency: true, fixedIp: '203.0.113.50' });
  const id = await upload(s, 3);
  await Promise.all(Array.from({ length: 20 }, (_, k) => s.call('POST', '/api/vote', { body: { id, install: inst(200 + k) } })));
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', id).votes, 1);
  assert.equal(one(s, 'SELECT COUNT(*) AS n FROM votes').n, 1);
  assert.equal(one(s, 'SELECT COALESCE(SUM(n), 0) AS n FROM vote_days').n, 1);
});

test('votes from different addresses at once all count, and the counters agree with the votes table', async () => {
  const s = setup({ latency: true });
  const id = await upload(s, 3);
  await Promise.all(Array.from({ length: 12 }, (_, k) => s.call('POST', '/api/vote', { body: { id, install: inst(300 + k) }, ip: `203.0.113.${k + 1}` })));
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', id).votes, 12);
  assert.equal(one(s, 'SELECT COUNT(*) AS n FROM votes').n, 12);
  assert.equal(one(s, 'SELECT SUM(n) AS n FROM vote_days').n, 12);
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', id).trend, 12);
});

// ---------------------------------------------------------------- 2. concurrent reports

test('three parallel reports from one address with made-up installs do not hide a profile', async () => {
  const s = setup({ latency: true, fixedIp: '203.0.113.50' });
  const id = await upload(s, 4);
  await Promise.all([0, 1, 2].map((k) => s.call('POST', '/api/report', { body: { id, install: inst(300 + k), reason: 'spam' } })));
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'approved');
  assert.equal(one(s, 'SELECT COUNT(*) AS n FROM reports').n, 1, 'one report per address and profile per day');
});

test('parallel reports from different addresses still hide it, and the same install from many addresses counts once', async () => {
  const s = setup({ latency: true });
  const id = await upload(s, 5);
  await Promise.all([0, 1, 2].map((k) => s.call('POST', '/api/report', { body: { id, install: inst(400 + k), reason: 'sound' }, ip: `203.0.113.${k + 1}` })));
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', id).status, 'hidden');
  assert.equal(one(s, 'SELECT COUNT(*) AS n FROM reports').n, 3);
  const t = setup({ latency: true });
  const id2 = await upload(t, 6);
  await Promise.all(Array.from({ length: 6 }, (_, k) => t.call('POST', '/api/report', { body: { id: id2, install: inst(500), reason: 'name' }, ip: `203.0.113.${k + 1}` })));
  assert.equal(one(t, 'SELECT COUNT(*) AS n FROM reports').n, 1);
  assert.equal(one(t, 'SELECT status FROM profiles WHERE id = ?', id2).status, 'approved');
});

// ---------------------------------------------------------------- 3. the owner index

/** Every SELECT the API runs for one request, with its bound values, so the plan SQLite chooses can be read. */
function recordQueries(s) {
  const seen = [];
  const prep = s.DB.prepare;
  s.DB.prepare = (sql) => { const st = prep(sql); const bind = st.bind.bind(st); st.bind = (...a) => { if (/^\s*SELECT/i.test(sql)) seen.push([sql, a]); return bind(...a); }; return st; };
  return { seen, stop: () => { s.DB.prepare = prep; } };
}
const plan = (s, sql, args) => s.raw.prepare('EXPLAIN QUERY PLAN ' + sql).all(...args).map((r) => r.detail).join(' | ');

test('owner= uses the owner index', async () => {
  const s = setup();
  await upload(s, 0, { ownerKey: KEY_A });
  for (const qs of ['owner=' + 'f'.repeat(32), 'owner=' + 'f'.repeat(32) + '&sort=new', 'owner=' + 'f'.repeat(32) + '&sort=trending']) {
    const rec = recordQueries(s);
    await s.call('GET', '/api/library?' + qs);
    rec.stop();
    const q = rec.seen.filter(([sql]) => /FROM profiles/.test(sql));
    assert.ok(q.length >= 1, qs);
    for (const [sql, args] of q) {
      const p = plan(s, sql, args);
      assert.match(p, /profiles_by_owner/, `${qs}: ${p}`);
    }
  }
});

// ---------------------------------------------------------------- 4. cheap sorts: plans, trend column, tag rows

/** A few hundred profiles with tags and votes, made straight in SQL so the planner has something to choose over. */
function bigLibrary(s, n = 1200) {
  const now = Math.floor(T0 / 1000), day = Math.floor(now / 86400);
  s.raw.exec(`WITH RECURSIVE n(i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n WHERE i < ${n - 1})
    INSERT INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at, name, tags, owner, version, versions, updated_at, trend, trend_day)
    SELECT printf('%012x', i), 'P' || i, 'Maker ' || (i % 20), 'Model ' || i, '', '', 'c', 'h' || i, CASE WHEN i < ${n / 2} THEN 'autoeq' ELSE 'community' END, '', 'approved',
      (i * 7919) % 300, ${now} - i * 2000, ${now}, '', CASE WHEN i >= ${n / 2} THEN CASE i % 4 WHEN 0 THEN 'bass' WHEN 1 THEN 'warm' WHEN 2 THEN 'films' ELSE 'podcasts' END ELSE '' END,
      CASE WHEN i >= ${n / 2} THEN printf('%032x', i % 50) ELSE '' END, 1, 1, ${now}, (i * 31) % 17, ${day} FROM n;
    WITH RECURSIVE n(i) AS (SELECT ${n / 2} UNION ALL SELECT i + 1 FROM n WHERE i < ${n - 1})
    INSERT INTO profile_tags (tag, profile_id, votes, trend, created_at) SELECT CASE i % 4 WHEN 0 THEN 'bass' WHEN 1 THEN 'warm' WHEN 2 THEN 'films' ELSE 'podcasts' END, printf('%012x', i), (i * 7919) % 300, (i * 31) % 17, ${now} - i * 2000 FROM n;`);
}

test('the sorts, tag filters and owner filter read through indexes: no scan of a table and no sort of a result set', async () => {
  const s = setup();
  bigLibrary(s);
  s.advance(0);
  const first = (await j(await s.call('GET', '/api/library?sort=trending&limit=3'))).next;
  const queries = ['sort=top', 'sort=new', 'sort=trending', 'sort=week', 'tag=bass', 'tag=bass&sort=new', 'tag=bass&sort=trending', 'tag=podcasts&sort=trending', 'sort=trending&cursor=' + first,
    'sort=week&tag=warm'];
  const problems = [];
  for (const qs of queries) {
    const rec = recordQueries(s);
    const r = await s.call('GET', '/api/library?limit=24&' + qs);
    rec.stop();
    assert.equal(r.status, 200, qs);
    for (const [sql, args] of rec.seen.filter(([x]) => /FROM (profiles|profile_tags)/.test(x))) {
      const p = plan(s, sql, args);
      if (/\bSCAN (profiles|profile_tags|vote_days)\b/.test(p) || /TEMP B-TREE/.test(p)) problems.push(`${qs}: ${p}`);
    }
  }
  assert.deepEqual(problems, []);
});

test('trend column: the last seven days of votes, kept up to date by vote and unvote, and decayed once a day', async () => {
  const s = setup();
  const a = await upload(s, 1), b = await upload(s, 2);
  for (let k = 0; k < 3; k++) await s.call('POST', '/api/vote', { body: { id: a, install: inst(k) } });
  s.advance(2 * 86400 * 1000);
  await s.call('POST', '/api/vote', { body: { id: a, install: inst(9) } });
  await s.call('POST', '/api/vote', { body: { id: b, install: inst(9) } });
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', a).trend, 4);
  await s.call('POST', '/api/unvote', { body: { id: a, install: inst(0) } }); // a vote from two days ago
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', a).trend, 3);
  assert.equal(one(s, 'SELECT votes FROM profiles WHERE id = ?', a).votes, 3);
  // five days on: the votes of the first day are older than a week, the other two are not
  s.advance(5 * 86400 * 1000);
  const r = await list(s, '?sort=trending');
  assert.deepEqual(r.profiles.map((p) => p.title), ['Profile 1', 'Profile 2']);
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', a).trend, 1, 'the two earlier votes are 7 days old now');
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', b).trend, 1);
  s.advance(3 * 86400 * 1000);
  await list(s, '?sort=trending');
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', a).trend, 0);
  assert.equal(one(s, 'SELECT trend FROM profiles WHERE id = ?', b).trend, 0);
});

test('the daily decay runs once a day, not on every read', async () => {
  const s = setup();
  const a = await upload(s, 1);
  await s.call('POST', '/api/vote', { body: { id: a, install: inst(1) } });
  s.advance(9 * 86400 * 1000);
  let updates = 0;
  const prep = s.DB.prepare;
  s.DB.prepare = (sql) => { if (/^\s*UPDATE profiles/i.test(sql)) updates++; return prep(sql); };
  await list(s, '?sort=trending'); const afterFirst = updates;
  await list(s, '?sort=trending&limit=5'); await list(s, '?sort=trending&limit=6');
  assert.ok(afterFirst >= 1);
  assert.equal(updates, afterFirst, 'later reads the same day write nothing');
  assert.equal(one(s, 'SELECT trend FROM profiles').trend, 0);
});

test('tag rows carry the sort keys and follow votes, unvotes, edits and deletes', async () => {
  const s = setup();
  const id = await upload(s, 1, { tags: ['bass', 'warm'], ownerKey: KEY_A });
  const rows = () => s.raw.prepare('SELECT tag, votes, trend FROM profile_tags WHERE profile_id = ? ORDER BY tag').all(id).map((r) => ({ ...r }));
  assert.deepEqual(rows(), [{ tag: 'bass', votes: 0, trend: 0 }, { tag: 'warm', votes: 0, trend: 0 }]);
  await s.call('POST', '/api/vote', { body: { id, install: inst(1) } });
  await s.call('POST', '/api/vote', { body: { id, install: inst(2) } });
  assert.deepEqual(rows(), [{ tag: 'bass', votes: 2, trend: 2 }, { tag: 'warm', votes: 2, trend: 2 }]);
  await s.call('POST', '/api/unvote', { body: { id, install: inst(1) } });
  assert.deepEqual(rows(), [{ tag: 'bass', votes: 1, trend: 1 }, { tag: 'warm', votes: 1, trend: 1 }]);
  await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, tags: ['films'] } });
  assert.deepEqual(rows(), [{ tag: 'films', votes: 1, trend: 1 }], 'a new tag starts with the profile\'s current numbers');
  assert.equal(one(s, 'SELECT created_at FROM profile_tags WHERE profile_id = ?', id).created_at, one(s, 'SELECT created_at FROM profiles WHERE id = ?', id).created_at);
  await s.call('POST', '/api/mine/delete', { body: { id, ownerKey: KEY_A } });
  assert.deepEqual(rows(), []);
});

test('tag lists come out in the same order as the same filter without the tag index would give', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 9; i++) { ids.push(await upload(s, i, { tags: i % 2 ? ['bass'] : ['warm'] })); s.advance(1000); }
  for (let k = 0; k < 5; k++) { await s.call('POST', '/api/vote', { body: { id: ids[(k * 3) % 9], install: inst(k) } }); }
  await s.call('POST', '/api/vote', { body: { id: ids[3], install: inst(7) } });
  for (const sort of ['top', 'new', 'trending', 'week']) {
    const tagged = (await list(s, `?sort=${sort}&tag=bass&limit=50`)).profiles.map((p) => p.id);
    const all = (await list(s, `?sort=${sort}&limit=50`)).profiles.filter((p) => p.tags.includes('bass')).map((p) => p.id);
    assert.deepEqual(tagged, all, sort);
    for (const limit of [1, 2]) {
      const seen = [];
      let cursor = '';
      do { const r = await list(s, `?sort=${sort}&tag=bass&limit=${limit}` + (cursor ? '&cursor=' + cursor : '')); seen.push(...r.profiles.map((p) => p.id)); cursor = r.next; } while (cursor);
      assert.deepEqual(seen, all, `${sort} paged by ${limit}`);
    }
  }
});

test('a hidden or rejected profile is not listed under its tag', async () => {
  const s = setup();
  const a = await upload(s, 1, { tags: ['bass'] }), b = await upload(s, 2, { tags: ['bass'] });
  await s.admin('/api/admin/decide', { id: a, action: 'reject' });
  assert.deepEqual((await list(s, '?tag=bass')).profiles.map((p) => p.id), [b]);
  assert.deepEqual((await list(s, '?tag=bass&sort=trending')).profiles.map((p) => p.id), [b]);
});

test('sort=week reads one index range per day and still lists the same profiles as a plain filter', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 6; i++) { ids.push(await upload(s, i)); s.advance(30 * 3600 * 1000); } // spread over several days
  for (let k = 0; k < 4; k++) await s.call('POST', '/api/vote', { body: { id: ids[k], install: inst(k) } });
  await s.call('POST', '/api/vote', { body: { id: ids[2], install: inst(9) } });
  const r = (await list(s, '?sort=week&limit=50')).profiles;
  const cutoffDay = Math.floor((T0 + 6 * 30 * 3600e3) / 86400e3) - 6;
  const expected = s.raw.prepare("SELECT id FROM profiles WHERE status = 'approved' AND created_at / 86400 >= ? ORDER BY votes DESC, created_at DESC, id DESC").all(cutoffDay).map((x) => x.id);
  assert.deepEqual(r.map((p) => p.id), expected);
  assert.ok(expected.length >= 2 && expected.length < 6, 'some profiles are too old for this week');
});

// ---------------------------------------------------------------- 5. LIBRARY_HOLD on edits

test('with the hold on, an edit or a new version puts the profile back to pending and says so', async () => {
  const s = setup({ hold: '1' });
  const sub = await j(await s.call('POST', '/api/submit', { body: form({ ownerKey: KEY_A, code: nth(1) }) }));
  assert.equal(sub.status, 'pending');
  await s.admin('/api/admin/decide', { id: sub.id, action: 'approve' });
  assert.equal((await list(s)).profiles.length, 1);
  const e = await s.call('POST', '/api/mine/edit', { body: { id: sub.id, ownerKey: KEY_A, title: 'Another title' } });
  assert.equal(e.status, 200);
  assert.deepEqual(await j(e), { ok: true, status: 'pending' });
  assert.equal((await list(s)).profiles.length, 0, 'it left the list until approved');
  assert.equal(one(s, 'SELECT status FROM profiles WHERE id = ?', sub.id).status, 'pending');
  await s.admin('/api/admin/decide', { id: sub.id, action: 'approve' });
  const v = await s.call('POST', '/api/mine/version', { body: { id: sub.id, ownerKey: KEY_A, code: nth(2) } });
  assert.deepEqual(await j(v), { version: 2, status: 'pending' });
  assert.equal((await list(s)).profiles.length, 0);
  assert.equal((await s.call('GET', `/api/versions?id=${sub.id}`)).status, 404, 'a pending profile has no public versions');
  const pending = (await j(await s.admin('/api/admin/list?status=pending'))).profiles;
  assert.equal(pending.length, 1); assert.equal(pending[0].title, 'Another title'); assert.equal(pending[0].version, 2);
});

test('without the hold an edit or a new version leaves the profile as it was, and says approved', async () => {
  const s = setup();
  const id = await upload(s, 1, { ownerKey: KEY_A });
  assert.deepEqual(await j(await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, note: 'x' } })), { ok: true, status: 'approved' });
  assert.deepEqual(await j(await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(2) } })), { version: 2, status: 'approved' });
  assert.equal((await list(s)).profiles.length, 1);
});

test('LIBRARY_HOLD: 1, true and yes mean on (any case, spaces ignored); anything else means off', async () => {
  for (const [value, on] of [['1', true], [1, true], ['true', true], ['TRUE', true], [' Yes ', true], ['yes', true], [true, true], ['0', false], ['', false], ['no', false], ['false', false], [undefined, false], ['on', false], [0, false]]) {
    const s = setup({ hold: value });
    const r = await j(await s.call('POST', '/api/submit', { body: form({ code: nth(3) }) }));
    assert.equal(r.status, on ? 'pending' : 'approved', JSON.stringify(value));
  }
});

// ---------------------------------------------------------------- 10. the app field never goes public

test('the stored code never carries the uploader\'s free-text app field, in a submit, an edit or a new version', async () => {
  const s = setup();
  const loud = (i) => code(-5 - i * 0.1, [pk(1000 + i, 4), pk(100, -2)], 'ring me 021 555 0100');
  assert.ok(validateForLibrary(loud(0)).ok);
  assert.equal(validateForLibrary(loud(0)).profile.app, 'ring me 021 555 0100');
  const id = (await j(await s.call('POST', '/api/submit', { body: form({ code: loud(0), ownerKey: KEY_A }) }))).id;
  const stored = () => s.raw.prepare('SELECT code FROM profiles WHERE id = ?').get(id).code;
  assert.equal(validateForLibrary(stored()).profile.app, null);
  await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, title: 'Renamed' } });
  assert.equal(validateForLibrary(stored()).profile.app, null);
  await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: loud(5) } });
  assert.equal(validateForLibrary(stored()).profile.app, null);
  for (const row of s.raw.prepare('SELECT code FROM profile_versions').all()) assert.equal(validateForLibrary(row.code).profile.app, null);
  assert.ok(!/ring me 021/.test(JSON.stringify(s.raw.prepare('SELECT code FROM profiles').all())));
});
