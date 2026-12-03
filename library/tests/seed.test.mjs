// The text rules and the AutoEq seed import. Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import { clean, hasProfanity, hasLink } from '../src/text.mjs';
import { toCode, validateForLibrary } from '../src/eqcore.mjs';
import { buildSeedSql } from '../seed/import.mjs';
import { fakeD1 } from './fakeD1.mjs';

const pk = (freq, gain, q = 1.41) => ({ type: 'peak', freq, gain, q, on: true });
const code = (preamp, bands) => toCode({ name: null, app: null, maker: null, model: null, curve: { kind: 'parametric', preamp, bands } });

test('clean: spaces, control characters, non-strings', () => {
  assert.equal(clean('  a \n\t b  '), 'a b');
  assert.equal(clean(5), '');
  assert.equal(clean(undefined), '');
  assert.equal(clean('e' + String.fromCharCode(0x301)), String.fromCharCode(0xe9)); // NFC
});

test('profanity: whole words, look-alikes, and no false hits', () => {
  assert.equal(hasProfanity('what the fuck'), true);
  assert.equal(hasProfanity('SH1T'), true);
  assert.equal(hasProfanity('f.u.c.k'), true); // spaced-out letters are joined (the full list of cases is in wordfilter.test.mjs)
  assert.equal(hasProfanity('Scunthorpe', 'class', 'assess', 'cockpit', 'Bass boost'), false);
  assert.equal(hasLink('see www.x.com'), true);
  assert.equal(hasLink('mail me@x.io'), true);
  assert.equal(hasLink('Sony WH-1000XM5 v2.0'), false);
});

test('seed: good rows become INSERT OR IGNORE statements that run twice without doubling', async () => {
  const rows = [
    { title: 'Sony WH-1000XM5', maker: 'Sony', model: 'WH-1000XM5', generation: '', code: code(-4, [pk(1000, 3)]), credit: 'AutoEq, oratory1990' },
    { title: "Bose QC Ultra's 'best'", maker: 'Bose', model: 'QuietComfort Ultra', code: code(-6, [pk(100, 5), pk(3000, -2)]), credit: 'AutoEq' },
  ];
  const { sql, accepted, skipped } = await buildSeedSql(rows, 1000);
  assert.equal(accepted, 2); assert.deepEqual(skipped, []);
  const db = fakeD1();
  db.raw.exec(sql); db.raw.exec(sql);
  const all = db.raw.prepare('SELECT * FROM profiles ORDER BY title').all();
  assert.equal(all.length, 2);
  assert.ok(all.every((r) => r.status === 'approved' && r.source === 'autoeq' && r.votes === 0));
  assert.equal(all.find((r) => r.maker === 'Bose').title, "Bose QC Ultra's 'best'");
  assert.ok(all.every((r) => validateForLibrary(r.code).ok));
});

test('seed: unsafe, malformed and incomplete rows are skipped with a reason', async () => {
  const rows = [
    { title: 'Too loud', maker: 'X', model: 'Y', code: code(0, [pk(1000, 9)]), credit: 'c' },
    { title: 'Not a code', maker: 'X', model: 'Y', code: 'hello', credit: 'c' },
    { title: '', maker: 'X', model: 'Y', code: code(-4, [pk(1000, 3)]), credit: 'c' },
    { title: 'No credit', maker: 'X', model: 'Y', code: code(-4, [pk(1000, 3)]) },
    { title: 'x'.repeat(81), maker: 'X', model: 'Y', code: code(-4, [pk(1000, 3)]), credit: 'c' },
    null,
    { title: 'Fine', maker: 'X', model: 'Y', code: code(-4, [pk(1000, 3)]), credit: 'c' },
  ];
  const { accepted, skipped } = await buildSeedSql(rows);
  assert.equal(accepted, 1);
  assert.equal(skipped.length, 6);
  assert.match(skipped[0].reason, /PEAK_ABOVE_ZERO/);
  await assert.rejects(() => buildSeedSql({}), /array/);
});

test('a real seed credit with two links fits the credit limit', async () => {
  const { LIMITS } = await import('../src/text.mjs');
  const fs = await import('node:fs');
  const seed = JSON.parse(fs.readFileSync(new URL('../seed/autoeq.json', import.meta.url), 'utf8'));
  for (const row of seed) assert.ok(row.credit.length <= LIMITS.credit, `credit ${row.credit.length} > ${LIMITS.credit}`);
});