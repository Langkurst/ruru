// The waiting list form's API. Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import { route, RATE, WAITLIST_DAY } from '../src/api.mjs';
import { fakeD1 } from './fakeD1.mjs';

const good = { email: ' Someone@Example.com ', headphones: 'Bose QC Ultra', now: 'a', want: 'b', held: 'c', bud: 'd', more: 'hello' };
function setup() {
  const DB = fakeD1();
  const env = { DB, LIBRARY_SECRET: 'waitlist-secret-0123456789' };
  const post = (body, { ip = '203.0.113.7', headers = {} } = {}) => route(new Request('https://ruru.test/api/waitlist', {
    method: 'POST', headers: { 'content-type': 'application/json', origin: 'https://ruru.test', 'cf-connecting-ip': ip, ...headers }, body: typeof body === 'string' ? body : JSON.stringify(body) }), env, { now: () => Date.UTC(2026, 11, 29) });
  return { DB, post, rows: () => DB.raw.prepare('SELECT * FROM waitlist').all() };
}

test('a sign-up is saved with its answers', async () => {
  const s = setup();
  assert.equal((await s.post(good)).status, 200);
  const [r] = s.rows();
  assert.deepEqual([r.email, r.headphones, r.q_now, r.q_want, r.q_held, r.q_budget, r.q_more], ['someone@example.com', 'Bose QC Ultra', 'a', 'b', 'c', 'd', 'hello']);
});

test('joining twice keeps the first row and answers the same', async () => {
  const s = setup();
  const first = await (await s.post(good)).text();
  assert.equal(await (await s.post({ ...good, bud: 'other' })).text(), first);
  assert.equal(s.rows().length, 1);
  assert.equal(s.rows()[0].q_budget, 'd');
});

test('bad input and other sites are refused and nothing is saved', async () => {
  const s = setup();
  for (const b of [{ ...good, email: 'nope' }, { ...good, email: 5 }, { ...good, email: 'a'.repeat(200) + '@b.co' }, { ...good, want: '' }, { ...good, headphones: ' ' }, '{', '[]']) assert.equal((await s.post(b)).status, 400);
  assert.equal((await s.post(good, { headers: { origin: 'https://evil.test' } })).status, 403);
  assert.equal((await s.post(good, { headers: { 'content-type': 'text/plain' } })).status, 415);
  assert.equal(s.rows().length, 0);
});

test('the box only bots fill in saves nothing', async () => {
  const s = setup();
  assert.equal((await s.post({ ...good, web: 'spam' })).status, 200);
  assert.equal(s.rows().length, 0);
});

test('limits: one address, and the whole site in a day', async () => {
  const s = setup();
  for (let i = 0; i < RATE.waitlist.limit; i++) assert.equal((await s.post({ ...good, email: `u${i}@b.co` })).status, 200);
  assert.equal((await s.post(good)).status, 429);
  const ins = s.DB.raw.prepare("INSERT INTO waitlist VALUES (?, 'x', 'a', 'b', 'c', 'd', '', ?)");
  for (let i = 0; i < WAITLIST_DAY; i++) ins.run(`f${i}@b.co`, Date.UTC(2026, 11, 29) / 1000);
  assert.equal((await s.post(good, { ip: '198.51.100.9' })).status, 503);
});
