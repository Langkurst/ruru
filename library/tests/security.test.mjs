// Adversarial checks of the library API (see library/THREATS.md). Run: node --test library/tests
// Tests named "FINDING ..." are marked todo: they describe what SHOULD hold and currently fail. They are reported but do not
// fail the run; when the finding is fixed, drop the todo so the test guards the fix.
import test from 'node:test';
import assert from 'node:assert/strict';
import { route, RATE } from '../src/api.mjs';
import { toCode } from '../src/eqcore.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const ADMIN = 'b'.repeat(48);
const T0 = Date.UTC(2026, 11, 2, 12, 0, 0);
const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const code = (preamp = -5, bands = [pk(1000, 4), pk(100, -2)]) =>
  toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });

function setup({ siteverify = () => ({ success: true }) } = {}) {
  const DB = fakeD1();
  const env = { DB, LIBRARY_SECRET: 'sec-review-secret-0123456789', TURNSTILE_SECRET: 'ts', TURNSTILE_SITEKEY: 'k', ADMIN_TOKEN: ADMIN };
  let clock = T0;
  const deps = { now: () => clock, fetch: async () => ({ json: async () => siteverify() }) };
  const call = (method, path, { body, headers = {}, ip = '203.0.113.7' } = {}) => route(
    new Request(ORIGIN + path, { method, headers: { ...(body !== undefined ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip, ...headers }, body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body) }),
    env, deps,
  );
  return { DB, env, call, advance: (ms) => { clock += ms; } };
}
const form = (o = {}) => ({ title: 'Warm', maker: 'Sony', model: 'WH-1000XM5', generation: '', note: '', code: code(), turnstile: 'tok', ...o });
const json = async (res) => JSON.parse(await res.text());

async function oneApproved(s, o = {}) {
  assert.equal((await s.call('POST', '/api/submit', { body: form(o), ip: '198.51.100.1' })).status, 201);
  const { id } = s.DB.raw.prepare("SELECT id FROM profiles WHERE status = 'pending' ORDER BY rowid DESC").get();
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id, action: 'approve' }, headers: { 'x-admin-token': ADMIN } })).status, 200);
  return id;
}
const install = (i) => ('stuffer' + String(i).padStart(12, '0')).slice(0, 24);

// ---------------------------------------------------------------- vote stuffing

test('FINDING vote stuffing: one address can add many votes to one profile with made-up install ids', { todo: 'per-address-per-profile cap missing' }, async () => {
  const s = setup();
  const id = await oneApproved(s);
  let last;
  for (let i = 0; i < RATE.vote.limit; i++) last = await json(await s.call('POST', '/api/vote', { body: { id, install: install(i) } }));
  // Safe would be: one address gives a profile one vote a day, whatever install ids it makes up.
  assert.equal(last.votes, 1, `one address gave ${last.votes} votes`);
});

test('FINDING vote stuffing: IPv6 addresses inside one /64 each get a fresh allowance', { todo: 'rate key uses the full IPv6 address' }, async () => {
  const s = setup();
  const id = await oneApproved(s);
  let last;
  for (let i = 0; i < 300; i++) {
    const ip = `2001:db8:1:2::${i.toString(16)}`; // one home connection or one cheap VPS has 2^64 of these
    last = await json(await s.call('POST', '/api/vote', { body: { id, install: install(i) }, ip }));
  }
  assert.ok(last.votes <= RATE.vote.limit, `one /64 gave ${last.votes} votes`);
});

test('FINDING refused requests still write: every request past the limit adds a D1 row write', { todo: 'count before writing' }, async () => {
  const s = setup();
  const id = await oneApproved(s);
  for (let i = 0; i < RATE.vote.limit + 500; i++) await s.call('POST', '/api/vote', { body: { id, install: install(i) } });
  const max = s.DB.raw.prepare('SELECT MAX(count) AS c FROM rate_hits').get().c;
  assert.ok(max <= RATE.vote.limit + 1, `the counter was written ${max} times; 100,000 refused requests a day use up D1's free daily writes`);
});

// ---------------------------------------------------------------- Turnstile

test('FINDING Turnstile: an answer for another hostname (or a test key) is accepted', { todo: 'siteverify hostname not checked' }, async () => {
  // Cloudflare's test secret answers success with hostname "example.com"; a widget mixed up with another site's answers for that site.
  const s = setup({ siteverify: () => ({ success: true, hostname: 'example.com', action: '' }) });
  const r = await s.call('POST', '/api/submit', { body: form() });
  assert.notEqual(r.status, 201);
});

test('Turnstile: failure, missing, oversized and unreachable tokens are refused before any write', async () => {
  for (const [sv, tok, want] of [[() => ({ success: false }), 'x', 400], [() => ({ success: 'true' }), 'x', 400], [() => { throw new Error('down'); }, 'x', 502], [() => ({ success: true }), '', 400], [() => ({ success: true }), 'x'.repeat(2049), 400], [() => ({ success: true }), { a: 1 }, 400]]) {
    const s = setup({ siteverify: sv });
    const r = await s.call('POST', '/api/submit', { body: form({ turnstile: tok }) });
    assert.equal(r.status, want);
    assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles').get().n, 0);
  }
});

// ---------------------------------------------------------------- injection through every field

const HOSTILE = [
  "'); DROP TABLE profiles; --", '" OR 1=1 --', '<script>alert(1)</script>', '<img src=x onerror=alert(1)>', '"><svg onload=alert(1)>',
  'javascript:alert(1)', '%27%3B', '\\', '%_%', '‮evil‬', 'a\u0000b', '{{7*7}}', '${7*7}', '😀'.repeat(20),
];

test('submitted text is stored as plain text, never as SQL, in every field', async () => {
  const s = setup();
  let n = 0;
  for (const h of HOSTILE) for (const field of ['title', 'maker', 'model', 'generation', 'note']) {
    const r = await s.call('POST', '/api/submit', { body: form({ [field]: field === 'note' ? h : h.slice(0, 40), code: code(-5 - (n++ % 20) * 0.1, [pk(1000 + n, 4), pk(100, -2)]) }), ip: `192.0.2.${n % 250}` });
    assert.ok([201, 400, 409].includes(r.status), `${field} ${JSON.stringify(h)} gave ${r.status}`);
  }
  assert.ok(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles').get().n > 0, 'the table is still there');
  const titles = s.DB.raw.prepare('SELECT title FROM profiles').all().map((r) => r.title);
  assert.ok(titles.includes('<script>alert(1)</script>'), 'kept verbatim (the pages write it with textContent)');
  assert.ok(!titles.some((t) => /[\u0000-\u001f‮]/.test(t)), 'control and direction characters are cleaned out');
});

test('filters, search and cursor: hostile query values give 200 or 400, never 500', async () => {
  const s = setup();
  await oneApproved(s);
  const vals = [...HOSTILE, 'x'.repeat(5000), '%', '_', "'", 'W10=', 'WzEsMiwiYSJd', btoa('[1e309,2,"a"]'), btoa('[1.5,2,"a"]'), btoa('[1,2,{"a":1}]'), btoa('{}'), '!!!', '%E0%A4%A'];
  for (const v of vals) for (const k of ['maker', 'model', 'generation', 'q', 'cursor', 'sort', 'limit']) {
    const r = await s.call('GET', `/api/library?${k}=${encodeURIComponent(v)}`);
    assert.ok(r.status === 200 || r.status === 400, `${k}=${v.slice(0, 30)} gave ${r.status}`);
  }
  const page = await json(await s.call('GET', `/api/library?q=${encodeURIComponent('%')}`));
  assert.equal(page.profiles.length, 0, 'a % in the search is a literal %, not a wildcard');
});

test('submit: wrong types, huge bodies and non-JSON are refused without a write', async () => {
  const s = setup();
  const cases = [
    [{ ...form(), title: ['a'] }, 400], [{ ...form(), code: 5 }, 400], [{ ...form(), title: 'x'.repeat(81) }, 400],
    [{ ...form(), note: 'see www.example.com' }, 400], [{ ...form(), code: 'RURU-EQ1:' + 'A'.repeat(30000) }, 413], ['[]', 400], ['null', 400], ['{', 400],
  ];
  for (const [b, want] of cases) assert.equal((await s.call('POST', '/api/submit', { body: b })).status, want, JSON.stringify(b).slice(0, 60));
  assert.equal((await s.call('POST', '/api/submit', { body: 'title=x', headers: { 'content-type': 'text/plain' } })).status, 415);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM profiles').get().n, 0);
});

test('FINDING duplicates: the same curve under a new title is a new entry', { todo: 'code_hash covers the title, maker and model' }, async () => {
  const s = setup();
  assert.equal((await s.call('POST', '/api/submit', { body: form({ title: 'One' }), ip: '192.0.2.1' })).status, 201);
  assert.equal((await s.call('POST', '/api/submit', { body: form({ title: 'Two' }), ip: '192.0.2.2' })).status, 409);
});

// ---------------------------------------------------------------- CSRF, CORS, admin

test('CSRF: another site cannot vote, submit or decide; simple (form) requests are refused', async () => {
  const s = setup();
  const id = await oneApproved(s);
  const evil = { origin: 'https://evil.example' };
  assert.equal((await s.call('POST', '/api/vote', { body: { id, install: install(1) }, headers: evil })).status, 403);
  assert.equal((await s.call('POST', '/api/vote', { body: { id, install: install(1) }, headers: { origin: 'null' } })).status, 403);
  assert.equal((await s.call('POST', '/api/submit', { body: form(), headers: evil })).status, 403);
  assert.equal((await s.call('POST', '/api/admin/decide', { body: { id, action: 'reject' }, headers: { ...evil, 'x-admin-token': ADMIN } })).status, 403);
  // A cross-site <form> can only send text/plain, urlencoded or multipart: all refused.
  for (const ct of ['text/plain', 'application/x-www-form-urlencoded', 'multipart/form-data; boundary=x']) {
    assert.equal((await s.call('POST', '/api/vote', { body: JSON.stringify({ id, install: install(2) }), headers: { 'content-type': ct } })).status, 415);
  }
});

test('CORS: no response allows another origin to read it; OPTIONS is not answered with CORS headers', async () => {
  const s = setup();
  for (const [m, p] of [['GET', '/api/library'], ['GET', '/api/library/makers'], ['GET', '/api/config'], ['OPTIONS', '/api/vote'], ['GET', '/api/admin/list']]) {
    const r = await s.call(m, p, { headers: { origin: 'https://evil.example' } });
    assert.equal(r.headers.get('access-control-allow-origin'), null, `${m} ${p}`);
    assert.equal(r.headers.get('set-cookie'), null);
  }
});

test('admin: wrong tokens lock out after the limit, a right token does not use the allowance, admin answers are never cached', async () => {
  const s = setup();
  for (const t of ['', 'b', ADMIN.slice(0, -1), ADMIN + 'b', ADMIN.toUpperCase(), 'x' + ADMIN]) {
    assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': t }, ip: '192.0.2.50' })).status, 401, JSON.stringify(t));
  }
  for (let i = 0; i < 30; i++) await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.51' });
  const ok = await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.51' });
  assert.equal(ok.status, 200);
  assert.equal(ok.headers.get('cache-control'), 'no-store');
  for (let i = 0; i < RATE.adminFail.limit; i++) await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': 'wrong' }, ip: '192.0.2.52' });
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': ADMIN }, ip: '192.0.2.52' })).status, 429, 'locked for the hour, even with the right token');
  s.env.ADMIN_TOKEN = 'short';
  assert.equal((await s.call('GET', '/api/admin/list', { headers: { 'x-admin-token': 'short' }, ip: '192.0.2.53' })).status, 503, 'a weak token switches admin off');
});

test('caching: public answers carry no per-visitor data and the same URL gives the same body to everyone', async () => {
  const s = setup();
  await oneApproved(s);
  const a = await s.call('GET', '/api/library?sort=votes', { ip: '192.0.2.60', headers: { cookie: 'x=1', 'accept-language': 'de' } });
  const b = await s.call('GET', '/api/library?sort=votes', { ip: '192.0.2.61' });
  assert.equal(await a.text(), await b.text());
  assert.equal(a.headers.get('etag'), b.headers.get('etag'));
  assert.equal(a.headers.get('vary'), null);
});

test('privacy: no IP, install id, user agent or token is stored or logged', async () => {
  const s = setup();
  const id = await oneApproved(s);
  const ip = '203.0.113.99', inst = 'my-install-id-0123456789';
  await s.call('POST', '/api/vote', { body: { id, install: inst }, ip, headers: { 'user-agent': 'UA-MARKER' } });
  const logs = [];
  const orig = console.error;
  console.error = (...a) => logs.push(a.join(' '));
  try {
    s.env.DB = { prepare: () => { throw new Error(`boom ${ip}`.replace(ip, 'x')); }, batch: () => { throw new Error('boom'); } };
    await s.call('POST', '/api/vote', { body: { id, install: inst }, ip, headers: { 'x-admin-token': ADMIN } });
  } finally { console.error = orig; }
  const dump = JSON.stringify([
    s.DB.raw.prepare('SELECT * FROM votes').all(), s.DB.raw.prepare('SELECT * FROM rate_hits').all(), s.DB.raw.prepare('SELECT * FROM profiles').all(), logs,
  ]);
  for (const secret of [ip, inst, 'UA-MARKER', ADMIN]) assert.ok(!dump.includes(secret), `${secret} found`);
});
