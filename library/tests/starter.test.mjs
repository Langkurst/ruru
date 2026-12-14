// The starter profiles: they pass the library's own safety rule, and a list narrowed to one model still holds them.
import test from 'node:test';
import assert from 'node:assert/strict';
import { route } from '../src/api.mjs';
import { validateForLibrary } from '../src/eqcore.mjs';
import { fakeD1 } from './fakeD1.mjs';
import { STARTERS, buildStarterSql } from '../seed/build-starter.mjs';

test('the five starters are safe, gentle and listed for every headphone', async () => {
  const DB = fakeD1();
  const { sql } = await buildStarterSql();
  DB.raw.exec(sql);
  const list = async (qs) => JSON.parse(await (await route(new Request(`https://ruru.test/api/library${qs}`, { headers: { 'cf-connecting-ip': '203.0.113.9' } }), { DB }, { now: () => Date.UTC(2026, 11, 10) })).text()).profiles;
  const sony = await list('?maker=Sony&model=WH-1000XM5');
  assert.equal(sony.length, STARTERS.length);
  assert.equal((await list('?tag=bass&maker=Bose&model=QuietComfort%20Ultra%20Headphones')).length, 2);
  for (const p of sony) {
    const v = validateForLibrary(p.code);
    assert.ok(v.ok, p.title);
    assert.ok(v.peakDb <= 0.05, `${p.title} peak`);
    assert.ok(v.profile.curve.bands.every((b) => Math.abs(b.gain) <= 6), `${p.title} gain`);
    assert.ok(p.note.length > 20 && p.title.length < 30);
  }
});
