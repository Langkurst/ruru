// "Test my headphones": what a result may hold, and what the public list says about a model. No database and no network here.
// A result never becomes code or a setting. All it can do is move a count on the public list.

import { MODELS } from './models.mjs';
import { clean, hasProfanity, hasLink } from './text.mjs';

/** Different people whose results have to match before the list says anything stronger than "being tested". */
export const NEED = 5;
/** Of the people who gave an answer, the share that has to agree. */
export const AGREE = 0.8;
export const SYSTEMS = Object.freeze(['windows', 'macos', 'linux', 'android', 'iphone']);
/** The app's Feature names, in small letters. */
export const PARTS = Object.freeze(['battery', 'modes', 'noise', 'wind_block', 'immersive', 'equaliser', 'touch', 'shortcut', 'multipoint', 'self_voice',
  'auto_off', 'auto_play', 'auto_answer', 'voice_prompts', 'playback', 'devices', 'maker_settings', 'settings']);
export const TRIES = Object.freeze(['mode', 'bass', 'volume']);
export const HEARD = Object.freeze(['yes', 'no', 'skipped', 'refused']);
const FIELDS = ['v', 'install', 'maker', 'model', 'firmware', 'system', 'app', 'reads', 'answered', 'works', 'missing', 'tries'];
const INSTALL_RE = /^[A-Za-z0-9_-]{16,64}$/;

/** One name for a model however it is written: "Sony WH-1000XM5" and "wh-1000xm5" are both "wh1000xm5". */
export function modelSlug(maker, model) {
  let s = String(model).toLowerCase();
  const m = maker.toLowerCase();
  if (s.startsWith(m + ' ')) s = s.slice(m.length + 1);
  return s.replace(/\+/g, 'plus').replace(/\(1st gen(eration)?\)/g, '').replace(/[^a-z0-9]/g, '');
}
export const modelKey = (maker, model) => `${maker.toLowerCase()}:${modelSlug(maker, model)}`;

const KNOWN = new Map(Object.entries(MODELS).flatMap(([maker, list]) => list.map((model) => [modelKey(maker, model), { maker, model }])));
export const knownModel = (key) => KNOWN.get(key) || null;

const only = (list, allowed) => Array.isArray(list) && list.length <= allowed.length && new Set(list).size === list.length && list.every((x) => typeof x === 'string' && allowed.includes(x));
const whole = (n, max) => Number.isInteger(n) && n >= 0 && n <= max;

/** Reads who and which model out of a request; null when either is not usable. */
export function readWho(b) {
  if (typeof b.install !== 'string' || !INSTALL_RE.test(b.install)) return null;
  const maker = typeof b.maker === 'string' && Object.hasOwn(MODELS, b.maker) ? b.maker : '';
  const model = typeof b.model === 'string' ? b.model : '';
  if (!maker || model !== clean(model) || !/^[A-Za-z0-9][A-Za-z0-9 .,+()/&-]{1,59}$/.test(model)) return null;
  const key = modelKey(maker, model);
  if (key.length < maker.length + 3) return null;
  const known = knownModel(key);
  // Twelve hex digits in a row could be a Bluetooth address, and a long run of digits a serial number: neither belongs in a model name.
  if (!known && (hasProfanity(model) || hasLink(model) || /[0-9a-f]{12}|\d{7}/i.test(model.replace(/[^A-Za-z0-9]/g, '')))) return null;
  return { install: b.install, key, maker, model: known ? known.model : model, known: !!known };
}

/** A firmware version, or '' when it holds something that could be a Bluetooth address or a serial number. The "+g1a2b3c4" build code at the end is fine. */
export function safeFirmware(text) {
  const s = text.replace(/\+g[0-9a-f]{7,10}$/i, '');
  return /[0-9a-f]{12}|\d{7}|([0-9a-f]{2}[-._]){5}[0-9a-f]{2}/i.test(s) ? '' : text;
}

/**
 * Checks a whole result. Every field has a fixed shape, there is no free text beside the model name, and a field nobody
 * expects refuses the lot. Returns null when anything is off.
 */
export function readResult(b) {
  if (!b || typeof b !== 'object' || Array.isArray(b)) return null;
  const keys = Object.keys(b);
  if (keys.length !== FIELDS.length || !FIELDS.every((k) => Object.hasOwn(b, k)) || b.v !== 1) return null;
  const who = readWho(b);
  if (!who || !SYSTEMS.includes(b.system)) return null;
  if (typeof b.app !== 'string' || !/^\d{1,3}\.\d{1,3}(\.\d{1,3})?$/.test(b.app)) return null;
  if (typeof b.firmware !== 'string' || !/^(|\d[0-9A-Za-z.+_-]{0,23})$/.test(b.firmware)) return null;
  if (!whole(b.reads, 300) || !whole(b.answered, b.reads)) return null;
  if (!only(b.works, PARTS) || !only(b.missing, PARTS) || b.works.some((p) => b.missing.includes(p))) return null;
  if (!Array.isArray(b.tries) || b.tries.length > TRIES.length || new Set(b.tries.map((t) => t && t.what)).size !== b.tries.length) return null;
  for (const t of b.tries) {
    if (!t || typeof t !== 'object' || Object.keys(t).sort().join() !== 'back,heard,what') return null;
    if (!TRIES.includes(t.what) || !HEARD.includes(t.heard) || typeof t.back !== 'boolean') return null;
  }
  const lookOk = b.answered > 0 || b.works.length > 0;
  // Nothing can have been heard to change on headphones that never answered.
  if (!lookOk && b.tries.some((t) => t.heard === 'yes')) return null;
  const guided = b.tries.some((t) => t.heard === 'no' || t.heard === 'refused' || !t.back) ? 'no' : b.tries.some((t) => t.heard === 'yes') ? 'yes' : '';
  return {
    ...who, system: b.system, app: b.app, firmware: safeFirmware(b.firmware), reads: b.reads, answered: b.answered,
    works: b.works, missing: b.missing, tries: b.tries.map(({ what, heard, back }) => ({ what, heard, back })),
    lookOk, guided, notBack: b.tries.some((t) => !t.back),
  };
}

const agreed = (yes, all) => yes >= NEED && yes >= all * AGREE;

/**
 * What the public list says, from counts alone:
 *   none     nobody yet
 *   testing  some results, not NEED matching ones yet
 *   mixed    enough people, but their results don't match
 *   reads    NEED people's headphones answered; changing settings not confirmed yet
 *   works    and NEED people changed settings and heard them change
 */
export function stateOf({ testers = 0, answered = 0, tried = 0, worked = 0 }) {
  if (!testers) return 'none';
  if (testers < NEED) return 'testing';
  if (!agreed(answered, testers)) return testers - answered >= 2 && answered < testers * AGREE ? 'mixed' : 'testing';
  if (agreed(worked, tried)) return 'works';
  if (tried >= NEED && worked < tried * AGREE) return 'mixed';
  return 'reads';
}

const CLAIMS = ['reads', 'works', 'mixed'];
/**
 * The step the owner still has to agree to before the list may say it, or ''. Five matching results can come from one person who
 * makes up ids, so the counts alone never put "Connects", "Works" or "Mixed" on the public page.
 */
export function waitingStep(m) {
  const now = stateOf(m);
  return CLAIMS.includes(now) && now !== m.shown && !(now === 'reads' && m.shown === 'works') ? now : '';
}
/** What the public list says: the counts, held at "testing" (or at "reads" once that is agreed) until the owner has agreed. Falling back needs nobody. */
export function publicState(m) {
  const step = waitingStep(m);
  return !step ? stateOf(m) : step === 'works' && m.shown === 'reads' ? 'reads' : 'testing';
}

/** The parts of a model that enough people's results agree on. */
export function agreedParts(parts, testers) {
  return PARTS.filter((p) => agreed(Number(parts[p]) || 0, testers));
}
