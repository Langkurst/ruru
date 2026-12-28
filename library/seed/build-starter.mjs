// Builds library/seed/starter.sql: the five starter profiles that every headphone can use, and plainer titles and notes for the
// four AutoEq profiles. Nothing here runs against the live database; see library/NOTES.md for how the owner applies it.
//
//   node library/seed/build-starter.mjs            (writes starter.sql, prints each profile's peak and preamp)
//
// The starters are small, gentle curves (no band above +6 dB) made by reasoning, not by listening. They are marked as "Starter"
// in their notes and are not marked as recommended until the owner has listened to each on real headphones.
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { toCode, curveJson, validateForLibrary, bandsPeakDb } from '../src/eqcore.mjs';
import { sha256Hex } from '../src/crypto.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const NOW = 1796860800; // 10 December 2026, fixed so the SQL is the same every time
const band = (type, freq, gain, q = 0.7) => ({ type, freq, gain, q, on: true });

export const STARTERS = [
  { title: 'Gentle bass boost', tags: ['bass'], bands: [band('low_shelf', 100, 3.5)],
    note: 'A little more thump for pop, hip hop and film. A good first one to try. Made for any headphones.' },
  { title: 'Big bass', tags: ['bass'], bands: [band('low_shelf', 90, 6), band('peak', 55, 1.5, 1)],
    note: 'Strong low end for dance, drum and bass and hip hop. It can sound boomy on rock and voices. Made for any headphones.' },
  { title: 'Clear voices', tags: ['vocals', 'podcasts'], bands: [band('low_shelf', 150, -1.5), band('peak', 2500, 3, 1), band('peak', 4000, 1.5, 1)],
    note: 'Lifts speech and singing so you catch every word at a low volume. Good for podcasts, audiobooks and calls. Made for any headphones.' },
  { title: 'Softer highs', tags: ['warm'], bands: [band('high_shelf', 6000, -3), band('peak', 3500, -1, 1)],
    note: 'Takes the edge off harsh or hissy recordings so long listening is easier on the ears. Made for any headphones.' },
  { title: 'Warm and smooth', tags: ['warm'], bands: [band('low_shelf', 120, 2), band('high_shelf', 5000, -3)],
    note: 'A cosy, relaxed sound for jazz, acoustic and late at night. Made for any headphones.' },
];

// Plainer words for the four AutoEq profiles, matched by maker and model.
export const RETITLE = [
  ['Bose', 'QuietComfort Ultra Headphones', 'Neutral sound for Bose QuietComfort Ultra'],
  ['Bose', 'QuietComfort 45 / QC SE', 'Neutral sound for Bose QuietComfort 45 and SE'],
  ['Sennheiser', 'MOMENTUM 4', 'Neutral sound for Sennheiser Momentum 4'],
  ['Soundcore', 'Space Q45', 'Neutral sound for Soundcore Space Q45'],
];
export const RETITLE_NOTE = 'Evens out this model toward a balanced, neutral sound, worked out from measurements of the headphones. Made by AutoEq from Kuulokenurkka measurements.';

const q = (s) => `'${String(s).replace(/'/g, "''")}'`;

export async function buildStarterSql() {
  const out = [], report = [];
  for (const s of STARTERS) {
    const peak = bandsPeakDb(s.bands);
    const preamp = Math.min(0, Math.floor(-peak * 10) / 10 - 0.1);
    const code = toCode({ name: s.title, app: null, maker: 'Any', model: 'All headphones', curve: { kind: 'parametric', preamp, bands: s.bands } });
    const v = validateForLibrary(code);
    if (!v.ok) throw new Error(`${s.title}: ${v.error}`);
    const hash = await sha256Hex(code), curveHash = await sha256Hex(curveJson(v.profile.curve)), id = hash.slice(0, 12);
    report.push(`${s.title}: peak ${peak.toFixed(2)} dB, preamp ${preamp} dB, after ${v.peakDb.toFixed(2)} dB`);
    out.push(`INSERT OR IGNORE INTO profiles (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at, name, tags, owner, version, versions, updated_at, restored) VALUES (${q(id)}, ${q(s.title)}, 'Any', 'All headphones', '', ${q(s.note)}, ${q(code)}, ${q(curveHash)}, 'community', '', 'approved', 0, ${NOW}, ${NOW}, 'Ruru', ${q(s.tags.join(','))}, '', 1, 1, ${NOW}, 0);`);
    for (const t of s.tags) out.push(`INSERT OR IGNORE INTO profile_tags (tag, profile_id, votes, trend, created_at) VALUES (${q(t)}, ${q(id)}, 0, 0, ${NOW});`);
  }
  for (const [maker, model, title] of RETITLE) {
    out.push(`UPDATE profiles SET title = ${q(title)}, note = ${q(RETITLE_NOTE)} WHERE source = 'autoeq' AND title = 'AutoEq: Kuulokenurkka target' AND maker = ${q(maker)} AND model = ${q(model)} AND note = '';`);
  }
  return { sql: out.join('\n') + '\n', report };
}

if (process.argv[1] && import.meta.url.endsWith(process.argv[1].replace(/\\/g, '/').split('/').pop())) {
  const { sql, report } = await buildStarterSql();
  fs.writeFileSync(join(here, 'starter.sql'), sql);
  console.log(report.join('\n'));
}
