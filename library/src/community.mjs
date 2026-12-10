// The community side of the library: optional accounts (sign in with an emailed code), up and down votes by account, comments
// with votes and reports, and the owner's moderation of them. api.mjs hands requests here only when LIBRARY_COMMUNITY is "1",
// so with the switch off none of these tables is read or written and none of these routes exists.
//
//   POST /api/auth/start        {email}                      emails a code (always answers ok, so it never shows who has an account)
//   POST /api/auth/verify       {email, code}                {session, name|null}: the session is a secret the app keeps
//   POST /api/auth/signout      (Bearer)                     ends this session
//   GET  /api/me                (Bearer)                     {id, name, avatar, createdAt}
//   POST /api/me                (Bearer) {name?, avatar?}    pick a name (once settled, it can be changed) or an owl look
//   POST /api/me/delete         (Bearer)                     removes the account, its sessions, votes and comments
//   POST /api/account/vote      (Bearer) {id, value}         value 1, -1 or 0 (take it back); answers {votes, mine}
//   POST /api/comments/list     {profile, sort?, limit?, cursor?, session?}   the same as the GET below, for apps that cannot send a header
//   GET  /api/comments?profile=&sort=best|new&limit=&cursor=      comments on a profile (Bearer optional, to include my votes)
//   GET  /api/comments/counts?ids=                           how many visible comments each profile has
//   POST /api/comments          (Bearer) {profile, body, parent?}
//   POST /api/comments/delete   (Bearer) {id}                the author removes their own
//   POST /api/comments/vote     (Bearer) {id, value}
//   POST /api/comments/report   (Bearer) {id, reason: abuse | spam | off_topic}
//   GET  /api/admin/comments?status=hidden|removed|visible   owner only
//   POST /api/admin/comment     owner only {id, action: restore | remove}
//   POST /api/admin/account     owner only {id, banned: true|false}
//
// Every POST may carry the session as "session" in its body instead of the Bearer header.
//
// env: MAIL_PROVIDER ("brevo" or "resend"), MAIL_API_KEY, MAIL_FROM (a sender the provider has verified).

import { clean, hasProfanity, hasLink } from './text.mjs';
import { derive, hmacHex, safeEqual, randomId } from './crypto.mjs';

export const COMMENT_MAX = 600;
export const HIDE_COMMENT_AFTER = 3;            // distinct reports that hide a comment
export const CODE_MINUTES = 15;
export const CODE_TRIES = 5;
export const SESSION_DAYS = 90;
export const NEW_ACCOUNT_SECONDS = 86400;       // an account must be a day old to downvote, vote on comments or report
export const NAME_RE = /^[A-Za-z0-9][A-Za-z0-9_-]{2,19}$/;
export const RESERVED = ['ruru', 'admin', 'administrator', 'moderator', 'mod', 'langkurst', 'staff', 'support', 'system', 'bose', 'anonymous', 'deleted'];
const EMAIL_RE = /^[^\s@<>"',;:\\]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$/;
const CODE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const CODE_RE = /^[A-Z2-9]{8}$/;
const REASONS = ['abuse', 'spam', 'off_topic'];
const AVATAR_RE = /^[a-z0-9:_-]{0,80}$/;
const PAGE_DEFAULT = 20, PAGE_MAX = 50;

export const RATE = Object.freeze({
  authStart: { limit: 10, seconds: 86400 },        // per visitor's connection
  authStartEmail: { limit: 3, seconds: 3600 },     // per address
  authStartAll: { limit: 300, seconds: 86400 },    // all visitors together: keeps the mail provider's free allowance safe
  authTry: { limit: 20, seconds: 3600 },
  me: { limit: 60, seconds: 86400 },
  accountVote: { limit: 200, seconds: 86400 },
  comment: { limit: 20, seconds: 86400 },
  commentNew: { limit: 5, seconds: 86400 },        // an account under a day old
  commentVote: { limit: 200, seconds: 86400 },
  commentReport: { limit: 20, seconds: 86400 },
});

const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const iso = (s) => new Date(s * 1000).toISOString();

export const normaliseEmail = (v) => (typeof v === 'string' ? v.normalize('NFKC').trim().toLowerCase() : '');

function newCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  return [...bytes].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join('');
}
const prettyCode = (c) => `${c.slice(0, 4)}-${c.slice(4)}`;

/** Sends one email through the provider the owner set up. Throws a Refusal-shaped error if it is not set up or fails. */
export async function sendMail(env, deps, to, subject, text, H) {
  const { MAIL_PROVIDER: provider, MAIL_API_KEY: key, MAIL_FROM: from } = env;
  if (!provider || !key || !from) throw new H.Refusal(503, 'mail_not_set_up', 'Sign-in is not set up yet.');
  let res;
  try {
    if (provider === 'brevo') {
      res = await deps.fetch('https://api.brevo.com/v3/smtp/email', {
        method: 'POST', headers: { 'api-key': key, 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ sender: { name: 'Ruru', email: from }, to: [{ email: to }], subject, textContent: text }),
      });
    } else if (provider === 'resend') {
      res = await deps.fetch('https://api.resend.com/emails', {
        method: 'POST', headers: { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ from: `Ruru <${from}>`, to: [to], subject, text }),
      });
    } else throw new H.Refusal(503, 'mail_not_set_up', 'Sign-in is not set up yet.');
  } catch (e) {
    if (e instanceof H.Refusal) throw e;
    throw new H.Refusal(502, 'mail_unreachable', 'The email could not be sent. Please try again.');
  }
  if (!res || res.status < 200 || res.status > 299) throw new H.Refusal(502, 'mail_failed', 'The email could not be sent. Please try again.');
}

// ---------------------------------------------------------------- who is asking

// The apps' one network file can send a body but not a header, so the session may come in the body as "session" (a Bearer header works too).
async function sessionFrom(request, env, now, bodySession) {
  const h = request.headers.get('authorization') || '';
  const m = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(h) || (typeof bodySession === 'string' ? /^([A-Za-z0-9_-]{43})$/.exec(bodySession) : null);
  if (!m) return null;
  const tokenHash = await hmacHex(await derive(env.LIBRARY_SECRET, 'session'), m[1]);
  const row = await env.DB.prepare(
    'SELECT a.id, a.name, a.avatar, a.created_at, a.banned FROM sessions s JOIN accounts a ON a.id = s.account_id WHERE s.token_hash = ?1 AND s.expires_at > ?2',
  ).bind(tokenHash, now).first();
  if (!row || row.banned) return null;
  return { id: row.id, name: row.name, avatar: row.avatar, createdAt: row.created_at, tokenHash };
}

const accountJson = (a) => ({ id: a.id, name: a.name || null, avatar: a.avatar || '', createdAt: iso(a.createdAt) });

export async function communityRoute(path, m, request, env, deps, H) {
  const { json, Refusal } = H;
  const now = Math.floor(deps.now() / 1000);
  const day = Math.floor(now / 86400);
  let bodyMemo = null;
  const readBody = () => (bodyMemo ||= H.readJson(request));
  const needAccount = async () => {
    H.needSecret(env);
    const a = await sessionFrom(request, env, now, m === 'POST' ? (await readBody().catch(() => ({}))).session : undefined);
    if (!a) throw new Refusal(401, 'sign_in', 'Please sign in.');
    return a;
  };
  const needNamed = async () => {
    const a = await needAccount();
    if (!a.name) throw new Refusal(403, 'pick_a_name', 'Pick a name first.');
    return a;
  };
  const oldEnough = (a) => now - a.createdAt >= NEW_ACCOUNT_SECONDS;
  const limit = (bucket, who) => H.rateLimit(env, request, bucket, now, who);

  // ---- signing in
  if (path === '/api/auth/start' && m === 'POST') {
    H.sameOrigin(request); H.needSecret(env);
    const body = await readBody();
    const email = normaliseEmail(body.email);
    await limit('authStart');
    await limit('authStartAll', 'all');
    // A wrong-looking address answers the same as a right one, so the form never shows what exists.
    if (email.length > 254 || !EMAIL_RE.test(email)) return json({ ok: true });
    const eh = await hmacHex(await derive(env.LIBRARY_SECRET, 'email'), email);
    await limit('authStartEmail', eh);
    const code = newCode();
    const codeHash = await hmacHex(await derive(env.LIBRARY_SECRET, 'code'), `${eh}|${code}`);
    // Send first: a code the person never received must not replace one they still can use.
    await sendMail(env, deps, email, 'Your Ruru sign-in code',
      `Your Ruru sign-in code is ${prettyCode(code)}\n\nType it into Ruru within ${CODE_MINUTES} minutes. If you did not ask for it, ignore this email: nothing happens and no account is made.\n`, H);
    await env.DB.prepare('INSERT INTO login_codes (email_hash, code_hash, expires_at, tries) VALUES (?1, ?2, ?3, 0) ON CONFLICT (email_hash) DO UPDATE SET code_hash = ?2, expires_at = ?3, tries = 0')
      .bind(eh, codeHash, now + CODE_MINUTES * 60).run();
    return json({ ok: true });
  }

  if (path === '/api/auth/verify' && m === 'POST') {
    H.sameOrigin(request); H.needSecret(env);
    const body = await readBody();
    const email = normaliseEmail(body.email);
    const code = typeof body.code === 'string' ? body.code.toUpperCase().replace(/[\s-]/g, '') : '';
    await limit('authTry');
    const wrong = () => new Refusal(400, 'bad_code', 'That code is not right, or it has run out. Ask for a new one.');
    if (!EMAIL_RE.test(email) || !CODE_RE.test(code)) throw wrong();
    const eh = await hmacHex(await derive(env.LIBRARY_SECRET, 'email'), email);
    const row = await env.DB.prepare('SELECT code_hash, expires_at, tries FROM login_codes WHERE email_hash = ?1').bind(eh).first();
    if (!row || row.expires_at < now || row.tries >= CODE_TRIES) throw wrong();
    const given = await hmacHex(await derive(env.LIBRARY_SECRET, 'code'), `${eh}|${code}`);
    if (!(await safeEqual(given, row.code_hash))) {
      await env.DB.prepare('UPDATE login_codes SET tries = tries + 1 WHERE email_hash = ?1').bind(eh).run();
      throw wrong();
    }
    // The first read of the code uses it up: two requests at once cannot both sign in with it.
    const used = await env.DB.prepare('DELETE FROM login_codes WHERE email_hash = ?1 AND code_hash = ?2').bind(eh, row.code_hash).run();
    if (!(used.meta && used.meta.changes > 0)) throw wrong();
    let acc = await env.DB.prepare('SELECT id, name, banned FROM accounts WHERE email_hash = ?1').bind(eh).first();
    if (!acc) {
      const id = randomId();
      await env.DB.prepare('INSERT OR IGNORE INTO accounts (id, email_hash, created_at) VALUES (?1, ?2, ?3)').bind(id, eh, now).run();
      acc = await env.DB.prepare('SELECT id, name, banned FROM accounts WHERE email_hash = ?1').bind(eh).first();
    }
    if (acc.banned) throw new Refusal(403, 'banned', 'This account cannot sign in.');
    const token = b64url(crypto.getRandomValues(new Uint8Array(32)));
    const tokenHash = await hmacHex(await derive(env.LIBRARY_SECRET, 'session'), token);
    await env.DB.batch([
      env.DB.prepare('DELETE FROM sessions WHERE expires_at < ?1').bind(now),
      env.DB.prepare('INSERT INTO sessions (token_hash, account_id, created_at, expires_at) VALUES (?1, ?2, ?3, ?4)').bind(tokenHash, acc.id, now, now + SESSION_DAYS * 86400),
    ]);
    return json({ session: token, name: acc.name || null });
  }

  if (path === '/api/auth/signout' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needAccount();
    await env.DB.prepare('DELETE FROM sessions WHERE token_hash = ?1').bind(a.tokenHash).run();
    return json({ ok: true });
  }

  // ---- my account
  if (path === '/api/me' && m === 'GET') {
    const a = await needAccount();
    return json(accountJson(a));
  }
  if (path === '/api/me' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needAccount();
    await limit('me', a.id);
    const body = await readBody();
    const sets = [], args = [];
    if (body.name !== undefined) {
      const name = typeof body.name === 'string' ? body.name.trim() : '';
      if (!NAME_RE.test(name) || RESERVED.includes(name.toLowerCase())) throw new Refusal(400, 'bad_name', 'Use 3 to 20 letters, digits, - or _, starting with a letter or digit.');
      if (hasProfanity(name)) throw new Refusal(400, 'not_allowed', 'Please choose another name.');
      const taken = await env.DB.prepare('SELECT 1 AS ok FROM accounts WHERE name = ?1 COLLATE NOCASE AND id <> ?2').bind(name, a.id).first();
      if (taken) throw new Refusal(409, 'name_taken', 'Someone already has that name.');
      sets.push('name = ?'); args.push(name);
    }
    if (body.avatar !== undefined) {
      if (typeof body.avatar !== 'string' || !AVATAR_RE.test(body.avatar)) throw new Refusal(400, 'bad_avatar', 'That owl look is not valid.');
      sets.push('avatar = ?'); args.push(body.avatar);
    }
    if (!sets.length) throw new Refusal(400, 'nothing', 'Nothing to change.');
    try {
      await env.DB.prepare(`UPDATE accounts SET ${sets.join(', ')} WHERE id = ?`).bind(...args, a.id).run();
    } catch (e) {
      if (/unique/i.test(String(e && e.message))) throw new Refusal(409, 'name_taken', 'Someone already has that name.');
      throw e;
    }
    const fresh = await env.DB.prepare('SELECT id, name, avatar, created_at FROM accounts WHERE id = ?1').bind(a.id).first();
    return json(accountJson({ id: fresh.id, name: fresh.name, avatar: fresh.avatar, createdAt: fresh.created_at }));
  }
  if (path === '/api/me/delete' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needAccount();
    await limit('me', a.id);
    // Votes on profiles and comments go with the account, so their counts are put right first.
    const pv = (await env.DB.prepare('SELECT profile_id, value FROM account_votes WHERE account_id = ?1').bind(a.id).all()).results;
    const cv = (await env.DB.prepare('SELECT comment_id, value FROM comment_votes WHERE account_id = ?1').bind(a.id).all()).results;
    await env.DB.batch([
      ...pv.map((v) => env.DB.prepare('UPDATE profiles SET votes = votes - ?2 WHERE id = ?1').bind(v.profile_id, v.value)),
      ...cv.map((v) => env.DB.prepare('UPDATE comments SET score = score - ?2 WHERE id = ?1').bind(v.comment_id, v.value)),
      env.DB.prepare('DELETE FROM comments WHERE parent_id IN (SELECT id FROM comments WHERE account_id = ?1)').bind(a.id),
      env.DB.prepare('DELETE FROM accounts WHERE id = ?1').bind(a.id), // sessions, votes, comments and reports cascade
    ]);
    return json({ ok: true });
  }

  // ---- voting on profiles, up or down
  if (path === '/api/account/vote' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needNamed();
    const body = await readBody();
    const id = typeof body.id === 'string' ? body.id : '';
    if (!H.ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
    if (![1, -1, 0].includes(body.value)) throw new Refusal(400, 'bad_value', 'Vote 1, -1 or 0.');
    if (body.value === -1 && !oldEnough(a)) throw new Refusal(403, 'too_new', 'New accounts can upvote now and downvote after a day.');
    await limit('accountVote', a.id);
    const p = await env.DB.prepare("SELECT votes FROM profiles WHERE id = ?1 AND status = 'approved'").bind(id).first();
    if (!p) throw new Refusal(404, 'not_found', 'There is no such profile.');
    const before = await env.DB.prepare('SELECT value FROM account_votes WHERE profile_id = ?1 AND account_id = ?2').bind(id, a.id).first();
    const old = before ? before.value : 0;
    if (old !== body.value) {
      const delta = body.value - old;
      const write = !before
        ? env.DB.prepare('INSERT OR IGNORE INTO account_votes (profile_id, account_id, value, created_at) VALUES (?1, ?2, ?3, ?4)').bind(id, a.id, body.value, now)
        : body.value === 0
          ? env.DB.prepare('DELETE FROM account_votes WHERE profile_id = ?1 AND account_id = ?2 AND value = ?3').bind(id, a.id, old)
          : env.DB.prepare('UPDATE account_votes SET value = ?3 WHERE profile_id = ?1 AND account_id = ?2 AND value = ?4').bind(id, a.id, body.value, old);
      // The score moves only if the write above really changed a row, so two requests at once count once.
      await env.DB.batch([
        write,
        env.DB.prepare('UPDATE profiles SET votes = votes + ?2 WHERE id = ?1 AND changes() > 0').bind(id, delta),
        H.syncTags(env.DB, id),
      ]);
    }
    const out = await env.DB.prepare('SELECT p.votes, (SELECT value FROM account_votes WHERE profile_id = ?1 AND account_id = ?2) AS mine FROM profiles p WHERE p.id = ?1').bind(id, a.id).first();
    return json({ votes: out.votes, mine: out.mine || 0 });
  }

  // ---- comments
  if (path === '/api/comments/counts' && m === 'GET') {
    H.needSecret(env);
    const ids = [...new Set((new URL(request.url).searchParams.get('ids') || '').split(',').map((s) => s.trim()).filter((s) => H.ID_RE.test(s)))].slice(0, 50);
    if (!ids.length) return json({ counts: {} });
    const { results } = await env.DB.prepare(
      `SELECT profile_id, COUNT(*) AS n FROM comments WHERE status = 'visible' AND profile_id IN (${ids.map((_, i) => `?${i + 1}`).join(',')}) GROUP BY profile_id`,
    ).bind(...ids).all();
    const counts = Object.fromEntries(ids.map((i) => [i, 0]));
    for (const r of results) counts[r.profile_id] = r.n;
    return json({ counts }, 200, { 'Cache-Control': 'public, max-age=60' });
  }

  if ((path === '/api/comments' && m === 'GET') || (path === '/api/comments/list' && m === 'POST')) {
    H.needSecret(env);
    const asBody = m === 'POST' ? await readBody() : null;
    const u = { get: (k) => (asBody ? (typeof asBody[k] === 'string' || typeof asBody[k] === 'number' ? String(asBody[k]) : null) : new URL(request.url).searchParams.get(k)) };
    const profile = u.get('profile') || '';
    if (!H.ID_RE.test(profile)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
    const sort = u.get('sort') === 'new' ? 'new' : 'best';
    const lim = Math.min(PAGE_MAX, Math.max(1, parseInt(u.get('limit') || '', 10) || PAGE_DEFAULT));
    const me = await sessionFrom(request, env, now, asBody ? asBody.session : undefined);
    let cur = null;
    if (u.get('cursor')) {
      try { cur = JSON.parse(atob(u.get('cursor').replace(/-/g, '+').replace(/_/g, '/'))); } catch { cur = null; }
      const okLen = sort === 'best' ? 3 : 2;
      if (!Array.isArray(cur) || cur.length !== okLen || !cur.slice(0, okLen - 1).every(Number.isInteger) || typeof cur[okLen - 1] !== 'string') throw new Refusal(400, 'bad_cursor', 'That page marker is not valid.');
    }
    const order = sort === 'best' ? 'c.score DESC, c.created_at DESC, c.id DESC' : 'c.created_at DESC, c.id DESC';
    const after = cur ? (sort === 'best' ? 'AND (c.score, c.created_at, c.id) < (?2, ?3, ?4)' : 'AND (c.created_at, c.id) < (?2, ?3)') : '';
    const args = [profile, ...(cur || [])];
    const top = (await env.DB.prepare(
      `SELECT c.id, c.parent_id, c.body, c.created_at, c.score, c.status, c.account_id, a.name, a.avatar FROM comments c JOIN accounts a ON a.id = c.account_id
       WHERE c.profile_id = ?1 AND c.parent_id IS NULL ${after} ORDER BY ${order} LIMIT ${lim + 1}`,
    ).bind(...args).all()).results;
    const page = top.slice(0, lim);
    let replies = [];
    if (page.length) {
      replies = (await env.DB.prepare(
        `SELECT c.id, c.parent_id, c.body, c.created_at, c.score, c.status, c.account_id, a.name, a.avatar FROM comments c JOIN accounts a ON a.id = c.account_id
         WHERE c.parent_id IN (${page.map((_, i) => `?${i + 1}`).join(',')}) ORDER BY c.created_at, c.id LIMIT 500`,
      ).bind(...page.map((r) => r.id)).all()).results;
    }
    const all = [...page, ...replies];
    const mine = new Map();
    if (me && all.length) {
      const vs = (await env.DB.prepare(
        `SELECT comment_id, value FROM comment_votes WHERE account_id = ?1 AND comment_id IN (${all.map((_, i) => `?${i + 2}`).join(',')})`,
      ).bind(me.id, ...all.map((r) => r.id)).all()).results;
      for (const v of vs) mine.set(v.comment_id, v.value);
    }
    const shape = (r) => ({
      id: r.id, parent: r.parent_id || null, profile,
      author: { name: r.name || 'deleted', avatar: r.avatar || '' },
      body: r.status === 'visible' ? r.body : '', removed: r.status !== 'visible',
      score: r.score, createdAt: iso(r.created_at), mine: mine.get(r.id) || 0, own: Boolean(me && me.id === r.account_id),
    });
    const last = page[page.length - 1];
    const next = top.length > lim && last
      ? btoa(JSON.stringify(sort === 'best' ? [last.score, last.created_at, last.id] : [last.created_at, last.id])).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
      : null;
    return json({ comments: all.map(shape), next });
  }

  if (path === '/api/comments' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needNamed();
    const body = await readBody();
    const profile = typeof body.profile === 'string' ? body.profile : '';
    if (!H.ID_RE.test(profile)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
    if (typeof body.body !== 'string') throw new Refusal(400, 'missing_body', 'Write something first.');
    const text = clean(body.body);
    if (!text) throw new Refusal(400, 'missing_body', 'Write something first.');
    if (text.length > COMMENT_MAX) throw new Refusal(400, 'body_too_long', `Keep it under ${COMMENT_MAX} characters.`);
    if (hasProfanity(text)) throw new Refusal(400, 'not_allowed', 'Please reword that.');
    if (hasLink(text)) throw new Refusal(400, 'no_links', 'Please leave out links and addresses.');
    await limit(oldEnough(a) ? 'comment' : 'commentNew', a.id);
    const p = await env.DB.prepare("SELECT 1 AS ok FROM profiles WHERE id = ?1 AND status = 'approved'").bind(profile).first();
    if (!p) throw new Refusal(404, 'not_found', 'There is no such profile.');
    let parent = null;
    if (body.parent !== undefined && body.parent !== null) {
      if (typeof body.parent !== 'string' || !H.ID_RE.test(body.parent)) throw new Refusal(400, 'bad_parent', 'That comment id is not valid.');
      const pr = await env.DB.prepare("SELECT id, parent_id FROM comments WHERE id = ?1 AND profile_id = ?2 AND status = 'visible'").bind(body.parent, profile).first();
      if (!pr) throw new Refusal(404, 'not_found', 'There is no such comment.');
      parent = pr.parent_id || pr.id; // a reply to a reply sits under the top-level comment
    }
    // The same words twice in a row from one account are one comment.
    const dup = await env.DB.prepare('SELECT 1 AS ok FROM comments WHERE account_id = ?1 AND profile_id = ?2 AND body = ?3').bind(a.id, profile, text).first();
    if (dup) throw new Refusal(409, 'duplicate', 'You already said that here.');
    const id = randomId();
    await env.DB.prepare('INSERT INTO comments (id, profile_id, account_id, parent_id, body, created_at, score, status) VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, \'visible\')').bind(id, profile, a.id, parent, text, now).run();
    return json({ id }, 201);
  }

  if (path === '/api/comments/delete' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needAccount();
    const body = await readBody();
    if (typeof body.id !== 'string' || !H.ID_RE.test(body.id)) throw new Refusal(400, 'bad_id', 'That comment id is not valid.');
    await env.DB.prepare("UPDATE comments SET status = 'removed' WHERE id = ?1 AND account_id = ?2 AND status <> 'removed'").bind(body.id, a.id).run();
    return json({ ok: true });
  }

  if (path === '/api/comments/vote' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needNamed();
    const body = await readBody();
    if (typeof body.id !== 'string' || !H.ID_RE.test(body.id)) throw new Refusal(400, 'bad_id', 'That comment id is not valid.');
    if (![1, -1, 0].includes(body.value)) throw new Refusal(400, 'bad_value', 'Vote 1, -1 or 0.');
    if (!oldEnough(a)) throw new Refusal(403, 'too_new', 'Accounts can vote on comments after a day.');
    await limit('commentVote', a.id);
    const c = await env.DB.prepare("SELECT account_id FROM comments WHERE id = ?1 AND status = 'visible'").bind(body.id).first();
    if (!c) throw new Refusal(404, 'not_found', 'There is no such comment.');
    if (c.account_id === a.id) throw new Refusal(403, 'own_comment', 'You cannot vote on your own comment.');
    const before = await env.DB.prepare('SELECT value FROM comment_votes WHERE comment_id = ?1 AND account_id = ?2').bind(body.id, a.id).first();
    const old = before ? before.value : 0;
    if (old !== body.value) {
      const write = !before
        ? env.DB.prepare('INSERT OR IGNORE INTO comment_votes (comment_id, account_id, value) VALUES (?1, ?2, ?3)').bind(body.id, a.id, body.value)
        : body.value === 0
          ? env.DB.prepare('DELETE FROM comment_votes WHERE comment_id = ?1 AND account_id = ?2 AND value = ?3').bind(body.id, a.id, old)
          : env.DB.prepare('UPDATE comment_votes SET value = ?3 WHERE comment_id = ?1 AND account_id = ?2 AND value = ?4').bind(body.id, a.id, body.value, old);
      await env.DB.batch([write, env.DB.prepare('UPDATE comments SET score = score + ?2 WHERE id = ?1 AND changes() > 0').bind(body.id, body.value - old)]);
    }
    const out = await env.DB.prepare('SELECT score, (SELECT value FROM comment_votes WHERE comment_id = ?1 AND account_id = ?2) AS mine FROM comments WHERE id = ?1').bind(body.id, a.id).first();
    return json({ score: out.score, mine: out.mine || 0 });
  }

  if (path === '/api/comments/report' && m === 'POST') {
    H.sameOrigin(request);
    const a = await needNamed();
    const body = await readBody();
    if (typeof body.id !== 'string' || !H.ID_RE.test(body.id)) throw new Refusal(400, 'bad_id', 'That comment id is not valid.');
    if (!REASONS.includes(body.reason)) throw new Refusal(400, 'bad_reason', 'Choose a reason.');
    await limit('commentReport', a.id);
    const ok = () => json({ ok: true }); // always the same answer, so a report never shows what it did
    if (!oldEnough(a)) return ok();
    const c = await env.DB.prepare("SELECT account_id FROM comments WHERE id = ?1 AND status = 'visible'").bind(body.id).first();
    if (!c || c.account_id === a.id) return ok();
    await env.DB.batch([
      env.DB.prepare('INSERT OR IGNORE INTO comment_reports (comment_id, account_id, reason, created_at, reviewed) VALUES (?1, ?2, ?3, ?4, 0)').bind(body.id, a.id, body.reason, now),
      env.DB.prepare(
        "UPDATE comments SET status = 'hidden' WHERE id = ?1 AND status = 'visible' AND (SELECT COUNT(*) FROM comment_reports WHERE comment_id = ?1 AND reviewed = 0) >= ?2",
      ).bind(body.id, HIDE_COMMENT_AFTER),
    ]);
    return ok();
  }

  // ---- the owner's side
  if (path === '/api/admin/comments' && m === 'GET') {
    await H.adminAuth(request, env, deps);
    const status = new URL(request.url).searchParams.get('status');
    const st = ['visible', 'hidden', 'removed'].includes(status) ? status : 'hidden';
    const { results } = await env.DB.prepare(
      `SELECT c.id, c.profile_id, c.body, c.status, c.created_at, c.score, a.id AS account, a.name, a.banned,
         (SELECT COUNT(*) FROM comment_reports r WHERE r.comment_id = c.id AND r.reviewed = 0) AS open_reports
       FROM comments c JOIN accounts a ON a.id = c.account_id WHERE c.status = ?1 ORDER BY c.created_at DESC LIMIT 100`,
    ).bind(st).all();
    return json({ status: st, comments: results.map((r) => ({ id: r.id, profile: r.profile_id, body: r.body, status: r.status, createdAt: iso(r.created_at), score: r.score, account: r.account, name: r.name, banned: Boolean(r.banned), reports: r.open_reports })) });
  }
  if (path === '/api/admin/comment' && m === 'POST') {
    H.sameOrigin(request);
    await H.adminAuth(request, env, deps);
    const body = await readBody();
    if (typeof body.id !== 'string' || !H.ID_RE.test(body.id)) throw new Refusal(400, 'bad_id', 'That comment id is not valid.');
    if (!['restore', 'remove'].includes(body.action)) throw new Refusal(400, 'bad_action', 'Choose restore or remove.');
    const found = await env.DB.prepare('SELECT 1 AS ok FROM comments WHERE id = ?1').bind(body.id).first();
    if (!found) throw new Refusal(404, 'not_found', 'There is no such comment.');
    await env.DB.batch(body.action === 'restore'
      ? [env.DB.prepare("UPDATE comments SET status = 'visible' WHERE id = ?1").bind(body.id), env.DB.prepare('UPDATE comment_reports SET reviewed = 1 WHERE comment_id = ?1').bind(body.id)]
      : [env.DB.prepare("UPDATE comments SET status = 'removed' WHERE id = ?1").bind(body.id)]);
    return json({ id: body.id, status: body.action === 'restore' ? 'visible' : 'removed' });
  }
  if (path === '/api/admin/account' && m === 'POST') {
    H.sameOrigin(request);
    await H.adminAuth(request, env, deps);
    const body = await readBody();
    if (typeof body.id !== 'string' || !H.ID_RE.test(body.id) || typeof body.banned !== 'boolean') throw new Refusal(400, 'bad_request', 'Send an account id and banned true or false.');
    const r = await env.DB.prepare('UPDATE accounts SET banned = ?2 WHERE id = ?1').bind(body.id, body.banned ? 1 : 0).run();
    if (!(r.meta && r.meta.changes > 0)) throw new Refusal(404, 'not_found', 'There is no such account.');
    if (body.banned) await env.DB.prepare('DELETE FROM sessions WHERE account_id = ?1').bind(body.id).run();
    return json({ id: body.id, banned: body.banned });
  }
  return null;
}
