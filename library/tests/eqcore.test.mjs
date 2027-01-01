// The JavaScript validator against the cases of core/dsp EqProfileTest.kt. Run: node --test library/tests
import test from 'node:test';
import assert from 'node:assert/strict';
import * as eq from '../src/eqcore.mjs';

const b64 = (s) => eq.bytesToBase64Url(new TextEncoder().encode(s));
const json = (body) => `{"format":"ruru-eq","version":1,${body}}`;
const band = (o = {}) => JSON.stringify({ type: 'peak', freq: 1000, gain: 1, q: 1, ...o });
const refusedWith = (t) => { const r = eq.parse(t); assert.equal(r.ok, false, `should refuse: ${t}`); return r.error; };
const parsed = (t) => { const r = eq.parse(t); assert.equal(r.ok, true, `expected ok for ${t}: ${r.error}`); return r.profile; };

const profile = {
  name: 'Warm and clear', app: '0.3.0', maker: 'Sony', model: 'WH-1000XM5',
  curve: {
    kind: 'parametric', preamp: -5.5,
    bands: [
      { type: 'low_shelf', freq: 60, gain: 3.5, q: 0.7, on: true },
      { type: 'peak', freq: 1000, gain: -2.5, q: 1.41, on: true },
      { type: 'peak', freq: 3150.5, gain: 1.2, q: 2.35, on: false },
      { type: 'high_shelf', freq: 10000, gain: 4, q: 0.71, on: true },
    ],
  },
};

// fileRoundTripIsExact / codeRoundTripIsExact / fileAndCodeAreTheSameJson
test('round trips: file and code', () => {
  assert.deepEqual(parsed(eq.toFileText(profile)), profile);
  const code = eq.toCode(profile);
  assert.ok(code.startsWith('RURU-EQ1:'));
  assert.deepEqual(parsed(code), profile);
  const body = code.slice(9);
  assert.equal(new TextDecoder().decode(Uint8Array.from(atob(body.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - body.length % 4) % 4)), (c) => c.charCodeAt(0))), eq.toJson(profile));
});

test('device profile and an empty profile round trip', () => {
  const d = { name: 'Bass up', app: '0.3.0', maker: 'Bose', model: 'QuietComfort Ultra', curve: { kind: 'device', bass: 4, mid: -1, treble: 0 } };
  assert.deepEqual(parsed(eq.toCode(d)), d);
  const e = { name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp: 0, bands: [] } };
  assert.deepEqual(parsed(eq.toCode(e)), e);
});

// aCodeReadsTheSameWhateverTheSystem: the literal from the Kotlin test
test('the Kotlin literal reads to the same curve', () => {
  const literal = 'RURU-EQ1:' + b64('{"format":"ruru-eq","version":1,"name":"Café","app":"0.3.0","maker":"Sony","model":"WH-1000XM5","preamp":-2.5,"bands":[{"type":"peak","freq":1000,"gain":2.5,"q":1.41}]}');
  const p = parsed(literal);
  assert.equal(p.name, 'Café');
  assert.deepEqual(p.curve, { kind: 'parametric', preamp: -2.5, bands: [{ type: 'peak', freq: 1000, gain: 2.5, q: 1.41, on: true }] });
  assert.deepEqual(parsed(eq.toCode(p)), p);
});

test('a code copied over several lines, and padded base64, still read', () => {
  const code = eq.toCode(profile);
  const wrapped = '  ' + code.match(/.{1,40}/g).join('\r\n') + '  \n';
  assert.deepEqual(parsed(wrapped), profile);
  const body = eq.toJson(profile);
  const padded = btoa(String.fromCharCode(...new TextEncoder().encode(body))).replace(/\+/g, '-').replace(/\//g, '_');
  assert.deepEqual(parsed('RURU-EQ1:' + padded), profile);
});

test('not a profile is refused', () => {
  for (const t of ['', '   ', 'hello', 'Preamp: -3 dB', '[1,2]', '{}', '{"format":"other","version":1}', 'null', 'RURU', 'RURU-EQ:abc', 'RURU-EQ1']) refusedWith(t);
});

test('unknown versions', () => {
  assert.equal(refusedWith('{"format":"ruru-eq","version":2,"preamp":0,"bands":[]}'), 'NEWER_VERSION');
  assert.equal(refusedWith('RURU-EQ2:' + eq.toCode(profile).slice(9)), 'NEWER_VERSION');
  assert.equal(refusedWith('{"format":"ruru-eq","version":0,"bands":[]}'), 'DAMAGED');
  assert.equal(refusedWith('{"format":"ruru-eq","bands":[]}'), 'DAMAGED');
  assert.equal(refusedWith('{"format":"ruru-eq","version":"1","bands":[]}'), 'DAMAGED');
  assert.equal(refusedWith('{"format":"ruru-eq","version":1.5,"bands":[]}'), 'DAMAGED');
});

test('20 bands are fine, 21 are too many', () => {
  assert.equal(eq.parse(json(`"bands":[${Array(20).fill(band()).join(',')}]`)).ok, true);
  assert.equal(refusedWith(json(`"bands":[${Array(21).fill(band()).join(',')}]`)), 'TOO_MANY_BANDS');
});

test('out of range values are refused, the limits themselves are fine', () => {
  for (const b of [band({ freq: 19.9 }), band({ freq: 20001 }), band({ gain: 12.1 }), band({ gain: -12.1 }), band({ q: 0.09 }), band({ q: 10.1 }), band({ freq: -5 })]) {
    assert.equal(refusedWith(json(`"bands":[${b}]`)), 'OUT_OF_RANGE', b);
  }
  assert.equal(refusedWith(json('"preamp":0.1,"bands":[]')), 'OUT_OF_RANGE');
  assert.equal(refusedWith(json('"preamp":-30.5,"bands":[]')), 'OUT_OF_RANGE');
  assert.equal(refusedWith(json('"device":{"bass":11,"mid":0,"treble":0}')), 'OUT_OF_RANGE');
  assert.equal(refusedWith(json('"device":{"bass":0,"mid":-11,"treble":0}')), 'OUT_OF_RANGE');
  assert.equal(refusedWith(json('"device":{"bass":1.5,"mid":0,"treble":0}')), 'OUT_OF_RANGE');
  assert.equal(eq.parse(json(`"preamp":-30,"bands":[${band({ freq: 20, gain: -12, q: 0.1 })},${band({ freq: 20000, gain: 12, q: 10 })}]`)).ok, true);
  assert.equal(eq.parse(json('"device":{"bass":-10,"mid":0,"treble":10}')).ok, true);
});

test('wrong types and missing parts are refused', () => {
  for (const t of [
    json('"bands":[{"type":"bell","freq":1000,"gain":1,"q":1}]'),
    json('"bands":[{"type":"peak","freq":"1000","gain":1,"q":1}]'),
    json('"bands":[{"type":"peak","gain":1,"q":1}]'),
    json('"bands":[{"type":"peak","freq":1000,"gain":null,"q":1}]'),
    json('"bands":[{"type":"peak","freq":1000,"gain":1,"q":1,"on":"yes"}]'),
    json('"bands":[5]'), json('"bands":"none"'), json('"preamp":"-3","bands":[]'),
    json('"device":{"bass":1,"mid":2}'), json('"device":[1,2,3]'), json('"name":5,"bands":[]'),
    json('"name":"","x":1'), json('"bands":[],"device":{"bass":0,"mid":0,"treble":0}'),
  ]) refusedWith(t);
});

test('over-long or odd text fields are refused', () => {
  refusedWith(json(`"name":"${'a'.repeat(41)}","bands":[]`));
  assert.equal(eq.parse(json(`"name":"${'a'.repeat(40)}","bands":[]`)).ok, true);
  refusedWith(json(`"maker":"${'a'.repeat(61)}","bands":[]`));
  refusedWith(json('"name":"a\\u0000b","bands":[]'));
});

test('huge text is refused before it is read', () => {
  assert.equal(refusedWith('RURU-EQ1:' + 'A'.repeat(eq.MAX_TEXT_LENGTH)), 'TOO_BIG');
  assert.equal(refusedWith('{' + ' '.repeat(eq.MAX_TEXT_LENGTH) + 'x}'), 'TOO_BIG');
});

test('broken codes are refused', () => {
  const good = eq.toCode(profile);
  const enc = (bytes) => 'RURU-EQ1:' + eq.bytesToBase64Url(bytes);
  for (const t of [
    good.slice(0, -7), 'RURU-EQ1:', 'RURU-EQ1:!!!!', 'RURU-EQ1:@@@@@@@@', 'RURU-EQ1:aaaaa',
    enc(Uint8Array.of(0xc3, 0x28)), enc(new TextEncoder().encode('not json')), enc(new TextEncoder().encode('{"format":"ruru-eq","version":1}')),
  ]) refusedWith(t);
});

test('NaN and Infinity are refused', () => {
  refusedWith(json('"preamp":NaN,"bands":[]'));
  refusedWith(json('"bands":[{"type":"peak","freq":Infinity,"gain":1,"q":1}]'));
  refusedWith(json('"bands":[{"type":"peak","freq":1e999,"gain":1,"q":1}]'));
});

test('parsing never throws on noise', () => {
  for (const s of ['{', '{"', '[[[[[', 'RURU-EQ1:{', '\u0000\u0001', '{"format":"ruru-eq","version":1,"bands":[{', 'RURU-EQ99999999999:AAAA']) eq.parse(s);
  let x = 12345;
  const alphabet = '{}[]":,.-0123456789abcdefRURUEQ=_ ';
  for (let n = 0; n < 300; n++) {
    let s = '';
    for (let i = 0; i < 1 + (x % 60); i++) { x = (x * 1103515245 + 12345) & 0x7fffffff; s += alphabet[(x + i) % alphabet.length]; }
    eq.parse(s);
  }
  for (const v of [null, undefined, 5, {}, []]) eq.parse(v);
});

test('missing optional parts get defaults, extra keys are ignored', () => {
  const p = parsed(json('"bands":[{"type":"low_shelf","freq":100,"gain":2}]'));
  assert.deepEqual(p.curve, { kind: 'parametric', preamp: 0, bands: [{ type: 'low_shelf', freq: 100, gain: 2, q: 1.41, on: true }] });
  assert.equal(p.name, null);
  assert.deepEqual(parsed(json('"future":{"a":1},"bands":[]')).curve, { kind: 'parametric', preamp: 0, bands: [] });
});

// ---- the library rules on top

const code = (preamp, bands) => eq.toCode({ name: 'x', app: null, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });
const pk = (freq, gain, q = 1.41, type = 'peak') => ({ type, freq, gain, q, on: true });

test('safety: peak after preamp at most 0 dB', () => {
  assert.equal(eq.validateForLibrary(code(-5, [pk(1000, 4)])).ok, true);
  const hot = eq.validateForLibrary(code(0, [pk(1000, 6)]));
  assert.equal(hot.ok, false); assert.equal(hot.error, 'PEAK_ABOVE_ZERO');
  // a preamp that is 0.2 dB short is refused, one that is 0.04 dB short is within the slack of a 0.1 dB preamp
  const peak = eq.peakAfterPreampDb({ kind: 'parametric', preamp: 0, bands: [pk(1000, 6)] });
  assert.ok(peak > 5.9 && peak < 6.1, `peak ${peak}`);
  assert.equal(eq.validateForLibrary(code(-(Math.round(peak * 10) / 10), [pk(1000, 6)])).ok, true);
  assert.equal(eq.validateForLibrary(code(-(peak - 0.2), [pk(1000, 6)])).ok, false);
});

test('safety: stacked bands add up, so a quiet-looking list can still be refused', () => {
  const stacked = Array.from({ length: 5 }, () => pk(1000, 6, 1));
  const r = eq.validateForLibrary(code(-6, stacked));
  assert.equal(r.ok, false);
  assert.ok(r.peakDb > 20);
});

test('safety: switched-off bands do not count; device and empty curves are not library curves', () => {
  const off = { ...pk(1000, 12), on: false };
  assert.equal(eq.validateForLibrary(code(-3, [off, pk(2000, 2)])).ok, true);
  assert.equal(eq.validateForLibrary(code(0, [off])).error, 'EMPTY_CURVE');
  assert.equal(eq.validateForLibrary(eq.toCode({ ...profile, curve: { kind: 'device', bass: 1, mid: 0, treble: 0 } })).error, 'DEVICE_NOT_SUPPORTED');
});

test('sharing: the headphones\' own bass, mid and treble become three bands the library takes', () => {
  const steps = [-10, -5, -1, 0, 1, 3, 8, 10];
  for (const bass of steps) for (const mid of steps) for (const treble of steps) {
    const own = { name: 'Mine', app: '0.3.9', maker: 'Bose', model: 'QC Ultra', curve: { kind: 'device', bass, mid, treble } };
    const code = eq.toCode(eq.asBands(own)), at = `${bass} ${mid} ${treble}`;
    if (!bass && !mid && !treble) { assert.equal(eq.validateForLibrary(code).ok, false, 'three zeros change nothing'); continue; }
    const r = eq.validateForLibrary(code);
    assert.equal(r.ok, true, `${at}: ${r.error}`);
    assert.deepEqual(r.profile.curve.bands.map((b) => b.gain), [bass, mid, treble], at);
    assert.ok(r.peakDb <= eq.PEAK_SLACK_DB, at);
    assert.equal(r.profile.model, 'QC Ultra');
  }
  assert.equal(eq.asBands(profile), profile, 'a full equaliser curve stays as it is');
});

test('safety: a cut-only curve is fine at 0 dB preamp', () => {
  assert.equal(eq.validateForLibrary(code(0, [pk(3000, -6), pk(100, -2, 0.7, 'low_shelf')])).ok, true);
});

test('response: a +6 dB peak with Q 1.41 reaches +6 dB at its centre; a shelf settles at its gain', () => {
  const [c] = eq.responseDb([pk(1000, 6)], [1000]);
  assert.ok(Math.abs(c - 6) < 0.01, `centre ${c}`);
  const [lo, hi] = eq.responseDb([pk(1000, 6, 0.7, 'low_shelf')], [20, 20000]);
  assert.ok(Math.abs(lo - 6) < 0.3 && Math.abs(hi) < 0.3, `${lo} ${hi}`);
});

test('the safety check is quick enough for a 10 ms Worker (20 bands, 2048 points)', () => {
  const bands = Array.from({ length: 20 }, (_, i) => pk(40 * Math.pow(1.35, i), i % 2 ? -3 : 2, 1.2));
  const t0 = performance.now();
  for (let i = 0; i < 20; i++) eq.checkSafety({ kind: 'parametric', preamp: -10, bands });
  const each = (performance.now() - t0) / 20;
  assert.ok(each < 8, `${each.toFixed(2)} ms each`);
});

test('previewPath draws a path inside its box', () => {
  const { d, zeroY } = eq.previewPath({ kind: 'parametric', preamp: -4, bands: [pk(1000, 4)] }, 160, 48);
  assert.match(d, /^M0 [\d.]+L/);
  assert.equal(zeroY, 24);
  for (const y of d.match(/ ([\d.]+)/g)) assert.ok(Number(y) >= 0 && Number(y) <= 48);
});

// Finding D1: the website and server refuse what the app refuses, so a code reads the same everywhere.
test('reader parity with the app: padding, byte order marks, nesting, whitespace', () => {
  const BOM = String.fromCharCode(0xfeff), US = String.fromCharCode(0x1f), NBSP = String.fromCharCode(0xa0);
  const j = json('"device":{"bass":1,"mid":1,"treble":1}');
  const c = eq.toCode(parsed(j));
  const body = c.slice(9), need = (4 - body.length % 4) % 4;
  parsed(c + '='.repeat(need));
  assert.equal(refusedWith(c + '='.repeat(need + 1)), 'DAMAGED', 'too much padding');
  if (need === 2) assert.equal(refusedWith(c + '='), 'DAMAGED', 'too little padding');
  // A last symbol with bits the bytes do not use is not base64 the app reads.
  const last = body[body.length - 1], alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
  if (need > 0) assert.equal(refusedWith(c.slice(0, -1) + alphabet[alphabet.indexOf(last) + 1]), 'DAMAGED', 'non-zero pad bits');
  parsed(BOM + j);
  assert.equal(refusedWith(BOM + BOM + j), 'NOT_A_PROFILE', 'two byte order marks');
  parsed(' ' + NBSP + j + US + '\n');
  parsed(json('"x":' + '['.repeat(30) + ']'.repeat(30) + ',"device":{"bass":1,"mid":1,"treble":1}'));
  assert.equal(refusedWith(json('"x":' + '['.repeat(32) + ']'.repeat(32) + ',"device":{"bass":1,"mid":1,"treble":1}')), 'NOT_A_PROFILE', 'nesting past 32');
  assert.equal(refusedWith('RURU-EQ' + String.fromCharCode(0x661) + ':' + body), 'NOT_A_PROFILE', 'only ASCII digits name the version');
  assert.equal(parsed(json('"name":"  Warm' + '\\' + 'u001f","device":{"bass":1,"mid":1,"treble":1}')).name, 'Warm', 'trimmed the way Kotlin trims');
});
