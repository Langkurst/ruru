// Library v2: uploads that go live at once, names and tags, owner keys, versions, reports, unvote, the sorts and the owner's queue.
// Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import nodeCrypto from 'node:crypto';
import { route, RATE, TAGS, MUSIC_TAGS, HIDE_AFTER, HIDE_AFTER_RESTORE, MAX_VERSIONS } from '../src/api.mjs';
import { toCode, validateForLibrary } from '../src/eqcore.mjs';
import { ownerTag, profileMark, OWNER_KEY_RE } from '../src/crypto.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const SECRET = 'test-library-secret-0123456789';
const ADMIN = 'a'.repeat(40);
const T0 = Date.UTC(2026, 11, 3, 12, 0, 0);
const KEY_A = 'A'.repeat(43);
const KEY_B = 'B'.repeat(43);
// The pair the Kotlin side tests too: this key must give this tag.
const VECTOR_KEY = 'A'.repeat(43);
const VECTOR_TAG = '6312a15e4c9a121713378c308e766213';
// And the mark that tag gives on the profile 0123456789ab.
const VECTOR_MARK = '84a5ad93c82de2386d71072c7558d2fa';

const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const code = (preamp = -5, bands = [pk(1000, 4), pk(100, -2)]) =>
  toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });
const nth = (i) => code(-5 - (i % 40) * 0.1, [pk(1000 + (i % 15000), 4), pk(100, -2)]); // a different curve for every i below 15,000

function setup({ hold = false, cache } = {}) {
  const DB = fakeD1();
  const env = { DB, TURNSTILE_SITEKEY: '1x00000000000000000000AA', LIBRARY_SECRET: SECRET, TURNSTILE_SECRET: 'ts-secret', ADMIN_TOKEN: ADMIN };
  if (hold) env.LIBRARY_HOLD = '1';
  let clock = T0;
  const deps = { now: () => clock, fetch: async () => ({ json: async () => ({ success: true, hostname: 'ruru.test' }) }) };
  if (cache) deps.cache = cache;
  let n = 0;
  const call = (method, path, { body, headers = {}, ip } = {}) => route(
    new Request(ORIGIN + path, { method, headers: { ...(body ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip || `198.51.${Math.floor(++n / 250)}.${n % 250}`, ...headers }, body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body) }),
    env, deps,
  );
  const admin = (path, body) => call(body ? 'POST' : 'GET', path, { body, headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.250' });
  return { DB, env, deps, call, admin, advance: (ms) => { clock += ms; }, now: () => clock };
}

const j = async (res) => JSON.parse(await res.text());
const form = (o = {}) => ({ title: 'Warm and clear', maker: 'Sony', model: 'WH-1000XM5', generation: '', note: 'A gentle bass lift.', code: code(), turnstile: 'good-token', ...o });
const inst = (i) => ('voter' + String(i).padStart(14, '0')).slice(0, 24);

async function upload(s, i, extra = {}) {
  const r = await s.call('POST', '/api/submit', { body: form({ title: `Profile ${i}`, code: nth(i), ...extra }) });
  assert.equal(r.status, 201, JSON.stringify(await r.clone().text()));
  return (await j(r)).id;
}
const list = async (s, qs = '') => j(await s.call('GET', '/api/library' + qs));
const titles = async (s, qs = '') => (await list(s, qs)).profiles.map((p) => p.title);
async function votes(s, id, n, from = 0) {
  for (let k = 0; k < n; k++) assert.equal((await j(await s.call('POST', '/api/vote', { body: { id, install: inst(from + k) } }))).counted, true);
}

// ---------------------------------------------------------------- the owner tag

test('owner tag: the fixed test vector (the Kotlin side tests the same pair)', async () => {
  assert.equal(await ownerTag(VECTOR_KEY), VECTOR_TAG);
  assert.equal(nodeCrypto.createHash('sha256').update('ruru-owner-v1:' + VECTOR_KEY).digest('hex').slice(0, 32), VECTOR_TAG);
  assert.match(VECTOR_TAG, /^[0-9a-f]{32}$/);
  assert.ok(OWNER_KEY_RE.test(VECTOR_KEY) && !OWNER_KEY_RE.test(VECTOR_KEY.slice(1)) && !OWNER_KEY_RE.test(VECTOR_KEY + 'A') && !OWNER_KEY_RE.test('+'.repeat(43)));
});

// ---------------------------------------------------------------- what everyone can see about who and when

test('the mark of the shared test key on a profile is the value the app computes, and differs on every profile', async () => {
  assert.equal(await profileMark(VECTOR_TAG, '0123456789ab'), VECTOR_MARK);
  assert.notEqual(await profileMark(VECTOR_TAG, 'ba9876543210'), VECTOR_MARK);
});

/** Every public answer about the library, with the page markers opened up. */
async function everythingPublic(s, ids) {
  const out = [];
  for (const sort of ['top', 'new', 'trending', 'week']) {
    for (const tag of ['', '&tag=bass']) {
      let cursor = '';
      do {
        const text = await (await s.call('GET', `/api/library?sort=${sort}&limit=1${tag}` + (cursor ? '&cursor=' + cursor : ''))).text();
        cursor = JSON.parse(text).next;
        out.push(text, cursor ? Buffer.from(cursor, 'base64url').toString() : '');
      } while (cursor);
    }
  }
  for (const id of ids) out.push(await (await s.call('GET', `/api/versions?id=${id}`)).text(), await (await s.call('GET', `/api/library?from=${id}`)).text());
  out.push(await (await s.call('GET', `/api/library?ids=${ids.join(',')}`)).text());
  return out.join('\n');
}

test('nobody is told the second something was shared, or given the owner tag: not in a list, a version or a page marker', async () => {
  const s = setup();
  const ids = [];
  const moments = [];
  for (let i = 0; i < 4; i++) {
    s.advance(12_345_000); // 3 h 25 min 45 s later
    ids.push(await upload(s, i, { ownerKey: KEY_A, tags: ['bass'], name: i < 2 ? 'Kiri' : '' }));
    moments.push(s.now());
  }
  s.advance(5_000_000);
  assert.equal((await s.call('POST', '/api/mine/version', { body: { id: ids[0], ownerKey: KEY_A, code: nth(90) } })).status, 200);
  moments.push(s.now());
  const all = await everythingPublic(s, ids);
  assert.ok(all.includes('2026-12-03T00:00:00.000Z'));
  for (const t of all.match(/\d{4}-\d\d-\d\dT[\d:.]+Z/g)) assert.ok(t.endsWith('T00:00:00.000Z'), t);
  for (const ms of moments) for (const text of [String(ms / 1000), String(ms), new Date(ms).toISOString()]) assert.ok(!all.includes(text), text);
  assert.ok(!all.includes(VECTOR_TAG));
  const marks = (await list(s)).profiles.map((p) => p.mark);
  assert.equal(new Set(marks).size, 4, 'four profiles of one person carry four different marks');
});

test('a made-up page marker cannot be used to find the second: the time in it is not used when the profile exists', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 3; i++) { ids.push(await upload(s, i)); s.advance(60_000); }
  const day = Math.floor(T0 / 86400000);
  const ask = (v) => titles(s, '?sort=new&cursor=' + Buffer.from(JSON.stringify(v)).toString('base64url'));
  for (const time of [0, day, day + 1, Math.floor(T0 / 1000) + 59, Math.floor(T0 / 1000) + 61, 9e15]) assert.deepEqual(await ask([time, ids[1]]), ['Profile 0'], String(time));
  for (const v of [[day, 'zz'], [day, 5], [day, [ids[1]]], [-1, ids[1]], [0.5, ids[1]], [ids[1]], [day], []]) {
    assert.equal((await s.call('GET', '/api/library?sort=new&cursor=' + Buffer.from(JSON.stringify(v)).toString('base64url'))).status, 400, JSON.stringify(v));
  }
});

test('pages: profiles shared on one day with the same votes each come once, and none is missed when the last one on a page is deleted', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 7; i++) { ids.push(await upload(s, i, { ownerKey: KEY_A.slice(0, 42) + i, tags: ['bass'] })); if (i % 2) s.advance(1000); }
  for (const sort of ['top', 'new', 'trending', 'week']) for (const tag of ['', '&tag=bass']) {
    const seen = [];
    let cursor = '';
    do { const r = await list(s, `?sort=${sort}&limit=2${tag}` + (cursor ? '&cursor=' + cursor : '')); seen.push(...r.profiles.map((p) => p.id)); cursor = r.next; } while (cursor);
    assert.deepEqual([...seen].sort(), [...ids].sort(), sort + tag);
  }
  const first = await list(s, '?sort=new&limit=3');
  const gone = first.profiles[2].id;
  assert.equal((await s.call('POST', '/api/mine/delete', { body: { id: gone, ownerKey: KEY_A.slice(0, 42) + ids.indexOf(gone) } })).status, 200);
  const rest = await list(s, '?sort=new&limit=50&cursor=' + first.next);
  const got = new Set([...first.profiles, ...rest.profiles].map((p) => p.id));
  for (const id of ids) assert.ok(got.has(id), 'missing ' + id);
});

test('from=: more from one person under one nickname, and nothing that links their other profiles', async () => {
  const s = setup();
  const a = await upload(s, 0, { ownerKey: KEY_A, name: 'Kiri', tags: ['bass'] });
  const b = await upload(s, 1, { ownerKey: KEY_A, name: 'Kiri' });
  const unnamed = await upload(s, 2, { ownerKey: KEY_A });
  const other = await upload(s, 3, { ownerKey: KEY_A, name: 'Tui' });
  const namesake = await upload(s, 4, { ownerKey: KEY_B, name: 'Kiri' });
  const noKey = await upload(s, 5, { name: 'Kiri' });
  for (const sort of ['top', 'new', 'trending', 'week']) assert.deepEqual((await titles(s, `?from=${a}&sort=${sort}`)).sort(), ['Profile 0', 'Profile 1'], sort);
  assert.deepEqual(await titles(s, `?from=${b}&tag=bass`), ['Profile 0']);
  assert.deepEqual(await titles(s, `?from=${other}`), ['Profile 3']);
  assert.deepEqual(await titles(s, `?from=${namesake}`), ['Profile 4'], 'somebody else with the same nickname is somebody else');
  for (const id of [unnamed, noKey, 'f'.repeat(12)]) assert.deepEqual(await list(s, `?from=${id}`), { profiles: [], next: null }, id);
  assert.equal((await s.call('GET', '/api/library?from=nothex')).status, 400);
});

// ---------------------------------------------------------------- uploads go live

test('an upload that passes the checks is live at once, with its name, tags and mark', async () => {
  const s = setup();
  const r = await s.call('POST', '/api/submit', { body: form({ name: '  Kiri  ', tags: ['Bass', 'warm', 'bass'], ownerKey: KEY_A }) });
  assert.equal(r.status, 201);
  const sent = await j(r);
  assert.equal(sent.status, 'approved'); assert.match(sent.id, /^[0-9a-f]{12}$/);
  const p = (await list(s)).profiles[0];
  assert.equal(p.id, sent.id);
  assert.equal(p.name, 'Kiri');
  assert.deepEqual(p.tags, ['bass', 'warm']);
  assert.equal(p.mark, await profileMark(VECTOR_TAG, sent.id));
  assert.equal(p.version, 1); assert.equal(p.versions, 1);
  assert.equal(p.updatedAt, p.createdAt);
  const row = s.DB.raw.prepare('SELECT status, decided_at FROM profiles').get();
  assert.equal(row.status, 'approved'); assert.equal(row.decided_at, Math.floor(T0 / 1000));
});

test('with LIBRARY_HOLD=1 the old hand approval is back', async () => {
  const s = setup({ hold: true });
  const r = await s.call('POST', '/api/submit', { body: form() });
  assert.equal((await j(r)).status, 'pending');
  assert.equal((await list(s)).profiles.length, 0);
  s.env.LIBRARY_HOLD = '0';
  assert.equal((await j(await s.call('POST', '/api/submit', { body: form({ code: nth(1) }) }))).status, 'approved');
});

test('an upload without a name, tags or owner key still works: name "", tags [], mark ""', async () => {
  const s = setup();
  await upload(s, 1);
  const p = (await list(s)).profiles[0];
  assert.equal(p.name, ''); assert.deepEqual(p.tags, []); assert.equal(p.mark, '');
});

test('names, tags and owner keys are checked', async () => {
  const s = setup();
  let sendCount = 0;
  const send = async (o) => { const r = await s.call('POST', '/api/submit', { body: form({ code: nth(1000 + ++sendCount), ...o }) }); return [r.status, (await j(r)).error]; };
  assert.deepEqual(await send({ name: 'a'.repeat(33) }), [400, 'name_too_long']);
  assert.equal((await send({ name: 'a'.repeat(32) }))[0], 201);
  assert.deepEqual(await send({ name: 5 }), [400, 'bad_name']);
  assert.deepEqual(await send({ name: 'sh1thead' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ name: 'f.u.c.k' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ name: 'visit www.x.com' }), [400, 'no_links']);
  assert.deepEqual(await send({ note: 'n i g g e r' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ title: 'Heil Hitler eq' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ model: 'k.k.k' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ tags: 'bass' }), [400, 'bad_tags']);
  assert.deepEqual(await send({ tags: ['bass', 'loud'] }), [400, 'bad_tags']);
  assert.deepEqual(await send({ tags: [5] }), [400, 'bad_tags']);
  assert.deepEqual(await send({ tags: ['bass', 'warm', 'bright', 'neutral'] }), [400, 'too_many_tags']);
  assert.equal((await send({ tags: ['bass', 'warm', 'bright'] }))[0], 201);
  assert.equal((await send({ tags: [] }))[0], 201);
  assert.deepEqual(await send({ ownerKey: 'short' }), [400, 'bad_owner_key']);
  assert.deepEqual(await send({ ownerKey: '+'.repeat(43) }), [400, 'bad_owner_key']);
  assert.deepEqual(await send({ ownerKey: 5 }), [400, 'bad_owner_key']);
  assert.equal((await send({ ownerKey: KEY_A }))[0], 201);
  // the message never names a word
  const r = await s.call('POST', '/api/submit', { body: form({ title: 'fuck', code: nth(2e6) }) });
  assert.equal((await j(r)).message, 'Please choose another name.');
});

test('refusal messages never list or hint at a word', async () => {
  const s = setup();
  for (const t of ['nigger', 'sh1t', 'kill all jews']) {
    const m = (await j(await s.call('POST', '/api/submit', { body: form({ title: t, code: nth(3e6 + t.length) }) }))).message;
    assert.equal(m, 'Please choose another name.');
  }
});

test('submit rate limits: five a day for one owner key on any address, five for one address', async () => {
  const s = setup();
  for (let i = 0; i < RATE.submitOwner.limit; i++) assert.equal((await s.call('POST', '/api/submit', { body: form({ code: nth(i), ownerKey: KEY_A }) })).status, 201);
  const over = await s.call('POST', '/api/submit', { body: form({ code: nth(50), ownerKey: KEY_A }) });
  assert.equal(over.status, 429);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: nth(51), ownerKey: KEY_B }) })).status, 201, 'another key is another allowance');
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: nth(52) }) })).status, 201, 'no key: only the address counts');
  s.advance(86400 * 1000);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: nth(53), ownerKey: KEY_A }) })).status, 201, 'the next day');
});

// ---------------------------------------------------------------- the list

test('old apps: sort=votes is the same as sort=top, every old field is there, an old cursor still pages', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 4; i++) ids.push(await upload(s, i));
  await votes(s, ids[2], 3); await votes(s, ids[0], 1, 10);
  const a = await list(s, '?sort=votes'), b = await list(s, '?sort=top'), c = await list(s);
  assert.deepEqual(a, b); assert.deepEqual(a, c);
  assert.deepEqual(a.profiles.map((p) => p.title).slice(0, 2), ['Profile 2', 'Profile 0']);
  for (const k of ['id', 'title', 'maker', 'model', 'generation', 'note', 'votes', 'source', 'credit', 'code', 'createdAt']) assert.ok(k in a.profiles[0], k);
  // a cursor made the way 0.3.6 reads it: [votes, created_at, id]
  const first = await list(s, '?sort=votes&limit=2');
  const old = Buffer.from(JSON.stringify([first.profiles[1].votes, Math.floor(T0 / 1000) + 1, first.profiles[1].id])).toString('base64url');
  assert.ok((await list(s, `?sort=votes&limit=2&cursor=${first.next}`)).profiles.length === 2);
  assert.equal((await s.call('GET', `/api/library?sort=votes&cursor=${old}`)).status, 200);
  assert.equal((await s.call('POST', '/api/vote', { body: { id: ids[1], install: inst(77) } })).status, 200, 'POST /api/vote is unchanged');
});

test('sort=new, and an unknown sort, behave as before', async () => {
  const s = setup();
  for (let i = 0; i < 3; i++) { await upload(s, i); s.advance(1000); }
  assert.deepEqual(await titles(s, '?sort=new'), ['Profile 2', 'Profile 1', 'Profile 0']);
  assert.equal((await s.call('GET', '/api/library?sort=bogus')).status, 200);
});

test('sort=week: only profiles first shared in the last seven days, most votes first', async () => {
  const s = setup();
  const old = await upload(s, 0);
  await votes(s, old, 5);
  s.advance(8 * 86400 * 1000);
  const a = await upload(s, 1), b = await upload(s, 2);
  await votes(s, b, 2); await votes(s, a, 1, 50);
  assert.deepEqual(await titles(s, '?sort=week'), ['Profile 2', 'Profile 1']);
  assert.deepEqual(await titles(s, '?sort=top'), ['Profile 0', 'Profile 2', 'Profile 1']);
  const paged = [];
  let cursor = '';
  do { const r = await list(s, '?sort=week&limit=1' + (cursor ? '&cursor=' + cursor : '')); paged.push(...r.profiles.map((p) => p.title)); cursor = r.next; } while (cursor);
  assert.deepEqual(paged, ['Profile 2', 'Profile 1']);
});

test('sort=trending: most votes in about the last seven days, ties by total votes then newest, and it forgets old votes', async () => {
  const s = setup();
  const oldFavourite = await upload(s, 0);
  await votes(s, oldFavourite, 6);                       // lots of votes, but a long time ago
  s.advance(8 * 86400 * 1000);
  const a = await upload(s, 1); s.advance(1000);
  const b = await upload(s, 2); s.advance(1000);
  const c = await upload(s, 3); s.advance(1000);
  await upload(s, 4);                                    // no votes at all
  await votes(s, a, 2, 100); await votes(s, b, 3, 200); await votes(s, c, 3, 300);
  const order = await titles(s, '?sort=trending');
  // b and c have 3 this week (b older than c: ties go to the newest), then a with 2, then the rest by total votes: oldFavourite (6), Profile 4 (0)
  assert.deepEqual(order, ['Profile 3', 'Profile 2', 'Profile 1', 'Profile 0', 'Profile 4']);
  // the votes of a week ago no longer count: advance another 7 days and the order falls back to total votes
  s.advance(7 * 86400 * 1000);
  assert.deepEqual(await titles(s, '?sort=trending'), ['Profile 0', 'Profile 3', 'Profile 2', 'Profile 1', 'Profile 4']);
});

test('trending pages through both parts (voted this week, then the rest) without a repeat or a gap', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 7; i++) { ids.push(await upload(s, i)); s.advance(1000); }
  await votes(s, ids[1], 3, 0); await votes(s, ids[4], 2, 10); await votes(s, ids[6], 2, 20); await votes(s, ids[2], 1, 30);
  const all = await titles(s, '?sort=trending&limit=50');
  assert.equal(all.length, 7);
  for (const limit of [1, 2, 3, 4, 6]) {
    const seen = [];
    let cursor = '';
    do { const r = await list(s, `?sort=trending&limit=${limit}` + (cursor ? '&cursor=' + cursor : '')); seen.push(...r.profiles.map((p) => p.title)); cursor = r.next; } while (cursor);
    assert.deepEqual(seen, all, `limit ${limit}`);
  }
  assert.deepEqual(all.slice(0, 4), ['Profile 1', 'Profile 6', 'Profile 4', 'Profile 2']);
  // cursors are not interchangeable between sorts
  const t = await list(s, '?sort=trending&limit=1');
  assert.equal((await s.call('GET', `/api/library?sort=top&cursor=${t.next}`)).status, 400);
  assert.equal((await s.call('GET', `/api/library?sort=trending&cursor=${Buffer.from('[3,1,2,3,"x"]').toString('base64url')}`)).status, 400);
});

test('trending is cheap: a list request never reads the votes table, and a vote adds one counter row', async () => {
  const s = setup();
  const ids = [];
  for (let i = 0; i < 4; i++) ids.push(await upload(s, i));
  for (let i = 0; i < 40; i++) await s.call('POST', '/api/vote', { body: { id: ids[i % 4], install: inst(i) } });
  const seen = [];
  const prep = s.DB.prepare;
  s.DB.prepare = (sql) => { seen.push(sql); return prep(sql); };
  for (const sort of ['top', 'trending', 'new', 'week']) await s.call('GET', `/api/library?sort=${sort}`);
  assert.ok(seen.length >= 4);
  assert.ok(!seen.some((q) => /\bFROM votes\b/i.test(q)), 'no list query reads the votes table');
  s.DB.prepare = prep;
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM votes').get().n, 40);
  assert.ok(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM vote_days').get().n <= 4, 'one row per profile and day, not one per vote');
  // the counters follow the votes, also for the first day after the week
  assert.equal(s.DB.raw.prepare('SELECT SUM(n) AS n FROM vote_days').get().n, 40);
});

test('vote day counters older than eight days are dropped by the next vote', async () => {
  const s = setup();
  const id = await upload(s, 0);
  await votes(s, id, 2);
  s.advance(10 * 86400 * 1000);
  await votes(s, id, 1, 40);
  assert.deepEqual(s.DB.raw.prepare('SELECT n FROM vote_days').all().map((r) => r.n), [1]);
});

test('tag filter, name search', async () => {
  const s = setup();
  await upload(s, 0, { tags: ['bass', 'gaming'], ownerKey: KEY_A, name: 'Kiri' });
  await upload(s, 1, { tags: ['bass'], ownerKey: KEY_B });
  await upload(s, 2, { tags: ['films'] });
  assert.deepEqual((await titles(s, '?tag=bass&sort=new')).sort(), ['Profile 0', 'Profile 1']);
  assert.deepEqual(await titles(s, '?tag=gaming'), ['Profile 0']);
  assert.deepEqual(await titles(s, '?tag=podcasts'), []);
  await upload(s, 3, { tags: ['metal', 'bass'] });
  assert.deepEqual(await titles(s, '?tag=metal'), ['Profile 3']);
  assert.equal((await s.call('GET', '/api/library?tag=bogus')).status, 400);
  assert.deepEqual(await titles(s, '?q=kiri'), ['Profile 0']);
  assert.deepEqual(await titles(s, '?tag=bass&maker=sony&model=wh-1000xm5&sort=new&limit=1').then((a) => a.length), 1);
});

test('ids: only approved ones, at most 50, other filters ignored', async () => {
  const s = setup({ hold: false });
  const a = await upload(s, 0), b = await upload(s, 1), c = await upload(s, 2);
  await s.admin('/api/admin/decide', { id: c, action: 'reject' });
  const got = (await list(s, `?ids=${a},${b},${c},${'f'.repeat(12)},bad,${a}&maker=Nobody&q=zzz&tag=films`)).profiles.map((p) => p.id).sort();
  assert.deepEqual(got, [a, b].sort());
  assert.deepEqual((await list(s, '?ids=')).profiles, []);
  assert.deepEqual((await list(s, '?ids=nonsense')).profiles, []);
  // 60 distinct ids asked, at most 50 looked up
  const many = Array.from({ length: 60 }, (_, i) => i.toString(16).padStart(12, '0'));
  const seen = [];
  const prep = s.DB.prepare;
  s.DB.prepare = (sql) => { seen.push(sql); return prep(sql); };
  await s.call('GET', `/api/library?ids=${many.join(',')}`);
  s.DB.prepare = prep;
  assert.equal((seen[0].match(/\?\d+/g) || []).length, 50);
});

test('the edge cache answers a repeat read without touching D1, and still answers If-None-Match with 304', async () => {
  const store = new Map();
  const cache = { match: async (req) => { const r = store.get(req.url); return r ? r.clone() : undefined; }, put: async (req, res) => { store.set(req.url, res); } };
  const s = setup({ cache });
  await upload(s, 0);
  let reads = 0;
  const prep = s.DB.prepare;
  s.DB.prepare = (sql) => { reads++; return prep(sql); };
  const first = await s.call('GET', '/api/library?sort=trending');
  const afterFirst = reads;
  assert.ok(afterFirst > 0);
  const second = await s.call('GET', '/api/library?sort=trending');
  assert.equal(reads, afterFirst, 'the second read did not query D1');
  assert.equal(await first.text(), await second.text());
  assert.match(second.headers.get('cache-control'), /max-age=60/);
  const third = await s.call('GET', '/api/library?sort=trending', { headers: { 'if-none-match': second.headers.get('etag') } });
  assert.equal(third.status, 304);
  assert.equal(reads, afterFirst);
  // a different URL is a different entry; posts are never cached
  await s.call('GET', '/api/library?sort=new');
  assert.ok(reads > afterFirst);
});

// ---------------------------------------------------------------- versions

test('versions: a new version keeps the id, votes, title, name and tags, and the list shows the latest curve', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A, name: 'Kiri', tags: ['warm'] });
  await votes(s, id, 2);
  s.advance(86400 * 1000);
  const r = await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(90) } });
  assert.equal(r.status, 200); assert.deepEqual(await j(r), { version: 2, status: 'approved' });
  s.advance(3600 * 1000);
  assert.deepEqual(await j(await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(91) } })), { version: 3, status: 'approved' });
  const p = (await list(s)).profiles[0];
  assert.equal(p.id, id); assert.equal(p.votes, 2); assert.equal(p.title, 'Profile 0'); assert.equal(p.name, 'Kiri'); assert.deepEqual(p.tags, ['warm']);
  assert.equal(p.version, 3); assert.equal(p.versions, 3);
  assert.ok(Date.parse(p.updatedAt) > Date.parse(p.createdAt));
  assert.equal(validateForLibrary(p.code).profile.name, 'Profile 0');
  assert.equal(p.code, (await j(await s.call('GET', `/api/versions?id=${id}`))).versions[0].code);
  const v = (await j(await s.call('GET', `/api/versions?id=${id}`))).versions;
  assert.deepEqual(v.map((x) => x.version), [3, 2, 1]);
  assert.ok(v.every((x) => validateForLibrary(x.code).ok && Number.isFinite(Date.parse(x.createdAt))));
  assert.notEqual(v[0].code, v[2].code);
  const res = await s.call('GET', `/api/versions?id=${id}`);
  assert.match(res.headers.get('cache-control'), /public, max-age=\d+/); assert.ok(res.headers.get('etag'));
  // a vote still counts for the same profile after the new version
  assert.equal((await j(await s.call('POST', '/api/vote', { body: { id, install: inst(9) } }))).votes, 3);
});

test('versions: the same curve is refused (409), as another profile\'s current curve is; a bad code is 400; only approved profiles list versions', async () => {
  const s = setup();
  const a = await upload(s, 0, { ownerKey: KEY_A });
  const b = await upload(s, 1, { ownerKey: KEY_B });
  const post = (id, key, c) => s.call('POST', '/api/mine/version', { body: { id, ownerKey: key, code: c } });
  assert.equal((await post(a, KEY_A, nth(0))).status, 409, 'the same curve as its own current version');
  assert.equal((await post(a, KEY_A, nth(1))).status, 409, 'the curve of another listed profile');
  assert.equal((await post(a, KEY_A, 'hello')).status, 400);
  assert.equal((await post(a, KEY_A, code(0, [pk(1000, 6)]))).status, 400, 'the safety rule applies');
  assert.equal((await post(a, KEY_A, undefined)).status, 400);
  assert.equal((await post(a, KEY_A, nth(70))).status, 200);
  assert.equal((await post(a, KEY_A, nth(0))).status, 200, 'going back to an older curve is a new version');
  assert.equal((await s.call('GET', '/api/versions?id=' + 'e'.repeat(12))).status, 404);
  assert.equal((await s.call('GET', '/api/versions?id=nope')).status, 400);
  await s.admin('/api/admin/decide', { id: b, action: 'reject' });
  assert.equal((await s.call('GET', `/api/versions?id=${b}`)).status, 404);
  const pending = setup({ hold: true });
  await pending.call('POST', '/api/submit', { body: form() });
  const pid = pending.DB.raw.prepare('SELECT id FROM profiles').get().id;
  assert.equal((await pending.call('GET', `/api/versions?id=${pid}`)).status, 404);
});

test('versions: at most 10 new versions a day for one owner, and a cap on how many one profile holds', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A });
  for (let i = 0; i < RATE.mineVersionOwner.limit; i++) assert.equal((await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(100 + i) } })).status, 200, 'version ' + i);
  assert.equal((await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(200) } })).status, 429);
  s.advance(86400 * 1000);
  s.DB.raw.prepare('UPDATE profiles SET versions = ? WHERE id = ?').run(MAX_VERSIONS, id);
  const r = await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(201) } });
  assert.equal(r.status, 400); assert.equal((await j(r)).error, 'too_many_versions');
});

test('versions of AutoEq rows (imported with no version rows) list their one version', async () => {
  const s = setup();
  s.DB.raw.prepare("INSERT INTO profiles (id, title, maker, model, code, code_hash, source, credit, status, created_at) VALUES ('aaaaaaaaaaaa', 'Seeded', 'Bose', 'QC', ?, 'h1', 'autoeq', 'AutoEq', 'approved', 1000)").run(nth(5));
  const v = (await j(await s.call('GET', '/api/versions?id=aaaaaaaaaaaa'))).versions;
  assert.equal(v.length, 1); assert.equal(v[0].version, 1);
  const p = (await list(s)).profiles[0];
  assert.equal(p.mark, ''); assert.equal(p.name, ''); assert.deepEqual(p.tags, []); assert.equal(p.version, 1); assert.equal(p.updatedAt, p.createdAt);
});

// ---------------------------------------------------------------- my profiles: edit and delete

test('mine/edit: the right key changes title, note, name and tags; the code carries the new title', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A, tags: ['bass'], name: 'Kiri' });
  const r = await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, title: '  A better   name ', note: 'Rewritten', name: 'Kiri R', tags: ['films', 'warm'] } });
  assert.equal(r.status, 200); assert.deepEqual(await j(r), { ok: true, status: 'approved' });
  const p = (await list(s)).profiles[0];
  assert.equal(p.title, 'A better name'); assert.equal(p.note, 'Rewritten'); assert.equal(p.name, 'Kiri R'); assert.deepEqual(p.tags, ['films', 'warm']);
  assert.equal(validateForLibrary(p.code).profile.name, 'A better name');
  assert.equal(p.version, 1); assert.equal(p.updatedAt, p.createdAt, 'an edit is not a new version');
  assert.deepEqual(await titles(s, '?tag=films'), ['A better name']);
  assert.deepEqual(await titles(s, '?tag=bass'), []);
  assert.equal((await j(await s.call('GET', `/api/versions?id=${id}`))).versions[0].code, p.code);
  // only the given fields change
  await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, note: '' } });
  const q = (await list(s)).profiles[0];
  assert.equal(q.note, ''); assert.equal(q.title, 'A better name'); assert.equal(q.name, 'Kiri R');
  assert.deepEqual((await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A } })).status, 200, 'nothing to change is fine');
});

test('mine/edit: the same cleaning and word filter as submit', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A });
  const edit = async (b) => { const r = await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, ...b } }); return [r.status, (await j(r)).error]; };
  assert.deepEqual(await edit({ title: 'f u c k' }), [400, 'not_allowed']);
  assert.deepEqual(await edit({ name: 'n1gga' }), [400, 'not_allowed']);
  assert.deepEqual(await edit({ note: 'kill all the jews' }), [400, 'not_allowed']);
  assert.deepEqual(await edit({ note: 'see https://x.example' }), [400, 'no_links']);
  assert.deepEqual(await edit({ title: '' }), [400, 'missing_title']);
  assert.deepEqual(await edit({ title: 'a'.repeat(81) }), [400, 'title_too_long']);
  assert.deepEqual(await edit({ name: 'a'.repeat(33) }), [400, 'name_too_long']);
  assert.deepEqual(await edit({ tags: ['nope'] }), [400, 'bad_tags']);
  assert.deepEqual(await edit({ tags: ['bass', 'warm', 'bright', 'neutral'] }), [400, 'too_many_tags']);
  assert.equal((await list(s)).profiles[0].title, 'Profile 0', 'a refused edit changes nothing');
  assert.deepEqual(await edit({ title: 'Nice\u0000 one' }), [200, undefined]);
  assert.equal((await list(s)).profiles[0].title, 'Nice one');
});

test('mine/*: a wrong key, no key and an unknown profile are all the same 404; an upload with no owner is nobody\'s', async () => {
  const s = setup();
  const mine = await upload(s, 0, { ownerKey: KEY_A });
  const nobody = await upload(s, 1);
  const bodies = [
    ['edit', { id: mine, ownerKey: KEY_B, title: 'X' }], ['edit', { id: 'f'.repeat(12), ownerKey: KEY_A, title: 'X' }], ['edit', { id: nobody, ownerKey: KEY_A, title: 'X' }],
    ['version', { id: mine, ownerKey: KEY_B, code: nth(80) }], ['version', { id: 'f'.repeat(12), ownerKey: KEY_A, code: nth(80) }], ['version', { id: nobody, ownerKey: KEY_A, code: nth(80) }],
    ['delete', { id: mine, ownerKey: KEY_B }], ['delete', { id: 'f'.repeat(12), ownerKey: KEY_A }], ['delete', { id: nobody, ownerKey: KEY_A }],
  ];
  const answers = new Set();
  for (const [what, b] of bodies) {
    const r = await s.call('POST', '/api/mine/' + what, { body: b });
    assert.equal(r.status, 404, `${what} ${JSON.stringify(b).slice(0, 40)}`);
    answers.add(await r.text());
  }
  assert.equal(answers.size, 1, 'every 404 says the same thing');
  assert.equal((await titles(s, '?sort=new')).length, 2, 'nothing was changed or removed');
  // malformed
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id: mine, title: 'X' } })).status, 400);
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id: mine, ownerKey: 'short', title: 'X' } })).status, 400);
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id: 'zz', ownerKey: KEY_A } })).status, 400);
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id: mine, ownerKey: KEY_A, title: 'X' }, headers: { origin: 'https://evil.example' } })).status, 403);
  assert.equal((await s.call('POST', '/api/mine/delete', { body: '{"id":"x"}', headers: { 'content-type': 'text/plain' } })).status, 415);
});

test('mine/delete removes the profile, its versions, votes, reports, tags and counters', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A, tags: ['bass'] });
  const keep = await upload(s, 1, { ownerKey: KEY_A, tags: ['bass'] });
  await votes(s, id, 2); await votes(s, keep, 1, 10);
  await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(90) } });
  await s.call('POST', '/api/report', { body: { id, install: inst(50), reason: 'sound' } });
  const r = await s.call('POST', '/api/mine/delete', { body: { id, ownerKey: KEY_A } });
  assert.equal(r.status, 200); assert.deepEqual(await j(r), { ok: true });
  for (const [t, col] of [['profiles', 'id'], ['profile_versions', 'profile_id'], ['votes', 'profile_id'], ['reports', 'profile_id'], ['profile_tags', 'profile_id'], ['vote_days', 'profile_id']]) {
    assert.equal(s.DB.raw.prepare(`SELECT COUNT(*) AS n FROM ${t} WHERE ${col} = ?`).get(id).n, 0, t);
  }
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM votes WHERE profile_id = ?').get(keep).n, 1, 'other profiles are untouched');
  assert.deepEqual(await titles(s), ['Profile 1']);
  assert.equal((await s.call('POST', '/api/mine/delete', { body: { id, ownerKey: KEY_A } })).status, 404);
  assert.equal((await s.call('GET', `/api/versions?id=${id}`)).status, 404);
  // the same curve can be shared again once it is gone
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: nth(0) }) })).status, 201);
});

test('mine/*: a profile the site owner rejected can be deleted by its owner but not edited or versioned', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A });
  await s.admin('/api/admin/decide', { id, action: 'reject' });
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, title: 'X' } })).status, 404);
  assert.equal((await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(90) } })).status, 404);
  assert.equal((await s.call('POST', '/api/mine/delete', { body: { id, ownerKey: KEY_A } })).status, 200);
});

test('mine/* are rate limited per address and per owner key', async () => {
  const s = setup();
  const id = await upload(s, 0, { ownerKey: KEY_A });
  for (let i = 0; i < RATE.mineEditOwner.limit; i++) assert.equal((await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, note: 'n' + i } })).status, 200);
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, note: 'over' } })).status, 429);
  for (let i = 0; i < RATE.mine.limit; i++) await s.call('POST', '/api/mine/delete', { body: { id: 'f'.repeat(12), ownerKey: KEY_B }, ip: '192.0.2.77' });
  assert.equal((await s.call('POST', '/api/mine/delete', { body: { id: 'f'.repeat(12), ownerKey: KEY_B }, ip: '192.0.2.77' })).status, 429, 'one address cannot guess keys without end');
});

// ---------------------------------------------------------------- unvote

test('unvote takes the vote back, and voting again from the same address works afterwards', async () => {
  const s = setup();
  const id = await upload(s, 0);
  const ip = '192.0.2.10';
  const vote = (i) => s.call('POST', '/api/vote', { body: { id, install: inst(i) }, ip });
  assert.deepEqual(await j(await vote(1)), { votes: 1, counted: true });
  assert.deepEqual(await j(await vote(2)), { votes: 1, counted: false }, 'the same address, the same day');
  const un = await s.call('POST', '/api/unvote', { body: { id, install: inst(1) }, ip });
  assert.equal(un.status, 200); assert.deepEqual(await j(un), { votes: 0, removed: true });
  assert.equal(s.DB.raw.prepare('SELECT votes FROM profiles WHERE id = ?').get(id).votes, 0);
  assert.equal(s.DB.raw.prepare('SELECT COALESCE(SUM(n), 0) AS n FROM vote_days WHERE profile_id = ?').get(id).n, 0, 'the week count goes down too');
  assert.deepEqual(await j(await vote(1)), { votes: 1, counted: true }, 'the same install can vote again');
  assert.deepEqual(await j(await s.call('POST', '/api/unvote', { body: { id, install: inst(1) }, ip })), { votes: 0, removed: true });
  assert.deepEqual(await j(await vote(2)), { votes: 1, counted: true }, 'and so can another install on that address');
});

test('unvote: not voted, unknown profile, bad input, cross-origin and the rate limit', async () => {
  const s = setup();
  const id = await upload(s, 0);
  await votes(s, id, 1);
  assert.deepEqual(await j(await s.call('POST', '/api/unvote', { body: { id, install: inst(99) } })), { votes: 1, removed: false });
  assert.equal((await s.call('POST', '/api/unvote', { body: { id: 'f'.repeat(12), install: inst(1) } })).status, 404);
  assert.equal((await s.call('POST', '/api/unvote', { body: { id: 'zz', install: inst(1) } })).status, 400);
  assert.equal((await s.call('POST', '/api/unvote', { body: { id, install: 'short' } })).status, 400);
  assert.equal((await s.call('POST', '/api/unvote', { body: { id, install: inst(1) }, headers: { origin: 'https://evil.example' } })).status, 403);
  for (let i = 0; i < RATE.unvote.limit; i++) await s.call('POST', '/api/unvote', { body: { id, install: inst(500 + i) }, ip: '192.0.2.99' });
  assert.equal((await s.call('POST', '/api/unvote', { body: { id, install: inst(1) }, ip: '192.0.2.99' })).status, 429);
});

// ---------------------------------------------------------------- reports

const report = (s, id, i, reason = 'name', extra = {}) => s.call('POST', '/api/report', { body: { id, install: inst(i), reason }, ...extra });

test('three distinct reports hide a profile; the answer is always {ok:true}', async () => {
  const s = setup();
  const id = await upload(s, 0);
  for (let i = 0; i < HIDE_AFTER; i++) {
    const r = await report(s, id, i, ['name', 'sound', 'spam'][i]);
    assert.equal(r.status, 200); assert.deepEqual(await j(r), { ok: true });
    assert.equal((await list(s)).profiles.length, i < HIDE_AFTER - 1 ? 1 : 0, 'after report ' + (i + 1));
  }
  assert.equal(s.DB.raw.prepare('SELECT status FROM profiles WHERE id = ?').get(id).status, 'hidden');
  assert.equal((await s.call('POST', '/api/vote', { body: { id, install: inst(70) } })).status, 404, 'a hidden profile takes no votes');
  assert.equal((await s.call('GET', `/api/versions?id=${id}`)).status, 404);
  assert.deepEqual((await list(s, `?ids=${id}`)).profiles, []);
  assert.deepEqual(await j(await report(s, id, 9)), { ok: true }, 'a report on a hidden profile is still {ok:true}');
});

test('a report counts once per install and once per address per day', async () => {
  const s = setup();
  const id = await upload(s, 0);
  const ip = '192.0.2.20';
  await report(s, id, 1, 'spam', { ip });
  await report(s, id, 1, 'spam', { ip: '192.0.2.21' });          // the same install again
  await report(s, id, 2, 'spam', { ip });                         // the same address, another install
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports').get().n, 1);
  await report(s, id, 2, 'spam', { ip: '192.0.2.22' });
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports').get().n, 2);
  s.advance(86400 * 1000);
  await report(s, id, 3, 'spam', { ip });                         // the next day the address may report again
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports').get().n, 3);
  assert.equal(s.DB.raw.prepare("SELECT status FROM profiles WHERE id = ?").get(id).status, 'hidden');
});

test('reports: bad input, unknown profile, AutoEq rows, pending profiles and the rate limit', async () => {
  const s = setup();
  const id = await upload(s, 0);
  assert.equal((await s.call('POST', '/api/report', { body: { id, install: inst(1), reason: 'loud' } })).status, 400);
  assert.equal((await s.call('POST', '/api/report', { body: { id, install: inst(1) } })).status, 400);
  assert.equal((await s.call('POST', '/api/report', { body: { id: 'zz', install: inst(1), reason: 'name' } })).status, 400);
  assert.equal((await s.call('POST', '/api/report', { body: { id, install: 'short', reason: 'name' } })).status, 400);
  assert.equal((await s.call('POST', '/api/report', { body: { id, install: inst(1), reason: 'name' }, headers: { origin: 'https://evil.example' } })).status, 403);
  assert.deepEqual(await j(await report(s, 'f'.repeat(12), 1)), { ok: true });
  s.DB.raw.prepare("INSERT INTO profiles (id, title, maker, model, code, code_hash, source, credit, status, created_at) VALUES ('aaaaaaaaaaaa', 'Seeded', 'Bose', 'QC', ?, 'h1', 'autoeq', 'AutoEq', 'approved', 1000)").run(nth(5));
  for (let i = 0; i < 6; i++) await report(s, 'aaaaaaaaaaaa', i);
  assert.equal(s.DB.raw.prepare("SELECT status FROM profiles WHERE id = 'aaaaaaaaaaaa'").get().status, 'approved', 'AutoEq rows are not hidden by reports');
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports WHERE profile_id = ?').get('aaaaaaaaaaaa').n, 0);
  const held = setup({ hold: true });
  await held.call('POST', '/api/submit', { body: form() });
  const pid = held.DB.raw.prepare('SELECT id FROM profiles').get().id;
  for (let i = 0; i < 4; i++) await report(held, pid, i);
  assert.equal(held.DB.raw.prepare('SELECT status FROM profiles').get().status, 'pending');
  for (let i = 0; i < RATE.report.limit; i++) await s.call('POST', '/api/report', { body: { id, install: inst(300 + i), reason: 'name' }, ip: '192.0.2.98' });
  assert.equal((await s.call('POST', '/api/report', { body: { id, install: inst(1), reason: 'name' }, ip: '192.0.2.98' })).status, 429);
});

test('restore: after the site owner restores a profile it takes five further reports to hide it again', async () => {
  const s = setup();
  const id = await upload(s, 0);
  for (let i = 0; i < HIDE_AFTER; i++) await report(s, id, i, 'sound');
  assert.equal(s.DB.raw.prepare('SELECT status FROM profiles WHERE id = ?').get(id).status, 'hidden');
  const r = await s.admin('/api/admin/decide', { id, action: 'restore' });
  assert.equal(r.status, 200); assert.deepEqual(await j(r), { id, status: 'approved' });
  assert.equal((await list(s)).profiles.length, 1);
  for (let i = 0; i < HIDE_AFTER; i++) await report(s, id, i, 'sound');          // the same three again: already counted once, no effect
  for (let i = 10; i < 10 + HIDE_AFTER_RESTORE - 1; i++) await report(s, id, i, 'name');
  assert.equal((await list(s)).profiles.length, 1, 'four further reports are not enough');
  await report(s, id, 99, 'spam');
  assert.equal((await list(s)).profiles.length, 0, 'the fifth hides it again');
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports WHERE profile_id = ? AND reviewed = 0').get(id).n, HIDE_AFTER_RESTORE);
});

// ---------------------------------------------------------------- the owner's queue

test('admin: the hidden queue lists report counts and reasons; restore and delete work; restore only for hidden ones', async () => {
  const s = setup();
  const a = await upload(s, 0), b = await upload(s, 1), c = await upload(s, 2);
  await report(s, a, 1, 'name'); await report(s, a, 2, 'name'); await report(s, a, 3, 'spam');
  await report(s, b, 4, 'sound');
  const hidden = await j(await s.admin('/api/admin/list?status=hidden'));
  assert.equal(hidden.status, 'hidden');
  assert.deepEqual(hidden.profiles.map((p) => p.id), [a]);
  assert.deepEqual(hidden.profiles[0].reports, { open: 3, total: 3, reasons: { name: 2, sound: 0, spam: 1 } });
  const approved = await j(await s.admin('/api/admin/list?status=approved'));
  const bRow = approved.profiles.find((p) => p.id === b);
  assert.deepEqual(bRow.reports, { open: 1, total: 1, reasons: { name: 0, sound: 1, spam: 0 } });
  assert.deepEqual(approved.profiles.find((p) => p.id === c).reports, { open: 0, total: 0, reasons: { name: 0, sound: 0, spam: 0 } });
  assert.equal((await s.call('GET', '/api/admin/list?status=hidden')).status, 401, 'needs the token');
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: a, action: 'restore' } })).status, 401);
  assert.equal((await s.admin('/api/admin/decide', { id: b, action: 'restore' })).status, 409, 'b is not hidden');
  assert.equal((await s.admin('/api/admin/decide', { id: 'f'.repeat(12), action: 'restore' })).status, 404);
  assert.equal((await s.admin('/api/admin/decide', { id: a, action: 'restore' })).status, 200);
  const after = await j(await s.admin('/api/admin/list?status=approved'));
  assert.deepEqual(after.profiles.find((p) => p.id === a).reports, { open: 0, total: 3, reasons: { name: 0, sound: 0, spam: 0 } }, 'reviewed reports no longer count');
  // delete: gone for good, from every status
  const del = await s.admin('/api/admin/decide', { id: a, action: 'delete' });
  assert.equal(del.status, 200); assert.deepEqual(await j(del), { id: a, status: 'deleted' });
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles WHERE id = ?').get(a).n, 0);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM reports WHERE profile_id = ?').get(a).n, 0);
  assert.equal((await s.admin('/api/admin/decide', { id: a, action: 'delete' })).status, 404);
  assert.equal((await s.admin('/api/admin/decide', { id: b, action: 'reject' })).status, 200);
  assert.equal((await s.admin('/api/admin/decide', { id: c, action: 'bogus' })).status, 400);
});

test('admin: a hidden profile can be approved or rejected as well, and approving it counts as a restore', async () => {
  const s = setup();
  const a = await upload(s, 0);
  for (let i = 0; i < 3; i++) await report(s, a, i);
  assert.equal((await s.admin('/api/admin/decide', { id: a, action: 'approve' })).status, 200);
  assert.equal(s.DB.raw.prepare('SELECT restored FROM profiles WHERE id = ?').get(a).restored, 1);
  for (let i = 10; i < 14; i++) await report(s, a, i);
  assert.equal((await list(s)).profiles.length, 1);
  const b = await upload(s, 1);
  for (let i = 0; i < 3; i++) await report(s, b, i + 20);
  assert.equal((await s.admin('/api/admin/decide', { id: b, action: 'reject' })).status, 200);
  assert.equal((await j(await s.admin('/api/admin/list?status=rejected'))).profiles[0].id, b);
});

test('the hold switch: pending uploads are approved by the owner as before, and the pending cap applies only then', async () => {
  const s = setup({ hold: true });
  await s.call('POST', '/api/submit', { body: form({ ownerKey: KEY_A, name: 'Kiri', tags: ['warm'] }) });
  const pend = await j(await s.admin('/api/admin/list?status=pending'));
  assert.equal(pend.profiles.length, 1); assert.equal(pend.profiles[0].name, 'Kiri'); assert.deepEqual(pend.profiles[0].tags, ['warm']);
  assert.equal((await s.admin('/api/admin/decide', { id: pend.profiles[0].id, action: 'approve' })).status, 200);
  assert.equal((await list(s)).profiles.length, 1);
  const live = setup();
  const ins = live.DB.raw.prepare("INSERT INTO profiles (id, title, maker, model, code, code_hash, source, status, created_at) VALUES (?, 't', 'm', 'm', 'c', ?, 'community', 'pending', 1)");
  for (let i = 0; i < 250; i++) ins.run(i.toString(16).padStart(12, '0'), 'h' + i);
  assert.equal((await live.call('POST', '/api/submit', { body: form() })).status, 201, 'no pending cap without the hold');
});

// ---------------------------------------------------------------- privacy

test('privacy: no raw IP, install id, owner key or user agent is stored anywhere, and the owner tag is not the key', async () => {
  const s = setup();
  const ip = '203.0.113.77', install = 'privacy-install-zzzzzz', ua = 'SecretAgent/9';
  const r = await s.call('POST', '/api/submit', { body: form({ ownerKey: KEY_A, name: 'Kiri', tags: ['bass'] }), ip, headers: { 'user-agent': ua } });
  const id = (await j(r)).id;
  await s.call('POST', '/api/vote', { body: { id, install }, ip, headers: { 'user-agent': ua } });
  await s.call('POST', '/api/report', { body: { id, install, reason: 'name' }, ip, headers: { 'user-agent': ua } });
  await s.call('POST', '/api/mine/edit', { body: { id, ownerKey: KEY_A, note: 'x' }, ip, headers: { 'user-agent': ua } });
  await s.call('POST', '/api/mine/version', { body: { id, ownerKey: KEY_A, code: nth(90) }, ip, headers: { 'user-agent': ua } });
  await s.call('POST', '/api/unvote', { body: { id, install }, ip });
  await s.call('POST', '/api/vote', { body: { id, install }, ip, headers: { 'user-agent': ua } });
  const tables = s.DB.raw.prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").all().map((t) => t.name);
  for (const t of ['profiles', 'votes', 'reports', 'rate_hits', 'profile_versions', 'profile_tags', 'vote_days']) assert.ok(tables.includes(t), t);
  const dump = JSON.stringify(tables.map((t) => s.DB.raw.prepare(`SELECT * FROM ${t}`).all()));
  for (const secret of [ip, install, ua, 'SecretAgent', '203.0.113', KEY_A, KEY_A.slice(0, 30)]) assert.ok(!dump.includes(secret), `found ${secret}`);
  assert.ok(dump.includes(VECTOR_TAG), 'the owner tag is stored');
  assert.notEqual(VECTOR_TAG, KEY_A);
  // and not in the answers or the logs either
  const logs = [];
  const orig = console.error;
  console.error = (...a) => logs.push(a.join(' '));
  try {
    const bad = { ...s.env, DB: { prepare: () => { throw new Error('boom'); }, batch: () => { throw new Error('boom'); } } };
    const res = await route(new Request(ORIGIN + '/api/mine/delete', { method: 'POST', headers: { 'content-type': 'application/json', 'cf-connecting-ip': ip }, body: JSON.stringify({ id, ownerKey: KEY_A }) }), bad, s.deps);
    assert.equal(res.status, 500);
    assert.ok(!(await res.text()).includes(KEY_A));
  } finally { console.error = orig; }
  assert.ok(!logs.join('\n').includes(KEY_A));
});

test('the site owner\'s token and the library secret are not needed for reading', async () => {
  const s = setup();
  await upload(s, 0);
  delete s.env.LIBRARY_SECRET;
  assert.equal((await s.call('GET', '/api/library')).status, 200);
  assert.equal((await s.call('POST', '/api/report', { body: { id: 'a'.repeat(12), install: inst(1), reason: 'name' } })).status, 503);
  assert.equal((await s.call('POST', '/api/unvote', { body: { id: 'a'.repeat(12), install: inst(1) } })).status, 503);
  assert.equal((await s.call('POST', '/api/mine/edit', { body: { id: 'a'.repeat(12), ownerKey: KEY_A } })).status, 503);
});

test('the tag list is the one in the contract', () => {
  assert.deepEqual([...MUSIC_TAGS], ['disco', 'hardstyle', 'pop', 'metal', 'hiphop', 'house', 'lofi', 'dnb', 'other']);
  assert.deepEqual([...TAGS], ['bass', 'neutral', 'warm', 'bright', 'vocals', 'gaming', 'films', 'podcasts', ...MUSIC_TAGS]);
});
