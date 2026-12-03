// Migration 0002 on a database that already holds data from 0001: every row, id, vote and index survives.
// Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { migrationsDir } from './fakeD1.mjs';

const read = (name) => fs.readFileSync(path.join(migrationsDir, name), 'utf8');
const files = fs.readdirSync(migrationsDir).filter((n) => n.endsWith('.sql')).sort();
const NOW = Math.floor(Date.now() / 1000);

function liveLikeDb() {
  const db = new DatabaseSync(':memory:'); // foreign keys are on, as they are in D1
  db.exec(read('0001_init.sql'));
  const p = db.prepare("INSERT INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
  p.run('aaaaaaaaaaaa', 'Seeded one', 'Bose', 'QuietComfort Ultra Headphones', '1st Gen', '', 'RURU-EQ1:seed1', 'hash-a', 'autoeq', 'AutoEq by someone', 'approved', 3, 1000, 1000);
  p.run('bbbbbbbbbbbb', 'Shared by a person', 'Sony', 'WH-1000XM5', '', 'A note', 'RURU-EQ1:com1', 'hash-b', 'community', '', 'approved', 2, 2000, 2100);
  p.run('cccccccccccc', 'Waiting', 'Sony', 'WH-1000XM4', '', '', 'RURU-EQ1:com2', 'hash-c', 'community', '', 'pending', 0, 3000, null);
  p.run('dddddddddddd', 'Turned down', 'Sony', 'WH-1000XM4', '', '', 'RURU-EQ1:com3', 'hash-d', 'community', '', 'rejected', 0, 4000, 4100);
  const v = db.prepare('INSERT INTO votes (profile_id, voter_hash, created_at) VALUES (?, ?, ?)');
  v.run('aaaaaaaaaaaa', 'v1', NOW - 100); v.run('aaaaaaaaaaaa', 'v2', NOW - 200); v.run('aaaaaaaaaaaa', 'v3', NOW - 20 * 86400);
  v.run('bbbbbbbbbbbb', 'v1', NOW - 86400 - 50); v.run('bbbbbbbbbbbb', 'v4', NOW - 3 * 86400);
  db.prepare('INSERT INTO rate_hits (key, expires_at, count) VALUES (?, ?, ?)').run('k1', NOW + 1000, 4);
  return db;
}

const dump = (db, sql) => db.prepare(sql).all().map((r) => ({ ...r }));

test('0002 on existing data keeps every profile, id, vote, counter and rate row', () => {
  const db = liveLikeDb();
  const before = {
    profiles: dump(db, 'SELECT * FROM profiles ORDER BY id'),
    votes: dump(db, 'SELECT * FROM votes ORDER BY profile_id, voter_hash'),
    rates: dump(db, 'SELECT * FROM rate_hits'),
  };
  assert.equal(before.profiles.length, 4); assert.equal(before.votes.length, 5);
  db.exec(read('0002_community_v2.sql'));

  const after = dump(db, 'SELECT * FROM profiles ORDER BY id');
  assert.equal(after.length, 4);
  for (let i = 0; i < 4; i++) {
    const old = before.profiles[i], now = after[i];
    for (const k of Object.keys(old)) assert.equal(now[k], old[k], `${old.id}.${k}`);
    assert.equal(now.name, ''); assert.equal(now.tags, ''); assert.equal(now.owner, '');
    assert.equal(now.version, 1); assert.equal(now.versions, 1); assert.equal(now.updated_at, old.created_at); assert.equal(now.restored, 0);
  }
  assert.deepEqual(dump(db, 'SELECT * FROM votes ORDER BY profile_id, voter_hash'), before.votes, 'no vote lost');
  assert.deepEqual(dump(db, 'SELECT * FROM rate_hits'), before.rates);
  assert.deepEqual(dump(db, 'PRAGMA foreign_key_check'), [], 'every vote still points at a profile');
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM votes').get().n, 5);
});

test('0002: versions, week counters and the new tables start out right', () => {
  const db = liveLikeDb();
  db.exec(read('0002_community_v2.sql'));
  const v = dump(db, 'SELECT profile_id, version, code, code_hash, created_at FROM profile_versions ORDER BY profile_id');
  assert.deepEqual(v.map((r) => [r.profile_id, r.version, r.code, r.code_hash, r.created_at]), [
    ['aaaaaaaaaaaa', 1, 'RURU-EQ1:seed1', 'hash-a', 1000], ['bbbbbbbbbbbb', 1, 'RURU-EQ1:com1', 'hash-b', 2000],
    ['cccccccccccc', 1, 'RURU-EQ1:com2', 'hash-c', 3000], ['dddddddddddd', 1, 'RURU-EQ1:com3', 'hash-d', 4000],
  ]);
  // votes in the last eight days are counted per day; the one from 20 days ago is not
  const days = dump(db, 'SELECT profile_id, day, n FROM vote_days');
  assert.equal(days.reduce((a, r) => a + r.n, 0), 4);
  assert.ok(days.every((r) => r.day >= Math.floor(NOW / 86400) - 8));
  for (const t of ['profile_tags', 'reports']) assert.equal(db.prepare(`SELECT COUNT(*) AS n FROM ${t}`).get().n, 0);
});

test('0002: the indexes are back, the unique curve rule still holds, "hidden" is allowed and cascades still work', () => {
  const db = liveLikeDb();
  db.exec(read('0002_community_v2.sql'));
  const idx = dump(db, "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'profiles'").map((r) => r.name);
  for (const n of ['profiles_code_hash', 'profiles_by_votes', 'profiles_by_new', 'profiles_by_model', 'profiles_by_owner', 'profiles_by_trend', 'profiles_by_cday']) assert.ok(idx.includes(n), n);
  // trend is the last seven days of votes as of today; cday is the day a profile was shared (a generated column)
  const today = Math.floor(NOW / 86400);
  const a = db.prepare("SELECT trend, trend_day, cday FROM profiles WHERE id = 'aaaaaaaaaaaa'").get();
  assert.deepEqual({ ...a }, { trend: 2, trend_day: today, cday: Math.floor(1000 / 86400) });
  assert.equal(db.prepare("SELECT trend FROM profiles WHERE id = 'bbbbbbbbbbbb'").get().trend, 2);
  const ins = (id, hash, status) => db.prepare("INSERT INTO profiles (id, title, maker, model, code, code_hash, source, status, created_at) VALUES (?, 't', 'm', 'm', 'c', ?, 'community', ?, 1)").run(id, hash, status);
  assert.throws(() => ins('eeeeeeeeeeee', 'hash-b', 'approved'), /UNIQUE/);
  ins('eeeeeeeeeeee', 'hash-d', 'approved');                        // a rejected row's curve may be shared again, as before
  ins('ffffffffffff', 'hash-new', 'hidden');
  assert.throws(() => ins('111111111111', 'hash-x', 'bogus'), /CHECK/);
  assert.throws(() => db.prepare("INSERT INTO votes (profile_id, voter_hash, created_at) VALUES ('nope', 'x', 1)").run(), /FOREIGN KEY/);
  db.prepare("DELETE FROM profiles WHERE id = 'aaaaaaaaaaaa'").run();
  for (const t of ['votes', 'profile_versions', 'vote_days']) assert.equal(db.prepare(`SELECT COUNT(*) AS n FROM ${t} WHERE profile_id = 'aaaaaaaaaaaa'`).get().n, 0, t);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM votes').get().n, 2);
});

test('the old statements the seed import writes still run on the new table', () => {
  const db = liveLikeDb();
  db.exec(read('0002_community_v2.sql'));
  db.exec("INSERT OR IGNORE INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at) VALUES ('999999999999', 'T', 'M', 'N', '', '', 'c', 'h9', 'autoeq', 'AutoEq', 'approved', 0, 5, 5);");
  const r = db.prepare("SELECT version, versions, name, tags, owner, updated_at FROM profiles WHERE id = '999999999999'").get();
  assert.deepEqual({ ...r }, { version: 1, versions: 1, name: '', tags: '', owner: '', updated_at: 0 });
});

test('migrations are numbered in order, 0001 is untouched', () => {
  assert.deepEqual(files.slice(0, 2), ['0001_init.sql', '0002_community_v2.sql']);
});
