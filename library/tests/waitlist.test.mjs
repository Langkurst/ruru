// The waiting list: locked in the browser's code, sent to the real API, saved by the real tables. Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { route } from '../src/api.mjs';
import { LIMITS, connection } from '../src/sealed-list.mjs';
import { seal } from '../../site/waitlist/seal.js';
import { PUBLIC_KEYS } from '../../site/waitlist/keys.js';
import { generateIdentity, identityToRecipient, Decrypter } from './age-full.test-helper.mjs';
import { fakeD1 } from './fakeD1.mjs';

const [main, spare, other] = await Promise.all([generateIdentity(), generateIdentity(), generateIdentity()]);
const pub = await Promise.all([main, spare].map(identityToRecipient));
const good = { email: ' Someone@Example.com ', headphones: 'Bose QC Ultra', now: 'I work at a computer and take calls', want: 'It keeps my details private', held: 'c', bud: 'Not sure', more: 'kia ora ā 🦉' };
const open = async (key, box) => { const d = new Decrypter(); d.addIdentity(key); return JSON.parse(await d.decrypt(Uint8Array.from(atob(box), (c) => c.charCodeAt(0)), 'text')); };
const T = Date.UTC(2026, 11, 29);

function setup(over = {}) {
  const DB = fakeD1();
  const { fetch: _f, ...vars } = over;
  const env = { DB, LIBRARY_SECRET: 'waitlist-secret-0123456789-0123456789', ...vars };
  const post = (body, { ip = '203.0.113.7', headers = {}, now = T, path = '/api/waitlist' } = {}) => route(new Request('https://ruru.test' + path, {
    method: 'POST', headers: { 'content-type': 'application/json', origin: 'https://ruru.test', 'cf-connecting-ip': ip, ...headers }, body: typeof body === 'string' ? body : JSON.stringify(body) }), env, { now: () => now, ...(over.fetch ? { fetch: over.fetch } : {}) });
  return { DB, post, rows: () => DB.raw.prepare('SELECT * FROM sealed_list').all() };
}

test('the page locks with the two keys that were checked, and nothing else', async () => {
  assert.equal(PUBLIC_KEYS.length, 2);
  assert.equal(createHash('sha256').update(JSON.stringify(PUBLIC_KEYS)).digest('hex'), '8146ff61cf8fdcb86213c009efa43478ebd66717882f3659a1b761b808f743bb');
  assert.ok(PUBLIC_KEYS.every((k) => k.startsWith('age1pq1')));
  assert.ok((await seal(PUBLIC_KEYS, 'ruru', good)).box.length > 2000);
});

test('no private key is anywhere in the published waiting list', () => {
  for (const f of ['index.html', 'waitlist.js', 'keys.js']) assert.ok(!/AGE-SECRET-KEY-(PQ-)?1[A-Z0-9]{20}/i.test(readFileSync(new URL('../../site/waitlist/' + f, import.meta.url), 'utf8')), f);
});

test('a sign-up is saved locked, and either key opens it with every answer', async () => {
  const s = setup();
  assert.equal((await s.post(await seal(pub, 'ruru', good))).status, 200);
  const [r] = s.rows();
  assert.deepEqual([r.list, r.day], ['ruru', T / 86400000]);
  for (const k of [main, spare]) assert.deepEqual(await open(k, r.box), { v: 1, list: 'ruru', ...good, email: 'someone@example.com' });
  await assert.rejects(open(other, r.box));
});

test('nothing readable is sent, or left in any table', async () => {
  const s = setup(), sent = await seal(pub, 'ruru', good);
  await s.post(sent);
  const tables = s.DB.raw.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").all().map((t) => t.name);
  const dump = JSON.stringify([sent, ...tables.map((t) => s.DB.raw.prepare(`SELECT * FROM "${t}"`).all())]).toLowerCase();
  // Every word here is too long, or has a space or a dot in it, to turn up by chance in the letters of a locked box ("bose" alone did, about once in 160 runs).
  for (const t of ['someone', 'example.com', 'bose qc ultra', 'private', 'not sure', '203.0.113.7', btoa('someone')]) assert.ok(!dump.includes(t.toLowerCase()), t);
  assert.ok(!JSON.stringify(s.rows()).includes(sent.tag), 'the code is scrambled again before saving');
});

test('joining twice keeps the first row and answers the same', async () => {
  const s = setup();
  const first = await (await s.post(await seal(pub, 'ruru', good))).text();
  assert.equal(await (await s.post(await seal(pub, 'ruru', { ...good, email: 'SOMEONE@example.com', bud: 'other' }))).text(), first);
  assert.equal(s.rows().length, 1);
  assert.equal((await open(main, s.rows()[0].box)).bud, 'Not sure');
});

test('a package pick is saved locked on its own list, and never replaces the sign-up', async () => {
  const s = setup(), pick = { email: good.email, pick: 'Silver', price: 'US$49', set: 3, why: 'three computers' };
  assert.equal((await s.post(await seal(pub, 'ruru', good))).status, 200);
  for (const p of [pick, { ...pick, pick: 'Gold' }]) assert.equal((await s.post(await seal(pub, 'ruru-packages', p), { path: '/api/packages' })).status, 200);
  const rows = s.rows();
  assert.deepEqual(rows.map((r) => r.list).sort(), ['ruru', 'ruru-packages']);
  const saved = await open(main, rows.find((r) => r.list === 'ruru-packages').box);
  assert.deepEqual([saved.pick, saved.price, saved.set, saved.why], ['Silver', 'US$49', 3, 'three computers']);
  assert.ok(!JSON.stringify(rows).includes('Silver'));
});

test('unlocked details, junk and other sites are refused and nothing is saved', async () => {
  const s = setup(), ok = await seal(pub, 'ruru', good);
  for (const b of [good, { ...ok, box: btoa('x'.repeat(3000)) }, { ...ok, box: ok.box.slice(0, 100) }, { ...ok, tag: 'a' }, '{', '[]', 'null']) assert.equal((await s.post(b)).status, 400);
  assert.equal((await s.post('x'.repeat(30000))).status, 413);
  assert.equal((await s.post(ok, { headers: { origin: 'https://evil.test' } })).status, 403);
  assert.equal((await s.post(ok, { headers: { 'content-type': 'text/plain' } })).status, 415);
  assert.equal(s.rows().length, 0);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM waitlist').get().n, 0, 'the old open table is never written to');
});

test('the box only bots fill in saves nothing', async () => {
  const s = setup();
  assert.equal((await s.post({ ...(await seal(pub, 'ruru', good)), web: 'spam' })).status, 200);
  assert.equal(s.rows().length, 0);
});

test('the longest answers the form allows still fit', async () => {
  const s = setup();
  assert.equal((await s.post(await seal(PUBLIC_KEYS, 'ruru', { ...good, email: 'a'.repeat(195) + '@b.co', headphones: '🦉'.repeat(100), more: '🦉'.repeat(1000) }))).status, 200);
});

test('limits: one connection, a whole IPv6 home, and the whole site in a day', async () => {
  const s = setup(), mk = (i) => seal(pub, 'ruru', { ...good, email: `u${i}@b.co` });
  for (let i = 0; i < LIMITS.perVisitorDay; i++) assert.equal((await s.post(await mk(i), { ip: `2001:db8:1:2::${i + 1}` })).status, 200);
  assert.equal((await s.post(await mk(9), { ip: '2001:db8:1:2:9:9:9:9' })).status, 429);
  const ins = s.DB.raw.prepare("INSERT INTO sealed_list VALUES (?, 'ruru', ?, 'x', ?)");
  for (let i = 0; i < LIMITS.perSiteDay; i++) ins.run('i' + i, 't' + i, T / 86400000);
  assert.equal((await s.post(await mk(10), { ip: '198.51.100.9' })).status, 503);
  assert.equal(connection('::ffff:1.2.3.4'), '1.2.3.4');
});

test('old sign-ups and yesterday’s counters go when the next one arrives', async () => {
  const s = setup();
  await s.post(await seal(pub, 'ruru', good));
  await s.post(await seal(pub, 'ruru', { ...good, email: 'b@b.co' }), { now: T + (LIMITS.keepDays + 1) * 86400000 });
  assert.equal(s.rows().length, 1);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM sealed_hits').get().n, 1);
});

test('with a short secret or no database the list is closed, not open', async () => {
  const ok = await seal(pub, 'ruru', good);
  assert.equal((await setup({ LIBRARY_SECRET: 'short-secret-0123' }).post(ok)).status, 423);
  assert.equal((await setup({ DB: undefined }).post(ok)).status, 423);
});

// ---- the check that a person is joining (Cloudflare Turnstile), asked for but not demanded
const REAL = 'a-real-turnstile-secret';
/** Cloudflare's answer, faked: the token 'good' passes for this site, 'elsewhere' was solved on another site, anything else fails. */
function checker(log = []) {
  return async (url, init) => {
    const sent = new URLSearchParams(init.body);
    log.push({ url, secret: sent.get('secret'), response: sent.get('response'), keys: [...sent.keys()] });
    const t = sent.get('response');
    return new Response(JSON.stringify(t === 'good' ? { success: true, hostname: 'ruru.test' } : t === 'elsewhere' ? { success: true, hostname: 'evil.example' } : { success: false }));
  };
}
const person = (i) => seal(pub, 'ruru', { ...good, email: `p${i}@b.co` });

test('a sign-up that passed the check is saved, and Cloudflare is sent the answer and nothing about the person', async () => {
  const log = [], s = setup({ TURNSTILE_SECRET: REAL, fetch: checker(log) });
  assert.equal((await s.post({ ...(await person(1)), turnstile: 'good' })).status, 200);
  assert.equal(s.rows().length, 1);
  assert.deepEqual(log, [{ url: 'https://challenges.cloudflare.com/turnstile/v0/siteverify', secret: REAL, response: 'good', keys: ['secret', 'response'] }]);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM sealed_hits').get().n, 1, 'only the connection counter, no allowance used');
});

test('without a passed check only a few sign-ups a day get in, and checked ones still do after that', async () => {
  const s = setup({ TURNSTILE_SECRET: REAL, fetch: checker() });
  const kinds = [undefined, '', 'wrong', 'elsewhere', 7, 'x'.repeat(3000)];
  for (let i = 0; i < LIMITS.uncheckedSiteDay; i++) assert.equal((await s.post({ ...(await person(i)), turnstile: kinds[i % kinds.length] }, { ip: `198.51.100.${i + 1}` })).status, 200, 'unchecked ' + i);
  assert.equal(s.rows().length, LIMITS.uncheckedSiteDay);
  for (const t of kinds) {
    const r = await s.post({ ...(await person(900)), turnstile: t }, { ip: '203.0.113.200' });
    assert.deepEqual([r.status, await r.json()], [400, { error: 'check' }]);
  }
  assert.equal(s.rows().length, LIMITS.uncheckedSiteDay, 'nothing more saved');
  assert.equal((await s.post({ ...(await person(901)), turnstile: 'good' }, { ip: '203.0.113.201' })).status, 200);
  assert.equal(s.rows().length, LIMITS.uncheckedSiteDay + 1);
  assert.ok(LIMITS.uncheckedSiteDay * 10 <= LIMITS.perSiteDay);
});

test('the allowance is each list’s own, starts again the next day, and holds when many arrive at once', async () => {
  const s = setup({ TURNSTILE_SECRET: REAL, fetch: checker() });
  const all = await Promise.all(Array.from({ length: LIMITS.uncheckedSiteDay + 15 }, async (_, i) => (await s.post(await person(i), { ip: `198.51.100.${i + 1}` })).status));
  assert.equal(all.filter((c) => c === 200).length, LIMITS.uncheckedSiteDay);
  assert.equal(all.filter((c) => c === 400).length, 15);
  assert.equal(s.rows().length, LIMITS.uncheckedSiteDay);
  assert.equal((await s.post(await seal(pub, 'ruru-packages', { email: 'p1@b.co', pick: 'Silver' }), { ip: '192.0.2.1', path: '/api/packages' })).status, 200, 'the package list has its own');
  assert.equal((await s.post(await person(500), { ip: '192.0.2.2', now: T + 86400000 })).status, 200, 'and tomorrow starts again');
});

test('Cloudflare being unreachable, or a test secret on the real site, counts as no check and not as a pass', async () => {
  const down = setup({ TURNSTILE_SECRET: REAL, fetch: async () => { throw new Error('down'); } });
  assert.equal((await down.post({ ...(await person(1)), turnstile: 'good' })).status, 200);
  assert.equal(down.DB.raw.prepare('SELECT COUNT(*) AS n FROM sealed_hits').get().n, 2, 'it used the allowance');
  let asked = 0;
  const test = setup({ TURNSTILE_SECRET: '1x0000000000000000000000000000000AA', fetch: async () => { asked++; return new Response(JSON.stringify({ success: true, hostname: 'example.com' })); } });
  assert.equal((await test.post({ ...(await person(2)), turnstile: 'anything' })).status, 200);
  assert.equal(test.DB.raw.prepare('SELECT COUNT(*) AS n FROM sealed_hits').get().n, 2, 'a test secret passes nobody');
  assert.equal(asked, 0);
});

test('the allowance counter holds nothing about anyone, and a site with no check set up works as before', async () => {
  const s = setup({ TURNSTILE_SECRET: REAL, fetch: checker() });
  await s.post(await person(1));
  const hits = s.DB.raw.prepare('SELECT * FROM sealed_hits').all();
  assert.equal(hits.length, 2);
  assert.ok(hits.every((h) => /^[0-9a-f]{64}$/.test(h.who) && h.day === T / 86400000 && h.count === 1));
  let asked = 0;
  const plain = setup({ fetch: async () => { asked++; return new Response('{}'); } });
  for (let i = 0; i < LIMITS.uncheckedSiteDay + 5; i++) assert.equal((await plain.post({ ...(await person(i)), turnstile: 'good' }, { ip: `198.51.100.${i + 1}` })).status, 200);
  assert.equal(asked, 0);
});
