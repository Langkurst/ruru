// Accounts, account votes, comments and moderation (library/src/community.mjs) on the fake D1, with a fake mail provider.
import test from 'node:test';
import assert from 'node:assert/strict';
import { route } from '../src/api.mjs';
import { fakeD1 } from './fakeD1.mjs';
import { buildStarterSql } from '../seed/build-starter.mjs';

const ORIGIN = 'https://ruru.test';
const ADMIN = 'a'.repeat(40);
const T0 = Date.UTC(2026, 11, 10, 1, 0, 0);
const DAY = 86400000;

async function setup({ community = '1', mail = true } = {}) {
  const DB = fakeD1();
  DB.raw.exec((await buildStarterSql()).sql);
  const env = { DB, LIBRARY_SECRET: 'test-library-secret-0123456789', ADMIN_TOKEN: ADMIN, TURNSTILE_SECRET: 'x', LIBRARY_COMMUNITY: community };
  if (mail) Object.assign(env, { MAIL_PROVIDER: 'brevo', MAIL_API_KEY: 'k', MAIL_FROM: 'ruru@example.org' });
  let clock = T0;
  const sent = [];
  const deps = { now: () => clock, cache: null, fetch: async (url, init) => { const b = JSON.parse(init.body); sent.push({ url, to: b.to[0].email, text: b.textContent }); return { status: 201 }; } };
  let n = 0;
  const call = (method, path, { body, token, ip } = {}) => route(new Request(ORIGIN + path, {
    method,
    headers: { ...(body ? { 'content-type': 'application/json' } : {}), ...(token ? { authorization: `Bearer ${token}` } : {}), 'cf-connecting-ip': ip || `198.51.100.${(n++ % 200) + 1}` },
    body: body ? JSON.stringify(body) : undefined,
  }), env, deps);
  const j = async (res) => JSON.parse(await res.text());
  const admin = (method, path, body) => call(method, path, { body }).then(() => null);
  const adminCall = (method, path, body) => route(new Request(ORIGIN + path, { method, headers: { 'x-admin-token': ADMIN, 'cf-connecting-ip': '203.0.113.50', ...(body ? { 'content-type': 'application/json' } : {}) }, body: body ? JSON.stringify(body) : undefined }), env, deps);
  const signIn = async (email, name) => {
    assert.equal((await call('POST', '/api/auth/start', { body: { email } })).status, 200);
    const mailed = sent.filter((s) => s.to === email.toLowerCase()).pop();
    const code = /([A-Z2-9]{4}-[A-Z2-9]{4})/.exec(mailed.text)[1];
    const v = await call('POST', '/api/auth/verify', { body: { email, code } });
    assert.equal(v.status, 200);
    const { session } = await j(v);
    if (name) assert.equal((await call('POST', '/api/me', { body: { name }, token: session })).status, 200);
    return session;
  };
  const profile = () => DB.raw.prepare("SELECT id FROM profiles WHERE title = 'Gentle bass boost'").get().id;
  return { DB, env, call, j, sent, signIn, profile, adminCall, admin, advance: (ms) => { clock += ms; } };
}

test('with the switch off none of the community routes exist', async () => {
  const s = await setup({ community: '' });
  assert.equal((await s.call('POST', '/api/auth/start', { body: { email: 'a@b.co' } })).status, 404);
  assert.equal((await s.call('GET', '/api/comments?profile=' + s.profile())).status, 404);
});

test('signing in: a code by email, a session, a name, and the email address is never stored', async () => {
  const s = await setup();
  const token = await s.signIn('Kiwi@Example.com', 'kiwi_tui');
  const me = await s.j(await s.call('GET', '/api/me', { token }));
  assert.equal(me.name, 'kiwi_tui');
  const rows = JSON.stringify(s.DB.raw.prepare('SELECT * FROM accounts').all()) + JSON.stringify(s.DB.raw.prepare('SELECT * FROM login_codes').all()) + JSON.stringify(s.DB.raw.prepare('SELECT * FROM sessions').all());
  assert.ok(!/kiwi@example/i.test(rows), 'no address in the database');
  assert.ok(!rows.includes(token), 'no session token in the database');
  // the same address signs in to the same account
  const again = await s.signIn('kiwi@example.com');
  assert.equal((await s.j(await s.call('GET', '/api/me', { token: again }))).id, me.id);
  assert.equal((await s.call('GET', '/api/me')).status, 401);
});

test('a wrong code is refused, five wrong tries use the code up, and a code works once', async () => {
  const s = await setup();
  await s.call('POST', '/api/auth/start', { body: { email: 'a@example.com' } });
  const code = /([A-Z2-9]{4}-[A-Z2-9]{4})/.exec(s.sent[0].text)[1];
  for (let i = 0; i < 5; i++) assert.equal((await s.call('POST', '/api/auth/verify', { body: { email: 'a@example.com', code: 'AAAA-AAAA' } })).status, 400);
  assert.equal((await s.call('POST', '/api/auth/verify', { body: { email: 'a@example.com', code } })).status, 400, 'locked after five tries');
  await s.call('POST', '/api/auth/start', { body: { email: 'b@example.com' } });
  const c2 = /([A-Z2-9]{4}-[A-Z2-9]{4})/.exec(s.sent[1].text)[1];
  assert.equal((await s.call('POST', '/api/auth/verify', { body: { email: 'b@example.com', code: c2.toLowerCase() } })).status, 200);
  assert.equal((await s.call('POST', '/api/auth/verify', { body: { email: 'b@example.com', code: c2 } })).status, 400, 'used up');
});

test('a code runs out after 15 minutes; a bad address sends nothing but looks the same', async () => {
  const s = await setup();
  await s.call('POST', '/api/auth/start', { body: { email: 'a@example.com' } });
  const code = /([A-Z2-9]{4}-[A-Z2-9]{4})/.exec(s.sent[0].text)[1];
  s.advance(16 * 60000);
  assert.equal((await s.call('POST', '/api/auth/verify', { body: { email: 'a@example.com', code } })).status, 400);
  const r = await s.call('POST', '/api/auth/start', { body: { email: 'not an address' } });
  assert.equal(r.status, 200);
  assert.equal(s.sent.length, 1);
});

test('sign-in says "not set up" with no mail provider, and limits how often one address can ask', async () => {
  const off = await setup({ mail: false });
  assert.equal((await off.call('POST', '/api/auth/start', { body: { email: 'a@example.com' } })).status, 503);
  const s = await setup();
  for (let i = 0; i < 3; i++) assert.equal((await s.call('POST', '/api/auth/start', { body: { email: 'a@example.com' } })).status, 200);
  assert.equal((await s.call('POST', '/api/auth/start', { body: { email: 'a@example.com' } })).status, 429);
});

test('names: rules, reserved words, the word filter and no two the same', async () => {
  const s = await setup();
  const a = await s.signIn('a@example.com');
  for (const bad of ['ab', 'has space', 'Ruru', 'admin', '-dash', 'x'.repeat(21)]) assert.equal((await s.call('POST', '/api/me', { body: { name: bad }, token: a })).status, 400, bad);
  assert.equal((await s.call('POST', '/api/me', { body: { name: 'Morepork' }, token: a })).status, 200);
  const b = await s.signIn('b@example.com');
  assert.equal((await s.call('POST', '/api/me', { body: { name: 'morepork' }, token: b })).status, 409);
  assert.equal((await s.call('POST', '/api/me', { body: { avatar: 'owl:fur-brown' }, token: a })).status, 200);
  assert.equal((await s.call('POST', '/api/me', { body: { avatar: '<script>' }, token: a })).status, 400);
});

test('votes: up at once, down after a day, change, take back, and the score is the net', async () => {
  const s = await setup();
  const id = s.profile();
  const a = await s.signIn('a@example.com', 'aroha');
  const b = await s.signIn('b@example.com', 'sam');
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: 1 }, token: a })), { votes: 1, mine: 1 });
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: 1 }, token: a })), { votes: 1, mine: 1 }, 'twice counts once');
  assert.equal((await s.call('POST', '/api/account/vote', { body: { id, value: -1 }, token: b })).status, 403, 'a new account cannot downvote');
  s.advance(DAY + 1000);
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: -1 }, token: b })), { votes: 0, mine: -1 });
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: -1 }, token: a })), { votes: -2, mine: -1 }, 'a change swings by two');
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: 0 }, token: a })), { votes: -1, mine: 0 });
  const nameless = await s.signIn('c@example.com');
  assert.equal((await s.call('POST', '/api/account/vote', { body: { id, value: 1 }, token: nameless })).status, 403);
  assert.equal((await s.call('POST', '/api/account/vote', { body: { id, value: 1 } })).status, 401);
});

test('comments: write, reply, list best and new, the word filter, links, duplicates and your own delete', async () => {
  const s = await setup();
  const id = s.profile();
  const a = await s.signIn('a@example.com', 'aroha');
  const post = (body, token = a) => s.call('POST', '/api/comments', { body: { profile: id, ...body }, token });
  const c1 = (await s.j(await post({ body: 'Lovely on my QC Ultra, a bit much on rock.' }))).id;
  assert.equal((await post({ body: 'Lovely on my QC Ultra, a bit much on rock.' })).status, 409);
  assert.equal((await post({ body: 'see www.spam.com' })).status, 400);
  assert.equal((await post({ body: '' })).status, 400);
  assert.equal((await post({ body: 'x'.repeat(601) })).status, 400);
  const b = await s.signIn('b@example.com', 'sam');
  const r1 = (await s.j(await post({ body: 'Same here, I lowered the bass.', parent: c1 }, b))).id;
  await post({ body: 'Thanks!', parent: r1 }); // a reply to a reply lands under the top comment
  const list = await s.j(await s.call('GET', `/api/comments?profile=${id}`, { token: b }));
  assert.equal(list.comments.length, 3);
  assert.equal(list.comments[0].author.name, 'aroha');
  assert.ok(list.comments.filter((c) => c.parent === c1).length === 2);
  assert.equal(list.comments.find((c) => c.id === r1).own, true);
  assert.deepEqual((await s.j(await s.call('GET', `/api/comments/counts?ids=${id}`))).counts, { [id]: 3 });
  assert.equal((await s.call('POST', '/api/comments/delete', { body: { id: c1 }, token: b })).status, 200);
  assert.equal((await s.j(await s.call('GET', `/api/comments?profile=${id}`))).comments.find((c) => c.id === c1).body, 'Lovely on my QC Ultra, a bit much on rock.', 'someone else cannot delete it');
  await s.call('POST', '/api/comments/delete', { body: { id: c1 }, token: a });
  const after = (await s.j(await s.call('GET', `/api/comments?profile=${id}`))).comments.find((c) => c.id === c1);
  assert.equal(after.removed, true);
  assert.equal(after.body, '');
});

test('comment votes and reports: a day-old account, not your own, three reports hide it, the owner restores or removes', async () => {
  const s = await setup();
  const id = s.profile();
  const author = await s.signIn('a@example.com', 'aroha');
  const cid = (await s.j(await s.call('POST', '/api/comments', { body: { profile: id, body: 'A fair point about the bass.' }, token: author }))).id;
  const voters = [];
  for (const [i, n] of ['sam', 'kiri', 'tane'].entries()) voters.push(await s.signIn(`v${i}@example.com`, n));
  const vote = (t, value) => s.call('POST', '/api/comments/vote', { body: { id: cid, value }, token: t });
  assert.equal((await vote(voters[0], 1)).status, 403, 'new account');
  s.advance(DAY + 1000);
  assert.deepEqual(await s.j(await vote(voters[0], 1)), { score: 1, mine: 1 });
  assert.deepEqual(await s.j(await vote(voters[1], -1)), { score: 0, mine: -1 });
  assert.equal((await vote(author, 1)).status, 403, 'not your own');
  const report = (t) => s.call('POST', '/api/comments/report', { body: { id: cid, reason: 'abuse' }, token: t });
  await report(voters[0]); await report(voters[0]); await report(voters[1]);
  assert.equal(s.DB.raw.prepare('SELECT status FROM comments WHERE id = ?').get(cid).status, 'visible', 'two reports are not enough');
  await report(voters[2]);
  assert.equal(s.DB.raw.prepare('SELECT status FROM comments WHERE id = ?').get(cid).status, 'hidden');
  const hidden = await s.j(await s.adminCall('GET', '/api/admin/comments?status=hidden'));
  assert.equal(hidden.comments.length, 1);
  assert.equal(hidden.comments[0].reports, 3);
  assert.equal((await s.call('GET', '/api/admin/comments')).status, 401);
  await s.adminCall('POST', '/api/admin/comment', { id: cid, action: 'restore' });
  assert.equal(s.DB.raw.prepare('SELECT status FROM comments WHERE id = ?').get(cid).status, 'visible');
  await s.adminCall('POST', '/api/admin/comment', { id: cid, action: 'remove' });
  assert.equal(s.DB.raw.prepare('SELECT status FROM comments WHERE id = ?').get(cid).status, 'removed');
});

test('a banned account loses its sessions; deleting an account takes its votes and comments away', async () => {
  const s = await setup();
  const id = s.profile();
  const a = await s.signIn('a@example.com', 'aroha');
  const b = await s.signIn('b@example.com', 'sam');
  await s.call('POST', '/api/account/vote', { body: { id, value: 1 }, token: a });
  await s.call('POST', '/api/account/vote', { body: { id, value: 1 }, token: b });
  await s.call('POST', '/api/comments', { body: { profile: id, body: 'Hello there.' }, token: a });
  assert.equal(s.DB.raw.prepare('SELECT votes FROM profiles WHERE id = ?').get(id).votes, 2);
  assert.equal((await s.call('POST', '/api/me/delete', { token: a })).status, 200);
  assert.equal(s.DB.raw.prepare('SELECT votes FROM profiles WHERE id = ?').get(id).votes, 1);
  assert.equal(s.DB.raw.prepare('SELECT COUNT(*) AS n FROM comments').get().n, 0);
  assert.equal((await s.call('GET', '/api/me', { token: a })).status, 401);
  const accountB = (await s.j(await s.call('GET', '/api/me', { token: b }))).id;
  assert.equal((await s.adminCall('POST', '/api/admin/account', { id: accountB, banned: true })).status, 200);
  assert.equal((await s.call('GET', '/api/me', { token: b })).status, 401);
});

test('the session can travel in the body (the apps cannot send a header), and comments can be listed with a POST', async () => {
  const s = await setup();
  const id = s.profile();
  const a = await s.signIn('a@example.com', 'aroha');
  assert.equal((await s.call('POST', '/api/comments', { body: { profile: id, body: 'Nice and warm.', session: a } })).status, 200);
  const list = await s.j(await s.call('POST', '/api/comments/list', { body: { profile: id, sort: 'new', limit: 10, session: a } }));
  assert.equal(list.comments.length, 1);
  assert.equal(list.comments[0].own, true);
  assert.equal((await s.j(await s.call('POST', '/api/comments/list', { body: { profile: id } }))).comments[0].own, false);
  assert.deepEqual(await s.j(await s.call('POST', '/api/account/vote', { body: { id, value: 1, session: a } })), { votes: 1, mine: 1 });
});
