// The library's whole API in one function: route(request, env, deps) -> Response.
// functions/api/[[path]].js calls it; the tests call it with a fake D1 and a fake fetch.
//
//   GET  /api/config                     public settings the pages need (the Turnstile site key)
//   GET  /api/library                    approved profiles: filters, sorts (top, trending, new, week), tags, owner, ids, keyset paging
//   GET  /api/library/makers             maker > model > generation tree for the filters
//   GET  /api/versions?id=               every version of one approved profile, newest first
//   POST /api/vote                       {id, install}
//   POST /api/unvote                     {id, install}
//   POST /api/report                     {id, install, reason: name | sound | spam}
//   POST /api/submit                     {title, maker, model, generation, note, code, turnstile, name?, tags?, ownerKey?}
//   POST /api/mine/edit                  {id, ownerKey, title?, note?, name?, tags?}
//   POST /api/mine/version               {id, ownerKey, code}
//   POST /api/mine/delete                {id, ownerKey}
//   GET  /api/tests                      the public headphones list: per model, how many people tested it and what their results agree on
//   POST /api/test                       a "Test my headphones" result (library/src/headphones.mjs has the exact fields)
//   POST /api/test/remove                {install, maker, model}: takes that person's result back
//   POST /api/waitlist                   {email, headphones, now, want, held, bud, more?}
//   GET  /api/admin/list?status=         owner only (X-Admin-Token): pending, approved, hidden or rejected, with report counts
//   POST /api/admin/decide               owner only: {id, action: approve | reject | restore | delete}
//   GET  /api/admin/tests                owner only: every model, and the test results that need a look
//   GET  /api/admin/tests?model=<key>    owner only: every result for one model
//   POST /api/admin/tests/decide         owner only: {id, action: ok | remove} for a result, {key, action: show | block | unblock, state?} for a model
//
// env: DB (D1), LIBRARY_SECRET (16+ characters), TURNSTILE_SECRET, TURNSTILE_SITEKEY, ADMIN_TOKEN (32+ characters),
//      LIBRARY_HOLD ("1" puts hand approval of new uploads back; without it uploads that pass the checks go live at once).
// The contract is described in docs and library/NOTES.md.

import { validateForLibrary, toCode, curveJson } from './eqcore.mjs';
import { clean, hasProfanity, hasLink, LIMITS } from './text.mjs';
import { readResult, readWho, stateOf, publicState, waitingStep, knownModel, agreedParts, NEED } from './headphones.mjs';
import { derive, hmacHex, sha256Hex, safeEqual, randomId, ownerTag, OWNER_KEY_RE } from './crypto.mjs';

export const RATE = Object.freeze({
  vote: { limit: 60, seconds: 86400 },
  unvote: { limit: 60, seconds: 86400 },
  report: { limit: 30, seconds: 86400 },
  submit: { limit: 5, seconds: 86400 },
  submitOwner: { limit: 5, seconds: 86400 },
  mine: { limit: 60, seconds: 86400 },
  mineVersionOwner: { limit: 10, seconds: 86400 },
  mineEditOwner: { limit: 30, seconds: 86400 },
  mineDeleteOwner: { limit: 20, seconds: 86400 },
  waitlist: { limit: 5, seconds: 86400 },
  test: { limit: 20, seconds: 86400 },
  testRemove: { limit: 20, seconds: 86400 },
  testNew: { limit: 3, seconds: 86400 }, // models nobody has sent before
  adminFail: { limit: 10, seconds: 3600 },
});
export const MAX_PENDING = 200;
export const MAX_BODY = 24 * 1024;
export const MAX_VERSIONS = 50;
export const HIDE_AFTER = 3;           // distinct reports that hide a profile
export const HIDE_AFTER_RESTORE = 5;   // distinct further reports that hide it again after the site owner restored it
export const TAGS = Object.freeze(['bass', 'neutral', 'warm', 'bright', 'vocals', 'gaming', 'films', 'podcasts']);
export const SORTS = Object.freeze(['top', 'trending', 'new', 'week']);
const WEEK = 7 * 86400;
const PAGE_DEFAULT = 24, PAGE_MAX = 50, IDS_MAX = 50;
const ID_RE = /^[0-9a-f]{12}$/;
const OWNER_TAG_RE = /^[0-9a-f]{32}$/;
const INSTALL_RE = /^[A-Za-z0-9_-]{16,64}$/;
const REASONS = ['name', 'sound', 'spam'];
const NOT_ALLOWED = 'Please choose another name.';

const BASE_HEADERS = { 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer' };
const json = (data, status = 200, extra = {}) =>
  new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...BASE_HEADERS, ...extra } });
const fail = (status, error, message) => json({ error, message }, status);

class Refusal extends Error { constructor(status, error, message) { super(error); this.status = status; this.error = error; this.msg = message || error; } }

/** The hold switch: 1, true or yes (any case, spaces ignored) means new uploads, edits and versions wait for the site owner. */
const isHold = (env) => {
  const v = env.LIBRARY_HOLD;
  return v === true || v === 1 || (typeof v === 'string' && ['1', 'true', 'yes'].includes(v.trim().toLowerCase()));
};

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
 * `who` replaces the address (the per-owner allowances count the owner tag instead, which is itself only a hash).
 */
export async function rateLimit(env, request, bucket, now, who) {
  const { limit, seconds } = RATE[bucket];
  const ip = addressPrefix(request ? request.headers.get('cf-connecting-ip') : null);
  const day = Math.floor(now / 86400);
  const window = Math.floor(now / seconds);
  const key = await rateKey(env, `${day}|${bucket}|${window}|${who ?? ip}`);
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

const COLS = 'id, title, maker, model, generation, note, votes, source, credit, code, created_at, name, tags, owner, version, versions, updated_at';

const rowToProfile = (r) => ({
  id: r.id, title: r.title, maker: r.maker, model: r.model, generation: r.generation, note: r.note,
  votes: r.votes, source: r.source, credit: r.credit, code: r.code, createdAt: new Date(r.created_at * 1000).toISOString(),
  name: r.name || '', tags: r.tags ? r.tags.split(',') : [], version: r.version || 1, versions: r.versions || 1,
  updatedAt: new Date((r.updated_at || r.created_at) * 1000).toISOString(), owner: r.owner || '',
});

async function etagged(request, body, maxAge, known) {
  const tag = known || `"${(await sha256Hex(body)).slice(0, 24)}"`;
  const headers = { 'Cache-Control': `public, max-age=${maxAge}`, ETag: tag, 'Content-Type': 'application/json; charset=utf-8', ...BASE_HEADERS };
  if ((request.headers.get('if-none-match') || '').split(',').map((s) => s.trim().replace(/^W\//, '')).includes(tag)) return new Response(null, { status: 304, headers });
  return new Response(body, { status: 200, headers });
}

/**
 * Public reads go through Cloudflare's edge cache when there is one (caches.default; tests give a fake): the same URL is answered
 * from it for the next 60 s or 5 minutes, so a busy page costs a handful of D1 reads a minute and not one set per visitor.
 * A hide, delete or edit shows up within that time. Nothing here is per visitor.
 */
async function front(request, deps, make) {
  const cache = deps.cache === undefined ? globalThis.caches && globalThis.caches.default : deps.cache;
  if (!cache || request.method !== 'GET') return make();
  const key = new Request(request.url, { method: 'GET' });
  try {
    const hit = await cache.match(key);
    if (hit) {
      const age = /max-age=(\d+)/.exec(hit.headers.get('cache-control') || '');
      return await etagged(request, await hit.text(), age ? Number(age[1]) : 60, hit.headers.get('etag') || undefined);
    }
  } catch { /* an unreadable cache entry is a miss */ }
  const res = await make();
  if (res.status === 200) { try { await cache.put(key, res.clone()); } catch { /* not cached this time */ } }
  return res;
}

const b64e = (o) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const b64d = (s) => { try { const v = JSON.parse(atob(s.replace(/-/g, '+').replace(/_/g, '/'))); return Array.isArray(v) ? v : null; } catch { return null; } };
const likeEscape = (s) => s.replace(/[\\%_]/g, (c) => '\\' + c);
const isInt = (v) => Number.isInteger(v);
const badCursor = () => new Refusal(400, 'bad_cursor', 'That page marker is not valid.');

/** A growing WHERE clause with numbered placeholders, so a value can be used twice. */
function builder() {
  const where = [], args = [];
  const arg = (v) => { args.push(v); return `?${args.length}`; };
  const add = (sql, ...vals) => { where.push(sql.replace(/\?/g, () => arg(vals.shift()))); };
  return { where, args, arg, add };
}

// ---------------------------------------------------------------- reading

const PCOLS = COLS.split(', ').map((c) => 'p.' + c).join(', ');
const DAY = 86400;

/**
 * Trending counts the votes of the last seven days. profiles.trend holds that count as of profiles.trend_day and is recomputed
 * by every counted vote and unvote; votes that have aged out since do not change it until someone looks. So the first Trending
 * read of each day recomputes the profiles that have a trend above zero (those voted for in the last week or so), once.
 * The first reader claims the day before rolling, so readers that arrive together do not each roll; the others read the
 * trend as it stood (at most a day behind on votes that aged out). If the roll fails, the claim is given back.
 */
async function rollTrend(env, today) {
  const key = `trend-roll|${today}`;
  if (await env.DB.prepare('SELECT 1 AS ok FROM rate_hits WHERE key = ?1').bind(key).first()) return;
  const claim = await env.DB.prepare('INSERT OR IGNORE INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1)').bind(key, (today + 3) * DAY).run();
  if (!claim.meta || claim.meta.changes !== 1) return; // someone else is rolling today
  const sum = 'COALESCE((SELECT SUM(n) FROM vote_days WHERE profile_id = %ID% AND day >= ?1 - 6), 0)';
  try {
    await env.DB.batch([
      env.DB.prepare(`UPDATE profiles SET trend = ${sum.replace('%ID%', 'profiles.id')}, trend_day = ?1 WHERE status IN ('approved', 'hidden', 'pending', 'rejected') AND trend > 0 AND trend_day < ?1 AND trend <> ${sum.replace('%ID%', 'profiles.id')}`).bind(today),
      env.DB.prepare(`UPDATE profile_tags SET trend = (SELECT trend FROM profiles WHERE id = profile_tags.profile_id) WHERE tag IN (${TAGS.map((t) => `'${t}'`).join(',')}) AND trend > 0 AND trend <> (SELECT trend FROM profiles WHERE id = profile_tags.profile_id)`),
    ]);
  } catch (e) {
    await env.DB.prepare('DELETE FROM rate_hits WHERE key = ?1').bind(key).run();
    throw e;
  }
}

async function listLibrary(request, env, deps) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const u = new URL(request.url).searchParams;
  const now = Math.floor(deps.now() / 1000);
  const today = Math.floor(now / DAY);

  // A set of ids (the Saved list, a share link): those that are approved, any order; nothing else applies.
  if (u.has('ids')) {
    const ids = [...new Set((u.get('ids') || '').split(',').map((s) => s.trim()).filter((s) => ID_RE.test(s)))].slice(0, IDS_MAX);
    if (!ids.length) return etagged(request, JSON.stringify({ profiles: [], next: null }), 60);
    const { results } = await env.DB.prepare(`SELECT ${COLS} FROM profiles WHERE id IN (${ids.map((_, i) => `?${i + 1}`).join(',')}) AND +status = 'approved' ORDER BY id`).bind(...ids).all();
    return etagged(request, JSON.stringify({ profiles: results.map(rowToProfile), next: null }), 60);
  }

  const asked = u.get('sort');
  const sort = asked === 'votes' || !SORTS.includes(asked) ? 'top' : asked; // "votes" is what 0.3.6 sends
  const limit = Math.min(PAGE_MAX, Math.max(1, parseInt(u.get('limit') || '', 10) || PAGE_DEFAULT));
  const q = clean(u.get('q') || '').slice(0, 60).toLowerCase();
  const tag = u.get('tag') ? clean(u.get('tag')).toLowerCase() : '';
  if (tag && !TAGS.includes(tag)) throw new Refusal(400, 'bad_tag', 'That tag is not known.');
  const owner = u.get('owner') || '';
  if (owner && !OWNER_TAG_RE.test(owner)) throw new Refusal(400, 'bad_owner', 'That uploader is not valid.');
  const cur = u.get('cursor') ? b64d(u.get('cursor')) : null;
  if (u.get('cursor') && !cur) throw badCursor();

  // A tag list is read from the tag rows, which carry copies of the sort keys, so its page comes straight off an index.
  // This week is read one day at a time (below) and filters by tag with a lookup instead.
  const byTag = Boolean(tag) && sort !== 'week';
  const K = byTag ? { votes: 't.votes', created: 't.created_at', id: 't.profile_id', trend: 't.trend' } : { votes: 'p.votes', created: 'p.created_at', id: 'p.id', trend: 'p.trend' };
  let from = byTag ? 'profile_tags t JOIN profiles p ON p.id = t.profile_id' : owner && sort !== 'week' ? 'profiles p INDEXED BY profiles_by_owner' : 'profiles p';
  const keys = `${K.votes} AS kv, ${K.created} AS kc, ${K.id} AS ki, ${K.trend} AS kt`;

  // The filters every list shares.
  const filters = (b) => {
    if (byTag) b.add('t.tag = ?', tag);
    b.where.push("p.status = 'approved'");
    for (const k of ['maker', 'model', 'generation']) {
      const v = clean(u.get(k) || '');
      if (v) b.add(`p.${k} = ? COLLATE NOCASE`, v.slice(0, 60));
    }
    for (const word of q.split(' ').filter(Boolean).slice(0, 5)) {
      b.add("lower(p.title || ' ' || p.maker || ' ' || p.model || ' ' || p.generation || ' ' || p.credit || ' ' || p.name) LIKE ? ESCAPE '\\'", `%${likeEscape(word)}%`);
    }
    // One key lookup per row the day's index range gives (profile_tags' key is tag, profile_id), not the whole tag list per day.
    if (tag && !byTag) b.add('EXISTS (SELECT 1 FROM profile_tags pt WHERE pt.tag = ? AND pt.profile_id = p.id)', tag);
    if (owner) b.add('p.owner = ?', owner);
  };
  // After the page marker: a row-value comparison, so the index is read from where the last page stopped.
  const after = (b, cols, v, last) => {
    if (v.length !== cols.length || !v.every((x, i) => (i === cols.length - 1 && last === 'text' ? typeof x === 'string' : isInt(x)))) throw badCursor();
    b.where.push(`(${cols.join(', ')}) < (${v.map((x) => b.arg(x)).join(', ')})`);
  };
  const select = (b, order, n, extra = '') => {
    const st = () => env.DB.prepare(`SELECT ${PCOLS}, ${keys} FROM ${from} WHERE ${b.where.join(' AND ')}${extra} ORDER BY ${order} LIMIT ${n}`).bind(...b.args);
    if (!from.includes('INDEXED BY')) return st();
    // The owner index comes with migration 0002; if it is ever missing, the list still answers (slower) instead of failing.
    const indexed = st();
    return { all: () => indexed.all().catch((e) => {
      if (!/no such index/i.test(String(e && e.message))) throw e;
      from = 'profiles p';
      return st().all();
    }) };
  };
  const nextOf = (rows, page) => {
    const last = page[page.length - 1];
    if (rows.length <= limit || !last) return null;
    if (sort === 'new') return b64e([last.kc, last.ki]);
    if (sort === 'trending') return b64e([last.kt, last.kv, last.kc, last.ki]);
    return b64e([last.kv, last.kc, last.ki]);
  };

  let rows;
  if (sort === 'new') {
    const b = builder(); filters(b);
    if (cur) after(b, [K.created, K.id], cur, 'text');
    rows = (await select(b, `${K.created} DESC, ${K.id} DESC`, limit + 1).all()).results;
  } else if (sort === 'top') {
    const b = builder(); filters(b);
    if (cur) after(b, [K.votes, K.created, K.id], cur, 'text');
    rows = (await select(b, `${K.votes} DESC, ${K.created} DESC, ${K.id} DESC`, limit + 1).all()).results;
  } else if (sort === 'trending') {
    await rollTrend(env, today);
    const b = builder(); filters(b);
    if (cur) after(b, [K.trend, K.votes, K.created, K.id], cur, 'text');
    rows = (await select(b, `${K.trend} DESC, ${K.votes} DESC, ${K.created} DESC, ${K.id} DESC`, limit + 1).all()).results;
  } else {
    // This week: what was shared in the last seven days (today and the six days before), most votes first. One index range per
    // day (status, day, votes), each cut off after one page, merged here: a page costs a few rows a day, not every row of the week.
    const batch = [];
    for (let d = today; d > today - 7; d--) {
      const b = builder(); filters(b);
      b.add('p.cday = ?', d);
      if (cur) after(b, [K.votes, K.created, K.id], cur, 'text');
      batch.push(select(b, `${K.votes} DESC, ${K.created} DESC, ${K.id} DESC`, limit + 1));
    }
    const parts = await env.DB.batch(batch);
    rows = parts.flatMap((r) => r.results).sort((x, y) => y.kv - x.kv || y.kc - x.kc || (x.ki < y.ki ? 1 : x.ki > y.ki ? -1 : 0)).slice(0, limit + 1);
  }
  const page = rows.slice(0, limit);
  return etagged(request, JSON.stringify({ profiles: page.map(rowToProfile), next: nextOf(rows, page) }), 60);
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

async function versions(request, env) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const id = new URL(request.url).searchParams.get('id') || '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  const p = await env.DB.prepare("SELECT code, created_at, updated_at FROM profiles WHERE id = ?1 AND status = 'approved'").bind(id).first();
  if (!p) throw new Refusal(404, 'not_found', 'There is no such profile.');
  const { results } = await env.DB.prepare('SELECT version, code, created_at FROM profile_versions WHERE profile_id = ?1 ORDER BY version DESC LIMIT 100').bind(id).all();
  // Rows that came from the AutoEq import have no version rows: their one version is the profile itself.
  const list = results.length ? results.map((r) => ({ version: r.version, code: r.code, createdAt: new Date(r.created_at * 1000).toISOString() }))
    : [{ version: 1, code: p.code, createdAt: new Date(p.created_at * 1000).toISOString() }];
  return etagged(request, JSON.stringify({ versions: list }), 60);
}

// ---------------------------------------------------------------- voting

async function installAndId(request, env) {
  sameOrigin(request);
  needSecret(env);
  const body = await readJson(request);
  const id = typeof body.id === 'string' ? body.id : '';
  const install = typeof body.install === 'string' ? body.install : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  if (!INSTALL_RE.test(install)) throw new Refusal(400, 'bad_install', 'That install id is not valid.');
  return { body, id, install };
}

// Copies the profile's current vote count and trend to its tag rows (they hold them for the tag lists). Safe to run any time.
const syncTags = (db, id) => db.prepare('UPDATE profile_tags SET votes = (SELECT votes FROM profiles WHERE id = ?1), trend = (SELECT trend FROM profiles WHERE id = ?1) WHERE profile_id = ?1').bind(id);
const trendOf = (id, day) => `COALESCE((SELECT SUM(n) FROM vote_days WHERE profile_id = ${id} AND day >= ${day} - 6), 0)`;

// D1 runs a batch as one transaction, one statement after another, and changes() is the number of rows the statement before changed.
// So a later statement can depend on an earlier one having really inserted or deleted something: "WHERE changes() > 0". Two requests
// that read "not voted yet" at the same moment still cannot both count, because the first statement of each batch claims the place.
async function vote(request, env, deps) {
  const { id, install } = await installAndId(request, env);
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'vote', now);
  const exists = await env.DB.prepare("SELECT votes FROM profiles WHERE id = ?1 AND status = 'approved'").bind(id).first();
  if (!exists) throw new Refusal(404, 'not_found', 'There is no such profile.');
  const voter = await hmacHex(await derive(env.LIBRARY_SECRET, 'vote'), install);
  // One vote per install per profile, and one per address prefix per profile per day, so install ids made up on one
  // connection add nothing. Both are read first, so a repeat usually writes nothing at all ...
  const mark = await rateKey(env, `${day}|vote-once|${id}|${ip}`);
  const [already, sameAddress] = await Promise.all([
    env.DB.prepare('SELECT 1 AS ok FROM votes WHERE profile_id = ?1 AND voter_hash = ?2').bind(id, voter).first(),
    env.DB.prepare('SELECT 1 AS ok FROM rate_hits WHERE key = ?1').bind(mark).first(),
  ]);
  if (already || sameAddress) return json({ votes: exists.votes, counted: false });
  // ... and the batch does it again as one step: the address's place is claimed first, the vote is inserted only if that worked,
  // and the counters (the week's count, the profile's votes and trend, the tag rows) change only if the vote row really went in.
  const results = await env.DB.batch([
    env.DB.prepare('DELETE FROM vote_days WHERE day < ?1').bind(day - 8),
    env.DB.prepare('INSERT OR IGNORE INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1)').bind(mark, (day + 2) * 86400),
    env.DB.prepare('INSERT OR IGNORE INTO votes (profile_id, voter_hash, created_at) SELECT ?1, ?2, ?3 WHERE changes() > 0').bind(id, voter, now),
    env.DB.prepare('INSERT INTO vote_days (profile_id, day, n) SELECT ?1, ?2, 1 WHERE changes() > 0 ON CONFLICT (profile_id, day) DO UPDATE SET n = n + 1').bind(id, day),
    env.DB.prepare(`UPDATE profiles SET votes = votes + 1, trend = ${trendOf('?1', '?2')}, trend_day = ?2 WHERE id = ?1 AND changes() > 0`).bind(id, day),
    syncTags(env.DB, id),
    env.DB.prepare('SELECT votes FROM profiles WHERE id = ?1').bind(id),
  ]);
  return json({ votes: results[6].results[0].votes, counted: (results[2].meta?.changes ?? 0) > 0 });
}

async function unvote(request, env, deps) {
  const { id, install } = await installAndId(request, env);
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'unvote', now);
  const p = await env.DB.prepare('SELECT votes FROM profiles WHERE id = ?1').bind(id).first();
  if (!p) throw new Refusal(404, 'not_found', 'There is no such profile.');
  const voter = await hmacHex(await derive(env.LIBRARY_SECRET, 'vote'), install);
  const mine = await env.DB.prepare('SELECT created_at FROM votes WHERE profile_id = ?1 AND voter_hash = ?2').bind(id, voter).first();
  if (!mine) return json({ votes: p.votes, removed: false });
  const votedDay = Math.floor(mine.created_at / 86400);
  // Taking the vote back also frees the same-address mark of that day (and of today), so voting again later counts.
  const marks = await Promise.all([...new Set([day, votedDay])].map((d) => rateKey(env, `${d}|vote-once|${id}|${ip}`)));
  // As in vote(): the counters change only if this request's DELETE really removed the vote (two at once remove it once).
  const results = await env.DB.batch([
    env.DB.prepare('DELETE FROM votes WHERE profile_id = ?1 AND voter_hash = ?2').bind(id, voter),
    env.DB.prepare('UPDATE profiles SET votes = MAX(votes - 1, 0) WHERE id = ?1 AND changes() > 0').bind(id),
    env.DB.prepare('UPDATE vote_days SET n = MAX(n - 1, 0) WHERE profile_id = ?1 AND day = ?2 AND changes() > 0').bind(id, votedDay),
    env.DB.prepare('DELETE FROM vote_days WHERE profile_id = ?1 AND day = ?2 AND n <= 0').bind(id, votedDay),
    env.DB.prepare(`UPDATE profiles SET trend = ${trendOf('?1', '?2')}, trend_day = ?2 WHERE id = ?1`).bind(id, day),
    syncTags(env.DB, id),
    ...marks.map((m) => env.DB.prepare('DELETE FROM rate_hits WHERE key = ?1 AND NOT EXISTS (SELECT 1 FROM votes WHERE profile_id = ?2 AND voter_hash = ?3)').bind(m, id, voter)),
    env.DB.prepare('SELECT votes FROM profiles WHERE id = ?1').bind(id),
  ]);
  return json({ votes: results[results.length - 1].results[0].votes, removed: (results[0].meta?.changes ?? 0) > 0 });
}

// ---------------------------------------------------------------- reports

async function report(request, env, deps) {
  const { body, id, install } = await installAndId(request, env);
  if (!REASONS.includes(body.reason)) throw new Refusal(400, 'bad_reason', 'Choose a reason.');
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'report', now);
  // The answer is always the same, so a report never shows whether it did anything or how many there are.
  const ok = () => json({ ok: true });
  const p = await env.DB.prepare('SELECT status, source FROM profiles WHERE id = ?1').bind(id).first();
  if (!p || p.status !== 'approved' || p.source !== 'community') return ok(); // AutoEq rows are the site owner's; reports cannot hide them
  const reporter = await hmacHex(await derive(env.LIBRARY_SECRET, 'report'), install);
  const mark = await rateKey(env, `${day}|report-once|${id}|${ip}`);
  const [already, sameAddress] = await Promise.all([
    env.DB.prepare('SELECT 1 AS ok FROM reports WHERE profile_id = ?1 AND reporter_hash = ?2').bind(id, reporter).first(),
    env.DB.prepare('SELECT 1 AS ok FROM rate_hits WHERE key = ?1').bind(mark).first(),
  ]);
  if (already || sameAddress) return ok();
  // One step, as in vote(): the address's place is claimed first and the report is stored only if that worked, so several at once
  // from one address add one report; the hide happens in the same step, from the count as it stands then (more after a restore).
  await env.DB.batch([
    env.DB.prepare('INSERT OR IGNORE INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1)').bind(mark, (day + 2) * 86400),
    env.DB.prepare('INSERT OR IGNORE INTO reports (profile_id, reporter_hash, reason, created_at, reviewed) SELECT ?1, ?2, ?3, ?4, 0 WHERE changes() > 0').bind(id, reporter, body.reason, now),
    env.DB.prepare(
      "UPDATE profiles SET status = 'hidden', decided_at = ?4 WHERE id = ?1 AND status = 'approved' AND (SELECT COUNT(*) FROM reports WHERE profile_id = ?1 AND reviewed = 0) >= CASE restored WHEN 1 THEN ?3 ELSE ?2 END",
    ).bind(id, HIDE_AFTER, HIDE_AFTER_RESTORE, now),
  ]);
  return ok();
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

/** One text field: cleaned, length-checked. Returns '' for a missing optional field. */
function textField(body, k, required) {
  if (body[k] !== undefined && typeof body[k] !== 'string') throw new Refusal(400, `bad_${k}`, `Check the ${k}.`);
  const v = clean(body[k] || '');
  if (required && !v) throw new Refusal(400, `missing_${k}`, `Please fill in the ${k}.`);
  if (v.length > LIMITS[k]) throw new Refusal(400, `${k}_too_long`, `The ${k} is too long (at most ${LIMITS[k]} characters).`);
  return v;
}

/** The word filter and the link rule for any texts a visitor typed. Only the refusal is shown, never what matched. */
function allowed(...texts) {
  if (hasProfanity(...texts)) throw new Refusal(400, 'not_allowed', NOT_ALLOWED);
  if (hasLink(...texts)) throw new Refusal(400, 'no_links', 'Please leave out links and addresses.');
}

/** Cleans and checks the text fields of a submission; throws a Refusal for the first problem. */
export function checkFields(body) {
  const f = { title: textField(body, 'title', true), maker: textField(body, 'maker', true), model: textField(body, 'model', true), generation: textField(body, 'generation', false), note: textField(body, 'note', false) };
  allowed(f.title, f.maker, f.model, f.generation, f.note);
  return f;
}

function checkName(body) {
  const name = textField(body, 'name', false);
  allowed(name);
  return name;
}

/** At most three tags, each from the fixed list; a duplicate counts once. */
export function checkTags(value) {
  if (value === undefined) return [];
  if (!Array.isArray(value)) throw new Refusal(400, 'bad_tags', 'Check the tags.');
  const out = [];
  for (const t of value) {
    const s = typeof t === 'string' ? t.trim().toLowerCase() : '';
    if (!TAGS.includes(s)) throw new Refusal(400, 'bad_tags', 'Check the tags.');
    if (!out.includes(s)) out.push(s);
  }
  if (out.length > 3) throw new Refusal(400, 'too_many_tags', 'Choose at most three tags.');
  return out;
}

function checkOwnerKey(value, required) {
  if (value === undefined || value === null || value === '') {
    if (required) throw new Refusal(400, 'bad_owner_key', 'That owner key is not valid.');
    return '';
  }
  if (typeof value !== 'string' || !OWNER_KEY_RE.test(value)) throw new Refusal(400, 'bad_owner_key', 'That owner key is not valid.');
  return value;
}

const CODE_ERRORS = {
  DEVICE_NOT_SUPPORTED: 'Only Pro EQ curves can be shared here.',
  EMPTY_CURVE: 'That profile has no equaliser bands switched on.',
  BAND_GAIN: 'A band is louder than 12 dB.',
  PEAK_ABOVE_ZERO: 'That curve is louder than 0 dB after its preamp. Lower the preamp and try again.',
};

function checkCode(code) {
  if (typeof code !== 'string') throw new Refusal(400, 'missing_code', 'The profile code is missing.');
  const v = validateForLibrary(code);
  if (!v.ok) throw new Refusal(400, 'bad_code', CODE_ERRORS[v.error] || 'That is not a valid Ruru profile code.');
  return v;
}

/** The code to store: re-written from the checked profile, named for the title and the headphones. */
export function canonicalCode(profile, fields) {
  // The free-text app field of a code is not checked by anything, so it is not kept: it would go public unreviewed (the app reads a code without it).
  const p = { ...profile, name: fields.title.slice(0, 40).trim(), maker: fields.maker, model: fields.model, app: null };
  return toCode(p);
}

const isUnique = (e) => /UNIQUE/i.test(String(e && e.message));
const ALREADY = () => new Refusal(409, 'already_shared', 'That curve is already in the library or waiting for approval.');

async function submit(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const body = await readJson(request);
  const now = Math.floor(deps.now() / 1000);
  const f = checkFields(body);
  const name = checkName(body);
  const tags = checkTags(body.tags);
  const ownerKey = checkOwnerKey(body.ownerKey, false);
  const v = checkCode(body.code);
  await rateLimit(env, request, 'submit', now); // after the cheap checks, before anything that costs a call or a write
  const owner = ownerKey ? await ownerTag(ownerKey) : '';
  if (owner) await rateLimit(env, null, 'submitOwner', now, owner);
  await verifyTurnstile(env, deps, body.turnstile, request);
  const hold = isHold(env);
  if (hold) {
    const pending = await env.DB.prepare("SELECT COUNT(*) AS n FROM profiles WHERE status = 'pending'").first();
    if (pending.n >= MAX_PENDING) throw new Refusal(503, 'busy', 'Too many profiles are waiting. Please try again in a few days.');
  }
  const code = canonicalCode(v.profile, f);
  // The same curve is one entry whatever it is called: the hash covers the preamp and the bands, not the title or headphones.
  const codeHash = await sha256Hex(curveJson(v.profile.curve));
  const id = randomId();
  const status = hold ? 'pending' : 'approved';
  try {
    await env.DB.batch([
      env.DB.prepare(
        "INSERT INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at, name, tags, owner, version, versions, updated_at, restored) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 'community', '', ?9, 0, ?10, ?11, ?12, ?13, ?14, 1, 1, ?10, 0)",
      ).bind(id, f.title, f.maker, f.model, f.generation, f.note, code, codeHash, status, now, hold ? null : now, name, tags.join(','), owner),
      env.DB.prepare('INSERT INTO profile_versions (profile_id, version, code, code_hash, created_at) VALUES (?1, 1, ?2, ?3, ?4)').bind(id, code, codeHash, now),
      ...tags.map((t) => env.DB.prepare('INSERT INTO profile_tags (tag, profile_id, votes, trend, created_at) VALUES (?1, ?2, 0, 0, ?3)').bind(t, id, now)),
    ]);
  } catch (e) {
    if (isUnique(e)) throw ALREADY();
    throw e;
  }
  return json({ status, id }, 201);
}

// ---------------------------------------------------------------- the uploader's own profiles

/** The profile of this id when the key is its owner's; 404 for a wrong key and for no such profile alike. */
async function mineProfile(request, env, deps, bucket, { writable }) {
  sameOrigin(request);
  needSecret(env);
  const body = await readJson(request);
  const id = typeof body.id === 'string' ? body.id : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  const ownerKey = checkOwnerKey(body.ownerKey, true);
  const now = Math.floor(deps.now() / 1000);
  await rateLimit(env, request, 'mine', now);
  const tag = await ownerTag(ownerKey);
  await rateLimit(env, null, bucket, now, tag);
  const row = await env.DB.prepare('SELECT * FROM profiles WHERE id = ?1').bind(id).first();
  // Both lookups end in the same comparison, so a missing profile and a wrong key take the same path.
  const same = await safeEqual(tag, row && row.owner ? row.owner : '-'.repeat(32));
  if (!row || !row.owner || !same || (writable && row.status === 'rejected')) throw new Refusal(404, 'not_found', 'There is no such profile.');
  return { body, row, now };
}

async function mineEdit(request, env, deps) {
  const { body, row } = await mineProfile(request, env, deps, 'mineEditOwner', { writable: true });
  const hold = isHold(env);
  const sets = [], vals = [];
  const set = (col, v) => { sets.push(`${col} = ?${vals.length + 1}`); vals.push(v); };
  const statements = [];
  const checked = [];
  let title;
  if (body.title !== undefined) { title = textField(body, 'title', true); checked.push(title); set('title', title); }
  if (body.note !== undefined) { const v = textField(body, 'note', false); checked.push(v); set('note', v); }
  if (body.name !== undefined) { const v = textField(body, 'name', false); checked.push(v); set('name', v); }
  let tags;
  if (body.tags !== undefined) { tags = checkTags(body.tags); set('tags', tags.join(',')); }
  allowed(...checked);
  if (title !== undefined) {
    // the stored code carries the title, so the latest version is re-written too (earlier versions keep the title they had)
    const parsed = validateForLibrary(row.code);
    if (parsed.ok) {
      const code = canonicalCode(parsed.profile, { title, maker: row.maker, model: row.model });
      set('code', code);
      statements.push(env.DB.prepare('UPDATE profile_versions SET code = ?1 WHERE profile_id = ?2 AND version = ?3').bind(code, row.id, row.version));
    }
  }
  // With the hold on, a changed listed profile waits for the site owner again, like a new upload. A hidden one stays hidden:
  // its reports are what the site owner looks at, and an edit must not move it out of that queue.
  const toPending = hold && row.status === 'approved';
  if (sets.length && toPending) sets.push("status = 'pending'", 'decided_at = NULL');
  if (sets.length) {
    statements.unshift(env.DB.prepare(`UPDATE profiles SET ${sets.join(', ')} WHERE id = ?${vals.length + 1}`).bind(...vals, row.id));
  }
  if (tags) {
    statements.push(env.DB.prepare('DELETE FROM profile_tags WHERE profile_id = ?1').bind(row.id));
    for (const t of tags) statements.push(env.DB.prepare('INSERT INTO profile_tags (tag, profile_id, votes, trend, created_at) SELECT ?1, id, votes, trend, created_at FROM profiles WHERE id = ?2').bind(t, row.id));
  }
  if (statements.length) await env.DB.batch(statements);
  return json({ ok: true, status: sets.length && toPending ? 'pending' : row.status });
}

async function mineVersion(request, env, deps) {
  const { body, row, now } = await mineProfile(request, env, deps, 'mineVersionOwner', { writable: true });
  const hold = isHold(env) && row.status === 'approved'; // a hidden profile stays hidden (see mineEdit)
  const v = checkCode(body.code);
  const hash = await sha256Hex(curveJson(v.profile.curve));
  if (hash === row.code_hash) throw ALREADY();
  if ((row.versions || 1) >= MAX_VERSIONS) throw new Refusal(400, 'too_many_versions', 'That profile has as many versions as it can hold.');
  const n = (row.version || 1) + 1;
  const code = canonicalCode(v.profile, { title: row.title, maker: row.maker, model: row.model });
  try {
    await env.DB.batch([
      env.DB.prepare('INSERT INTO profile_versions (profile_id, version, code, code_hash, created_at) VALUES (?1, ?2, ?3, ?4, ?5)').bind(row.id, n, code, hash, now),
      env.DB.prepare(`UPDATE profiles SET code = ?1, code_hash = ?2, version = ?3, versions = versions + 1, updated_at = ?4${hold ? ", status = 'pending', decided_at = NULL" : ''} WHERE id = ?5`).bind(code, hash, n, now, row.id),
    ]);
  } catch (e) {
    if (isUnique(e)) throw ALREADY();
    throw e;
  }
  return json({ version: n, status: hold ? 'pending' : row.status });
}

const wipe = (db, id) => [
  db.prepare('DELETE FROM votes WHERE profile_id = ?1').bind(id),
  db.prepare('DELETE FROM vote_days WHERE profile_id = ?1').bind(id),
  db.prepare('DELETE FROM reports WHERE profile_id = ?1').bind(id),
  db.prepare('DELETE FROM profile_tags WHERE profile_id = ?1').bind(id),
  db.prepare('DELETE FROM profile_versions WHERE profile_id = ?1').bind(id),
  db.prepare('DELETE FROM profiles WHERE id = ?1').bind(id),
];

async function mineDelete(request, env, deps) {
  const { row } = await mineProfile(request, env, deps, 'mineDeleteOwner', { writable: false });
  await env.DB.batch(wipe(env.DB, row.id));
  return json({ ok: true });
}

// ---------------------------------------------------------------- the site owner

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
  const st = ['pending', 'approved', 'hidden', 'rejected'].includes(status) ? status : 'pending';
  const { results } = await env.DB.prepare(
    `SELECT ${COLS} FROM profiles WHERE status = ?1 ORDER BY ${st === 'hidden' ? 'decided_at' : 'created_at'} DESC, id DESC LIMIT 100`,
  ).bind(st).all();
  const counts = new Map();
  if (results.length) {
    const rep = await env.DB.prepare(
      `SELECT profile_id, reason, reviewed, COUNT(*) AS n FROM reports WHERE profile_id IN (${results.map((_, i) => `?${i + 1}`).join(',')}) GROUP BY profile_id, reason, reviewed`,
    ).bind(...results.map((r) => r.id)).all();
    for (const r of rep.results) {
      const c = counts.get(r.profile_id) || { open: 0, total: 0, reasons: { name: 0, sound: 0, spam: 0 } };
      c.total += r.n;
      if (!r.reviewed) { c.open += r.n; c.reasons[r.reason] += r.n; }
      counts.set(r.profile_id, c);
    }
  }
  const empty = () => ({ open: 0, total: 0, reasons: { name: 0, sound: 0, spam: 0 } });
  return json({ status: st, profiles: results.map((r) => ({ ...rowToProfile(r), reports: counts.get(r.id) || empty() })) });
}

async function adminDecide(request, env, deps) {
  sameOrigin(request);
  const now = await adminAuth(request, env, deps);
  const body = await readJson(request);
  const id = typeof body.id === 'string' ? body.id : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That profile id is not valid.');
  const action = body.action;
  if (!['approve', 'reject', 'restore', 'delete'].includes(action)) throw new Refusal(400, 'bad_action', 'Choose approve, reject, restore or delete.');
  const exists = await env.DB.prepare('SELECT status FROM profiles WHERE id = ?1').bind(id).first();
  if (!exists) throw new Refusal(404, 'not_found', 'There is no such profile.');
  if (action === 'delete') {
    await env.DB.batch(wipe(env.DB, id));
    return json({ id, status: 'deleted' });
  }
  if (action === 'restore' && exists.status !== 'hidden') throw new Refusal(409, 'not_hidden', 'That profile is not hidden.');
  const status = action === 'reject' ? 'rejected' : 'approved';
  try {
    const statements = [env.DB.prepare('UPDATE profiles SET status = ?1, decided_at = ?2, restored = CASE WHEN status = \'hidden\' AND ?1 = \'approved\' THEN 1 ELSE restored END WHERE id = ?3').bind(status, now, id)];
    // The reports that hid it are looked at now: only reports from here on count towards hiding it again.
    if (status === 'approved') statements.push(env.DB.prepare('UPDATE reports SET reviewed = 1 WHERE profile_id = ?1').bind(id));
    await env.DB.batch(statements);
  } catch (e) {
    if (isUnique(e)) throw new Refusal(409, 'duplicate', 'Another copy of that curve is already live.');
    throw e;
  }
  return json({ id, status });
}

// ---------------------------------------------------------------- "Test my headphones"

export const TEST_DAY = 1000;    // new results the whole site takes in a day, so a flood can't fill the database
export const TEST_KEEP = 550;    // days a result is kept, about 18 months
export const MAX_NEW_MODELS = 200; // models waiting for the owner
const BAD_RESULT = 'That test result is not complete, so it was not saved.';

/** The model is part of the code, so the database doesn't show which headphones belong to the same person. */
const testerOf = async (env, key, install) => hmacHex(await derive(env.LIBRARY_SECRET, 'test'), `${key}|${install}`);

/** Counts one model again from its rows. Always the whole count and never "plus one", so two at once can't drift. */
const recount = (db, key, day) => db.prepare(`UPDATE headphone_models SET
  testers  = (SELECT COUNT(*) FROM headphone_tests WHERE model_key = ?1),
  answered = (SELECT COUNT(*) FROM headphone_tests WHERE model_key = ?1 AND look_ok = 1),
  tried    = (SELECT COUNT(*) FROM headphone_tests WHERE model_key = ?1 AND guided <> ''),
  worked   = (SELECT COUNT(*) FROM headphone_tests WHERE model_key = ?1 AND guided = 'yes'),
  parts    = COALESCE((SELECT json_group_object(p, n) FROM (SELECT j.value AS p, COUNT(*) AS n FROM headphone_tests t, json_each(t.works) j WHERE t.model_key = ?1 GROUP BY j.value)), '{}'),
  systems  = COALESCE((SELECT json_group_object(s, n) FROM (SELECT system AS s, COUNT(*) AS n FROM headphone_tests WHERE model_key = ?1 GROUP BY system)), '{}'),
  updated_day = ?2 WHERE key = ?1`).bind(key, day);
const dropEmptyNew = (db, key) => db.prepare("DELETE FROM headphone_models WHERE key = ?1 AND status = 'new' AND testers = 0").bind(key);

async function submitTest(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const r = readResult(await readJson(request));
  if (!r) throw new Refusal(400, 'bad_result', BAD_RESULT);
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'test', now);
  const db = env.DB;
  const tester = await testerOf(env, r.key, r.install);
  const mark = await rateKey(env, `${day}|test-once|${r.key}|${ip}`);
  const [mine, sameAddress, model] = await Promise.all([
    db.prepare('SELECT id FROM headphone_tests WHERE model_key = ?1 AND tester = ?2').bind(r.key, tester).first(),
    db.prepare('SELECT 1 AS ok FROM rate_hits WHERE key = ?1').bind(mark).first(),
    db.prepare('SELECT status, testers, tried, worked FROM headphone_models WHERE key = ?1').bind(r.key).first(),
  ]);
  // The answer never says that a model is blocked. A second person on the same connection is told their result was not counted today.
  if (model && model.status === 'blocked') return json({ ok: true, counted: false });
  if (!mine && sameAddress) return json({ ok: true, counted: false });
  if (!mine) {
    const { n } = await db.prepare('SELECT COUNT(*) AS n FROM headphone_tests WHERE day = ?1').bind(day).first();
    if (n >= TEST_DAY) throw new Refusal(503, 'busy', 'Too many results today. Please try again tomorrow.');
    if (!model && !r.known) {
      const waiting = await db.prepare("SELECT COUNT(*) AS n FROM headphone_models WHERE status = 'new'").first();
      if (waiting.n >= MAX_NEW_MODELS) throw new Refusal(503, 'busy', 'Too many new models are waiting. Please try again later.');
      await rateLimit(env, request, 'testNew', now);
    }
  }
  // The odd ones the owner should look at. They count like any other result until the owner removes them. Matching ones are not
  // flagged, but the model waits for the owner before the public list says more than a number (waitingStep).
  const differs = model && model.tried >= 3 && r.guided && (r.guided === 'yes' ? model.worked < model.tried * 0.5 : model.worked > model.tried * 0.5);
  const flag = r.notBack ? 'not_back' : !r.known && (!model || model.status === 'new') ? 'new' : differs ? 'differs' : '';
  const values = [r.key, tester, r.system, r.app, r.firmware, r.reads, r.answered, JSON.stringify(r.works), JSON.stringify(r.missing), JSON.stringify(r.tries), r.lookOk ? 1 : 0, r.guided, flag, day];
  // Results past their date go when a new one arrives, a few models at a time, and those models are counted again.
  const old = (await db.prepare('SELECT DISTINCT model_key FROM headphone_tests WHERE day < ?1 LIMIT 5').bind(day - TEST_KEEP).all()).results.map((x) => x.model_key);
  const statements = [
    db.prepare('INSERT OR IGNORE INTO headphone_models (key, maker, model, status) VALUES (?1, ?2, ?3, ?4)').bind(r.key, r.maker, r.model, r.known ? 'live' : 'new'),
  ];
  if (mine) {
    statements.push(db.prepare('UPDATE headphone_tests SET system = ?3, app = ?4, firmware = ?5, reads = ?6, answered = ?7, works = ?8, missing = ?9, tries = ?10, look_ok = ?11, guided = ?12, flag = ?13, day = ?14 WHERE model_key = ?1 AND tester = ?2').bind(...values));
  } else {
    // As in vote(): the address claims its place for the day first, and the row goes in only if that worked.
    statements.push(
      db.prepare('INSERT OR IGNORE INTO rate_hits (key, expires_at, count) VALUES (?1, ?2, 1)').bind(mark, (day + 2) * 86400),
      db.prepare(`INSERT OR IGNORE INTO headphone_tests (model_key, tester, system, app, firmware, reads, answered, works, missing, tries, look_ok, guided, flag, day, id)
        SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15 WHERE changes() > 0`).bind(...values, randomId()),
    );
  }
  const place = statements.length - 1;
  if (old.length) statements.push(db.prepare(`DELETE FROM headphone_tests WHERE day < ?1 AND model_key IN (${old.map((_, i) => `?${i + 2}`).join(',')})`).bind(day - TEST_KEEP, ...old));
  for (const key of new Set([r.key, ...old])) statements.push(recount(db, key, day), dropEmptyNew(db, key));
  statements.push(db.prepare('SELECT status, testers FROM headphone_models WHERE key = ?1').bind(r.key));
  const done = await db.batch(statements);
  const after = done[done.length - 1].results[0];
  const counted = (done[place].meta?.changes ?? 0) > 0;
  return json({ ok: true, counted, ...(after && after.status === 'live' ? { testers: after.testers, needed: NEED } : { waiting: true }) });
}

async function removeTest(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const who = readWho((await readJson(request)) || {});
  if (!who) throw new Refusal(400, 'bad_result', 'That is not a test result I can look for.');
  const now = Math.floor(deps.now() / 1000);
  const { ip, day } = await rateLimit(env, request, 'testRemove', now);
  const mark = await rateKey(env, `${day}|test-once|${who.key}|${ip}`);
  const tester = await testerOf(env, who.key, who.install);
  // The answer is the same whether there was one or not. The address's place for today is freed only if a result of today really went.
  await env.DB.batch([
    env.DB.prepare('DELETE FROM rate_hits WHERE key = ?1 AND EXISTS (SELECT 1 FROM headphone_tests WHERE model_key = ?2 AND tester = ?3 AND day = ?4)').bind(mark, who.key, tester, day),
    env.DB.prepare('DELETE FROM headphone_tests WHERE model_key = ?1 AND tester = ?2').bind(who.key, tester),
    recount(env.DB, who.key, day),
    dropEmptyNew(env.DB, who.key),
  ]);
  return json({ ok: true });
}

const jsonOr = (text, other) => { try { return JSON.parse(text); } catch { return other; } };

async function listTests(request, env) {
  if (!env.DB) throw new Refusal(503, 'not_set_up', 'The library is not set up yet.');
  const { results } = await env.DB.prepare("SELECT key, maker, model, shown, testers, answered, tried, worked, parts, systems FROM headphone_models WHERE status = 'live' AND testers > 0 ORDER BY testers DESC, key LIMIT 500").all();
  const models = results.map((m) => {
    const state = publicState(m), agreed = state !== 'testing';
    // Which systems people used stays out until there are enough of them that it says nothing about one person.
    return {
      key: m.key, maker: m.maker, model: m.model, state, testers: m.testers, tried: m.tried, worked: m.worked,
      parts: agreed ? agreedParts(jsonOr(m.parts, {}), m.testers) : [], systems: m.testers >= NEED ? jsonOr(m.systems, {}) : {},
    };
  });
  return etagged(request, JSON.stringify({ needed: NEED, models }), 300);
}

const MODEL_KEY_RE = /^[a-z]{2,20}:[a-z0-9]{2,300}$/;
const TEST_COLUMNS = `t.id, t.flag, t.system, t.app, t.firmware, t.reads, t.answered, t.works, t.missing, t.tries, t.day, m.key, m.maker, m.model, m.status, m.testers, m.tried, m.worked
  FROM headphone_tests t JOIN headphone_models m ON m.key = t.model_key`;
const testRows = (results) => results.map((r) => ({ ...r, works: jsonOr(r.works, []), missing: jsonOr(r.missing, []), tries: jsonOr(r.tries, []) }));

/** Every model with what is waiting on it, and the odd results. With ?model= it is every result for that one model, so matching fakes can be seen too. */
async function adminTests(request, env, deps) {
  await adminAuth(request, env, deps);
  const key = new URL(request.url).searchParams.get('model');
  if (key !== null) {
    if (!MODEL_KEY_RE.test(key)) throw new Refusal(400, 'bad_model', 'That model is not valid.');
    const { results } = await env.DB.prepare(`SELECT ${TEST_COLUMNS} WHERE t.model_key = ?1 ORDER BY t.day DESC, t.id LIMIT 500`).bind(key).all();
    return json({ tests: testRows(results) });
  }
  const [flagged, models] = await env.DB.batch([
    env.DB.prepare(`SELECT ${TEST_COLUMNS} WHERE t.flag <> '' AND m.status <> 'blocked' ORDER BY t.day DESC, t.id LIMIT 100`),
    env.DB.prepare("SELECT key, maker, model, status, shown, testers, answered, tried, worked FROM headphone_models WHERE testers > 0 OR status = 'blocked' ORDER BY testers DESC, key LIMIT 1000"),
  ]);
  return json({
    tests: testRows(flagged.results),
    models: models.results.map((m) => ({ ...m, state: stateOf(m), waiting: m.status === 'live' ? waitingStep(m) : '' })),
  });
}

/**
 * A result ({id}): ok, it is fine (and a new model joins the public list), or remove, this one goes.
 * A model ({key}): show, the public list may say the step named in `state`; block, it is hidden and takes no more, its results are
 * kept so this can be undone; unblock.
 */
async function decideTest(request, env, deps) {
  sameOrigin(request);
  const now = await adminAuth(request, env, deps);
  const body = await readJson(request);
  const db = env.DB, day = Math.floor(now / 86400), { action } = body;
  const modelOf = (key) => db.prepare('SELECT key, maker, model, status, shown, testers, answered, tried, worked FROM headphone_models WHERE key = ?1').bind(key).first();
  if (body.key !== undefined) {
    if (typeof body.key !== 'string' || !MODEL_KEY_RE.test(body.key)) throw new Refusal(400, 'bad_model', 'That model is not valid.');
    if (!['show', 'block', 'unblock'].includes(action)) throw new Refusal(400, 'bad_action', 'Choose show, block or unblock.');
    const m = await modelOf(body.key);
    if (!m) throw new Refusal(404, 'not_found', 'There is no such model.');
    if (action === 'show') {
      // The step the owner saw has to be the step the counts give now.
      if (m.status !== 'live' || !waitingStep(m) || body.state !== waitingStep(m)) throw new Refusal(409, 'changed', 'The results have changed. Please look again.');
      await db.prepare('UPDATE headphone_models SET shown = ?2 WHERE key = ?1').bind(m.key, body.state).run();
    } else if (action === 'block') {
      await db.prepare("UPDATE headphone_models SET status = 'blocked', shown = '' WHERE key = ?1").bind(m.key).run();
    } else if (m.status === 'blocked') {
      // A name that isn't in the app's own list goes back to waiting, with its results flagged again.
      const status = knownModel(m.key) ? 'live' : 'new';
      await db.batch([
        db.prepare('UPDATE headphone_models SET status = ?2 WHERE key = ?1').bind(m.key, status),
        ...(status === 'new' ? [db.prepare("UPDATE headphone_tests SET flag = 'new' WHERE model_key = ?1 AND flag = ''").bind(m.key)] : []),
        dropEmptyNew(db, m.key),
      ]);
    }
    return json({ key: m.key, action });
  }
  const id = typeof body.id === 'string' ? body.id : '';
  if (!ID_RE.test(id)) throw new Refusal(400, 'bad_id', 'That result id is not valid.');
  if (!['ok', 'remove'].includes(action)) throw new Refusal(400, 'bad_action', 'Choose ok or remove.');
  const t = await db.prepare('SELECT model_key, flag FROM headphone_tests WHERE id = ?1').bind(id).first();
  if (!t) throw new Refusal(404, 'not_found', 'There is no such result.');
  const key = t.model_key;
  if (action === 'ok') {
    await db.batch([
      db.prepare("UPDATE headphone_models SET status = 'live' WHERE key = ?1 AND status = 'new'").bind(key),
      db.prepare("UPDATE headphone_tests SET flag = '' WHERE id = ?1 OR (model_key = ?2 AND flag = 'new')").bind(id, key),
    ]);
  } else {
    await db.batch([db.prepare('DELETE FROM headphone_tests WHERE id = ?1').bind(id), recount(db, key, day), dropEmptyNew(db, key)]);
    // Taking results out can undo a step the owner agreed to. The next five matching ones then need a fresh look.
    const m = await modelOf(key);
    if (m && m.shown && !['reads', 'works', 'mixed'].includes(stateOf(m))) await db.prepare("UPDATE headphone_models SET shown = '' WHERE key = ?1").bind(key).run();
  }
  return json({ id, action });
}

// ---------------------------------------------------------------- waiting list

const EMAIL_RE = /^[^\s@<>",;]+@[^\s@<>",;]+\.[^\s@<>",;]+$/;
export const WAITLIST_DAY = 500; // sign-ups the whole site takes in 24 hours, so a flood can't fill the database

/** Saves one sign-up. Joining twice changes nothing and answers the same, so the form never tells anyone who is on the list. */
async function joinWaitlist(request, env, deps) {
  sameOrigin(request);
  needSecret(env);
  const b = await readJson(request);
  const text = (v, max) => (typeof v === 'string' ? clean(v).slice(0, max) : '');
  if (text(b.web, 200)) return json({ ok: true }); // a hidden box only bots fill in
  const email = (typeof b.email === 'string' ? b.email.trim() : '').toLowerCase();
  if (email.length > 200 || !EMAIL_RE.test(email)) throw new Refusal(400, 'bad_email', 'Please check your email address.');
  const answers = [text(b.headphones, 100), text(b.now, 80), text(b.want, 80), text(b.held, 80), text(b.bud, 80)];
  if (answers.some((v) => !v)) throw new Refusal(400, 'missing', 'Please answer each question.');
  const now = Math.floor(deps.now() / 1000);
  await rateLimit(env, request, 'waitlist', now);
  const { n } = await env.DB.prepare('SELECT COUNT(*) AS n FROM waitlist WHERE created_at > ?1').bind(now - 86400).first();
  if (n >= WAITLIST_DAY) throw new Refusal(503, 'busy', 'The list is busy today. Please try again tomorrow.');
  await env.DB.prepare('INSERT INTO waitlist (email, headphones, q_now, q_want, q_held, q_budget, q_more, created_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT (email) DO NOTHING')
    .bind(email, ...answers, text(b.more, 1000), now).run();
  return json({ ok: true });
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
    if (path === '/api/library' && (m === 'GET' || m === 'HEAD')) return await front(request, deps, () => listLibrary(request, env, deps));
    if (path === '/api/library/makers' && (m === 'GET' || m === 'HEAD')) return await front(request, deps, () => makers(request, env));
    if (path === '/api/versions' && (m === 'GET' || m === 'HEAD')) return await front(request, deps, () => versions(request, env));
    if (path === '/api/vote' && m === 'POST') return await vote(request, env, deps);
    if (path === '/api/unvote' && m === 'POST') return await unvote(request, env, deps);
    if (path === '/api/report' && m === 'POST') return await report(request, env, deps);
    if (path === '/api/submit' && m === 'POST') return await submit(request, env, deps);
    if (path === '/api/mine/edit' && m === 'POST') return await mineEdit(request, env, deps);
    if (path === '/api/mine/version' && m === 'POST') return await mineVersion(request, env, deps);
    if (path === '/api/mine/delete' && m === 'POST') return await mineDelete(request, env, deps);
    if (path === '/api/tests' && (m === 'GET' || m === 'HEAD')) return await front(request, deps, () => listTests(request, env));
    if (path === '/api/test' && m === 'POST') return await submitTest(request, env, deps);
    if (path === '/api/test/remove' && m === 'POST') return await removeTest(request, env, deps);
    if (path === '/api/admin/tests' && m === 'GET') return await adminTests(request, env, deps);
    if (path === '/api/admin/tests/decide' && m === 'POST') return await decideTest(request, env, deps);
    if (path === '/api/waitlist' && m === 'POST') return await joinWaitlist(request, env, deps);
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
