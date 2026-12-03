// Fuzzing the profile reader and the library's safety rule (library/src/eqcore.mjs, the same file the website and the server run).
// 10,000 seeded mutations of valid files and codes plus hand-made hostile ones. For every input: no exception, under 100 ms, and
// anything accepted is within the equaliser's limits; anything the library accepts peaks at most 0 dB on an independent, denser check.
// Run: node --test library/tests. Set RURU_FUZZ=<n> for more cases; set RURU_FUZZ_CORPUS=<file> to write the inputs and verdicts
// (one JSON line each) for the Kotlin differential test (core/dsp EqProfileFuzzTest).
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { parse, validateForLibrary, toJson, toCode, LIMITS, PEAK_SLACK_DB } from '../src/eqcore.mjs';

const N = Number(process.env.RURU_FUZZ || 10000);
const SLOW_MS = 100;

// ---- a small seeded generator, so a failure can be replayed
function rng(seed) {
  let s = seed >>> 0;
  return () => { s = (s + 0x6d2b79f5) >>> 0; let t = s; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}

// ---- valid starting points
const pk = (freq, gain, q = 1.41, type = 'peak') => ({ type, freq, gain, q, on: true });
const BASES = [
  { name: 'Warm', app: '0.3.4', maker: 'Sony', model: 'WH-1000XM5', curve: { kind: 'parametric', preamp: -6, bands: [pk(105, 5, 0.7, 'low_shelf'), pk(1000, -2), pk(3000, 3, 2), pk(10000, 2, 0.7, 'high_shelf')] } },
  { name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp: -12, bands: Array.from({ length: 20 }, (_, i) => pk(20 * 1.4 ** i, ((i * 7) % 25) - 12, 0.1 + (i % 10))) } },
  { name: 'Flat', app: null, maker: 'Bose', model: 'QC Ultra', curve: { kind: 'device', bass: 3, mid: -2, treble: 10 } },
  { name: 'Graphic', app: '1', maker: null, model: null, curve: { kind: 'parametric', preamp: -12, bands: [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000].map((f) => pk(f, 12)) } },
];

const NUMBERS = ['NaN', 'Infinity', '-Infinity', '-0', '0', '1e309', '-1e309', '1e-400', '0x10', '1' + '9'.repeat(400), '12.0000001', '-12.0000001', '12', '-12',
  '20000.0001', '19.9999', '0.0999', '10.00001', '-30.0001', '0.0000001', '1e2', '1E+4', '-1e-7', '.5', '5.', '+5', '05', '1_0', '1.0e', 'true', 'null', '"12"', '[]', '{}'];
const STRINGS = ['"\\u0000"', '"\\u202eevil"', '"\\u200b"', '"\\ud800"', '"\\udfff\\ud800"', '"' + 'x'.repeat(41) + '"', '"' + 'x'.repeat(61) + '"', '"\\n"', '"   "', '"' + '😀'.repeat(30) + '"', '"\\"\\\\"', '"<script>"'];
const KEYS = ['format', 'version', 'name', 'app', 'maker', 'model', 'preamp', 'bands', 'device', 'type', 'freq', 'gain', 'q', 'on', 'bass', 'mid', 'treble', '__proto__', 'constructor'];

function mutate(text, r) {
  const pick = (a) => a[Math.floor(r() * a.length)];
  const at = () => Math.floor(r() * (text.length + 1));
  switch (Math.floor(r() * 12)) {
    case 0: { const i = at(); return text.slice(0, i) + text.slice(i + 1 + Math.floor(r() * 4)); }
    case 1: { const i = at(); return text.slice(0, i) + String.fromCharCode(Math.floor(r() * 128)) + text.slice(i); }
    case 2: { const i = at(); return text.slice(0, i) + String.fromCharCode(Math.floor(r() * 0x10000)) + text.slice(i); }
    case 3: { const m = [...text.matchAll(/-?\d+(\.\d+)?(e[+-]?\d+)?/gi)]; if (!m.length) return text; const x = pick(m); return text.slice(0, x.index) + pick(NUMBERS) + text.slice(x.index + x[0].length); }
    case 4: { const m = [...text.matchAll(/"(?:[^"\\]|\\.)*"/g)]; if (!m.length) return text; const x = pick(m); return text.slice(0, x.index) + pick(STRINGS) + text.slice(x.index + x[0].length); }
    case 5: { const i = text.indexOf('{', Math.floor(r() * text.length)); if (i < 0) return text; return text.slice(0, i + 1) + `"${pick(KEYS)}":${pick([...NUMBERS, ...STRINGS])},` + text.slice(i + 1); } // duplicated / extra key
    case 6: { const m = [...text.matchAll(/\{"type"[^}]*\}/g)]; if (!m.length) return text; const x = pick(m); const extra = Array.from({ length: 1 + Math.floor(r() * 25) }, () => x[0]).join(','); return text.slice(0, x.index) + extra + text.slice(x.index + x[0].length); }
    case 7: { const d = 1 + Math.floor(r() * 6000); return text.replace('"bands":', `"x":${'['.repeat(d)}${']'.repeat(d)},"bands":`); } // deep nesting
    case 8: { const i = at(), j = at(); const [a, b] = i < j ? [i, j] : [j, i]; return text.slice(0, b) + text.slice(a, b) + text.slice(b); }
    case 9: return text.replace(/"(peak|low_shelf|high_shelf)"/, pick(['"PEAK"', '"notch"', '"low_shelf "', 'null', '1']));
    case 10: return text.replace(/"on":\w+|"gain":/, pick(['"on":"true",', '"on":1,', '"on":null,', '"gain":"5",', '"gain":-0,"gain":']));
    default: return ' ﻿' + text + pick(['', '\n', ',', ']', '}']);
  }
}

function asCode(json, r) {
  const b64 = Buffer.from(json, 'utf8').toString('base64url');
  const forms = [`RURU-EQ1:${b64}`, `ruru-eq1:${b64}`, `RURU-EQ1:${b64}==`, `RURU-EQ1:${b64.replace(/(.{7})/g, '$1\n ')}`, `RURU-EQ01:${b64}`, `RURU-EQ2:${b64}`, `RURU-EQ1:${b64}=`, `RURU-EQ1:${b64.slice(0, -1)}`, `RURU-EQ1:${b64}+/`, `RURU-EQ999999:${b64}`, `RURU-EQ1:${b64}`];
  return forms[Math.floor(r() * forms.length)];
}

// ---- an independent response check (written from the RBJ cookbook here, not taken from eqcore.mjs), over a denser grid
function magDb(b, f) {
  const A = 10 ** (b.gain / 40), w0 = 2 * Math.PI * b.freq / 48000, al = Math.sin(w0) / (2 * b.q), cw = Math.cos(w0), sa = 2 * Math.sqrt(A) * al;
  let c;
  if (b.type === 'peak') c = [1 + al * A, -2 * cw, 1 - al * A, 1 + al / A, -2 * cw, 1 - al / A];
  else if (b.type === 'low_shelf') c = [A * ((A + 1) - (A - 1) * cw + sa), 2 * A * ((A - 1) - (A + 1) * cw), A * ((A + 1) - (A - 1) * cw - sa), (A + 1) + (A - 1) * cw + sa, -2 * ((A - 1) + (A + 1) * cw), (A + 1) + (A - 1) * cw - sa];
  else c = [A * ((A + 1) + (A - 1) * cw + sa), -2 * A * ((A - 1) + (A + 1) * cw), A * ((A + 1) + (A - 1) * cw - sa), (A + 1) - (A - 1) * cw + sa, 2 * ((A - 1) - (A + 1) * cw), (A + 1) - (A - 1) * cw - sa];
  const w = 2 * Math.PI * f / 48000;
  const re = (x0, x1, x2) => x0 + x1 * Math.cos(w) + x2 * Math.cos(2 * w), im = (x1, x2) => -(x1 * Math.sin(w) + x2 * Math.sin(2 * w));
  const nr = re(c[0], c[1], c[2]), ni = im(c[1], c[2]), dr = re(c[3], c[4], c[5]), di = im(c[4], c[5]);
  return 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
}
function densePeak(curve) {
  const bands = curve.bands.filter((b) => b.on);
  const fs = [];
  for (let i = 0; i < 8192; i++) fs.push(20 * 1000 ** (i / 8191));
  for (const b of bands) for (const k of [-0.002, -0.001, 0, 0.001, 0.002]) fs.push(Math.min(20000, Math.max(20, b.freq * (1 + k))));
  let peak = -Infinity;
  for (const f of fs) { let s = 0; for (const b of bands) s += magDb(b, f); if (s > peak) peak = s; }
  return peak + curve.preamp;
}

const CONTROL = /[\u0000-\u001f\u007f-\u009f]/;
function assertWithinLimits(p, input) {
  const where = JSON.stringify(input).slice(0, 160);
  for (const [k, max] of [['name', 40], ['app', 24], ['maker', 60], ['model', 60]]) {
    const v = p[k];
    if (v === null) continue;
    assert.equal(typeof v, 'string', `${k} ${where}`);
    assert.ok(v.length <= max && !CONTROL.test(v) && v === v.trim() && v !== '', `${k}=${JSON.stringify(v)} ${where}`);
  }
  const c = p.curve;
  if (c.kind === 'device') {
    for (const k of ['bass', 'mid', 'treble']) assert.ok(Number.isInteger(c[k]) && c[k] >= -10 && c[k] <= 10, `${k}=${c[k]} ${where}`);
    return;
  }
  assert.equal(c.kind, 'parametric');
  assert.ok(Number.isFinite(c.preamp) && c.preamp >= LIMITS.MIN_PREAMP_DB && c.preamp <= 0, `preamp=${c.preamp} ${where}`);
  assert.ok(c.bands.length <= LIMITS.MAX_BANDS, `bands=${c.bands.length} ${where}`);
  for (const b of c.bands) {
    assert.ok(['peak', 'low_shelf', 'high_shelf'].includes(b.type), where);
    assert.ok(Number.isFinite(b.freq) && b.freq >= 20 && b.freq <= 20000, `freq=${b.freq} ${where}`);
    assert.ok(Number.isFinite(b.gain) && b.gain >= -12 && b.gain <= 12, `gain=${b.gain} ${where}`);
    assert.ok(Number.isFinite(b.q) && b.q >= 0.1 && b.q <= 10, `q=${b.q} ${where}`);
    assert.equal(typeof b.on, 'boolean', where);
  }
}

function timed(fn) { const t = performance.now(); const v = fn(); return [v, performance.now() - t]; }

function check(input, stats, corpus) {
  let p, v, tp, tv;
  try { [p, tp] = timed(() => parse(input)); } catch (e) { assert.fail(`parse threw ${e} on ${JSON.stringify(input).slice(0, 160)}`); }
  try { [v, tv] = timed(() => validateForLibrary(input)); } catch (e) { assert.fail(`validateForLibrary threw ${e} on ${JSON.stringify(input).slice(0, 160)}`); }
  // A busy machine (a build running beside the tests) can stall one call past the limit; a real hang is slow every time.
  // So a slow input is timed once more, and only an input that is slow twice fails.
  if (tp >= SLOW_MS) tp = Math.min(tp, timed(() => parse(input))[1]);
  if (tv >= SLOW_MS) tv = Math.min(tv, timed(() => validateForLibrary(input))[1]);
  stats.slowest = Math.max(stats.slowest, tp, tv);
  assert.ok(tp < SLOW_MS && tv < SLOW_MS, `took ${Math.max(tp, tv).toFixed(1)} ms twice on ${JSON.stringify(input).slice(0, 160)}`);
  if (p.ok) { stats.parsed++; assertWithinLimits(p.profile, input); } else stats.refused[p.error] = (stats.refused[p.error] || 0) + 1;
  if (v.ok) {
    stats.libraryOk++;
    const peak = densePeak(v.profile.curve);
    stats.worstPeak = Math.max(stats.worstPeak, peak);
    assert.ok(peak <= PEAK_SLACK_DB + 0.01, `library accepted a curve that peaks at ${peak.toFixed(3)} dB: ${JSON.stringify(input).slice(0, 160)}`);
  }
  if (corpus) corpus.push(JSON.stringify({ input, ok: p.ok, error: p.ok ? null : p.error, profile: p.ok ? p.profile : null }));
}

test(`fuzz: ${N} mutated files and codes, and hostile hand-made ones, never crash, hang or get unsafe curves past the rules`, () => {
  const r = rng(20261202);
  const stats = { parsed: 0, libraryOk: 0, refused: {}, slowest: 0, worstPeak: -Infinity };
  const corpus = process.env.RURU_FUZZ_CORPUS ? [] : null;

  const hostile = [
    '', ' ', '{', '[]', 'null', '"RURU-EQ1:"', 'RURU-EQ1:', 'RURU-EQ:', 'RURU-EQ1', 'RURU-EQ1:====', 'RURU-EQ1:A', 'RURU-EQ1:AAAA', 'ruru-eq1:%3Aabc',
    'x'.repeat(16 * 1024 + 1), '{' + ' '.repeat(16 * 1024) + '}', 'RURU-EQ1:' + 'A'.repeat(21_900), 'RURU-EQ1:' + Buffer.from('{'.repeat(12000)).toString('base64url'),
    '{"format":"ruru-eq","version":1,"bands":' + '['.repeat(8000) + ']'.repeat(8000) + '}',
    '{"format":"ruru-eq","version":1,"preamp":-30,"bands":' + JSON.stringify(Array.from({ length: 20 }, () => pk(1000, 12, 10))) + '}', // 240 dB at 1 kHz
    '{"format":"ruru-eq","version":1,"preamp":-0,"bands":[{"type":"peak","freq":1000,"gain":-0,"q":1}]}',
    '{"format":"ruru-eq","version":1,"preamp":-1.1,"bands":[{"type":"peak","freq":1234.5,"gain":1.2,"q":10}]}', // narrow peak between grid points
    '{"format":"ruru-eq","version":1,"preamp":-12,"bands":[{"type":"low_shelf","freq":20,"gain":12,"q":10},{"type":"high_shelf","freq":20000,"gain":12,"q":10}]}',
    '{"format":"ruru-eq","version":1,"version":2,"preamp":0,"bands":[]}', '{"format":"ruru-eq","format":"x","version":1,"device":{"bass":0,"mid":0,"treble":0}}',
    '{"format":"ruru-eq","version":1,"preamp":0,"bands":[{"type":"peak","freq":1000,"gain":-12,"gain":12,"q":1}]}',
    '{"format":"ruru-eq","version":1,"__proto__":{"preamp":5},"bands":[{"type":"peak","freq":1000,"gain":3,"q":1}]}',
    '{"format":"ruru-eq","version":1.0000000000000001,"device":{"bass":10,"mid":10,"treble":10}}',
    '{"format":"ruru-eq","version":1,"device":{"bass":10.000000000000001,"mid":-0,"treble":1e1}}',
    '﻿﻿{"format":"ruru-eq","version":1,"device":{"bass":1,"mid":1,"treble":1}}',
    '{"format":"ruru-eq","version":1,"name":"\\u202e\\u200bevil","device":{"bass":1,"mid":1,"treble":1}}',
  ];
  for (const h of hostile) check(h, stats, corpus);

  for (let i = 0; i < N; i++) {
    const base = BASES[i % BASES.length];
    let text = toJson(base);
    const rounds = 1 + Math.floor(r() * 4);
    for (let k = 0; k < rounds; k++) text = mutate(text, r);
    check(r() < 0.5 ? text : asCode(text, r), stats, corpus);
  }
  // A last pass of curves that are valid in shape but random in value: the safety rule decides each one.
  for (let i = 0; i < 2000; i++) {
    const n = 1 + Math.floor(r() * 20);
    const bands = Array.from({ length: n }, () => ({ type: ['peak', 'low_shelf', 'high_shelf'][Math.floor(r() * 3)], freq: Math.round((20 + r() * 19980) * 10) / 10, gain: Math.round((r() * 24 - 12) * 10) / 10, q: Math.round((0.1 + r() * 9.9) * 100) / 100, on: r() < 0.9 }));
    check(toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp: Math.round(-r() * 30 * 10) / 10, bands } }), stats, corpus);
  }
  if (corpus) fs.writeFileSync(process.env.RURU_FUZZ_CORPUS, corpus.join('\n') + '\n');
  console.log(`fuzz: ${N + hostile.length + 2000} inputs, ${stats.parsed} read, ${stats.libraryOk} accepted by the library, worst accepted peak ${stats.worstPeak.toFixed(3)} dB, slowest ${stats.slowest.toFixed(1)} ms, refusals ${JSON.stringify(stats.refused)}`);
});
