// Copied from library/src/eqcore.mjs by site-src/build.mjs. Do not edit here.
// The Ruru equaliser profile rules in one module: reading a .ruru-eq file or a RURU-EQ1 code the same
// way core/dsp EqProfile.kt does, the safety rule, the frequency response (for the curve preview) and
// writing a code back. Plain ES module with no imports, so the server (Pages Functions), the website
// (copied to site/eq/eqcore.js by site-src/build.mjs) and the tests all run the very same code.
//
// Kept in step with Kotlin: ProEq limits, EqProfileCodec.parse, Biquad (RBJ cookbook, 48 kHz).

export const FORMAT = 'ruru-eq';
export const VERSION = 1;
export const CODE_PREFIX = 'RURU-EQ1:';
export const MAX_TEXT_LENGTH = 16 * 1024;
export const MAX_VERSION_LENGTH = 24;
export const MAX_MAKER_LENGTH = 60;
export const MAX_NAME_LENGTH = 40; // PresetStore.MAX_NAME_LENGTH

export const LIMITS = Object.freeze({
  MIN_GAIN_DB: -12, MAX_GAIN_DB: 12, MIN_Q: 0.1, MAX_Q: 10,
  MIN_FREQUENCY_HZ: 20, MAX_FREQUENCY_HZ: 20000, MIN_PREAMP_DB: -30, MAX_PREAMP_DB: 0, MAX_BANDS: 20,
  DEVICE_MIN: -10, DEVICE_MAX: 10, GRAPHIC_Q: 1.41,
});
/** How far above 0 dB the loudest point may sit: the preamp is written to 0.1 dB, so half of that. */
export const PEAK_SLACK_DB = 0.05;
export const SAMPLE_RATE = 48000;

/** Refusal reasons, the same names as EqProfileError in Kotlin. */
export const E = Object.freeze({
  NOT_A_PROFILE: 'NOT_A_PROFILE', NEWER_VERSION: 'NEWER_VERSION', TOO_BIG: 'TOO_BIG',
  TOO_MANY_BANDS: 'TOO_MANY_BANDS', OUT_OF_RANGE: 'OUT_OF_RANGE', DAMAGED: 'DAMAGED',
});

const BOM = String.fromCharCode(0xfeff);
const refused = (error) => ({ ok: false, error });
const isNum = (v) => typeof v === 'number' && Number.isFinite(v);
const isControl = (c) => c <= 0x1f || (c >= 0x7f && c <= 0x9f);
const hasControl = (s) => { for (let i = 0; i < s.length; i++) if (isControl(s.charCodeAt(i))) return true; return false; };

/** Text of a JSON field: {value} (null when missing or blank), or null when the wrong type, odd or too long. */
function text(o, key, max) {
  const e = o[key];
  if (e === undefined || e === null) return { value: null };
  if (typeof e !== 'string') return null;
  const t = e.trim();
  if (t.length > max || hasControl(t)) return null;
  return { value: t === '' ? null : t };
}

function base64UrlToBytes(body) {
  // Same as Kotlin Base64.UrlSafe with optional padding: a length of 1 mod 4 is invalid.
  const stripped = body.replace(/=+$/, '');
  if (/=/.test(stripped) || stripped.length % 4 === 1) return null;
  try {
    const bin = atob(stripped.replace(/-/g, '+').replace(/_/g, '/'));
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  } catch { return null; }
}

export function bytesToBase64Url(bytes) {
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Reads a file's text or a code. Never throws. Returns {ok:true, profile} or {ok:false, error}. */
export function parse(input) {
  try {
    const t = String(input ?? '').trim().replace(BOM, '').trim();
    if (t.length > MAX_TEXT_LENGTH) return refused(E.TOO_BIG);
    if (t.slice(0, 7).toUpperCase() === 'RURU-EQ') return parseCode(t);
    if (t.startsWith('{')) return parseJson(t);
    return refused(E.NOT_A_PROFILE);
  } catch { return refused(E.DAMAGED); }
}

function parseCode(code) {
  const compact = code.replace(/\s+/g, '');
  const colon = compact.indexOf(':');
  if (colon < 0) return refused(E.NOT_A_PROFILE);
  const digits = compact.slice(7, colon);
  if (!/^[0-9]{1,6}$/.test(digits)) return refused(E.NOT_A_PROFILE);
  const version = parseInt(digits, 10);
  if (version !== VERSION) return refused(version > VERSION ? E.NEWER_VERSION : E.NOT_A_PROFILE);
  const body = compact.slice(colon + 1);
  if (body === '' || !/^[A-Za-z0-9\-_=]+$/.test(body)) return refused(E.DAMAGED);
  const bytes = base64UrlToBytes(body);
  if (!bytes) return refused(E.DAMAGED);
  if (bytes.length > MAX_TEXT_LENGTH) return refused(E.TOO_BIG);
  let json;
  try { json = new TextDecoder('utf-8', { fatal: true }).decode(bytes); } catch { return refused(E.DAMAGED); }
  return parseJson(json);
}

function parseJson(json) {
  let root;
  try { root = JSON.parse(json); } catch { return refused(E.NOT_A_PROFILE); }
  if (root === null || typeof root !== 'object' || Array.isArray(root)) return refused(E.NOT_A_PROFILE);
  if (root.format !== FORMAT) return refused(E.NOT_A_PROFILE);
  const v = root.version;
  if (!isNum(v) || v !== Math.floor(v) || Math.abs(v) >= 1e6) return refused(E.DAMAGED);
  if (v > VERSION) return refused(E.NEWER_VERSION);
  if (v !== VERSION) return refused(E.DAMAGED);

  const name = text(root, 'name', MAX_NAME_LENGTH); if (!name) return refused(E.OUT_OF_RANGE);
  const app = text(root, 'app', MAX_VERSION_LENGTH); if (!app) return refused(E.OUT_OF_RANGE);
  const maker = text(root, 'maker', MAX_MAKER_LENGTH); if (!maker) return refused(E.OUT_OF_RANGE);
  const model = text(root, 'model', MAX_MAKER_LENGTH); if (!model) return refused(E.OUT_OF_RANGE);

  const device = root.device, bands = root.bands;
  let curve;
  if (device !== undefined && bands !== undefined) return refused(E.DAMAGED);
  if (device !== undefined) {
    if (device === null || typeof device !== 'object' || Array.isArray(device)) return refused(E.DAMAGED);
    const vals = [];
    for (const k of ['bass', 'mid', 'treble']) {
      const x = device[k];
      if (!isNum(x)) return refused(E.DAMAGED);
      if (x !== Math.floor(x) || x < LIMITS.DEVICE_MIN || x > LIMITS.DEVICE_MAX) return refused(E.OUT_OF_RANGE);
      vals.push(x);
    }
    curve = { kind: 'device', bass: vals[0], mid: vals[1], treble: vals[2] };
  } else if (bands !== undefined) {
    if (!Array.isArray(bands)) return refused(E.DAMAGED);
    if (bands.length > LIMITS.MAX_BANDS) return refused(E.TOO_MANY_BANDS);
    let preamp = 0;
    if (root.preamp !== undefined) { if (!isNum(root.preamp)) return refused(E.DAMAGED); preamp = root.preamp; }
    if (preamp < LIMITS.MIN_PREAMP_DB || preamp > LIMITS.MAX_PREAMP_DB) return refused(E.OUT_OF_RANGE);
    const out = [];
    for (const o of bands) {
      if (o === null || typeof o !== 'object' || Array.isArray(o)) return refused(E.DAMAGED);
      const type = { peak: 'peak', low_shelf: 'low_shelf', high_shelf: 'high_shelf' }[typeof o.type === 'string' ? o.type : ''];
      if (!type) return refused(E.DAMAGED);
      const f = o.freq, g = o.gain;
      if (!isNum(f) || !isNum(g)) return refused(E.DAMAGED);
      let q = LIMITS.GRAPHIC_Q;
      if (o.q !== undefined) { if (!isNum(o.q)) return refused(E.DAMAGED); q = o.q; }
      let on = true;
      if (o.on !== undefined) { if (typeof o.on !== 'boolean') return refused(E.DAMAGED); on = o.on; }
      if (f < LIMITS.MIN_FREQUENCY_HZ || f > LIMITS.MAX_FREQUENCY_HZ) return refused(E.OUT_OF_RANGE);
      if (g < LIMITS.MIN_GAIN_DB || g > LIMITS.MAX_GAIN_DB) return refused(E.OUT_OF_RANGE);
      if (q < LIMITS.MIN_Q || q > LIMITS.MAX_Q) return refused(E.OUT_OF_RANGE);
      out.push({ type, freq: f, gain: g, q, on });
    }
    curve = { kind: 'parametric', preamp, bands: out };
  } else return refused(E.DAMAGED);
  return { ok: true, profile: { name: name.value, app: app.value, maker: maker.value, model: model.value, curve } };
}

// ---- writing (key order and number printing follow EqProfileCodec.encodeJson)

export function toJson(p) {
  const o = { format: FORMAT, version: VERSION };
  if (p.name) o.name = p.name;
  if (p.app) o.app = p.app;
  if (p.maker) o.maker = p.maker;
  if (p.model) o.model = p.model;
  const c = p.curve;
  if (c.kind === 'parametric') {
    o.preamp = c.preamp;
    o.bands = c.bands.map((b) => { const x = { type: b.type, freq: b.freq, gain: b.gain, q: b.q }; if (!b.on) x.on = false; return x; });
  } else o.device = { bass: c.bass, mid: c.mid, treble: c.treble };
  return JSON.stringify(o);
}
export const toCode = (p) => CODE_PREFIX + bytesToBase64Url(new TextEncoder().encode(toJson(p)));
export const toFileText = (p) => toJson(p) + '\n';

// ---- response (RBJ cookbook, as Biquad.kt)

function coeffs(type, f0, gainDb, q) {
  const fc = Math.min(Math.max(f0, 1), SAMPLE_RATE * 0.499);
  const qq = Math.max(q, 1e-3);
  const a = Math.pow(10, gainDb / 40);
  const w0 = 2 * Math.PI * fc / SAMPLE_RATE;
  const c = Math.cos(w0), s = Math.sin(w0), alpha = s / (2 * qq);
  let b0, b1, b2, a0, a1, a2;
  if (type === 'peak') {
    b0 = 1 + alpha * a; b1 = -2 * c; b2 = 1 - alpha * a; a0 = 1 + alpha / a; a1 = -2 * c; a2 = 1 - alpha / a;
  } else {
    const t = 2 * Math.sqrt(a) * alpha;
    if (type === 'low_shelf') {
      b0 = a * ((a + 1) - (a - 1) * c + t); b1 = 2 * a * ((a - 1) - (a + 1) * c); b2 = a * ((a + 1) - (a - 1) * c - t);
      a0 = (a + 1) + (a - 1) * c + t; a1 = -2 * ((a - 1) + (a + 1) * c); a2 = (a + 1) + (a - 1) * c - t;
    } else {
      b0 = a * ((a + 1) + (a - 1) * c + t); b1 = -2 * a * ((a - 1) + (a + 1) * c); b2 = a * ((a + 1) + (a - 1) * c - t);
      a0 = (a + 1) - (a - 1) * c + t; a1 = 2 * ((a - 1) - (a + 1) * c); a2 = (a + 1) - (a - 1) * c - t;
    }
  }
  return [b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0];
}

/** Bands (parametric, or the three stand-in bands of a device profile) that are switched on. */
export function activeBands(curve) {
  if (curve.kind === 'device') {
    return [
      { type: 'low_shelf', freq: 150, gain: curve.bass, q: 0.7, on: true },
      { type: 'peak', freq: 1000, gain: curve.mid, q: 0.7, on: true },
      { type: 'high_shelf', freq: 6000, gain: curve.treble, q: 0.7, on: true },
    ];
  }
  return curve.bands.filter((b) => b.on);
}

/** Log-spaced frequencies from fMin to fMax inclusive. */
export function logSpaced(n, fMin = 20, fMax = 20000) {
  const out = new Array(n), lo = Math.log(fMin), step = (Math.log(fMax) - lo) / (n - 1);
  for (let i = 0; i < n; i++) out[i] = Math.exp(lo + step * i);
  return out;
}

/** The summed response of [bands] (preamp not included) at each frequency, in dB. The trig for each frequency is done once. */
export function responseDb(bands, freqs) {
  const cs = bands.map((b) => coeffs(b.type, b.freq, b.gain, b.q));
  return freqs.map((f) => {
    const w = 2 * Math.PI * f / SAMPLE_RATE;
    const c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
    let sum = 0;
    for (const [b0, b1, b2, a1, a2] of cs) {
      const nr = b0 + b1 * c1 + b2 * c2, ni = -(b1 * s1 + b2 * s2);
      const dr = 1 + a1 * c1 + a2 * c2, di = -(a1 * s1 + a2 * s2);
      const num = nr * nr + ni * ni, den = dr * dr + di * di;
      sum += den <= 0 || num <= 0 ? (num <= 0 ? -200 : 200) : 10 * Math.log10(num / den);
    }
    return sum;
  });
}

/** Highest point of the curve with the preamp applied, over a fine grid plus every band's own centre. */
export function peakAfterPreampDb(curve, gridPoints = 2048) {
  const pre = curve.kind === 'parametric' ? curve.preamp : 0;
  const bands = activeBands(curve);
  if (!bands.length) return pre;
  const freqs = logSpaced(gridPoints).concat(bands.map((b) => b.freq));
  let peak = -Infinity;
  for (const g of responseDb(bands, freqs)) if (g > peak) peak = g;
  return peak + pre;
}

/** The library's safety rule: every band within -12..+12 dB, and the loudest point after the preamp at most 0 dB. */
export function checkSafety(curve, gridPoints = 2048) {
  if (curve.kind === 'parametric') {
    for (const b of curve.bands) if (b.gain < LIMITS.MIN_GAIN_DB || b.gain > LIMITS.MAX_GAIN_DB) return { ok: false, reason: 'band_gain', peakDb: NaN };
  }
  const peakDb = peakAfterPreampDb(curve, gridPoints);
  if (!(peakDb <= PEAK_SLACK_DB)) return { ok: false, reason: 'peak_above_zero', peakDb };
  return { ok: true, peakDb };
}

/**
 * What the library accepts from a code: it must parse, be a Pro EQ curve with at least one band switched on,
 * and pass the safety rule. Returns {ok:true, profile, peakDb} or {ok:false, error}.
 */
export function validateForLibrary(codeText, opts = {}) {
  const r = parse(codeText);
  if (!r.ok) return { ok: false, error: r.error };
  const c = r.profile.curve;
  if (c.kind !== 'parametric') return { ok: false, error: 'DEVICE_NOT_SUPPORTED' };
  if (!c.bands.some((b) => b.on)) return { ok: false, error: 'EMPTY_CURVE' };
  const s = checkSafety(c, opts.gridPoints || 2048);
  if (!s.ok) return { ok: false, error: s.reason.toUpperCase(), peakDb: s.peakDb };
  return { ok: true, profile: r.profile, peakDb: s.peakDb };
}

/** SVG path data for a small curve preview in a width x height box covering +-range dB, preamp included. */
export function previewPath(curve, width = 160, height = 48, range = 15, points = 64) {
  const bands = activeBands(curve);
  const freqs = logSpaced(points);
  const pre = curve.kind === 'parametric' ? curve.preamp : 0;
  const r = bands.length ? responseDb(bands, freqs) : freqs.map(() => 0);
  const y = (db) => { const c = Math.max(-range, Math.min(range, db + pre)); return +((height / 2) - (c / range) * (height / 2)).toFixed(1); };
  const d = r.map((db, i) => `${i ? 'L' : 'M'}${+(i / (points - 1) * width).toFixed(1)} ${y(db)}`).join('');
  return { d, zeroY: +(height / 2).toFixed(1) };
}
