// "Test my headphones" results: what the server takes, how people's results are counted, and what the owner sees.
import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { route, RATE, TEST_DAY, TEST_KEEP } from '../src/api.mjs';
import { readResult, stateOf, modelKey, NEED, PARTS } from '../src/headphones.mjs';
import { MODELS } from '../src/models.mjs';
import { fakeD1 } from './fakeD1.mjs';

const ORIGIN = 'https://ruru.test';
const ADMIN = 'c'.repeat(48);
const DAY = 86400000;

function setup() {
  const DB = fakeD1();
  const env = { DB, LIBRARY_SECRET: 'headphone-secret-0123456789', ADMIN_TOKEN: ADMIN };
  let clock = Date.UTC(2027, 0, 5, 9, 0, 0);
  const call = async (method, path, { body, headers = {}, ip = '203.0.113.7' } = {}) => {
    const res = await route(new Request(ORIGIN + path, { method, headers: { ...(body !== undefined ? { 'content-type': 'application/json' } : {}), 'cf-connecting-ip': ip, ...headers }, body: body === undefined ? undefined : JSON.stringify(body) }), env, { now: () => clock });
    return { status: res.status, body: JSON.parse(await res.text()) };
  };
  let n = 0;
  /** One more person, on their own connection. */
  const person = (over) => { n++; return call('POST', '/api/test', { body: result({ install: install(n), ...over }), ip: `198.51.100.${n}` }); };
  const list = async () => (await call('GET', '/api/tests')).body.models;
  const admin = (method, path, body) => call(method, path, { body, headers: { 'x-admin-token': ADMIN } });
  const decide = (body) => admin('POST', '/api/admin/tests/decide', body);
  const look = async () => (await admin('GET', '/api/admin/tests')).body;
  const rowsOf = async (key) => (await admin('GET', '/api/admin/tests?model=' + encodeURIComponent(key))).body.tests;
  return { DB, call, person, list, admin, decide, look, rowsOf, advance: (ms) => { clock += ms; } };
}
const install = (i) => 'tester-' + String(i).padStart(14, '0');
const heard = (h = 'yes', back = true) => [{ what: 'mode', heard: h, back }, { what: 'bass', heard: 'skipped', back: true }];
const result = (o = {}) => ({
  v: 1, install: install(1), maker: 'Sony', model: 'WH-1000XM5', firmware: '2.3.1', system: 'windows', app: '0.3.10',
  reads: 24, answered: 20, works: ['battery', 'modes', 'equaliser'], missing: ['immersive'], tries: [], ...o,
});

test('a good result is saved and the person is told how many are needed', async () => {
  const s = setup();
  assert.deepEqual((await s.person()).body, { ok: true, counted: true, testers: 1, needed: NEED });
  const row = s.DB.raw.prepare('SELECT * FROM headphone_tests').get();
  assert.equal(row.model_key, 'sony:wh1000xm5');
  assert.ok(!JSON.stringify(row).includes(install(1)), 'the install id is not kept');
  assert.ok(!JSON.stringify(row).includes('198.51.100'), 'the address is not kept');
  assert.ok(row.day < 100000, 'only the day is kept, not the time');
});

test('broken or odd-shaped results are refused and leave nothing behind', async () => {
  const s = setup();
  const bad = [
    { v: 2 }, { install: 'short' }, { install: undefined }, { maker: 'Acme' }, { maker: '__proto__' }, { maker: 'constructor' }, { model: '' }, { model: "Chris's headphones" }, { model: 'x'.repeat(61) },
    { model: '<b>WH</b>' }, { model: 'WH 00:1A:7D:DA:71:13' }, { model: 'WH 001A7DDA7113' }, { model: 'WH-1000 SN 12345678' }, { model: 'see www.example.com' }, { model: 'fuck 3000' },
    { system: 'dos' }, { app: 'latest' }, { firmware: 'my own words' }, { firmware: 'A1B2C3D4E5F6' }, { reads: -1 }, { reads: 1.5 }, { reads: 9999 }, { answered: 25 }, { answered: '20' },
    { works: ['battery', 'battery'] }, { works: ['laser'] }, { works: 'battery' }, { works: ['battery'], missing: ['battery'] }, { missing: null },
    { tries: [{ what: 'mode', heard: 'yes' }] }, { tries: [{ what: 'firmware', heard: 'yes', back: true }] }, { tries: [{ what: 'mode', heard: 'maybe', back: true }] },
    { tries: [{ what: 'mode', heard: 'yes', back: true }, { what: 'mode', heard: 'yes', back: true }] }, { tries: [null] }, { tries: [{ what: 'mode', heard: 'yes', back: true, note: 'hi' }] },
    { answered: 0, works: [], tries: heard() }, { note: 'an extra field' }, { log: ['raw'] },
  ];
  for (const [i, o] of bad.entries()) {
    const r = await s.call('POST', '/api/test', { body: result(o), ip: `192.0.2.${i}` });
    assert.equal(r.status, 400, JSON.stringify(o));
    assert.equal(r.body.error, 'bad_result');
  }
  for (const body of [null, [], 'x', 5]) assert.equal((await s.call('POST', '/api/test', { body, ip: '192.0.2.200' })).status, 400, String(body));
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM headphone_tests').get().n + s.DB.raw.prepare('SELECT COUNT(*) AS n FROM headphone_models').get().n, 0);
});

test('one person counts once, and their newer result replaces the older one', async () => {
  const s = setup();
  await s.call('POST', '/api/test', { body: result() });
  const again = await s.call('POST', '/api/test', { body: result({ tries: heard() }) });
  assert.deepEqual(again.body, { ok: true, counted: true, testers: 1, needed: NEED });
  const [m] = await s.list();
  assert.equal(m.testers, 1); assert.equal(m.worked, 1);
});

test('one connection adds one new person a day to a model, whatever ids it makes up', async () => {
  const s = setup();
  let last;
  for (let i = 1; i <= RATE.test.limit; i++) last = await s.call('POST', '/api/test', { body: result({ install: install(i) }) });
  assert.deepEqual(last.body, { ok: true, counted: false });
  assert.equal((await s.list())[0].testers, 1);
  assert.equal((await s.call('POST', '/api/test', { body: result({ install: install(99) }) })).status, 429);
  const v6 = setup();
  for (let i = 1; i <= 6; i++) await v6.call('POST', '/api/test', { body: result({ install: install(i) }), ip: `2001:db8:9:9::${i}` });
  assert.equal((await v6.list())[0].testers, 1, 'one IPv6 /64 is one connection');
});

test('many people at the same moment are all counted, and one connection sending at once is counted once', async () => {
  const s = setup();
  await Promise.all(Array.from({ length: 8 }, () => s.person()));
  assert.equal((await s.list())[0].testers, 8);
  const t = setup();
  await Promise.all(Array.from({ length: 8 }, (_, i) => t.call('POST', '/api/test', { body: result({ install: install(i + 1) }) })));
  assert.equal((await t.list())[0].testers, 1);
});

const XM5 = 'sony:wh1000xm5';
test('"works" needs five people who heard it change, and the owner to agree to each step', async () => {
  const s = setup();
  for (let i = 0; i < 4; i++) await s.person();
  assert.equal((await s.look()).models[0].waiting, '', 'nothing to agree to yet');
  assert.equal((await s.decide({ key: XM5, action: 'show', state: 'reads' })).status, 409);
  await s.person();
  assert.equal((await s.list())[0].state, 'testing');
  assert.deepEqual((await s.list())[0].parts, [], 'and the parts wait too');
  assert.equal((await s.look()).models[0].waiting, 'reads');
  assert.equal((await s.decide({ key: XM5, action: 'show', state: 'works' })).status, 409, 'only the step the counts give');
  assert.equal((await s.decide({ key: XM5, action: 'show', state: 'reads' })).status, 200);
  assert.equal((await s.list())[0].state, 'reads');
  assert.deepEqual((await s.list())[0].parts, ['battery', 'modes', 'equaliser']);
  for (let i = 0; i < 5; i++) await s.person({ tries: heard() });
  assert.equal((await s.list())[0].state, 'reads', 'the next step waits, and the agreed one stays');
  assert.equal((await s.look()).models[0].waiting, 'works');
  await s.decide({ key: XM5, action: 'show', state: 'works' });
  assert.equal((await s.list())[0].state, 'works');
  assert.equal((await s.look()).models[0].waiting, '');
});

test('one connection with made-up ids never makes the list say anything, and the owner can see and clear the results', async () => {
  const s = setup();
  for (let i = 1; i <= 6; i++) { await s.call('POST', '/api/test', { body: result({ install: install(i), tries: heard() }) }); s.advance(DAY); }
  assert.equal((await s.list())[0].state, 'testing');
  assert.equal((await s.look()).models[0].waiting, 'works');
  const rows = await s.rowsOf(XM5);
  assert.equal(rows.length, 6);
  assert.ok(rows.every((r) => !('tester' in r)), 'the scrambled code stays in the database');
  await s.decide({ key: XM5, action: 'show', state: 'works' });
  for (const r of rows.slice(0, 2)) await s.decide({ id: r.id, action: 'remove' });
  assert.equal((await s.list())[0].testers, 4);
  await s.person({ tries: heard() });
  assert.equal((await s.list())[0].state, 'testing', 'after a clear-out the owner is asked again');
});

test('the list falls back by itself, and a step down from "works" to "connects" needs nobody', async () => {
  const s = setup();
  for (let i = 0; i < 5; i++) await s.person({ tries: heard() });
  await s.decide({ key: XM5, action: 'show', state: 'works' });
  await s.person({ install: install(3) }); // the third person sends again, without the second test this time
  assert.equal((await s.list())[0].state, 'reads');
  await s.call('POST', '/api/test/remove', { body: { install: install(1), maker: 'Sony', model: 'WH-1000XM5' } });
  assert.equal((await s.list())[0].state, 'testing');
});

test('one person has a different code for each model, and systems stay out until five testers', async () => {
  const s = setup();
  await s.call('POST', '/api/test', { body: result() });
  await s.call('POST', '/api/test', { body: result({ model: 'WF-1000XM5' }) });
  assert.equal(s.DB.raw.prepare('SELECT COUNT(DISTINCT tester) AS n FROM headphone_tests').get().n, 2);
  assert.deepEqual((await s.list()).map((m) => m.systems), [{}, {}]);
  for (let i = 0; i < 5; i++) await s.person({ install: install(50 + i) });
  assert.deepEqual((await s.list())[0].systems, { windows: 6 });
});

test('one address can bring three new model names a day, and models on the list are not affected', async () => {
  const s = setup();
  const sent = [];
  for (let i = 1; i <= 4; i++) sent.push((await s.call('POST', '/api/test', { body: result({ model: `ZZ-${i}Q` }) })).status);
  assert.deepEqual(sent, [200, 200, 200, 429]);
  assert.equal((await s.call('POST', '/api/test', { body: result() })).status, 200);
});

test('a firmware text that could be an address or a serial number is dropped, real versions are kept', () => {
  const fw = (firmware) => readResult(result({ firmware })).firmware;
  for (const v of ['04aabbccddee', '0123456789012345', '04-aa-bb-cc-dd-ee', '1.0-1234567']) assert.equal(fw(v), '', v);
  for (const v of ['1.6.7+g6ebabd2', '10.12.12+ga927c9a', '1.0.4+g1234567', '2.3.1', '01.91', '8.2.20-11538']) assert.equal(fw(v), v);
});

test('results that do not match say so', () => {
  const st = (testers, answered, tried, worked) => stateOf({ testers, answered, tried, worked });
  assert.equal(st(0, 0, 0, 0), 'none');
  assert.equal(st(5, 4, 0, 0), 'testing');
  assert.equal(st(6, 3, 0, 0), 'mixed');
  assert.equal(st(10, 10, 6, 5), 'works');
  assert.equal(st(10, 10, 8, 5), 'mixed');
  assert.equal(st(10, 10, 4, 0), 'reads');
});

test('a model nobody knows waits for the owner and is not shown', async () => {
  const s = setup();
  assert.deepEqual((await s.person({ model: 'WH-9000XM9' })).body, { ok: true, counted: true, waiting: true });
  await s.person({ model: 'wh-9000xm9' });
  assert.deepEqual(await s.list(), []);
  const { tests } = (await s.admin('GET', '/api/admin/tests')).body;
  assert.equal(tests.length, 2); assert.equal(tests[0].flag, 'new'); assert.equal(tests[0].model, 'WH-9000XM9');
  assert.equal((await s.admin('POST', '/api/admin/tests/decide', { id: tests[0].id, action: 'ok' })).status, 200);
  assert.equal((await s.list())[0].testers, 2);
  assert.deepEqual((await s.admin('GET', '/api/admin/tests')).body.tests, []);
});

test('odd results reach the owner: something not put back, and someone who disagrees with the rest', async () => {
  const s = setup();
  for (let i = 0; i < 4; i++) await s.person({ tries: heard() });
  assert.deepEqual((await s.admin('GET', '/api/admin/tests')).body.tests, [], 'matching results need no look');
  await s.person({ tries: heard('no') });
  await s.person({ tries: heard('yes', false) });
  assert.deepEqual((await s.admin('GET', '/api/admin/tests')).body.tests.map((t) => t.flag).sort(), ['differs', 'not_back']);
  const [t] = (await s.admin('GET', '/api/admin/tests')).body.tests;
  await s.admin('POST', '/api/admin/tests/decide', { id: t.id, action: 'remove' });
  assert.equal((await s.list())[0].testers, 5);
});

test('blocking a model hides it and takes no more, without saying so, and can be undone', async () => {
  const s = setup();
  for (let i = 0; i < 5; i++) await s.person({ tries: heard() });
  await s.decide({ key: XM5, action: 'show', state: 'works' });
  assert.equal((await s.decide({ key: XM5, action: 'block' })).status, 200);
  assert.deepEqual(await s.list(), []);
  assert.deepEqual((await s.person({ tries: heard() })).body, { ok: true, counted: false });
  assert.equal((await s.rowsOf(XM5)).length, 5, 'the honest results are still there');
  await s.decide({ key: XM5, action: 'unblock' });
  assert.equal((await s.list())[0].testers, 5);
  assert.equal((await s.list())[0].state, 'testing', 'and the owner agrees to the step again');
});

test('a blocked name nobody knows goes back to waiting, not onto the list', async () => {
  const s = setup();
  await s.person({ model: 'WH-Nonsense 1' });
  const key = 'sony:whnonsense1';
  await s.decide({ key, action: 'block' });
  assert.deepEqual((await s.look()).tests, [], 'a blocked model asks for nothing');
  assert.equal((await s.look()).models[0].status, 'blocked');
  await s.decide({ key, action: 'unblock' });
  assert.deepEqual(await s.list(), []);
  assert.equal((await s.look()).tests[0].flag, 'new');
});

test('decisions that make no sense are refused', async () => {
  const s = setup();
  for (const [body, status] of [[{ key: 'no:such', action: 'block' }, 404], [{ key: 5, action: 'block' }, 400], [{ key: "x' OR 1", action: 'block' }, 400], [{ key: XM5, action: 'ok' }, 400], [{ id: 'aaaaaaaaaaaa', action: 'block' }, 400], [{}, 400]]) assert.equal((await s.decide(body)).status, status, JSON.stringify(body));
  assert.equal((await s.admin('GET', '/api/admin/tests?model=' + encodeURIComponent('<b>'))).status, 400);
});

test('the owner routes need the token', async () => {
  const s = setup();
  assert.equal((await s.call('GET', '/api/admin/tests')).status, 401);
  assert.equal((await s.call('GET', '/api/admin/tests?model=sony:wh1000xm5')).status, 401);
  assert.equal((await s.call('POST', '/api/admin/tests/decide', { body: { key: XM5, action: 'show', state: 'works' } })).status, 401);
  assert.equal((await s.call('POST', '/api/admin/tests/decide', { body: { id: 'aaaaaaaaaaaa', action: 'ok' } })).status, 401);
});

test('taking a result back removes it, and only the same person can', async () => {
  const s = setup();
  await s.call('POST', '/api/test', { body: result() });
  const who = { install: install(1), maker: 'Sony', model: 'WH-1000XM5' };
  await s.call('POST', '/api/test/remove', { body: { ...who, install: install(2) } });
  assert.equal((await s.list())[0].testers, 1);
  assert.deepEqual((await s.call('POST', '/api/test/remove', { body: who })).body, { ok: true });
  assert.deepEqual(await s.list(), []);
  assert.equal((await s.call('POST', '/api/test', { body: result() })).body.counted, true, 'and they can send it again the same day');
  for (const b of [{}, null, { install: 'x' }]) assert.equal((await s.call('POST', '/api/test/remove', { body: b })).status, 400);
});

test('other sites cannot send results, and only JSON is read', async () => {
  const s = setup();
  assert.equal((await s.call('POST', '/api/test', { body: result(), headers: { origin: 'https://evil.test' } })).status, 403);
  assert.equal((await s.call('POST', '/api/test/remove', { body: result(), headers: { origin: 'https://evil.test' } })).status, 403);
  assert.equal((await s.call('POST', '/api/test', { body: result(), headers: { 'content-type': 'text/plain' } })).status, 415);
  assert.equal((await s.call('GET', '/api/test')).status, 404);
});

test('the whole site stops at its daily number, and people already counted can still update', async () => {
  const s = setup();
  await s.call('POST', '/api/test', { body: result() });
  const { day } = s.DB.raw.prepare('SELECT day FROM headphone_tests').get();
  const ins = s.DB.raw.prepare("INSERT INTO headphone_tests (id, model_key, tester, system, app, reads, answered, works, missing, tries, look_ok, day) VALUES (?, 'x:y', ?, 'linux', '1.0', 1, 1, '[]', '[]', '[]', 1, ?)");
  for (let i = 1; i < TEST_DAY; i++) ins.run('f' + i, 'f' + i, day);
  assert.equal((await s.person({ install: install(50) })).status, 503);
  assert.equal((await s.call('POST', '/api/test', { body: result({ answered: 21 }) })).status, 200);
});

test('old results go when a new one arrives, for any model, and the counts follow', async () => {
  const s = setup();
  await s.person({ model: 'WH-1000XM4' });
  s.advance((TEST_KEEP + 1) * DAY);
  await s.person();
  assert.deepEqual((await s.list()).map((m) => [m.key, m.testers]), [['sony:wh1000xm5', 1]]);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM headphone_tests').get().n, 1);
});

test('the public list holds counts only', async () => {
  const s = setup();
  await s.person({ tries: heard() });
  assert.deepEqual(Object.keys((await s.list())[0]).sort(), ['key', 'maker', 'model', 'parts', 'state', 'systems', 'tested', 'testers', 'tried', 'worked'].filter((k) => k !== 'tested'));
});

test('model names: spelling variations are one model, generations are not', () => {
  assert.equal(modelKey('Sony', 'Sony WH-1000XM5'), modelKey('Sony', 'wh 1000xm5'));
  assert.equal(modelKey('Bose', 'QuietComfort Ultra Headphones (1st Gen)'), modelKey('Bose', 'QuietComfort Ultra Headphones'));
  assert.notEqual(modelKey('Bose', 'QuietComfort Ultra Headphones (2nd Gen)'), modelKey('Bose', 'QuietComfort Ultra Headphones'));
  assert.notEqual(modelKey('Beats', 'Beats Studio Buds+'), modelKey('Beats', 'Beats Studio Buds'));
  const keys = Object.entries(MODELS).flatMap(([maker, list]) => list.map((m) => modelKey(maker, m)));
  assert.equal(new Set(keys).size, keys.length, 'two models share a key');
  for (const [maker, list] of Object.entries(MODELS)) for (const model of list) assert.ok(readResult(result({ maker, model })), `${maker} ${model} is refused`);
  assert.equal(PARTS.length, new Set(PARTS).size);
});

test('library/src/models.mjs is what the seed gives', () => {
  execFileSync(process.execPath, [fileURLToPath(new URL('../seed/build-models.mjs', import.meta.url)), '--check']);
});
