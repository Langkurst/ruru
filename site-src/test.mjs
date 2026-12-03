// Checks that need no browser: node site-src/test.mjs
//  - site/ is what the build gives
//  - site/lang-redirect.js sends the right visitors to the right page, and nobody else
//  - compareVersions in site/app.js (the app's "Check for updates" link depends on it)
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { createRequire } from 'node:module';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const site = path.join(here, '..', 'site');
let failures = 0;
const check = (name, ok, detail = '') => { if (!ok) failures++; console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${ok ? '' : ' ' + detail}`); };

try {
  execFileSync(process.execPath, [path.join(here, 'build.mjs'), '--check'], { stdio: 'pipe' });
  check('site/ is what the build gives', true);
} catch (e) { check('site/ is what the build gives', false, String(e.stderr || e)); }

// Every script the browser loads must parse: a script that fails to parse leaves its page empty, and no other check here
// loads the browser scripts (a second `const SVG` in site/eq/lib.js once broke every library page with all tests passing).
(function walk(dir) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) walk(full);
    else if (/\.m?js$/.test(entry.name)) {
      const name = 'parses: ' + path.relative(site, full).replaceAll('\\', '/');
      try { execFileSync(process.execPath, ['--check', full], { stdio: 'pipe' }); check(name, true); }
      catch (e) { check(name, false, String(e.stderr || e).split('\n').slice(0, 4).join(' ')); }
    }
  }
})(site);

const code = fs.readFileSync(path.join(site, 'lang-redirect.js'), 'utf8');
const BUILT = ['de', 'fr', 'es', 'it', 'nl', 'pt-BR', 'ja', 'zh-CN', 'ko', 'pl'];

// Runs the script as the browser would; returns where it sent the visitor (or '' if it stayed).
function run({ languages, saved, path: p = '/', webdriver = false, built = BUILT, search = '', hash = '' }) {
  let to = '';
  const links = built.map((c) => ({ getAttribute: (a) => (a === 'hreflang' ? c : 'rel'), href: `https://ruru-app.pages.dev/${c}/` }));
  links.unshift({ getAttribute: () => 'en', href: 'https://ruru-app.pages.dev/' }, { getAttribute: () => 'x-default', href: 'https://ruru-app.pages.dev/' });
  const window = {
    location: { pathname: p, search, hash, href: 'https://ruru-app.pages.dev' + p, replace: (u) => { to = u; } },
    localStorage: { getItem: () => (saved === undefined ? null : saved) },
  };
  const context = {
    window, URL,
    navigator: { languages, language: languages && languages[0], webdriver },
    document: { querySelectorAll: () => links },
  };
  vm.runInNewContext(code, context);
  return to;
}

const cases = [
  ['German browser goes to /de/', { languages: ['de-DE', 'en'] }, '/de/'],
  ['Brazilian Portuguese goes to /pt-BR/', { languages: ['pt-BR'] }, '/pt-BR/'],
  ['European Portuguese goes to /pt-BR/', { languages: ['pt-PT'] }, '/pt-BR/'],
  ['Simplified Chinese goes to /zh-CN/', { languages: ['zh-Hans-CN'] }, '/zh-CN/'],
  ['plain zh goes to /zh-CN/', { languages: ['zh'] }, '/zh-CN/'],
  ['Traditional Chinese stays', { languages: ['zh-TW', 'en'] }, ''],
  ['Hong Kong Chinese stays', { languages: ['zh-HK'] }, ''],
  ['English first stays, even if German is second', { languages: ['en-NZ', 'de'] }, ''],
  ['an unknown language then German goes to /de/', { languages: ['sv', 'de'] }, '/de/'],
  ['an unknown language stays', { languages: ['sv'] }, ''],
  ['Japanese keeps the search and the link target', { languages: ['ja'], search: '?have=0.1.1', hash: '#download' }, '/ja/?have=0.1.1#download'],
  ['a saved language wins over the browser language', { languages: ['de'], saved: 'pl' }, '/pl/'],
  ['a saved English choice stays', { languages: ['de'], saved: 'en' }, ''],
  ['a saved language that is not built stays', { languages: ['de'], saved: 'xx' }, ''],
  ['a robot (webdriver) stays', { languages: ['de'], webdriver: true }, ''],
  ['a language page never redirects', { languages: ['de'], path: '/de/' }, ''],
  ['another page never redirects', { languages: ['de'], path: '/code-signing.html' }, ''],
  ['a language that is not built stays', { languages: ['de'], built: ['fr'] }, ''],
];
for (const [name, input, want] of cases) {
  let got;
  try { got = run(input); } catch (e) { got = 'threw ' + e.message; }
  check(name, got === want, `wanted "${want}", got "${got}"`);
}

const require = createRequire(import.meta.url);
const { compareVersions } = require(path.join(site, 'app.js'));
check('compareVersions orders versions', compareVersions('0.1.10', '0.1.9') === 1 && compareVersions('0.1.2', '0.1.2') === 0 && compareVersions('0.0.9', '0.1.0') === -1);

// ---- features list, desktop screenshot and the scroll reveal
const pages = ['index.html', ...BUILT.map((c) => `${c}/index.html`)];
for (const rel of pages) {
  const html = fs.readFileSync(path.join(site, rel), 'utf8');
  const ticks = (html.match(/<svg class="ck"[^>]*>(?:(?!<\/svg>).)*<path [^>]*pathLength="1"\/><\/svg>/g) || []).length;
  check(`${rel}: 2 feature panels with 24 ticks`, (html.match(/class="feat sr"/g) || []).length === 2 && ticks === 24, `ticks ${ticks}`);
  check(`${rel}: screenshot has width, height, alt and a light source`, /<img [^>]*width="1100" height="720"[^>]*loading="lazy"[^>]*alt="[^"]+"/.test(html) && /media="\(prefers-color-scheme: light\)"/.test(html));
  check(`${rel}: nothing the CSP would block`, !/<script(?![^>]*\ssrc=)[^>]*>(?!\s*\{)/.test(html.replace(/<script id="strings"[\s\S]*?<\/script>/, '')) && !/\sstyle="/.test(html) && !/\son[a-z]+="/.test(html));
}
// ---- the support table on the site is the README's table (which a Kotlin test holds to SupportMatrix)
{
  const readme = fs.readFileSync(path.join(here, '..', 'README.md'), 'utf8').replace(/\r\n/g, '\n');
  const block = readme.split('<!-- support-table:start -->')[1].split('<!-- support-table:end -->')[0];
  const fromReadme = block.split('\n').filter((l) => l.startsWith('|') && !l.startsWith('|---')).map((l) => l.split('|').slice(1, -1).map((c) => c.trim()));
  const html = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
  const table = html.split('<div class="table-panel support">')[1].split('</table>')[0];
  const fromSite = [...table.matchAll(/<tr>(.*?)<\/tr>/g)].map((m) => [...m[1].matchAll(/<t[hd][^>]*>(.*?)<\/t[hd]>/g)].map((c) => c[1].trim()));
  check('the site support table is the README support table', JSON.stringify(fromSite) === JSON.stringify(fromReadme) && fromSite.length > 1, JSON.stringify({ fromSite, fromReadme }));
}
// ---- the EQ library pages
{
  // A Windows checkout may give the file CRLF line ends; the rules are read the same either way.
  const headers = fs.readFileSync(path.join(site, '_headers'), 'utf8').replace(/\r\n/g, '\n');
  const cspOf = (block) => (block.match(/Content-Security-Policy: (.*)/g) || []).map((l) => l.slice(28));
  const blocks = headers.split(/^(?=\S)/m);
  const general = cspOf(blocks.find((b) => b.startsWith('/*')))[0];
  check('the site CSP still allows scripts and styles from the site only, plus fetches to itself and GitHub', /script-src 'self';/.test(general) && /style-src 'self';/.test(general) && /connect-src 'self' https:\/\/api\.github\.com;/.test(general));
  const shareBlocks = ['/eq/share/', '/:lang/eq/share/'].map((p) => blocks.find((b) => b.startsWith(p + '\n')));
  check('only the share pages let Cloudflare Turnstile in, and replace the general CSP rather than add to it', shareBlocks.every((b) => b && /! Content-Security-Policy/.test(b) && /script-src 'self' https:\/\/challenges\.cloudflare\.com;/.test(b) && /frame-src https:\/\/challenges\.cloudflare\.com;/.test(b) && !/unsafe/.test(b)));
  check('no other rule loosens the CSP', !/unsafe-/.test(headers) && (headers.match(/challenges\.cloudflare\.com/g) || []).length === 4);

  for (const rel of ['eq/index.html', 'eq/share/index.html', ...BUILT.flatMap((c) => [`${c}/eq/index.html`, `${c}/eq/share/index.html`])]) {
    const html = fs.readFileSync(path.join(site, rel), 'utf8');
    check(`${rel}: nothing the CSP would block`, !/<script(?![^>]*\ssrc=)[^>]*>(?!\s*\{)/.test(html.replace(/<script id="strings"[\s\S]*?<\/script>/, '')) && !/\sstyle="/.test(html) && !/\son[a-z]+="/.test(html));
    check(`${rel}: has a title, a description, the strings and its own script`, /<title>[^<]+<\/title>/.test(html) && /name="description" content="[^"]+"/.test(html) && /<script id="strings"/.test(html) && /<script type="module" src="\/eq\/(eq|share)\.js">/.test(html));
  }
  for (const rel of pages) {
    const html = fs.readFileSync(path.join(site, rel), 'utf8');
    const home = rel === 'index.html' ? '/' : '/' + rel.replace('index.html', '');
    check(`${rel}: links to its own language's library, in the nav and the footer`, (html.match(new RegExp('href="' + home + 'eq/"', 'g')) || []).length === 2);
    check(`${rel}: the privacy section lists what is stored and what is not`, /class="inv-head"/.test(html) && (html.match(/<li>/g) || []).length > 0 && html.split('class="inv-head"').length === 3);
  }
  const share = fs.readFileSync(path.join(site, 'eq/share/index.html'), 'utf8');
  check('the share page has a title, maker, model, generation, note and a Turnstile place, and nothing is sent without JavaScript', ['s-title', 's-maker', 's-model', 's-generation', 's-note', 's-turnstile'].every((id) => share.includes(`id="${id}"`)) && !/<form[^>]*\saction=/.test(share));
  const admin = fs.readFileSync(path.join(site, 'admin/index.html'), 'utf8');
  check('the admin page is not indexed and has no inline script', /noindex/.test(admin) && !/<script(?![^>]*\ssrc=)[^>]*>(?!\s*\{)/.test(admin.replace(/<script id="strings"[\s\S]*?<\/script>/, '')));
  // the page scripts only import files that exist
  for (const f of ['eq/eq.js', 'eq/share.js', 'eq/lib.js', 'admin/admin.js']) {
    const src = fs.readFileSync(path.join(site, f), 'utf8');
    const missing = [...src.matchAll(/from '([^']+)'/g)].map((m) => m[1]).filter((p) => !fs.existsSync(path.join(site, p.startsWith('/') ? p.slice(1) : path.join(path.dirname(f), p))));
    check(`${f}: imports only files that exist`, missing.length === 0, missing.join(', '));
    check(`${f}: never writes HTML from text`, !/innerHTML|outerHTML|insertAdjacentHTML|document\.write|eval\(/.test(src));
  }
}

// ---- the library's own tests (validator, API on a fake D1, rate limits, voting, admin, seed import)
{
  let ok = true, detail = '';
  try { execFileSync(process.execPath, ['--test', path.join(here, '..', 'library', 'tests', '*.test.mjs')], { stdio: 'pipe' }); }
  catch (e) { ok = false; detail = String(e.stdout || '').split('\n').filter((l) => /^(not ok|# fail|✖)/.test(l)).slice(0, 8).join(' | ') || String(e.stderr || e).slice(0, 300); }
  check('library tests pass (node --test library/tests)', ok, detail);
}

const css = fs.readFileSync(path.join(site, 'styles.css'), 'utf8');
const hides = css.match(/[^{}]*\.sr[^{}]*\{[^}]*opacity:\s*0[^}]*\}/g) || [];
check('the reveal hides things only under html.js and no-preference motion', hides.length > 0 && hides.every((r) => /html\.js /.test(r)) && /@media \(prefers-reduced-motion: no-preference\) \{[^@]*html\.js \.sr \{ opacity: 0/.test(css));

const revealCode = fs.readFileSync(path.join(site, 'reveal.js'), 'utf8');
function reveal({ reduced = false, observer = true, search = '' }) {
  const classes = new Set();
  const window = {
    location: { search },
    matchMedia: () => ({ matches: reduced }),
    innerHeight: 800,
    addEventListener() {},
    IntersectionObserver: observer ? function () { this.observe = () => {}; this.unobserve = () => {}; } : undefined,
  };
  const document = { readyState: 'complete', documentElement: { classList: { add: (c) => classes.add(c) } }, querySelectorAll: () => [], addEventListener() {} };
  vm.runInNewContext(revealCode, { window, document });
  return classes.has('js');
}
check('reveal.js hides content when motion is allowed', reveal({}) === true);
check('reveal.js leaves everything visible with reduced motion', reveal({ reduced: true }) === false);
check('reveal.js leaves everything visible without IntersectionObserver', reveal({ observer: false }) === false);
check('reveal.js leaves everything visible with ?static', reveal({ search: '?static' }) === false);

// Copy rules that need no judgement: no em or en dashes, no exclamation marks, in any language file.
for (const f of fs.readdirSync(path.join(here, 'i18n')).filter((n) => n.endsWith('.json'))) {
  const data = JSON.parse(fs.readFileSync(path.join(here, 'i18n', f), 'utf8'));
  const bad = Object.entries(data).filter(([k, v]) => !k.startsWith('_') && /[–—!！]/.test(v)).map(([k]) => k);
  check(`${f}: no dashes or exclamation marks in the text`, bad.length === 0, bad.join(', '));
}

if (failures) { console.error(`${failures} failed`); process.exit(1); }
console.log('all passed');
