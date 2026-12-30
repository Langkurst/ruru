// Writes library/src/models.mjs, the headphones the test results are checked against, from library/seed/models.json
// (the models in the app's code) and the Sony list below. No network.
// Usage: node library/seed/build-models.mjs [--check]
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
// Sony headphones tell Ruru their own name, so the app has no table of them. These are the ones the code and its tests name.
const SONY = ['WH-1000XM6', 'WH-1000XM5', 'WH-1000XM4', 'WH-1000XM3', 'WH-ULT900N', 'WH-CH720N', 'WF-1000XM5', 'WF-1000XM4', 'WF-1000XM3', 'WF-C710N', 'WF-C700N', 'WF-C510', 'WF-C500', 'LinkBuds', 'LinkBuds S', 'LinkBuds Fit'];
const MAKERS = ['Bose', 'Sony', 'Sennheiser', 'Soundcore', 'JBL', 'Skullcandy', 'Logitech', 'Apple', 'Beats'];

const seed = JSON.parse(readFileSync(join(here, 'models.json'), 'utf8'));
const byMaker = Object.fromEntries(MAKERS.map((m) => [m, []]));
for (const m of seed) byMaker[m.maker].push(m.generation ? `${m.model} (${m.generation})` : m.model);
byMaker.Sony = SONY;
const text = '// Written by library/seed/build-models.mjs. Do not edit here.\n'
  + '// Model names as the app reports them, by maker.\n'
  + 'export const MODELS = Object.freeze({\n'
  + MAKERS.map((m) => `  ${m}: [${byMaker[m].map((x) => JSON.stringify(x)).join(', ')}],\n`).join('')
  + '});\n';
const out = join(here, '..', 'src', 'models.mjs');
if (process.argv.includes('--check')) {
  if (readFileSync(out, 'utf8').replace(/\r\n/g, '\n') !== text) { console.error('library/src/models.mjs is out of date. Run: node library/seed/build-models.mjs'); process.exit(1); }
} else writeFileSync(out, text);
