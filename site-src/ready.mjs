// Run right before publishing: node site-src/ready.mjs
// Stops a publish while a page still holds a placeholder such as [RURU CONTACT ADDRESS].
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const site = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'site');
const found = [];
for (const f of fs.readdirSync(site, { recursive: true })) {
  if (!/\.html$/.test(f)) continue;
  for (const m of fs.readFileSync(path.join(site, f), 'utf8').matchAll(/\[[A-Z][A-Z ]{3,}\]/g)) found.push(`${f}: ${m[0]}`);
}
if (found.length) { console.error('Not ready to publish. Fill these in first:\n' + found.join('\n')); process.exit(1); }
console.log('ready: no placeholders left');
