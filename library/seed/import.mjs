// Turns library/seed/autoeq.json into SQL for the library, checking every profile on the way.
//
//   node library/seed/import.mjs library/seed/autoeq.json --out library/seed/autoeq.sql
//   npx wrangler d1 execute ruru-library --remote --file library/seed/autoeq.sql      (or --local to try it)
//
// Input format: a JSON array of
//   { "title": "Sony WH-1000XM5", "maker": "Sony", "model": "WH-1000XM5", "generation": "", "code": "RURU-EQ1:...", "credit": "AutoEq (oratory1990)" }
// title (at most 80 characters), maker and model (60), code and credit (120) are required; generation may be "" or missing.
// Every code is read by the same validator as the website and must pass the safety rule (no band beyond 12 dB, nothing
// above 0 dB after the preamp). A profile that fails is skipped and listed; the exit code is 1 if any were skipped, but the
// SQL for the others is still written, so one bad row never blocks the rest.
//
// The SQL is safe to run twice: ids come from the code, and INSERT OR IGNORE skips what is already there.
import fs from 'node:fs';
import { validateForLibrary, toCode, curveJson } from '../src/eqcore.mjs';
import { clean, LIMITS } from '../src/text.mjs';
import { sha256Hex } from '../src/crypto.mjs';

const q = (s) => `'${String(s).replace(/'/g, "''")}'`;

/** Checks the rows; returns { sql, accepted, skipped:[{index, title, reason}] }. */
export async function buildSeedSql(rows, now = Math.floor(Date.now() / 1000)) {
  const skipped = [], statements = [];
  if (!Array.isArray(rows)) throw new Error('The seed file must hold a JSON array.');
  for (let i = 0; i < rows.length; i++) {
    const r = rows[i] || {};
    const skip = (reason) => skipped.push({ index: i, title: typeof r.title === 'string' ? r.title.slice(0, 60) : '', reason });
    const f = { title: clean(r.title), maker: clean(r.maker), model: clean(r.model), generation: clean(r.generation), credit: clean(r.credit) };
    if (!f.title || !f.maker || !f.model || !f.credit || typeof r.code !== 'string') { skip('title, maker, model, code and credit are required'); continue; }
    if (f.title.length > LIMITS.title || f.maker.length > LIMITS.maker || f.model.length > LIMITS.model || f.generation.length > LIMITS.generation || f.credit.length > LIMITS.credit) { skip('a text is too long'); continue; }
    const v = validateForLibrary(r.code);
    if (!v.ok) { skip(`code refused: ${v.error}${v.peakDb !== undefined ? ` (peak ${v.peakDb.toFixed(2)} dB)` : ''}`); continue; }
    const code = toCode({ ...v.profile, name: f.title.slice(0, 40).trim(), maker: f.maker, model: f.model });
    const hash = await sha256Hex(code);
    const curveHash = await sha256Hex(curveJson(v.profile.curve)); // one entry per curve, as api.mjs submit
    statements.push(
      `INSERT OR IGNORE INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at) VALUES (${q(hash.slice(0, 12))}, ${q(f.title)}, ${q(f.maker)}, ${q(f.model)}, ${q(f.generation)}, '', ${q(code)}, ${q(curveHash)}, 'autoeq', ${q(f.credit)}, 'approved', 0, ${now}, ${now});`,
    );
  }
  return { sql: statements.join('\n') + (statements.length ? '\n' : ''), accepted: statements.length, skipped };
}

if (process.argv[1] && import.meta.url.endsWith(process.argv[1].replace(/\\/g, '/').split('/').pop())) {
  const args = process.argv.slice(2);
  const input = args.find((a) => !a.startsWith('--') && args[args.indexOf(a) - 1] !== '--out');
  const outIdx = args.indexOf('--out');
  if (!input || outIdx < 0 || !args[outIdx + 1]) { console.error('usage: node library/seed/import.mjs <autoeq.json> --out <file.sql>'); process.exit(2); }
  const { sql, accepted, skipped } = await buildSeedSql(JSON.parse(fs.readFileSync(input, 'utf8')));
  fs.writeFileSync(args[outIdx + 1], sql);
  console.log(`accepted ${accepted}, skipped ${skipped.length}`);
  for (const s of skipped.slice(0, 50)) console.log(`  #${s.index} ${s.title}: ${s.reason}`);
  process.exit(skipped.length ? 1 : 0);
}
