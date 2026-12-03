// The API handlers on a fake D1 (Node's SQLite with the real migrations) and a fake Turnstile. Run: node --test library/tests
import test from 'node:test';
import assert from 'node:assert/strict';
import { route, RATE, MAX_PENDING } from '../src/api.mjs';
import { toCode, validateForLibrary } from '../src/eqcore.mjs';
import { hmacHex, derive, safeEqual } from '../src/crypto.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const SECRET = 'test-library-secret-0123456789';
const ADMIN = 'a'.repeat(40);
const T0 = Date.UTC(2026, 11, 2, 12, 0, 0);

const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const code = (preamp = -5, bands = [pk(1000, 4), pk(100, -2)]) =>
  toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });

function setup({ turnstile = true, secrets = true } = {}) {
  const DB = fakeD1();
  const env = { DB, TURNSTILE_SITEKEY: '1x00000000000000000000AA', LIBRARY_HOLD: '1' }; // these tests are about the hand-approval flow; uploads that go live at once are in community.test.mjs
  if (secrets) Object.assign(env, { LIBRARY_SECRET: SECRET, TURNSTILE_SECRET: 'ts-secret', ADMIN_TOKEN: ADMIN });
  let clock = T0;
  const calls = [];
  const deps = {
    now: () => clock,
    fetch: async (url, init) => { calls.push({ url, body: String(init.body) }); return { json: async () => ({ success: turnstile === true || (turnstile === 'by-token' && /good/.test(String(init.body))), hostname: 'ruru.test' }) }; },
  };
  const call = (method, path, { body, headers = {}, ip = '203.0.113.7' } = {}) => route(
    new Request(ORIGIN + path, { method, headers: { ...(body ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip, ...headers }, body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body) }),
    env, deps,
  );
  return { DB, env, deps, calls, call, advance: (ms) => { clock += ms; } };
}

const form = (o = {}) => ({ title: 'Warm and clear', maker: 'Sony', model: 'WH-1000XM5', generation: '', note: 'A gentle bass lift.', code: code(), turnstile: 'good-token', ...o });
const body = async (res) => JSON.parse(await res.text());
const INSTALL = 'install-id-aaaaaaaaaaaa';

async function seedApproved(s, n = 3) {
  const ids = [];
  for (let i = 0; i < n; i++) {
    const res = await s.call('POST', '/api/submit', { body: form({ title: `Profile ${i}`, model: i % 2 ? 'WH-1000XM4' : 'WH-1000XM5', generation: i % 2 ? '' : 'Gen 5', code: code(-5 - i), turnstile: 'x' }), ip: `198.51.100.${i + 1}` });
    assert.equal(res.status, 201);
    s.advance(1000);
  }
  const rows = s.DB.raw.prepare("SELECT id FROM profiles WHERE status = 'pending' ORDER BY rowid").all();
  for (const r of rows) {
    const d = await s.call('POST', '/api/admin/decide', { body: { id: r.id, action: 'approve' }, headers: { 'x-admin-token': ADMIN } });
    assert.equal(d.status, 200);
    ids.push(r.id);
    s.advance(1000);
  }
  return ids;
}

// ---------------------------------------------------------------- reading

test('config gives the public site key, with an ETag', async () => {
  const s = setup();
  const r = await s.call('GET', '/api/config');
  assert.equal(r.status, 200);
  assert.deepEqual(await body(r), { turnstileSiteKey: '1x00000000000000000000AA' });
  assert.ok(r.headers.get('etag'));
});

test('library lists approved profiles only, in the contract shape, with cache headers and ETag', async () => {
  const s = setup();
  const ids = await seedApproved(s);
  await s.call('POST', '/api/submit', { body: form({ title: 'Still waiting', code: code(-9) }), ip: '198.51.100.99' });
  const r = await s.call('GET', '/api/library');
  assert.equal(r.status, 200);
  assert.match(r.headers.get('cache-control'), /public, max-age=\d+/);
  const j = await body(r);
  assert.equal(j.profiles.length, 3);
  assert.equal(j.next, null);
  assert.ok(!j.profiles.some((p) => p.title === 'Still waiting'));
  const p = j.profiles.find((x) => x.id === ids[0]);
  assert.deepEqual(Object.keys(p).sort(), ['code', 'createdAt', 'credit', 'generation', 'id', 'maker', 'model', 'note', 'source', 'title', 'votes', 'name', 'tags', 'version', 'versions', 'updatedAt', 'owner'].sort());
  assert.equal(p.source, 'community');
  assert.ok(p.code.startsWith('RURU-EQ1:'));
  assert.equal(validateForLibrary(p.code).ok, true);
  const again = await s.call('GET', '/api/library', { headers: { 'if-none-match': r.headers.get('etag') } });
  assert.equal(again.status, 304);
});

test('filters, search, sort and paging', async () => {
  const s = setup();
  await seedApproved(s, 5);
  const titles = async (qs) => (await body(await s.call('GET', '/api/library' + qs))).profiles.map((p) => p.title);
  assert.equal((await titles('?model=WH-1000XM5')).length, 3);
  assert.equal((await titles('?model=wh-1000xm4')).length, 2);
  assert.deepEqual(await titles('?generation=Gen%205&maker=sony&limit=50').then((a) => a.length), 3);
  assert.deepEqual(await titles('?q=profile%203'), ['Profile 3']);
  assert.deepEqual(await titles('?q=%25'), []); // a percent sign is text, not a wildcard
  assert.deepEqual(await titles('?sort=new'), ['Profile 4', 'Profile 3', 'Profile 2', 'Profile 1', 'Profile 0']);
  // paging with a cursor, newest first
  const first = await body(await s.call('GET', '/api/library?sort=new&limit=2'));
  assert.equal(first.profiles.length, 2); assert.ok(first.next);
  const second = await body(await s.call('GET', '/api/library?sort=new&limit=2&cursor=' + first.next));
  assert.deepEqual(second.profiles.map((p) => p.title), ['Profile 2', 'Profile 1']);
  const third = await body(await s.call('GET', '/api/library?sort=new&limit=2&cursor=' + second.next));
  assert.deepEqual(third.profiles.map((p) => p.title), ['Profile 0']); assert.equal(third.next, null);
  assert.equal((await s.call('GET', '/api/library?cursor=%21%21')).status, 400);
});

test('sorting by votes puts the most voted first and pages through ties', async () => {
  const s = setup();
  const ids = await seedApproved(s, 4);
  for (const [i, n] of [[2, 3], [0, 1]]) for (let k = 0; k < n; k++) await s.call('POST', '/api/vote', { body: { id: ids[i], install: `voter-${i}-${k}`.padEnd(20, 'x') }, ip: `192.0.2.${i}${k}` });
  const all = (await body(await s.call('GET', '/api/library?sort=votes'))).profiles.map((p) => [p.title, p.votes]);
  assert.deepEqual(all.slice(0, 2), [['Profile 2', 3], ['Profile 0', 1]]);
  const seen = [];
  let cursor = '';
  do { const j = await body(await s.call('GET', '/api/library?sort=votes&limit=1' + (cursor ? '&cursor=' + cursor : ''))); seen.push(...j.profiles.map((p) => p.title)); cursor = j.next; } while (cursor);
  assert.deepEqual(seen, all.map((a) => a[0]));
});

test('makers tree', async () => {
  const s = setup();
  await seedApproved(s, 3);
  const j = await body(await s.call('GET', '/api/library/makers'));
  assert.equal(j.makers.length, 1);
  assert.equal(j.makers[0].maker, 'Sony');
  assert.equal(j.makers[0].count, 3);
  assert.deepEqual(j.makers[0].models.map((m) => [m.model, m.count, m.generations]), [['WH-1000XM4', 1, []], ['WH-1000XM5', 2, ['Gen 5']]]);
});

test('unknown paths are 404 JSON; before set-up the library says so', async () => {
  const s = setup({ secrets: false });
  assert.equal((await s.call('GET', '/api/nope')).status, 404);
  assert.equal((await s.call('POST', '/api/vote', { body: { id: 'a'.repeat(12), install: INSTALL } })).status, 503);
  assert.equal((await s.call('POST', '/api/submit', { body: form() })).status, 503);
  assert.equal((await s.call('GET', '/api/admin/list')).status, 503);
});

// ---------------------------------------------------------------- votes

test('one vote per install per profile; the install id is stored only as an HMAC', async () => {
  const s = setup();
  const [id, id2] = await seedApproved(s, 2);
  const v = (i, inst, ip = '192.0.2.1') => s.call('POST', '/api/vote', { body: { id: i, install: inst }, ip });
  let j = await body(await v(id, INSTALL));
  assert.deepEqual(j, { votes: 1, counted: true });
  j = await body(await v(id, INSTALL));
  assert.deepEqual(j, { votes: 1, counted: false });
  j = await body(await v(id, 'another-install-bbbbbbbb'));
  assert.deepEqual(j, { votes: 1, counted: false }, 'one vote per address per profile per day');
  j = await body(await v(id, 'another-install-bbbbbbbb', '192.0.2.2'));
  assert.equal(j.votes, 2);
  j = await body(await v(id2, INSTALL));
  assert.equal(j.votes, 1);
  const rows = s.DB.raw.prepare('SELECT profile_id, voter_hash FROM votes').all();
  const expected = await hmacHex(await derive(SECRET, 'vote'), INSTALL);
  assert.ok(rows.some((r) => r.voter_hash === expected));
  assert.ok(!JSON.stringify(rows).includes(INSTALL));
  assert.equal(s.DB.raw.prepare('SELECT votes FROM profiles WHERE id = ?').get(id).votes, 2);
});

test('votes: bad input, unknown or unapproved profile, cross-origin, rate limit', async () => {
  const s = setup();
  const [id] = await seedApproved(s, 1);
  const post = (b, extra) => s.call('POST', '/api/vote', { body: b, ...extra });
  assert.equal((await post({ id: 'zz', install: INSTALL })).status, 400);
  assert.equal((await post({ id, install: 'short' })).status, 400);
  assert.equal((await post({ id, install: 'has spaces and !! symbols' })).status, 400);
  assert.equal((await post({ id: 'f'.repeat(12), install: INSTALL })).status, 404);
  await s.call('POST', '/api/submit', { body: form({ title: 'Pending one', code: code(-8) }), ip: '198.51.100.50' });
  const pendingId = s.DB.raw.prepare("SELECT id FROM profiles WHERE status = 'pending'").get().id;
  assert.equal((await post({ id: pendingId, install: INSTALL })).status, 404);
  assert.equal((await post({ id, install: INSTALL }, { headers: { origin: 'https://evil.example' } })).status, 403);
  assert.equal((await s.call('POST', '/api/vote', { body: '{nope', headers: { 'content-type': 'application/json' } })).status, 400);
  assert.equal((await s.call('POST', '/api/vote', { headers: { 'content-type': 'text/plain' }, body: 'x' })).status, 415);
  for (let i = 0; i < RATE.vote.limit; i++) assert.equal((await post({ id, install: 'rate-install-' + String(i).padStart(4, '0') }, { ip: '192.0.2.200' })).status, 200, 'vote ' + i);
  const over = await post({ id, install: 'rate-install-over-limit' }, { ip: '192.0.2.200' });
  assert.equal(over.status, 429);
  assert.equal((await post({ id, install: 'rate-install-other-ip0' }, { ip: '192.0.2.201' })).status, 200);
});

test('the rate limit starts again the next day', async () => {
  const s = setup();
  const [id] = await seedApproved(s, 1);
  for (let i = 0; i < RATE.vote.limit; i++) await s.call('POST', '/api/vote', { body: { id, install: 'day-install-' + String(i).padStart(5, '0') }, ip: '192.0.2.9' });
  assert.equal((await s.call('POST', '/api/vote', { body: { id, install: 'day-install-extra-1' }, ip: '192.0.2.9' })).status, 429);
  s.advance(24 * 3600 * 1000);
  assert.equal((await s.call('POST', '/api/vote', { body: { id, install: 'day-install-extra-2' }, ip: '192.0.2.9' })).status, 200);
});

// ---------------------------------------------------------------- submitting

test('a good submission is stored pending, re-written by the server and named for the title', async () => {
  const s = setup();
  const r = await s.call('POST', '/api/submit', { body: form({ title: '  Warm   and clear  ', note: 'Line one\nline two' }) });
  assert.equal(r.status, 201);
  const sent = await body(r);
  assert.equal(sent.status, 'pending'); assert.match(sent.id, /^[0-9a-f]{12}$/);
  const row = s.DB.raw.prepare('SELECT * FROM profiles').get();
  assert.equal(row.status, 'pending'); assert.equal(row.source, 'community'); assert.equal(row.votes, 0);
  assert.equal(row.title, 'Warm and clear');
  assert.equal(row.note, 'Line one line two');
  const p = validateForLibrary(row.code).profile;
  assert.equal(p.name, 'Warm and clear'); assert.equal(p.maker, 'Sony'); assert.equal(p.model, 'WH-1000XM5');
  assert.equal(s.calls.length, 1);
  assert.match(s.calls[0].url, /siteverify/);
  assert.ok(!/remoteip|203\.0\.113/.test(s.calls[0].body), 'the visitor address is not sent to Turnstile');
  assert.equal((await body(await s.call('GET', '/api/library'))).profiles.length, 0);
});

test('submissions: bad text', async () => {
  const s = setup();
  const send = async (o, ip) => { const r = await s.call('POST', '/api/submit', { body: form(o), ip: ip || '203.0.113.' + Math.floor(Math.random() * 200) }); return [r.status, (await body(r)).error]; };
  assert.deepEqual(await send({ title: '' }), [400, 'missing_title']);
  assert.deepEqual(await send({ maker: ' ' }), [400, 'missing_maker']);
  assert.deepEqual(await send({ model: undefined }), [400, 'missing_model']);
  assert.deepEqual(await send({ title: 'a'.repeat(81) }), [400, 'title_too_long']);
  assert.deepEqual(await send({ note: 'a'.repeat(301) }), [400, 'note_too_long']);
  assert.deepEqual(await send({ title: 5 }), [400, 'bad_title']);
  assert.deepEqual(await send({ title: 'This is fucking great' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ note: 'sh1t' }), [400, 'not_allowed']);
  assert.deepEqual(await send({ note: 'Get it at https://spam.example' }), [400, 'no_links']);
  assert.equal((await send({ title: 'Scunthorpe classic assess', note: 'a'.repeat(300), generation: 'Gen 2' }))[0], 201);
  const row = s.DB.raw.prepare('SELECT title FROM profiles').get();
  assert.equal(row.title, 'Scunthorpe classic assess');
});

test('control characters are stripped from what is stored', async () => {
  const s = setup();
  const r = await s.call('POST', '/api/submit', { body: form({ title: 'Nice\u0000 one‮!', note: 'a​b\tc' }) });
  assert.equal(r.status, 201);
  const row = s.DB.raw.prepare('SELECT title, note FROM profiles').get();
  assert.equal(row.title, 'Nice one !');
  assert.equal(row.note, 'a b c');
});

test('submissions: bad or unsafe codes are refused with a reason', async () => {
  const s = setup();
  const send = async (c, ip) => { const r = await s.call('POST', '/api/submit', { body: form({ code: c }), ip }); const j = await body(r); return [r.status, j.error, j.message]; };
  assert.deepEqual((await send('hello', '10.0.0.1')).slice(0, 2), [400, 'bad_code']);
  assert.deepEqual((await send(code(0, [pk(1000, 6)]), '10.0.0.2')).slice(0, 2), [400, 'bad_code']);
  assert.match((await send(code(0, [pk(1000, 6)]), '10.0.0.3'))[2], /louder than 0 dB/);
  assert.deepEqual((await send(code(-5, [pk(1000, 13)]), '10.0.0.4')).slice(0, 2), [400, 'bad_code']);
  assert.deepEqual((await send(code(-5, []), '10.0.0.5')).slice(0, 2), [400, 'bad_code']);
  assert.deepEqual((await send(toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'device', bass: 1, mid: 0, treble: 0 } }), '10.0.0.6')).slice(0, 2), [400, 'bad_code']);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: undefined }) })).status, 400);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles').get().n, 0);
  assert.equal(s.calls.length, 0, 'Turnstile is not called for submissions that fail the cheap checks');
});

test('turnstile is checked on the server', async () => {
  const s = setup({ turnstile: 'by-token' });
  const bad = await s.call('POST', '/api/submit', { body: form({ turnstile: 'nope' }) });
  assert.equal(bad.status, 400); assert.equal((await body(bad)).error, 'turnstile_failed');
  assert.equal((await s.call('POST', '/api/submit', { body: form({ turnstile: '' }) })).status, 400);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles').get().n, 0);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ turnstile: 'good-1' }) })).status, 201);
  const noSecret = setup(); delete noSecret.env.TURNSTILE_SECRET;
  assert.equal((await noSecret.call('POST', '/api/submit', { body: form() })).status, 503);
});

test('the same curve cannot be listed twice, and the pending queue has a cap', async () => {
  const s = setup();
  assert.equal((await s.call('POST', '/api/submit', { body: form(), ip: '10.1.0.1' })).status, 201);
  const dup = await s.call('POST', '/api/submit', { body: form(), ip: '10.1.0.2' });
  assert.equal(dup.status, 409);
  const ins = s.DB.raw.prepare("INSERT INTO profiles (id, title, maker, model, code, code_hash, source, status, created_at) VALUES (?, 't', 'm', 'm', 'c', ?, 'community', 'pending', 1)");
  for (let i = 0; i < MAX_PENDING; i++) ins.run(i.toString(16).padStart(12, '0'), 'h' + i);
  const busy = await s.call('POST', '/api/submit', { body: form({ code: code(-12) }), ip: '10.1.0.3' });
  assert.equal(busy.status, 503); assert.equal((await body(busy)).error, 'busy');
});

test('submit rate limit: five a day for one visitor', async () => {
  const s = setup();
  for (let i = 0; i < RATE.submit.limit; i++) assert.equal((await s.call('POST', '/api/submit', { body: form({ code: code(-5 - i) }), ip: '10.2.0.1' })).status, 201);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: code(-20) }), ip: '10.2.0.1' })).status, 429);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ code: code(-21) }), ip: '10.2.0.2' })).status, 201);
});

test('too much text and cross-origin posts are refused', async () => {
  const s = setup();
  assert.equal((await s.call('POST', '/api/submit', { body: form({ note: 'x'.repeat(30000) }) })).status, 413);
  assert.equal((await s.call('POST', '/api/submit', { body: form(), headers: { origin: 'https://evil.example' } })).status, 403);
  assert.equal((await s.call('POST', '/api/submit', { body: form(), headers: { origin: ORIGIN } })).status, 201);
});

// ---------------------------------------------------------------- privacy

test('no raw IP address, install id or user agent is stored anywhere', async () => {
  const s = setup();
  const ip = '203.0.113.77', install = 'privacy-install-zzzzzz';
  await s.call('POST', '/api/submit', { body: form(), ip, headers: { 'user-agent': 'SecretAgent/9' } });
  const id = s.DB.raw.prepare('SELECT id FROM profiles').get().id;
  await s.call('POST', '/api/admin/decide', { body: { id, action: 'approve' }, headers: { 'x-admin-token': ADMIN }, ip });
  await s.call('POST', '/api/vote', { body: { id, install }, ip, headers: { 'user-agent': 'SecretAgent/9' } });
  const dump = JSON.stringify(['profiles', 'votes', 'rate_hits'].map((t) => s.DB.raw.prepare(`SELECT * FROM ${t}`).all()));
  for (const secret of [ip, install, 'SecretAgent', '203.0.113']) assert.ok(!dump.includes(secret), `found ${secret}`);
  // the counter key changes from one day to the next for the same visitor
  const k1 = s.DB.raw.prepare('SELECT key FROM rate_hits ORDER BY key').all().map((r) => r.key);
  s.advance(24 * 3600 * 1000);
  await s.call('POST', '/api/vote', { body: { id, install }, ip });
  const k2 = s.DB.raw.prepare('SELECT key FROM rate_hits').all().map((r) => r.key);
  assert.ok(k2.some((k) => !k1.includes(k)));
});

// ---------------------------------------------------------------- the owner

test('admin: needs the token, lists pending, approves and rejects', async () => {
  const s = setup();
  await s.call('POST', '/api/submit', { body: form({ title: 'One' }), ip: '10.3.0.1' });
  await s.call('POST', '/api/submit', { body: form({ title: 'Two', code: code(-9) }), ip: '10.3.0.2' });
  assert.equal((await s.call('GET', '/api/admin/list')).status, 401);
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': 'b'.repeat(40) } })).status, 401);
  const list = await body(await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN } }));
  assert.equal(list.profiles.length, 2);
  const [one, two] = ['One', 'Two'].map((t) => list.profiles.find((p) => p.title === t).id);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: one, action: 'approve' } })).status, 401);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: one, action: 'explode' }, headers: { 'x-admin-token': ADMIN } })).status, 400);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: 'f'.repeat(12), action: 'approve' }, headers: { 'x-admin-token': ADMIN } })).status, 404);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: one, action: 'approve' }, headers: { 'x-admin-token': ADMIN } })).status, 200);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: two, action: 'reject' }, headers: { 'x-admin-token': ADMIN } })).status, 200);
  assert.deepEqual((await body(await s.call('GET', '/api/library'))).profiles.map((p) => p.title), ['One']);
  assert.equal((await body(await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN } }))).profiles.length, 0);
  assert.equal((await body(await s.call('GET', '/api/admin/list?status=rejected', { headers: { 'x-admin-token': ADMIN } }))).profiles[0].title, 'Two');
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id: one, action: 'approve' }, headers: { 'x-admin-token': ADMIN, origin: 'https://evil.example' } })).status, 403);
});

test('admin: wrong tokens are rate limited, right ones do not use the allowance, short or missing tokens switch the page off', async () => {
  const s = setup();
  const wrong = (ip) => s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': 'wrong' }, ip });
  for (let i = 0; i < RATE.adminFail.limit; i++) assert.equal((await wrong('10.4.0.1')).status, 401);
  assert.equal((await wrong('10.4.0.1')).status, 429);
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '10.4.0.1' })).status, 429, 'locked out for the hour');
  s.advance(3600 * 1000 + 1000);
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '10.4.0.1' })).status, 200);
  for (let i = 0; i < 30; i++) assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '10.4.0.2' })).status, 200);
  s.env.ADMIN_TOKEN = 'short';
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': 'short' } })).status, 503);
  delete s.env.ADMIN_TOKEN;
  assert.equal((await s.call('GET', '/api/admin/list')).status, 503);
});

test('safeEqual: equal, different, different length', async () => {
  assert.equal(await safeEqual('abc', 'abc'), true);
  assert.equal(await safeEqual('abc', 'abd'), false);
  assert.equal(await safeEqual('abc', 'abcd'), false);
  assert.equal(await safeEqual('', ''), true);
});
