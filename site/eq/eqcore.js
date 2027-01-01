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
/** How far above 0 dB the loudest point may sit: the preamp is written to 0.1 dB, so half of that. EqSafety.TOLERANCE_DB. */
export const PEAK_SLACK_DB = 0.05;
export const SAMPLE_RATE = 48000;

/** Refusal reasons, the same names as EqProfileError in Kotlin. */
export const E = Object.freeze({
  NOT_A_PROFILE: 'NOT_A_PROFILE', NEWER_VERSION: 'NEWER_VERSION', TOO_BIG: 'TOO_BIG',
  TOO_MANY_BANDS: 'TOO_MANY_BANDS', OUT_OF_RANGE: 'OUT_OF_RANGE', DAMAGED: 'DAMAGED',
});

const refused = (error) => ({ ok: false, error });
/** Deepest nesting of arrays and objects a profile may have (it needs 3). EqProfileCodec.MAX_DEPTH. */
export const MAX_DEPTH = 32;
// Kotlin's Char.isWhitespace (JVM): \t \n \v \f \r, U+001C..U+001F and the Unicode space separators (Zs, Zl, Zp);
// not JavaScript's \s or trim(), which also take U+FEFF and leave U+001C..U+001F: the app and the site must read the same text.
// Loops, not regular expressions: a trailing-space pattern backtracks for seconds over 16 KB of inner spaces.
const isKtWs = (c) => (c >= 0x09 && c <= 0x0d) || (c >= 0x1c && c <= 0x20) || c === 0xa0 || c === 0x1680 ||
  (c >= 0x2000 && c <= 0x200a) || c === 0x2028 || c === 0x2029 || c === 0x202f || c === 0x205f || c === 0x3000;
function ktTrim(s) {
  let a = 0, b = s.length;
  while (a < b && isKtWs(s.charCodeAt(a))) a++;
  while (b > a && isKtWs(s.charCodeAt(b - 1))) b--;
  return s.slice(a, b);
}
function ktStripWs(s) {
  let out = '';
  for (let i = 0; i < s.length; i++) if (!isKtWs(s.charCodeAt(i))) out += s[i];
  return out;
}
const isNum = (v) => typeof v === 'number' && Number.isFinite(v);
const isControl = (c) => c <= 0x1f || (c >= 0x7f && c <= 0x9f);
const hasControl = (s) => { for (let i = 0; i < s.length; i++) if (isControl(s.charCodeAt(i))) return true; return false; };

/** Text of a JSON field: {value} (null when missing or blank), or null when the wrong type, odd or too long. */
function text(o, key, max) {
  const e = o[key];
  if (e === undefined || e === null) return { value: null };
  if (typeof e !== 'string') return null;
  const t = ktTrim(e);
  if (t.length > max || hasControl(t)) return null;
  return { value: t === '' ? null : t };
}

function base64UrlToBytes(body) {
  // Same as Kotlin Base64.UrlSafe.withPadding(PRESENT_OPTIONAL): padding may be left out, but when it is there it must be
  // exactly right; a length of 1 mod 4 is invalid; and the unused bits of the last symbol must be zero.
  const stripped = body.replace(/=+$/, '');
  const pad = body.length - stripped.length;
  if (/=/.test(stripped) || stripped.length % 4 === 1) return null;
  if (pad > 0 && (stripped.length % 4 === 0 || stripped.length % 4 + pad !== 4)) return null;
  try {
    const bin = atob(stripped.replace(/-/g, '+').replace(/_/g, '/'));
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    if (bytesToBase64Url(out) !== stripped) return null; // non-zero pad bits
    return out;
  } catch { return null; }
}

/** No raw control character inside a string and at most MAX_DEPTH levels: the same pre-check as EqProfileCodec.plainJsonShape. */
function plainJsonShape(json) {
  let depth = 0, inString = false, escaped = false;
  for (let i = 0; i < json.length; i++) {
    const c = json.charCodeAt(i);
    if (inString) {
      if (escaped) escaped = false;
      else if (c === 0x5c) escaped = true;
      else if (c === 0x22) inString = false;
      else if (c < 0x20) return false;
    } else if (c === 0x22) inString = true;
    else if (c === 0x5b || c === 0x7b) { if (++depth > MAX_DEPTH) return false; }
    else if (c === 0x5d || c === 0x7d) depth--;
  }
  return true;
}

export function bytesToBase64Url(bytes) {
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Reads a file's text or a code. Never throws. Returns {ok:true, profile} or {ok:false, error}. */
export function parse(input) {
  try {
    // Kotlin: text.trim().removePrefix("\uFEFF").trim(): one byte order mark at the very start, nothing else.
    const t = ktTrim(ktTrim(String(input ?? '')).replace(/^\uFEFF/, ''));
    if (t.length > MAX_TEXT_LENGTH) return refused(E.TOO_BIG);
    if (t.slice(0, 7).toUpperCase() === 'RURU-EQ') return parseCode(t);
    if (t.startsWith('{')) return parseJson(t);
    return refused(E.NOT_A_PROFILE);
  } catch { return refused(E.DAMAGED); }
}

function parseCode(code) {
  const compact = ktStripWs(code);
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
  if (!plainJsonShape(json)) return refused(E.NOT_A_PROFILE);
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
/** The curve alone (preamp and bands, or the three device values) as JSON: how the library spots the same curve twice. */
export const curveJson = (curve) => toJson({ name: null, app: null, maker: null, model: null, curve });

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

// ---- the safety rule (EqSafety.kt, step for step; library/tests/fixtures/eq-safety.json holds both to it)

/** Fixed grid of the true-peak search: log-spaced 20 Hz to 20 kHz at 48 kHz. EqSafety.GRID_POINTS. */
export const SAFETY_GRID_POINTS = 1024;
/** How far above 0 dB Android may run a curve with its limiter on. EqSafety.LIMITER_CEILING_DB. */
export const LIMITER_CEILING_DB = 12;
const MARGIN_DB = 0.01, REFINE_PEAKS = 4, REFINE_STEPS = 24, SCALE_STEPS = 16;
const INV_PHI = (Math.sqrt(5) - 1) / 2;

let grid = null;
function safetyGrid() {
  if (grid) return grid;
  const n = SAFETY_GRID_POINTS, lo = Math.log(LIMITS.MIN_FREQUENCY_HZ), step = (Math.log(LIMITS.MAX_FREQUENCY_HZ) - lo) / (n - 1);
  const logs = new Float64Array(n), c1 = new Float64Array(n), s1 = new Float64Array(n), c2 = new Float64Array(n), s2 = new Float64Array(n);
  for (let i = 0; i < n; i++) {
    logs[i] = lo + step * i;
    const w = 2 * Math.PI * Math.exp(logs[i]) / SAMPLE_RATE;
    c1[i] = Math.cos(w); s1[i] = Math.sin(w); c2[i] = Math.cos(2 * w); s2[i] = Math.sin(2 * w);
  }
  return (grid = { n, logs, c1, s1, c2, s2 });
}

/** Sum in dB of the sections' magnitudes, as one product of power ratios and one log. */
function sumDb(cs, c1, s1, c2, s2) {
  let ratio = 1, extra = 0;
  for (const [b0, b1, b2, a1, a2] of cs) {
    const nr = b0 + b1 * c1 + b2 * c2, ni = -(b1 * s1 + b2 * s2);
    const dr = 1 + a1 * c1 + a2 * c2, di = -(a1 * s1 + a2 * s2);
    const num = nr * nr + ni * ni, den = dr * dr + di * di;
    if (den <= 0 || num <= 0) extra += num <= 0 ? -200 : 200; else ratio *= num / den;
  }
  return 10 * Math.log10(ratio) + extra;
}
function sumAt(cs, f) {
  const w = 2 * Math.PI * f / SAMPLE_RATE;
  return sumDb(cs, Math.cos(w), Math.sin(w), Math.cos(2 * w), Math.sin(2 * w));
}

/** True peak (dB) of the switched-on bands alone (0 for none): the grid, every band's centre, and the four top bumps refined. */
export function bandsPeakDb(bands) {
  const on = bands.filter((b) => b.on);
  if (!on.length) return 0;
  const cs = on.map((b) => coeffs(b.type, b.freq, b.gain, b.q));
  const g = safetyGrid();
  const db = new Float64Array(g.n);
  let peak = -Infinity;
  for (let i = 0; i < g.n; i++) { db[i] = sumDb(cs, g.c1[i], g.s1[i], g.c2[i], g.s2[i]); if (db[i] > peak) peak = db[i]; }
  for (const b of on) peak = Math.max(peak, sumAt(cs, b.freq));
  const maxima = [];
  for (let i = 0; i < g.n; i++) if ((i === 0 || db[i] >= db[i - 1]) && (i === g.n - 1 || db[i] >= db[i + 1])) maxima.push(i);
  maxima.sort((x, y) => (db[y] - db[x]) || (x - y));
  for (const i of maxima.slice(0, REFINE_PEAKS)) {
    let a = g.logs[Math.max(0, i - 1)], b = g.logs[Math.min(g.n - 1, i + 1)];
    let c = b - INV_PHI * (b - a), d = a + INV_PHI * (b - a);
    let fc = sumAt(cs, Math.exp(c)), fd = sumAt(cs, Math.exp(d));
    for (let k = 0; k < REFINE_STEPS; k++) {
      if (fc >= fd) { b = d; d = c; fd = fc; c = b - INV_PHI * (b - a); fc = sumAt(cs, Math.exp(c)); }
      else { a = c; c = d; fc = fd; d = a + INV_PHI * (b - a); fd = sumAt(cs, Math.exp(d)); }
    }
    peak = Math.max(peak, fc, fd);
  }
  return peak;
}

const lowered = (ceiling, peak) => Math.floor((ceiling - peak - MARGIN_DB) * 10) / 10;
const scaled = (bands, s) => bands.map((b) => ({ ...b, gain: Math.trunc(b.gain * s * 10) / 10 + 0 }));

/**
 * Bands (within the equaliser's limits) and a preamp brought to a true peak of at most ceilingDb: first by lowering the preamp
 * (to 0.1 dB, never below -30), then by scaling every gain, cuts too, towards 0. A curve that already fits comes back as it is.
 * Returns {bands, preamp, gainsScaled, peakDb, safe}; never play a result whose safe is false. EqSafety.limit.
 */
export function safeCurve(bands, preamp, ceilingDb = 0) {
  const done = (b, p, scaledGains, peakDb) => ({ bands: b, preamp: p, gainsScaled: scaledGains, peakDb, safe: peakDb <= ceilingDb + PEAK_SLACK_DB });
  const peak = bandsPeakDb(bands);
  if (peak + preamp <= ceilingDb + PEAK_SLACK_DB) return done(bands, preamp, false, peak + preamp);
  const wanted = lowered(ceilingDb, peak);
  if (wanted >= LIMITS.MIN_PREAMP_DB) { const p = Math.min(wanted, preamp); return done(bands, p, false, peak + p); }
  const budget = ceilingDb - LIMITS.MIN_PREAMP_DB - MARGIN_DB;
  let lo = 0, hi = 1, best = scaled(bands, 0), bestPeak = bandsPeakDb(best);
  for (let k = 0; k < SCALE_STEPS; k++) {
    const mid = (lo + hi) / 2, b = scaled(bands, mid), p = bandsPeakDb(b);
    if (p <= budget) { lo = mid; best = b; bestPeak = p; } else hi = mid;
  }
  const p = Math.min(preamp, Math.max(LIMITS.MIN_PREAMP_DB, lowered(ceilingDb, bestPeak)));
  return done(best, p, true, bestPeak + p);
}

/** Highest point of the curve with the preamp applied: the true peak, as safeCurve measures it. */
export function peakAfterPreampDb(curve) {
  const pre = curve.kind === 'parametric' ? curve.preamp : 0;
  return bandsPeakDb(activeBands(curve)) + pre;
}

/**
 * The library's safety rule: every band within -12..+12 dB, and the true peak after the preamp at most 0 dB (within
 * PEAK_SLACK_DB). Exactly the curves the app adds unchanged: safeCurve leaves them as they are.
 */
export function checkSafety(curve) {
  if (curve.kind === 'parametric') {
    for (const b of curve.bands) if (b.gain < LIMITS.MIN_GAIN_DB || b.gain > LIMITS.MAX_GAIN_DB) return { ok: false, reason: 'band_gain', peakDb: NaN };
  }
  const peakDb = peakAfterPreampDb(curve);
  if (!(peakDb <= PEAK_SLACK_DB)) return { ok: false, reason: 'peak_above_zero', peakDb };
  return { ok: true, peakDb };
}

/**
 * A profile as the library takes it. The headphones' own bass, mid and treble become the three bands the app draws them as, with
 * the preamp that keeps the loudest point at 0 dB, so they can be shared from a Mac or a phone, where there is no full equaliser.
 * The app finds the same three values again from those bands (EqProfiles.estimateDevice). Anything else comes back as it is, and
 * so do three zeros, which change nothing.
 */
export function asBands(profile) {
  const c = profile.curve;
  if (c.kind !== 'device' || !(c.bass || c.mid || c.treble)) return profile;
  const s = safeCurve(activeBands(c), 0);
  return { ...profile, curve: { kind: 'parametric', preamp: s.preamp, bands: s.bands } };
}

/**
 * What the library accepts from a code: it must parse, be a Pro EQ curve with at least one band switched on,
 * and pass the safety rule. Returns {ok:true, profile, peakDb} or {ok:false, error}.
 */
export function validateForLibrary(codeText) {
  const r = parse(codeText);
  if (!r.ok) return { ok: false, error: r.error };
  const c = r.profile.curve;
  if (c.kind !== 'parametric') return { ok: false, error: 'DEVICE_NOT_SUPPORTED' };
  if (!c.bands.some((b) => b.on)) return { ok: false, error: 'EMPTY_CURVE' };
  const s = checkSafety(c);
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
