// The library's whole API in one function: route(request, env, deps) -> Response.
// functions/api/[[path]].js calls it; the tests call it with a fake D1 and a fake fetch.
//
//   GET  /api/config                     public settings the pages need (the Turnstile site key)
//   GET  /api/library                    approved profiles, filters and keyset paging
//   GET  /api/library/makers             maker > model > generation tree for the filters
//   POST /api/vote                       {id, install}
//   POST /api/submit                     {title, maker, model, generation, note, code, turnstile}
//   GET  /api/admin/list?status=         owner only (X-Admin-Token)
//   POST /api/admin/decide               owner only: {id, action: approve | reject}
//
// env: DB (D1), LIBRARY_SECRET (16+ characters), TURNSTILE_SECRET, TURNSTILE_SITEKEY, ADMIN_TOKEN (32+ characters).

import { validateForLibrary, toCode, curveJson } from './eqcore.mjs';
import { clean, hasProfanity, hasLink, LIMITS } from './text.mjs';
import { derive, hmacHex, sha256Hex, safeEqual, randomId } from './crypto.mjs';

export const RATE = Object.freeze({
  vote: { limit: 60, seconds: 86400 },
  submit: { limit: 5, seconds: 86400 },
  adminFail: { limit: 10, seconds: 3600 },
});
export const MAX_PENDING = 200;
export const MAX_BODY = 24 * 1024;
const PAGE_DEFAULT = 24, PAGE_MAX = 50;
const ID_RE = /^[0-9a-f]{12}$/;
const INSTALL_RE = /^[A-Za-z0-9_-]{16,64}$/;

const BASE_HEADERS = { 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer' };
const json = (data, status = 200, extra = {}) =>
  new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...BASE_HEADERS, ...extra } });
const fail = (status, error, message) => json({ error, message }, status);

class Refusal extends Error { constructor(status, error, message) { super(error); this.status = status; this.error = error; this.msg = message || error; } }

// ---------------------------------------------------------------- helpers

async function readJson(request) {
  const type = request.headers.get('content-type') || '';
  if (!type.toLowerCase().startsWith('application/json')) throw new Refusal(415, 'json_only', 'Send JSON.');
  const len = Number(request.headers.get('content-length') || 0);
  if (len > MAX_BODY) throw new Refusal(413, 'too_big', 'That is too much text.');
  const body = await request.text();
  if (body.length > MAX_BODY) throw new Refusal(413, 'too_big', 'That is too much text.');
  try {
    const v = JSON.parse(body);
    if (v === null || typeof v !== 'object' || Array.isArray(v)) throw 0;
    return v;
  } catch { throw new Refusal(400, 'bad_json', 'That was not readable.'); }
}

/** A browser page on another site may not post here. Apps and curl send no Origin. */
function sameOrigin(request) {
  const o = request.headers.get('origin');
  if (o && o !== new URL(request.url).origin) throw new Refusal(403, 'cross_origin', 'Not from this site.');
}

function needSecret(env) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  if (typeof env.LIBRARY_SECRET !== 'string' || env.LIBRARY_SECRET.length < 16) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
}

/**
 * The part of the visitor's address that stands for one connection: an IPv4 address whole, an IPv6 address cut to its /64
 * (a home line or a cheap server gets a whole /64, 2^64 addresses, so the full address would be a fresh allowance per request).
 * IPv4 written inside IPv6 (::ffff:a.b.c.d) counts as IPv4. Anything unreadable is used as it is.
 */
export function addressPrefix(ip) {
  const a = String(ip || 'local').trim().toLowerCase().replace(/%.*$/, '');
  if (!a.includes(':')) return a;
  const v4 = a.match(/^(?:0{1,4}:){5}ffff:(\d{1,3}(?:\.\d{1,3}){3})$/) || a.match(/^::(?:ffff:)?(\d{1,3}(?:\.\d{1,3}){3})$/);
  if (v4) return v4[1];
  const halves = a.split('::');
  if (halves.length > 2) return a;
  const head = halves[0] ? halves[0].split(':') : [];
  let parts = head;
  if (halves.length === 2) {
    const tail = halves[1] ? halves[1].split(':') : [];
    parts = [...head, ...Array(Math.max(0, 8 - head.length - tail.length)).fill('0'), ...tail];
  }
  if (parts.length < 4 || parts.slice(0, 4).some((h) => !/^[0-9a-f]{1,4}$/.test(h))) return a;
  return parts.slice(0, 4).map((h) => h.replace(/^0+(?=.)/, '')).join(':') + '::/64';
}

const rateKey = async (env, text) => hmacHex(await derive(env.LIBRARY_SECRET, 'rate'), text);

/**
 * Counts one hit for this visitor in this bucket and refuses past the limit. The counter key is
 * HMAC(secret, day | bucket | window | address prefix): the address is never written, and tomorrow the same visitor gets a
 * new key. The counter is read first and written only while under the limit, so refused requests cost no D1 writes.
 */
export async function rateLimit(env, request, bucket, now) {
  const { limit, seconds } = RATE[bucket];
  const ip = addressPrefix(request.headers.get('cf-connecting-ip'));
  const day = Math.floor(now / 86400);
  const window = Math.floor(now / seconds);
  const key = await rateKey(env, `${day}|${bucket}|${window}|${ip}`);
  const seen = await env.DB.prepare('SELECT count FROM rate_hits WHERE key = ?1').bind(key).first();
  if (seen && seen.count >= limit) throw new Refusal(429, 'rate_limited', 'Too many tries. Please try again later.');
  const expires = (window + 1) * seconds + 86400;
  const row = await env.DB.prepare(
    'INSERT INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1) ON CONFLICT (key) DO UPDATE SET count = count + 1 RETURNING count',
  ).bind(key, expires).first();
  if (row.count === 1) await env.DB.prepare('DELETE FROM rate_hits WHERE expires_at < ?1').bind(now).run(); // tidy up when a new counter starts
  if (row.count > limit) throw new Refusal(429, 'rate_limited', 'Too many tries. Please try again later.'); // two requests at once
  return { key, ip, day };
}

const rowToProfile = (r) => ({
  id: r.id, title: r.title, maker: r.maker, model: r.model, generation: r.generation, note: r.note,
  votes: r.votes, source: r.source, credit: r.credit, code: r.code, createdAt: new Date(r.created_at * 1000).toISOString(),
});

async function etagged(request, body, maxAge) {
  const tag = `"${(await sha256Hex(body)).slice(0, 24)}"`;
  const headers = { 'Cache-Control': `public, max-age=${maxAge}`, ETag: tag, 'Content-Type': 'application/json; charset=utf-8', ...BASE_HEADERS };
  if ((request.headers.get('if-none-match') || '').split(',').map((s) => s.trim().replace(/^W\//, '')).includes(tag)) return new Response(null, { status: 304, headers });
  return new Response(body, { status: 200, headers });
}

const b64e = (o) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const b64d = (s) => { try { const v = JSON.parse(atob(s.replace(/-/g, '+').replace(/_/g, '/'))); return Array.isArray(v) ? v : null; } catch { return null; } };
const likeEscape = (s) => s.replace(/[\\%_]/g, (c) => '\\' + c);

// ---------------------------------------------------------------- reading

async function listLibrary(request, env) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const u = new URL(request.url).searchParams;
  const sort = u.get('sort') === 'new' ? 'new' : 'votes';
  const limit = Math.min(PAGE_MAX, Math.max(1, parseInt(u.get('limit') || '', 10) || PAGE_DEFAULT));
  const where = ["status = 'approved'"], args = [];
  const add = (sql, ...vals) => { let i = args.length; where.push(sql.replace(/\?/g, () => `?${++i}`)); args.push(...vals); };
  for (const k of ['maker', 'model', 'generation']) {
    const v = clean(u.get(k) || '');
    if (v) add(`${k} = ? COLLATE NOCASE`, v.slice(0, 60));
  }
  const q = clean(u.get('q') || '').slice(0, 60).toLowerCase();
  for (const word of q.split(' ').filter(Boolean).slice(0, 5)) {
    add("lower(title || ' ' || maker || ' ' || model || ' ' || generation || ' ' || credit) LIKE ? ESCAPE '\\'", `%${likeEscape(word)}%`);
  }
  const cur = u.get('cursor') ? b64d(u.get('cursor')) : null;
  if (u.get('cursor') && !cur) throw new Refusal(400, 'bad_cursor', 'That page marker is not valid.');
  if (cur) {
    if (sort === 'votes') {
      if (cur.length !== 3 || !Number.isInteger(cur[0]) || !Number.isInteger(cur[1]) || typeof cur[2] !== 'string') throw new Refusal(400, 'bad_cursor', 'That page marker is not valid.');
      add('(votes < ? OR (votes = ? AND (created_at < ? OR (created_at = ? AND id < ?))))', cur[0], cur[0], cur[1], cur[1], cur[2]);
    } else {
      if (cur.length !== 2 || !Number.isInteger(cur[0]) || typeof cur[1] !== 'string') throw new Refusal(400, 'bad_cursor', 'That page marker is not valid.');
      add('(created_at < ? OR (created_at = ? AND id < ?))', cur[0], cur[0], cur[1]);
    }
  }
  const order = sort === 'votes' ? 'votes DESC, created_at DESC, id DESC' : 'created_at DESC, id DESC';
  const sql = `SELECT id, title, maker, model, generation, note, votes, source, credit, code, created_at FROM profiles WHERE ${where.join(' AND ')} ORDER BY ${order} LIMIT ${limit + 1}`;
  const { results } = await env.DB.prepare(sql).bind(...args).all();
  const page = results.slice(0, limit);
  const last = page[page.length - 1];
  const next = results.length > limit && last ? b64e(sort === 'votes' ? [last.votes, last.created_at, last.id] : [last.created_at, last.id]) : null;
  return etagged(request, JSON.stringify({ profiles: page.map(rowToProfile), next }), 60);
}

async function makers(request, env) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const { results } = await env.DB.prepare(
    "SELECT maker, model, generation, COUNT(*) AS n FROM profiles WHERE status = 'approved' GROUP BY maker, model, generation ORDER BY maker COLLATE NOCASE, model COLLATE NOCASE, generation COLLATE NOCASE",
  ).all();
  const tree = [];
  for (const r of results) {
    let mk = tree.find((m) => m.maker.toLowerCase() === r.maker.toLowerCase());
    if (!mk) tree.push(mk = { maker: r.maker, count: 0, models: [] });
    let md = mk.models.find((m) => m.model.toLowerCase() === r.model.toLowerCase());
    if (!md) mk.models.push(md = { model: r.model, count: 0, generations: [] });
    mk.count += r.n; md.count += r.n;
    if (r.generation && !md.generations.some((g) => g.toLowerCase() === r.generation.toLowerCase())) md.generations.push(r.generation);
  }
  return etagged(request, JSON.stringify({ makers: tree }), 300);
}

// ---------------------------------------------------------------- voting

async function vote(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const body = await readJson(request);
  const id = typeof body.id === 'string' ? body.id : '';
  const install = typeof body.install === 'string' ? body.install : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  if (!INSTALL_RE.test(install)) throw new Refusal(400, 'bad_install', 'That install id is not valid.');
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'vote', now);
  const exists = await env.DB.prepare("SELECT votes FROM profiles WHERE id = ?1 AND status = 'approved'").bind(id).first();
  if (!exists) throw new Refusal(404, 'not_found', 'There is no such profile.');
  const voter = await hmacHex(await derive(env.LIBRARY_SECRET, 'vote'), install);
  // One vote per install per profile, and one per address prefix per profile per day, so install ids made up on one
  // connection add nothing. Both are read first: a vote that does not count writes nothing.
  const mark = await rateKey(env, `${day}|vote-once|${id}|${ip}`);
  const [already, sameAddress] = await Promise.all([
    env.DB.prepare('SELECT 1 AS ok FROM votes WHERE profile_id = ?1 AND voter_hash = ?2').bind(id, voter).first(),
    env.DB.prepare('SELECT 1 AS ok FROM rate_hits WHERE key = ?1').bind(mark).first(),
  ]);
  if (already || sameAddress) return json({ votes: exists.votes, counted: false });
  const [ins, , count] = await env.DB.batch([
    env.DB.prepare('INSERT OR IGNORE INTO votes (profile_id, voter_hash, created_at) VALUES (?1, ?2, ?3)').bind(id, voter, now),
    env.DB.prepare('INSERT OR IGNORE INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1)').bind(mark, (day + 2) * 86400),
    env.DB.prepare('UPDATE profiles SET votes = (SELECT COUNT(*) FROM votes WHERE profile_id = ?1) WHERE id = ?1 RETURNING votes').bind(id),
  ]);
  return json({ votes: count.results[0].votes, counted: (ins.meta?.changes ?? 0) > 0 });
}

// ---------------------------------------------------------------- submitting

/** Cloudflare's published Turnstile test secrets (1x... always passes, 2x... always fails, 3x... token already spent). */
const TEST_SECRET = /^[0-9]x0{20,}AA$/;
/** A local test server (wrangler pages dev): the only place a test secret may be used. */
const LOCAL_HOST = /^(localhost|127\.0\.0\.1|\[::1\])$|\.localhost$/;

async function verifyTurnstile(env, deps, token, request) {
  if (typeof env.TURNSTILE_SECRET !== 'string' || !env.TURNSTILE_SECRET) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const host = new URL(request.url).hostname;
  const testKey = TEST_SECRET.test(env.TURNSTILE_SECRET);
  // A test secret passes every answer, so on the real site it would switch the bot check off: refuse to run with one.
  if (testKey && !LOCAL_HOST.test(host)) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  if (typeof token !== 'string' || !token || token.length > 2048) throw new Refusal(400, 'turnstile_missing', 'Please complete the check.');
  let out;
  try {
    // The visitor's address is not sent: it is optional for Cloudflare and Ruru does not need it.
    const res = await deps.fetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', {
      method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ secret: env.TURNSTILE_SECRET, response: token }).toString(),
    });
    out = await res.json();
  } catch { throw new Refusal(502, 'turnstile_unreachable', 'The check could not be done. Please try again.'); }
  // The answer must be for this site: a token solved on another site carries that site's hostname. With the test secret on a
  // local test server Cloudflare answers for example.com, so only there is the hostname not compared.
  if (out && out.success === true && (out.hostname === host || testKey)) return;
  throw new Refusal(400, 'turnstile_failed', 'The check did not pass. Please try again.');
}

/** Cleans and checks the text fields; throws a Refusal for the first problem. */
export function checkFields(body) {
  const f = {};
  const need = { title: true, maker: true, model: true, generation: false, note: false };
  for (const [k, req] of Object.entries(need)) {
    if (body[k] !== undefined && typeof body[k] !== 'string') throw new Refusal(400, `bad_${k}`, `Check the ${k}.`);
    const raw = body[k] || '';
    const v = clean(raw);
    if (req && !v) throw new Refusal(400, `missing_${k}`, `Please fill in the ${k}.`);
    if (v.length > LIMITS[k]) throw new Refusal(400, `${k}_too_long`, `The ${k} is too long (at most ${LIMITS[k]} characters).`);
    f[k] = v;
  }
  if (hasProfanity(f.title, f.maker, f.model, f.generation, f.note)) throw new Refusal(400, 'not_allowed', 'Please keep it friendly. That wording is not allowed.');
  if (hasLink(f.title, f.maker, f.model, f.generation, f.note)) throw new Refusal(400, 'no_links', 'Please leave out links and addresses.');
  return f;
}

const CODE_ERRORS = {
  DEVICE_NOT_SUPPORTED: 'Only Pro EQ curves can be shared here.',
  EMPTY_CURVE: 'That profile has no equaliser bands switched on.',
  BAND_GAIN: 'A band is louder than 12 dB.',
  PEAK_ABOVE_ZERO: 'That curve is louder than 0 dB after its preamp. Lower the preamp and try again.',
};

/** The code to store: re-written from the checked profile, named for the title and the headphones. */
export function canonicalCode(profile, fields) {
  const p = { ...profile, name: fields.title.slice(0, 40).trim(), maker: fields.maker, model: fields.model };
  return toCode(p);
}

async function submit(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const body = await readJson(request);
  const now = Math.floor(deps.now() / 1000);
  const f = checkFields(body);
  if (typeof body.code !== 'string') throw new Refusal(400, 'missing_code', 'The profile code is missing.');
  const v = validateForLibrary(body.code);
  if (!v.ok) throw new Refusal(400, 'bad_code', CODE_ERRORS[v.error] || 'That is not a valid Ruru profile code.');
  await rateLimit(env, request, 'submit', now); // after the cheap checks, before anything that costs a call or a write
  await verifyTurnstile(env, deps, body.turnstile, request);
  const pending = await env.DB.prepare("SELECT COUNT(*) AS n FROM profiles WHERE status = 'pending'").first();
  if (pending.n >= MAX_PENDING) throw new Refusal(503, 'busy', 'Too many profiles are waiting. Please try again in a few days.');
  const code = canonicalCode(v.profile, f);
  // The same curve is one entry whatever it is called: the hash covers the preamp and the bands, not the title or headphones.
  const codeHash = await sha256Hex(curveJson(v.profile.curve));
  const id = randomId();
  try {
    await env.DB.prepare(
      "INSERT INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 'community', '', 'pending', 0, ?9)",
    ).bind(id, f.title, f.maker, f.model, f.generation, f.note, code, codeHash, now).run();
  } catch (e) {
    if (/UNIQUE/i.test(String(e && e.message))) throw new Refusal(409, 'already_shared', 'That curve is already in the library or waiting for approval.');
    throw e;
  }
  return json({ status: 'pending' }, 201);
}

// ---------------------------------------------------------------- the owner

async function adminAuth(request, env, deps) {
  if (typeof env.ADMIN_TOKEN !== 'string' || env.ADMIN_TOKEN.length < 32 || !env.DB || !env.LIBRARY_SECRET) throw new Refusal(503, 'admin_off', 'The admin page is not set up.');
  const now = Math.floor(deps.now() / 1000);
  const { key } = await rateLimit(env, request, 'adminFail', now);
  const given = request.headers.get('x-admin-token') || '';
  if (await safeEqual(given, env.ADMIN_TOKEN)) {
    // a right token does not use up the allowance for wrong ones
    await env.DB.prepare('UPDATE rate_hits SET count = MAX(count - 1, 0) WHERE key = ?1').bind(key).run();
    return now;
  }
  throw new Refusal(401, 'unauthorised', 'That token is not right.');
}

async function adminList(request, env, deps) {
  await adminAuth(request, env, deps);
  const status = new URL(request.url).searchParams.get('status');
  const st = ['pending', 'approved', 'rejected'].includes(status) ? status : 'pending';
  const { results } = await env.DB.prepare(
    'SELECT id, title, maker, model, generation, note, votes, source, credit, code, created_at FROM profiles WHERE status = ?1 ORDER BY created_at DESC, id DESC LIMIT 100',
  ).bind(st).all();
  return json({ status: st, profiles: results.map(rowToProfile) });
}

async function adminDecide(request, env, deps) {
  sameOrigin(request);
  const now = await adminAuth(request, env, deps);
  const body = await readJson(request);
  const id = typeof body.id === 'string' ? body.id : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  if (body.action !== 'approve' && body.action !== 'reject') throw new Refusal(400, 'bad_action', 'Choose approve or reject.');
  const status = body.action === 'approve' ? 'approved' : 'rejected';
  let r;
  try {
    r = await env.DB.prepare('UPDATE profiles SET status = ?1, decided_at = ?2 WHERE id = ?3').bind(status, now, id).run();
  } catch (e) {
    if (/UNIQUE/i.test(String(e && e.message))) throw new Refusal(409, 'duplicate', 'Another copy of that curve is already live.');
    throw e;
  }
  if (!(r.meta?.changes > 0)) throw new Refusal(404, 'not_found', 'There is no such profile.');
  return json({ id, status });
}

// ---------------------------------------------------------------- router

export async function route(request, env, deps = {}) {
  deps = { now: () => Date.now(), fetch: (...a) => fetch(...a), ...deps };
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, '') || '/';
  const m = request.method;
  try {
    if (path === '/api/config' && m === 'GET') {
      return etagged(request, JSON.stringify({ turnstileSiteKey: env.TURNSTILE_SITEKEY || '' }), 300);
    }
    if (path === '/api/library' && (m === 'GET' || m === 'HEAD')) return await listLibrary(request, env);
    if (path === '/api/library/makers' && (m === 'GET' || m === 'HEAD')) return await makers(request, env);
    if (path === '/api/vote' && m === 'POST') return await vote(request, env, deps);
    if (path === '/api/submit' && m === 'POST') return await submit(request, env, deps);
    if (path === '/api/admin/list' && m === 'GET') return await adminList(request, env, deps);
    if (path === '/api/admin/decide' && m === 'POST') return await adminDecide(request, env, deps);
    if (path.startsWith('/api/')) return fail(m === 'GET' || m === 'POST' ? 404 : 405, 'not_found', 'There is nothing here.');
    return fail(404, 'not_found', 'There is nothing here.');
  } catch (e) {
    if (e instanceof Refusal) return fail(e.status, e.error, e.msg);
    // Nothing from the request goes into the log: no addresses, no bodies.
    console.error('library error:', e && e.message ? e.message.slice(0, 200) : 'unknown');
    return fail(500, 'server_error', 'Something went wrong on our side.');
  }
}
