// The safety rule shared by the app (core/dsp EqSafety.kt) and the website and server (library/src/eqcore.mjs safeCurve).
// library/tests/fixtures/eq-safety.json holds curves and what the rule makes of each; this test and core/dsp
// EqSafetyFixturesTest read the same file, so the two languages accept, adjust and refuse the very same set.
// Run: node --test library/tests. RURU_WRITE_FIXTURES=1 rewrites the expected values (then check the diff by hand).
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { safeCurve, bandsPeakDb, checkSafety, PEAK_SLACK_DB, LIMITER_CEILING_DB } from '../src/eqcore.mjs';

const FILE = fileURLToPath(new URL('./fixtures/eq-safety.json', import.meta.url));

const band = (type, freq, gain, q, on = true) => ({ type, freq, gain, q, on });
const pk = (f, g, q = 1.41) => band('peak', f, g, q);
const ls = (f, g, q = 0.7) => band('low_shelf', f, g, q);
const hs = (f, g, q = 0.7) => band('high_shelf', f, g, q);

function rng(seed) {
  let s = seed >>> 0;
  return () => { s = (s + 0x6d2b79f5) >>> 0; let t = s; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}

/** The curves, with what a person would expect where it matters (want). The rest is worked out and stored. */
function cases() {
  const c = [
    { name: 'flat', preamp: 0, bands: [], want: { asIs: true } },
    { name: 'typical AutoEq with its own preamp', preamp: -6.4, bands: [ls(105, 5), pk(1000, -2), pk(3000, 3, 2), hs(10000, 2)], want: { asIs: true } },
    { name: 'typical AutoEq with no preamp', preamp: 0, bands: [ls(105, 5), pk(1000, -2), pk(3000, 3, 2), hs(10000, 2)], want: { asIs: false, gainsScaled: false } },
    { name: 'A1: twenty resonant -12 dB low shelves', preamp: -30, bands: Array.from({ length: 20 }, () => ls(1000, -12, 10)), want: { asIs: false, gainsScaled: true, safe: true } },
    { name: 'one resonant -12 dB low shelf overshoots upwards', preamp: 0, bands: [ls(1000, -12, 10)], want: { asIs: false, gainsScaled: false, safe: true } },
    { name: 'one resonant -12 dB high shelf', preamp: -3, bands: [hs(4000, -12, 8)], want: { asIs: false, gainsScaled: false } },
    { name: 'twenty +12 dB narrow peaks on one note', preamp: 0, bands: Array.from({ length: 20 }, () => pk(1000, 12, 10)), want: { asIs: false, gainsScaled: true, safe: true } },
    { name: 'twenty +12 dB wide peaks on one note', preamp: 0, bands: Array.from({ length: 20 }, () => pk(1000, 12, 0.5)), want: { asIs: false, gainsScaled: true, safe: true } },
    { name: 'resonant cut shelves mixed with boosts', preamp: -30, bands: [...Array.from({ length: 10 }, (_, i) => hs(3000 + i * 500, -12, 8)), ...Array.from({ length: 10 }, (_, i) => pk(200 + i * 100, 12, 4))], want: { asIs: false, gainsScaled: true, safe: true } },
    { name: 'a narrow peak between two grid points', preamp: -1.3, bands: [pk(1234.5, 1.2, 10)], want: { asIs: true } },
    { name: 'shelves at both ends of the range', preamp: -12, bands: [ls(20, 12, 10), hs(20000, 12, 10)] },
    { name: 'a loud band switched off does not count', preamp: -1.1, bands: [band('peak', 1000, 12, 1, false), pk(200, 1)], want: { asIs: true } },
    { name: 'a preamp lower than needed is kept', preamp: -20, bands: [pk(1000, 6)], want: { asIs: true } },
    { name: 'just under the slack', preamp: -6, bands: [pk(1000, 6.04)], want: { asIs: true } },
    { name: 'just over the slack', preamp: -6, bands: [pk(1000, 6.12)], want: { asIs: false, gainsScaled: false } },
    { name: 'Android limiter on: +12 dB allowed', preamp: 0, ceiling: LIMITER_CEILING_DB, bands: [pk(1000, 12)], want: { asIs: true } },
    { name: 'Android limiter on: A1 scaled', preamp: -30, ceiling: LIMITER_CEILING_DB, bands: Array.from({ length: 20 }, () => ls(1000, -12, 10)), want: { asIs: false, gainsScaled: true, safe: true } },
  ];
  const r = rng(20261203);
  const types = ['peak', 'low_shelf', 'high_shelf'];
  for (let i = 0; i < 40; i++) {
    const n = 1 + Math.floor(r() * 20);
    const bands = Array.from({ length: n }, () => band(types[Math.floor(r() * 3)], Math.round((20 + r() * 19980) * 10) / 10, Math.round((r() * 24 - 12) * 10) / 10, Math.round((0.1 + r() * 9.9) * 100) / 100, r() < 0.9));
    c.push({ name: `random ${i}`, preamp: Math.round(-r() * 30 * 10) / 10, ceiling: i % 8 === 7 ? LIMITER_CEILING_DB : 0, bands });
  }
  return c;
}

function work(k) {
  const ceiling = k.ceiling ?? 0;
  const s = safeCurve(k.bands, k.preamp, ceiling);
  return {
    bandsPeakDb: +bandsPeakDb(k.bands).toFixed(6),
    asIs: s.bands === k.bands && s.preamp === k.preamp,
    preamp: s.preamp,
    gains: s.bands.map((b) => b.gain),
    gainsScaled: s.gainsScaled,
    peakDb: +s.peakDb.toFixed(6),
    safe: s.safe,
  };
}

// An independent response check (written here from the RBJ cookbook), over a dense grid and close around every band.
function magDb(b, f) {
  const A = 10 ** (b.gain / 40), w0 = 2 * Math.PI * b.freq / 48000, al = Math.sin(w0) / (2 * b.q), cw = Math.cos(w0), sa = 2 * Math.sqrt(A) * al;
  const c = b.type === 'peak' ? [1 + al * A, -2 * cw, 1 - al * A, 1 + al / A, -2 * cw, 1 - al / A]
    : b.type === 'low_shelf' ? [A * ((A + 1) - (A - 1) * cw + sa), 2 * A * ((A - 1) - (A + 1) * cw), A * ((A + 1) - (A - 1) * cw - sa), (A + 1) + (A - 1) * cw + sa, -2 * ((A - 1) + (A + 1) * cw), (A + 1) + (A - 1) * cw - sa]
      : [A * ((A + 1) + (A - 1) * cw + sa), -2 * A * ((A - 1) + (A + 1) * cw), A * ((A + 1) + (A - 1) * cw - sa), (A + 1) - (A - 1) * cw + sa, 2 * ((A - 1) - (A + 1) * cw), (A + 1) - (A - 1) * cw - sa];
  const w = 2 * Math.PI * f / 48000;
  const nr = c[0] + c[1] * Math.cos(w) + c[2] * Math.cos(2 * w), ni = -(c[1] * Math.sin(w) + c[2] * Math.sin(2 * w));
  const dr = c[3] + c[4] * Math.cos(w) + c[5] * Math.cos(2 * w), di = -(c[4] * Math.sin(w) + c[5] * Math.sin(2 * w));
  return 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
}
function densePeak(bands, preamp) {
  const on = bands.filter((b) => b.on);
  if (!on.length) return preamp;
  let peak = -Infinity;
  for (let i = 0; i < 16384; i++) { const f = 20 * 1000 ** (i / 16383); let s = 0; for (const b of on) s += magDb(b, f); peak = Math.max(peak, s); }
  return peak + preamp;
}

test('shared fixtures: the rule gives the stored answer for every curve (the app checks the same file)', () => {
  const all = cases();
  if (process.env.RURU_WRITE_FIXTURES) {
    const out = all.map(({ want, ...k }) => ({ ...k, ceiling: k.ceiling ?? 0, expect: work(k) }));
    fs.writeFileSync(FILE, JSON.stringify({ about: 'Shared by library/tests/safety.test.mjs and core/dsp EqSafetyFixturesTest.kt. Written with RURU_WRITE_FIXTURES=1.', slackDb: PEAK_SLACK_DB, cases: out }, null, 1) + '\n');
  }
  const stored = JSON.parse(fs.readFileSync(FILE, 'utf8'));
  assert.equal(stored.cases.length, all.length, 'the stored file has every case');
  for (const [i, k] of all.entries()) {
    const s = stored.cases[i];
    assert.equal(s.name, k.name);
    assert.deepEqual(s.bands, k.bands, k.name);
    const got = work(k);
    for (const key of ['asIs', 'gainsScaled', 'safe', 'preamp', 'gains']) assert.deepEqual(got[key], s.expect[key], `${k.name}: ${key}`);
    assert.ok(Math.abs(got.bandsPeakDb - s.expect.bandsPeakDb) < 1e-6, `${k.name}: peak ${got.bandsPeakDb} vs ${s.expect.bandsPeakDb}`);
    for (const [key, v] of Object.entries(k.want || {})) assert.equal(got[key], v, `${k.name}: ${key} should be ${v}`);
    // Whatever the rule hands on is safe on the independent check, and the library accepts exactly what the rule leaves alone.
    const ceiling = k.ceiling ?? 0;
    assert.ok(got.safe, `${k.name}: refused`);
    const out = safeCurve(k.bands, k.preamp, ceiling);
    assert.ok(densePeak(out.bands, out.preamp) <= ceiling + PEAK_SLACK_DB, `${k.name}: independent peak ${densePeak(out.bands, out.preamp)}`);
    assert.ok(out.preamp >= -30 && out.preamp <= 0 && out.bands.every((b) => b.gain >= -12 && b.gain <= 12), `${k.name}: limits`);
    if (ceiling === 0) assert.equal(checkSafety({ kind: 'parametric', preamp: k.preamp, bands: k.bands }).ok, got.asIs, `${k.name}: library verdict`);
  }
});

test('the A1 curve: the library refuses it, the rule brings it under 0 dB by scaling cuts as well as boosts', () => {
  const bands = Array.from({ length: 20 }, () => ls(1000, -12, 10));
  assert.ok(bandsPeakDb([ls(1000, -12, 10)]) > 15, 'one resonant -12 dB shelf peaks well above 0');
  assert.equal(checkSafety({ kind: 'parametric', preamp: -30, bands }).ok, false);
  const s = safeCurve(bands, -30);
  assert.ok(s.safe && s.gainsScaled && s.bands.every((b) => b.gain < 0 && b.gain > -12), JSON.stringify(s.bands[0]));
  assert.ok(densePeak(s.bands, s.preamp) <= PEAK_SLACK_DB);
});

test('the rule is fast: the loudest legal curves take a few milliseconds', () => {
  const worst = [Array.from({ length: 20 }, () => pk(1000, 12, 10)), Array.from({ length: 20 }, () => ls(1000, -12, 10))];
  for (let i = 0; i < 5; i++) for (const w of worst) safeCurve(w, 0);
  let best = Infinity;
  for (let i = 0; i < 5; i++) { const t = performance.now(); for (const w of worst) safeCurve(w, 0); best = Math.min(best, performance.now() - t); }
  assert.ok(best < 60, `took ${best.toFixed(1)} ms for both`);
});
