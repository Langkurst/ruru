// The maker's name on the website, changed in one go.
//
//   node site-src/maker.mjs "New Name"             the name under "Why I made this" and on the waiting list page
//   node site-src/maker.mjs "New Name" NewAccount  also every link to the GitHub account (after renaming it on GitHub)
//
// site-src/maker.json holds the names in use now. The pages are built again afterwards.
// The app's hidden id (io.github.langkurst.ruru) must never change, or people lose their settings; this leaves it alone.

import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const file = path.join(here, 'maker.json');
const now = JSON.parse(fs.readFileSync(file, 'utf8'));
const [name = now.name, github = now.github] = process.argv.slice(2);
if (!name.trim() || /[<>&"\\]/.test(name)) throw new Error('maker: that name cannot be used on a page');
if (!/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$/.test(github)) throw new Error('maker: that is not a GitHub account name');

const at = (...p) => path.join(here, ...p);
const change = (p, pairs) => {
  const before = fs.readFileSync(p, 'utf8');
  const after = pairs.reduce((t, [a, b]) => t.split(a).join(b), before);
  if (after !== before) fs.writeFileSync(p, after);
  return after !== before;
};

let count = 0;
for (const f of fs.readdirSync(at('i18n')).filter((x) => x.endsWith('.json'))) count += change(at('i18n', f), [[`"story.sign": "${now.name}`, `"story.sign": "${name}`]]);
count += change(at('..', 'site', 'waitlist', 'index.html'), [[`<p class="sign">${now.name}`, `<p class="sign">${name}`]]);
if (github !== now.github) {
  const links = [[`github.com/${now.github}`, `github.com/${github}`], [`api.github.com/repos/${now.github}/`, `api.github.com/repos/${github}/`], [`>${now.github}</a>`, `>${github}</a>`]];
  const pages = [at('template.html'), ...fs.readdirSync(at('pages')).map((x) => at('pages', x)), at('..', 'site', 'app.js'), at('..', 'site', 'code-signing.html')];
  for (const p of pages) count += change(p, links);
}
fs.writeFileSync(file, JSON.stringify({ name, github }, null, 2) + '\n');
execFileSync(process.execPath, [at('build.mjs')], { stdio: 'inherit' });
console.log(`maker: ${count} files changed. Now ${name}, github.com/${github}`);
