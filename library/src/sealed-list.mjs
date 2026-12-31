// Takes one locked sign-up and saves it. It never sees the email address or the answers: those are locked in the visitor's
// browser by seal.js, and the private keys that open them are not on this site. No libraries needed.
//
//   import { joinSealed } from './sealed-list.mjs';
//   export const onRequestPost = ({ request, env }) => joinSealed(request, env, { list: 'ruru' });
//
// env.DB            the D1 database with the tables in schema.sql
// env.LIST_SECRET   32 or more random characters (or pass opts.secret)
// opts.turnstile    true makes Cloudflare Turnstile required; needs env.TURNSTILE_SECRET
//                   'prefer' asks for it but still lets in a few sign-ups a day without it (LIMITS.uncheckedSiteDay for each list),
//                   so a person whose browser can't load the check can still join; with no TURNSTILE_SECRET it asks for nothing
// Every refusal is safe to show, and joining twice gives the same answer as joining once.
export const LIMITS = Object.freeze({ perVisitorDay: 5, perSiteDay: 500, uncheckedSiteDay: 20, keepDays: 550, maxBody: 24000 });
const DAY = 86400000, enc = new TextEncoder();
const HEAD = 'age-encryption.org/v1\n';
const B64 = /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;
const reply = (status, body) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', 'referrer-policy': 'no-referrer' } });

async function scramble(secret, purpose, text) {
  const key = await crypto.subtle.importKey('raw', enc.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  const sig = await crypto.subtle.sign('HMAC', key, enc.encode(`${purpose}|${text}`));
  return [...new Uint8Array(sig)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** One connection: an IPv4 address whole, an IPv6 address cut to its /64 (one home or server gets a whole /64). */
export function connection(ip) {
  const a = String(ip || 'local').toLowerCase();
  const v4 = a.match(/^::(?:ffff:)?(\d+\.\d+\.\d+\.\d+)$/);
  if (v4) return v4[1];
  if (!a.includes(':')) return a;
  const [head, tail] = a.split('::').map((h) => (h ? h.split(':') : []));
  const all = tail ? [...head, ...Array(Math.max(0, 8 - head.length - tail.length)).fill('0'), ...tail] : head;
  return all.slice(0, 4).map((h) => h.replace(/^0+(?=.)/, '')).join(':');
}

/** Cloudflare's published test secrets pass or fail every answer, so they only count on a local test server. */
const TEST_SECRET = /^[0-9]x0{20,}AA$/;
const LOCAL = /^(localhost|127\.0\.0\.1|\[::1\])$|\.localhost$/;

async function isPerson(request, env, token, doFetch) {
  if (typeof token !== 'string' || !token || token.length > 2048) return false;
  if (TEST_SECRET.test(env.TURNSTILE_SECRET) && !LOCAL.test(new URL(request.url).hostname)) return false;
  try {
    const r = await doFetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', { method: 'POST', body: new URLSearchParams({ secret: env.TURNSTILE_SECRET, response: token }) });
    const out = await r.json();
    return out.success === true && (out.hostname === new URL(request.url).hostname || TEST_SECRET.test(env.TURNSTILE_SECRET));
  } catch { return false; }
}

export async function joinSealed(request, env, opts) {
  const now = opts.now ?? Date.now(), secret = opts.secret ?? env.LIST_SECRET, db = env.DB, list = opts.list;
  if (request.headers.get('origin') !== new URL(request.url).origin) return reply(403, { error: 'origin' });
  const ask = opts.turnstile === 'prefer' ? (env.TURNSTILE_SECRET ? 'prefer' : '') : opts.turnstile ? 'must' : '';
  if (!db || typeof secret !== 'string' || secret.length < 32 || (ask === 'must' && !env.TURNSTILE_SECRET)) return reply(423, { error: 'closed' });
  if (!(request.headers.get('content-type') || '').startsWith('application/json')) return reply(415, { error: 'json' });
  if (Number(request.headers.get('content-length') || 0) > LIMITS.maxBody) return reply(413, { error: 'too_big' });
  const raw = await request.text();
  if (raw.length > LIMITS.maxBody) return reply(413, { error: 'too_big' });
  let b;
  try { b = JSON.parse(raw); } catch { return reply(400, { error: 'json' }); }
  if (!b || typeof b !== 'object') return reply(400, { error: 'json' });
  if (b.web) return reply(200, { ok: true }); // a hidden box only bots fill in
  if (typeof b.box !== 'string' || !B64.test(b.box) || !b.box.startsWith(btoa(HEAD).slice(0, 28)) || b.box.length < 2000) return reply(400, { error: 'box' });
  if (typeof b.tag !== 'string' || b.tag.length !== 44 || !B64.test(b.tag)) return reply(400, { error: 'tag' });

  const day = Math.floor(now / DAY);
  const who = await scramble(secret, 'visitor', `${list}|${day}|${connection(request.headers.get('cf-connecting-ip'))}`);
  const seen = await db.prepare('SELECT count FROM sealed_hits WHERE who = ?1').bind(who).first();
  if (seen && seen.count >= LIMITS.perVisitorDay) return reply(429, { error: 'too_many' });
  const { n } = await db.prepare('SELECT COUNT(*) AS n FROM sealed_list WHERE list = ?1 AND day = ?2').bind(list, day).first();
  if (n >= LIMITS.perSiteDay) return reply(503, { error: 'busy' });
  const passed = ask ? await isPerson(request, env, b.turnstile, opts.fetch ?? fetch) : true;
  if (ask === 'must' && !passed) return reply(400, { error: 'check' });
  // Sign-ups that did not pass the check share a small daily allowance, kept as one more counter row for the list.
  const open = passed ? '' : await scramble(secret, 'unchecked', `${list}|${day}`);
  if (open && ((await db.prepare('SELECT count FROM sealed_hits WHERE who = ?1').bind(open).first())?.count ?? 0) >= LIMITS.uncheckedSiteDay) return reply(400, { error: 'check' });

  const hit = await db.prepare('INSERT INTO sealed_hits (who, day, count) VALUES (?1, ?2, 1) ON CONFLICT (who) DO UPDATE SET count = count + 1 RETURNING count').bind(who, day).first();
  if (hit.count > LIMITS.perVisitorDay) return reply(429, { error: 'too_many' }); // two at once
  if (open && (await db.prepare('INSERT INTO sealed_hits (who, day, count) VALUES (?1, ?2, 1) ON CONFLICT (who) DO UPDATE SET count = count + 1 RETURNING count').bind(open, day).first()).count > LIMITS.uncheckedSiteDay) return reply(400, { error: 'check' });
  await db.batch([
    db.prepare('DELETE FROM sealed_hits WHERE day < ?1').bind(day),
    db.prepare('DELETE FROM sealed_list WHERE day < ?1').bind(day - LIMITS.keepDays),
    db.prepare('INSERT INTO sealed_list (id, list, tag, box, day) VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT (list, tag) DO NOTHING')
      .bind(crypto.randomUUID(), list, await scramble(secret, 'same', `${list}|${b.tag}`), b.box, day),
  ]);
  return reply(200, { ok: true });
}
