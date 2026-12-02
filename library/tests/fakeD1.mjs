// A stand-in for a D1 binding on Node's built-in SQLite (node:sqlite), loaded with the real migrations.
// It supports what the API uses: prepare().bind().first() / all() / run(), and batch().
import { DatabaseSync } from 'node:sqlite';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
export const migrationsDir = path.join(here, '..', 'migrations');

class Statement {
  constructor(db, sql, args = []) { this.db = db; this.sql = sql; this.args = args; }
  bind(...args) { return new Statement(this.db, this.sql, args); }
  _run() {
    const st = this.db.prepare(this.sql);
    const returns = /\breturning\b/i.test(this.sql) || /^\s*select/i.test(this.sql);
    if (returns) return { results: st.all(...this.args).map((r) => ({ ...r })), meta: { changes: 0 } };
    const r = st.run(...this.args);
    return { results: [], meta: { changes: Number(r.changes) } };
  }
  async first() { return this._run().results[0] ?? null; }
  async all() { const r = this._run(); return { results: r.results, success: true, meta: r.meta }; }
  async run() { const r = this._run(); return { success: true, results: r.results, meta: r.meta }; }
}

export function fakeD1() {
  const raw = new DatabaseSync(':memory:');
  for (const f of fs.readdirSync(migrationsDir).filter((n) => n.endsWith('.sql')).sort()) raw.exec(fs.readFileSync(path.join(migrationsDir, f), 'utf8'));
  return {
    raw,
    prepare: (sql) => new Statement(raw, sql),
    async batch(statements) {
      raw.exec('BEGIN');
      try { const out = statements.map((s) => s._run()); raw.exec('COMMIT'); return out; } catch (e) { raw.exec('ROLLBACK'); throw e; }
    },
  };
}
