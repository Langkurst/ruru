// Checks that need no browser: node site-src/test.mjs
//  - site/ is what the build gives
//  - site/lang-redirect.js sends the right visitors to the right page, and nobody else
//  - compareVersions in site/app.js (the app's "Check for updates" link depends on it)
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import zlib from 'node:zlib';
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
  check(`${rel}: 2 feature panels with 22 ticks`, (html.match(/class="feat sr"/g) || []).length === 2 && ticks === 22, `ticks ${ticks}`);
  check(`${rel}: the goose and the story picture have a size, and the goose has words for people who can't see it`, /<img src="\/?img\/night\/l7\.webp" width="1920" height="1013"[^>]*alt="[^"]+"/.test(html) && /night\/asleep\.webp" width="1000" height="860" loading="lazy"/.test(html));
  check(`${rel}: nothing the CSP would block`, !/<script(?![^>]*\ssrc=)[^>]*>(?!\s*\{)/.test(html.replace(/<script id="strings"[\s\S]*?<\/script>/, '')) && !/\sstyle="/.test(html) && !/\son[a-z]+="/.test(html));
}
// ---- the waiting list page is what gets posted, so its link needs a preview, and its replies must be seen on a phone
{
  const page = fs.readFileSync(new URL('../site/waitlist/index.html', import.meta.url), 'utf8');
  const js = fs.readFileSync(new URL('../site/waitlist/waitlist.js', import.meta.url), 'utf8');
  // a JPEG's size sits in its "start of frame" part (FFC0 or FFC2)
  const jpg = fs.readFileSync(new URL('../site/img/night-card.jpg', import.meta.url));
  let at = 2; while (jpg[at + 1] !== 0xc0 && jpg[at + 1] !== 0xc2) at += 2 + jpg.readUInt16BE(at + 2);
  check('waiting list: someone past the daily limit is told to come back tomorrow, not in a few minutes', /throw r\.status/.test(js) && /e===429\?'[^']*tomorrow/.test(js));
  const share = fs.readFileSync(new URL('../site/eq/share.js', import.meta.url), 'utf8');
  check('share a profile: a blocked check says so and can be asked for again', /s\.onerror = \(\) => \{[^}]*scriptAsked = false;[^}]*say\(/.test(share));
  check('waiting list: the link preview has a title, words and a 1200 x 630 picture', /og:title/.test(page) && /og:description/.test(page) && page.includes('/img/night-card.jpg') && jpg.readUInt16BE(at + 7) === 1200 && jpg.readUInt16BE(at + 5) === 630);
  check('waiting list: the headline is in the page without scripts', /<h1[^>]*>Change your noise cancelling from your computer, and share your sound settings with other owners</.test(page));
  check('waiting list: the email box says what the address is for', /aria-describedby="eh"/.test(page) && /id="eh">I’ll only use this for news about Ruru, and I won’t share it\./.test(page));
  const person = fs.readFileSync(new URL('../site/waitlist/person.js', import.meta.url), 'utf8');
  check('waiting list: the check that a person is joining waits for the form, shows only when a tick is needed, and a sign-up goes without it when it cannot load', /addEventListener\('focusin',\(\)=>\{locker\(\)\.catch\(\(\)=>\{\}\);person\(\)\},\{once:true\}\)/.test(js) && !/challenges\.cloudflare\.com/.test(page + js) && /appearance: 'interaction-only'/.test(person) && /s\.onerror = stop;/.test(person) && /\.catch\(\(\)=>\(\{answer:async\(\)=>''\}\)\)/.test(js) && (js.match(/turnstile:await \(await person\(\)\)\.answer\(/g) || []).length === 2);
  check('waiting list: the page says the check runs', /starting the form also runs Cloudflare Turnstile/i.test(page));
  check('waiting list: a missed question and the thank-you are scrolled into view', /show\(gap\[0\]/.test(js) && /show\(f,'center'\)/.test(js));
}

// ---- the support table on the site is the README's table (which a Kotlin test holds to SupportMatrix)
{
  const readme = fs.readFileSync(path.join(here, '..', 'README.md'), 'utf8').replace(/\r\n/g, '\n');
  const block = readme.split('<!-- support-table:start -->')[1].split('<!-- support-table:end -->')[0];
  const fromReadme = block.split('\n').filter((l) => l.startsWith('|') && !l.startsWith('|---')).map((l) => l.split('|').slice(1, -1).map((c) => c.trim()));
  const html = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
  const table = html.split('<div class="table-panel support"')[1].split('</table>')[0];
  const fromSite = [...table.matchAll(/<tr>(.*?)<\/tr>/g)].map((m) => [...m[1].matchAll(/<t[hd][^>]*>(.*?)<\/t[hd]>/g)].map((c) => c[1].trim()));
  check('the site support table is the README support table', JSON.stringify(fromSite) === JSON.stringify(fromReadme) && fromSite.length > 1, JSON.stringify({ fromSite, fromReadme }));
  check('the home page says what is free now stays free, outside any comment', html.replace(/<!--[\s\S]*?-->/g, '').includes('Everything in Ruru today is free and will stay free.'));
}
// ---- the EQ library pages
{
  // A Windows checkout may give the file CRLF line ends; the rules are read the same either way.
  const headers = fs.readFileSync(path.join(site, '_headers'), 'utf8').replace(/\r\n/g, '\n');
  const cspOf = (block) => (block.match(/Content-Security-Policy: (.*)/g) || []).map((l) => l.slice(28));
  const blocks = headers.split(/^(?=\S)/m);
  const general = cspOf(blocks.find((b) => b.startsWith('/*')))[0];
  check('the site CSP still allows scripts and styles from the site only, plus fetches to itself and GitHub', /script-src 'self';/.test(general) && /style-src 'self';/.test(general) && /connect-src 'self' https:\/\/api\.github\.com;/.test(general));
  const shareBlocks = ['/eq/share/', '/:lang/eq/share/', '/waitlist/'].map((p) => blocks.find((b) => b.startsWith(p + '\n')));
  check('only the share pages and the waiting list let Cloudflare Turnstile in, and replace the general CSP rather than add to it', shareBlocks.every((b) => b && /! Content-Security-Policy/.test(b) && /script-src 'self' https:\/\/challenges\.cloudflare\.com;/.test(b) && /frame-src https:\/\/challenges\.cloudflare\.com;/.test(b) && !/unsafe/.test(b)));
  check('no other rule loosens the CSP', !/unsafe-/.test(headers) && (headers.match(/challenges\.cloudflare\.com/g) || []).length === 6);

  for (const rel of ['eq/index.html', 'eq/share/index.html', ...BUILT.flatMap((c) => [`${c}/eq/index.html`, `${c}/eq/share/index.html`])]) {
    const html = fs.readFileSync(path.join(site, rel), 'utf8');
    check(`${rel}: nothing the CSP would block`, !/<script(?![^>]*\ssrc=)[^>]*>(?!\s*\{)/.test(html.replace(/<script id="strings"[\s\S]*?<\/script>/, '')) && !/\sstyle="/.test(html) && !/\son[a-z]+="/.test(html));
    check(`${rel}: has a title, a description, the strings and its own script`, /<title>[^<]+<\/title>/.test(html) && /name="description" content="[^"]+"/.test(html) && /<script id="strings"/.test(html) && /<script type="module" src="\/eq\/(eq|share)\.js">/.test(html));
  }
  for (const rel of pages) {
    const html = fs.readFileSync(path.join(site, rel), 'utf8');
    const home = rel === 'index.html' ? '/' : '/' + rel.replace('index.html', '');
    check(`${rel}: links to its own language's library, in the nav, the phone menu, the library section and the footer`, (html.match(new RegExp('href="' + home + 'eq/"', 'g')) || []).length === 4);
    check(`${rel}: the waiting list is the main button and nothing links to a download`, /<div class="cta">\s*<a class="go-btn" href="\/waitlist\/">/.test(html) && !/data-asset=/.test(html) && !html.includes('download/"'));
    const dl = fs.readFileSync(path.join(site, rel.replace('index.html', 'download/index.html')), 'utf8');
    check(`${rel}: the download page says it is closed and has no way to an old version`, /<h1/.test(dl) && !/data-asset=|github\.com\/[^"]*releases/.test(dl));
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

// ---- the goose's noise dial (site/night.js, site/night.css, site/img/night): the sums, a pretend page, the pictures and the budget
{
  const require = createRequire(import.meta.url);
  const nt = require(path.join(site, 'night.js'));
  const src = fs.readFileSync(path.join(site, 'night.js'), 'utf8');
  const ncss = fs.readFileSync(path.join(site, 'night.css'), 'utf8');
  check('dial: level 0 is lower left, 5 is the top and 10 is lower right', nt.beadAngle(0) === 225 && nt.beadAngle(5) === 90 && nt.beadAngle(10) === -45);
  check('dial: a level between two pictures blends them, and the ends stay in range', nt.blend(7.25).a === 7 && nt.blend(7.25).b === 8 && nt.blend(7.25).t === 0.25 && nt.blend(10).b === 10 && nt.blend(0).a === 0);
  check('dial: dragging past the left-hand side takes the short way round', nt.turn(170, -170) === 20 && nt.turn(-170, 170) === -20);
  check('dial: the noise falls all the way from 0 to 10 and is close to silent at 10', [...Array(10).keys()].every((v) => nt.sound(v + 1).gain < nt.sound(v).gain) && nt.sound(10).gain < 0.005);
  check('cards: the equaliser line passes through its three points', / 34 50C/.test(nt.curve([34, 102, 170], [50, 60, 70], 204)) && / 102 60C/.test(nt.curve([34, 102, 170], [50, 60, 70], 204)));

  // a pretend page: keys, limits, and reduced motion landing at once
  const el = (attrs = {}) => { const e = { attrs, h: {}, style: {}, kids: {}, text: '', offsetWidth: 450, tabIndex: 0, classList: { s: new Set(), add(c) { this.s.add(c); }, remove(c) { this.s.delete(c); }, toggle(c, on) { on ? this.s.add(c) : this.s.delete(c); } },
    getAttribute: (k) => e.attrs[k], setAttribute: (k, v) => { e.attrs[k] = String(v); }, addEventListener: (n, f) => { e.h[n] = f; }, querySelector: (q) => (e.kids[q] = e.kids[q] || el()), focus() {}, getContext: () => ({ drawImage() {} }),
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 450, height: 450 }), setPointerCapture() {}, get textContent() { return e.text; }, set textContent(v) { e.text = String(v); } }; return e; };
  function dial(reduced) {
    const parts = { '.scene': el(), '.scene-art': el(), '.ring': el(), '.bead': el(), '.desk output': el(), '.snd': el({ 'data-words': 'Play|Stop' }) };
    let rafs = [], now = 0;
    const document = { querySelector: (q) => parts[q] || null, querySelectorAll: () => [], addEventListener() {}, hidden: false };
    const window = { matchMedia: (q) => ({ matches: /reduce/.test(q) ? reduced : false }), location: { search: '' }, performance: { now: () => now }, setTimeout() {}, addEventListener() {}, requestAnimationFrame: (f) => rafs.push(f), AudioContext: function () {} };
    vm.runInNewContext(src, { window, document, Math, Image: function () {}, Promise });
    return { parts, key: (k) => parts['.bead'].h.keydown({ key: k, preventDefault() {} }), pending: () => rafs.length, level: () => parts['.bead'].attrs['aria-valuenow'] };
  }
  const dl = dial(true);
  dl.key('ArrowRight'); const eight = dl.level(); dl.key('End'); dl.key('ArrowUp'); const top = dl.level(); dl.key('Home'); dl.key('ArrowLeft'); const low = dl.level(); dl.key('PageUp');
  check('dial: arrows move one step, Home and End go to the ends, Page Up three, and it never leaves 0 to 10', eight === '8' && top === '10' && low === '0' && dl.level() === '3', [eight, top, low, dl.level()].join(' '));
  check('dial: with reduced motion it lands at once, with no frame loop', dl.pending() === 0 && dl.parts['.desk output'].text === '3');
  dl.parts['.ring'].h.pointerdown({ button: 0, target: dl.parts['.ring'], pointerType: 'mouse', clientX: 225, clientY: 25, pointerId: 1, preventDefault() {} });
  check('dial: pressing the top of the ring sets the middle level', dl.level() === '5', dl.level());

  // the pictures: every level in both sizes and both formats
  const pics = fs.readdirSync(path.join(site, 'img', 'night'));
  const need = []; for (const e of ['avif', 'webp']) for (const m of ['', '-m']) for (let n = 0; n <= 10; n++) need.push(`l${n}${m}.${e}`);
  check('dial: all the pictures are there', need.every((f) => pics.includes(f)), need.filter((f) => !pics.includes(f)).join(', '));
  const weight = (re) => pics.filter((f) => re.test(f)).reduce((a, f) => a + fs.statSync(path.join(site, 'img', 'night', f)).size, 0);
  check('dial: a browser downloads at most 450 KB of pictures for it (AVIF, one size)', weight(/^l\d+\.avif$/) <= 450e3 && weight(/^l\d+-m\.avif$/) <= 450e3, weight(/^l\d+\.avif$/) + ' ' + weight(/^l\d+-m\.avif$/));
  const rooms = []; for (const e of ['avif', 'webp']) for (const m of ['', '-m']) for (let n = 0; n <= 10; n++) rooms.push(`r${n}${m}.${e}`);
  check('goose: the empty room is there at every level, with the model and its light', [...rooms, 'goose.bin', 'goose.webp'].every((f) => pics.includes(f)), rooms.filter((f) => !pics.includes(f)).join(', '));
  check('goose: the room and the goose together are at most 400 KB (AVIF, one size)', [/^(r\d+\.avif|goose\..*)$/, /^(r\d+-m\.avif|goose\..*)$/].every((re) => weight(re) <= 400e3), weight(/^(r\d+\.avif|goose\..*)$/) + '');
  const gj = require(path.join(site, 'goose.js')), bin = fs.readFileSync(path.join(site, 'img', 'night', 'goose.bin'));
  const model = gj.read(bin.buffer.slice(bin.byteOffset, bin.byteOffset + bin.length)), bend = gj.bender(model), q = new Float32Array(20), at = (id, s) => { gj.pose(id, s, q); return bend(q); };
  check('goose: eight dances, and the model has fewer than 4,000 triangles', gj.ORDER.length === 8 && gj.ORDER.every((d) => gj.DANCES[d]) && model.tri.length / 3 < 4000);
  const face = model.kind.map((k, i) => (k === 5 ? i : -1)).filter((i) => i >= 0), spot = [...at('still', 0)];
  check('goose: whatever the body does, the head and face never move', gj.ORDER.every((d) => [...Array(60).keys()].every((n) => { const o = at(d, n / 7); return face.every((i) => o[i * 5] === spot[i * 5] && o[i * 5 + 1] === spot[i * 5 + 1]); })));
  check('goose: no dance leaves the box it is drawn in', gj.ORDER.every((d) => [...Array(200).keys()].every((n) => { const o = at(d, n / 9); for (let i = 0; i < o.length; i += 5) if (!(Math.abs(o[i]) < 2.28 && o[i + 1] > -0.53 && o[i + 1] < 3.4)) return false; return true; })));
  check('goose: every dance starts where it ends, so the loop has no jump', gj.ORDER.every((d) => { const len = 16 * 60 / gj.DANCES[d][0]; gj.pose(d, 0, q); const a = [...q]; gj.pose(d, len - 1e-4, q); return a.every((v, i) => Math.abs(v - q[i]) < 0.02); }));
  { const said = [], g = gj.dancer((id) => said.push(id)); for (let n = 0; n < 60 * 60; n++) g.step(1 / 60, 7); check('goose: left alone it goes from one dance to the next with a rest between', said.length > 5 && said[0] === 'listen' && said[1] === 'disco' && said[2] === 'listen' && said[3] === 'hardstyle', said.join(' '));
    g.pick('metal'); for (let n = 0; n < 3000; n++) g.step(1 / 60, 7); const kept = g.name(); g.set(false); for (let n = 0; n < 60; n++) g.step(1 / 60, 7); check('goose: a dance somebody picks stays, and the stop button really stops it', kept === 'metal' && g.settled() && g.name() === 'still'); }
  check('goose: goose.js is at most 9 KB gzipped, and pages with reduced motion never ask for it', zlib.gzipSync(fs.readFileSync(path.join(site, 'goose.js'))).length <= 9216 && /if \(still\(\)/.test(src) && !/goose\.js/.test(fs.readFileSync(path.join(site, 'index.html'), 'utf8')));
  { const fj = require(path.join(site, 'film.js')), text = fs.readFileSync(path.join(site, 'film.js'), 'utf8'), heads = fs.readFileSync(path.join(site, '_headers'), 'utf8');
    check('film: a slow line or data saver waits for the play button, and a browser that says nothing gets the film', fj.thrifty({ saveData: true }) && fj.thrifty({ effectiveType: '3g' }) && !fj.thrifty({ effectiveType: '4g', saveData: false }) && !fj.thrifty(undefined));
    check('film: film.js is at most 4 KB gzipped, and every page may play it', zlib.gzipSync(text).length <= 4096 && heads.split('\n').filter((l) => /default-src/.test(l)).every((l) => /media-src blob:/.test(l)), zlib.gzipSync(text).length + ' bytes');
    for (const rel of ['index.html', 'waitlist/index.html']) for (const name of (/data-film="([^"]+)"/.exec(fs.readFileSync(path.join(site, rel), 'utf8')) || ['', ''])[1].split(/\s+/).filter(Boolean)) {
      const size = (end) => { const f = path.join(site, 'img', 'night', name + end); return fs.existsSync(f) ? fs.statSync(f).size : Infinity; };
      check(`film: ${name} on ${rel} has all four files, at most 2 MB, or 900 KB on a phone`, size('.mp4') <= 2e6 && size('-m.mp4') <= 9e5 && size('.webp') <= 12e4 && size('-m.webp') <= 6e4, [size('.mp4'), size('-m.mp4')].join(' '));
    } }
  const gz = zlib.gzipSync(src).length + zlib.gzipSync(ncss).length;
  check('dial: night.js and night.css are at most 10 KB gzipped together', gz <= 10240, gz + ' bytes');
  check('dial: the bead never scrolls the page while it is dragged, and the ring leaves scrolling alone', /\.bead \{[^}]*touch-action: none/.test(ncss) && !/\.ring \{[^}]*touch-action/.test(ncss));
  check('dial: with no script the still goose shows and the controls do not', /@media \(scripting: none\) \{ \.ring, \.desk \{ display: none; \}/.test(ncss) && /html\.js \.scene:not\(\.on\):not\(\.late\) \.scene-art img \{ opacity: 0; animation: owl-late 600ms 3s forwards; \}/.test(ncss));
  for (const rel of ['index.html', 'waitlist/index.html']) {
    const html = fs.readFileSync(path.join(site, rel), 'utf8');
    check(`dial: ${rel} has it, with night.css, night.js deferred, and the still picture asked for first`, /class="scene"/.test(html) && /night\.css"/.test(html) && /night\.js" defer/.test(html) && /night\/l7\.webp" width="1920" height="1013" fetchpriority="high"/.test(html));
  }
}

// ---- the Discord invite stays hidden until its server is open (the Planned text may name Discord, with no link), and the menu glides instead of jumping
{
  const wj = fs.readFileSync(path.join(site, 'waitlist', 'waitlist.js'), 'utf8');
  const wh = fs.readFileSync(path.join(site, 'waitlist', 'index.html'), 'utf8');
  const chat = (/const CHAT='([^']*)'/.exec(wj) || [])[1];
  const footers = ['index.html', 'download/index.html', 'de/index.html'].map((f) => fs.readFileSync(path.join(site, f), 'utf8').replace(/<!--[\s\S]*?-->/g, ''));
  check('discord: no invite shows before there is one, and the pages agree with the waiting list', /<p class="chat" hidden>/.test(wh) && (chat === '' ? footers.every((h) => !/discord\.(gg|com)|<a\b[^>]*>[^<]*discord/i.test(h)) : /^https:\/\/discord\.gg\/\w+$/.test(chat) && footers.every((h) => h.includes(chat))), chat);
  const wc = fs.readFileSync(path.join(site, 'waitlist', 'waitlist.css'), 'utf8');
  check('menu links glide to their section, and jump at once with reduced motion', /prefers-reduced-motion: no-preference\) \{ html \{ scroll-behavior: smooth/.test(fs.readFileSync(path.join(site, 'styles.css'), 'utf8')) && /scroll-behavior:smooth/.test(wc) && /prefers-reduced-motion:reduce\)\{html\{scroll-behavior:auto\}/.test(wc));
}
// ---- the app icon's vector pictures (the owl's until the app's goose branch is merged)
{
  // the vector files are what the generator gives (needs Python; skipped where there is none)
  try {
    execFileSync('python', [path.join(here, '..', 'art', 'owl', 'owl.py'), '--check'], { stdio: 'pipe' });
    check('owl: art/*.svg and the Android vectors are what art/owl/owl.py gives', true);
  } catch (e) {
    const msg = String(e.stdout || '') + String(e.stderr || e.message || e);
    if (e.code === 'ENOENT') console.log('skip owl: python is not installed, so owl.py --check did not run');
    else check('owl: art/*.svg and the Android vectors are what art/owl/owl.py gives', false, msg.slice(0, 300));
  }
}
// ---- panel.js: the night ruler and the card tilt (a pretend page; pure parts checked directly)
{
  const require = createRequire(import.meta.url);
  const pj = require(path.join(site, 'panel.js'));
  check('panel: times on the night ruler count 15-minute steps from 18:00 and wrap past midnight', pj.fmtStep(0) === '18:00' && pj.fmtStep(18) === '22:30' && pj.fmtStep(24) === '00:00' && pj.fmtStep(50) === '06:30' && pj.fmtStep(72) === '12:00');
  const s = { x: 0, v: 0 };
  for (let i = 0; i < 60; i++) pj.spring(s, 10, pj.SETTLE, 1 / 60);
  check('panel: the settle spring comes to rest on its target', Math.abs(s.x - 10) < 0.05);

  const code = fs.readFileSync(path.join(site, 'panel.js'), 'utf8');
  function el(attrs = {}) {
    const e = { attrs: { ...attrs }, vars: {}, handlers: {}, cls: new Set(), text: '', style: { setProperty(k, v) { e.vars[k] = v; }, removeProperty(k) { delete e.vars[k]; }, transform: '', transition: '', willChange: '' },
      getAttribute: (k) => e.attrs[k], setAttribute: (k, v) => { e.attrs[k] = String(v); },
      addEventListener: (n, f) => { e.handlers[n] = f; }, setPointerCapture(id) { if (e.noCapture) throw new Error('gone'); (e.captured = e.captured || []).push(id); }, focus() {},
      classList: { add: (c) => e.cls.add(c), remove: (c) => e.cls.delete(c) },
      getBoundingClientRect: () => ({ left: 100, top: 100, width: 720, height: 84 }) };
    Object.defineProperty(e, 'textContent', { get: () => e.text, set: (v) => { e.text = v; } });
    return e;
  }
  function page({ reduced = false, tiltOk = true, search = '' } = {}) {
    const ids = { ruler: el({ 'aria-valuenow': '18' }), 'n-bed': el(), 'n-wake': el(), 'n-wl': el() };
    ids['n-wl'].text = 'Wake';
    const bedWord = el(); bedWord.text = 'Bedtime';
    ids.ruler.parentNode = { querySelector: () => bedWord };
    const cards = [el(), el()];
    let rafs = [], now = 0;
    const listeners = {};
    const rmq = { matches: reduced, ls: [], addEventListener(n, f) { this.ls.push(f); } };
    const document = { querySelector: () => null, getElementById: (i) => ids[i], querySelectorAll: () => cards };
    const window = {
      location: { search }, innerHeight: 800, performance: { now: () => now },
      matchMedia: (q) => (/reduce/.test(q) ? rmq : { matches: /hover/.test(q) ? tiltOk : false }),
      requestAnimationFrame: (f) => rafs.push(f),
      addEventListener: (n, f) => { listeners[n] = f; }, removeEventListener() {},
    };
    vm.runInNewContext(code, { window, document, Math, parseFloat });
    const frames = (n) => { for (let i = 0; i < n; i++) { const f = rafs.shift(); if (!f) break; now += 16.7; f(now); } };
    return { ids, cards, frames, listeners, pending: () => rafs.length, setReduced: (v) => { rmq.matches = v; rmq.ls.forEach((f) => f()); } };
  }
  // the ruler: keys move the band by 15 minutes, an hour, or to the ends, and never past them
  const p = page({ reduced: true });
  const key = (k) => p.ids.ruler.handlers.keydown({ key: k, preventDefault() {} });
  check('night: it starts at 22:30 to 06:30, read out as words and times', p.ids['n-bed'].text === '22:30' && p.ids['n-wake'].text === '06:30' && p.ids.ruler.attrs['aria-valuetext'] === 'Bedtime 22:30, Wake 06:30');
  key('ArrowRight'); key('ArrowRight');
  check('night: the arrow keys move the band by 15 minutes and the times follow', p.ids['n-bed'].text === '23:00' && p.ids['n-wake'].text === '07:00' && p.ids.ruler.attrs['aria-valuenow'] === '20' && p.ids.ruler.vars['--a'] === (20 / 72 * 100).toFixed(3));
  key('PageUp'); check('night: Page Up moves an hour', p.ids['n-bed'].text === '00:00');
  key('End'); check('night: End stops at the last place the 8-hour band fits (04:00 to 12:00)', p.ids['n-bed'].text === '04:00' && p.ids['n-wake'].text === '12:00');
  key('ArrowRight'); check('night: it cannot go past the end', p.ids['n-bed'].text === '04:00');
  key('Home'); check('night: Home goes to 18:00 to 02:00', p.ids['n-bed'].text === '18:00' && p.ids['n-wake'].text === '02:00');
  // dragging: pressing on the band keeps the spot held, pressing beside it brings the band's middle to the pointer
  const q = page({ reduced: true });
  const h = q.ids.ruler.handlers;
  const x = (step) => 100 + step / 72 * 720;
  h.pointerdown({ button: 0, clientX: x(20), pointerId: 1 });
  h.pointermove({ clientX: x(30), pointerId: 1 });
  check('night: dragging on the band moves it by the same amount as the pointer', q.ids['n-bed'].text === fmtOf(28), q.ids['n-bed'].text);
  h.pointerup({}); h.pointermove({ clientX: x(5) });
  check('night: after the pointer is released, moving it does nothing', q.ids['n-bed'].text === fmtOf(28));
  h.pointerdown({ button: 0, clientX: x(2), pointerId: 1 });
  check('night: pressing beside the band brings its middle to the pointer (and it stops at the start)', q.ids['n-bed'].text === '18:00', q.ids['n-bed'].text);
  h.pointerup({});
  function fmtOf(step) { return pj.fmtStep(step); }
  // with motion, the band follows on the spring and comes to rest on the step
  const m = page();
  m.ids.ruler.handlers.keydown({ key: 'End', preventDefault() {} });
  m.frames(2);
  const mid = +m.ids.ruler.vars['--a'];
  m.frames(200);
  check('night: with motion the band glides (it is not on the target after two frames) and rests on it', mid > 25 && mid < 40 / 72 * 100 && Math.abs(+m.ids.ruler.vars['--a'] - 40 / 72 * 100) < 0.01 && m.pending() === 0, String(mid));
  // the tilt
  const t = page();
  const c0 = t.cards[0];
  c0.handlers.pointermove({ pointerType: 'mouse', clientX: 100 + 720, clientY: 100 });
  t.frames(120);
  const m1 = /rotateX\((-?[\d.]+)deg\) rotateY\((-?[\d.]+)deg\)/.exec(c0.style.transform);
  check('tilt: at the top right corner the card turns up to 4 degrees toward the pointer, and the loop rests', m1 && +m1[1] > 3.9 && +m1[1] <= 4.01 && +m1[2] > 3.9 && +m1[2] <= 4.01 && t.pending() === 0, c0.style.transform);
  c0.handlers.pointerleave();
  t.frames(200);
  check('tilt: when the pointer leaves, the card settles flat and the page styles take over', c0.style.transform === '' && c0.style.transition === '' && t.pending() === 0, c0.style.transform);
  const tt = page(); tt.cards[0].handlers.pointermove({ pointerType: 'touch', clientX: 400, clientY: 120 });
  check('tilt: touch never tilts, and neither do reduced motion or a screen without hover', tt.pending() === 0 && (() => { const r = page({ reduced: true }); r.cards[0].handlers.pointermove({ pointerType: 'mouse', clientX: 800, clientY: 100 }); return r.pending() === 0 && r.cards[0].style.transform === ''; })() && page({ tiltOk: false }).cards[0].handlers.pointermove === undefined);
  // reduced motion switched on while the page is open: the tilt flattens, the band lands
  const live = page();
  live.cards[0].handlers.pointermove({ pointerType: 'mouse', clientX: 800, clientY: 100 });
  live.frames(3);
  const tilted = live.cards[0].style.transform !== '';
  live.setReduced(true);
  live.frames(2);
  check('reduced motion while open: the tilted card goes flat and the loop stops', tilted && live.cards[0].style.transform === '' && live.pending() === 0, live.cards[0].style.transform);
  live.cards[0].handlers.pointermove({ pointerType: 'mouse', clientX: 800, clientY: 100 });
  check('reduced motion while open: later pointer moves do not tilt', live.cards[0].style.transform === '' && live.pending() === 0);
  const lb = page();
  lb.ids.ruler.handlers.keydown({ key: 'End', preventDefault() {} });
  lb.frames(2);
  lb.setReduced(true);
  lb.frames(2);
  check('reduced motion while open: a band that was gliding lands on its step at once', Math.abs(+lb.ids.ruler.vars['--a'] - 40 / 72 * 100) < 0.01 && lb.pending() === 0, lb.ids.ruler.vars['--a']);
  // the pointer is captured while dragging, and a pointer that has gone does not break the ruler
  const pc = page({ reduced: true });
  pc.ids.ruler.handlers.pointerdown({ button: 0, clientX: 100 + 20 / 72 * 720, pointerId: 7 });
  check('night: pressing the ruler captures the pointer', pc.ids.ruler.captured && pc.ids.ruler.captured[0] === 7, JSON.stringify(pc.ids.ruler.captured));
  const pg = page({ reduced: true }); pg.ids.ruler.noCapture = true;
  let threw = false; try { pg.ids.ruler.handlers.pointerdown({ button: 0, clientX: 100 + 20 / 72 * 720, pointerId: 7 }); } catch (e) { threw = true; }
  check('night: a pointer that has gone does not throw', !threw);
}

// ---- panel.js: the headline rises word by word (run against a tiny pretend page)
{
  const el = (tag) => ({ nodeType: 1, tag, childNodes: [], className: '', style: { v: {}, setProperty(k, x) { this.v[k] = x; } }, classList: { s: new Set(), add(c) { this.s.add(c); } },
    appendChild(c) { this.childNodes.push(c); }, replaceChild(n, o) { const i = this.childNodes.indexOf(o); this.childNodes.splice(i, 1, ...(n.childNodes || [n])); }, set textContent(t) { this.childNodes = [{ nodeType: 3, nodeValue: t }]; } });
  const txt = (t) => ({ nodeType: 3, nodeValue: t });
  function run(h1text, { reduced = false, search = '' } = {}) {
    const h1 = el('h1'); const dim = el('span');
    h1.childNodes = [txt(h1text[0]), txt(' '), dim]; dim.childNodes = [txt(h1text[1])];
    const document = { querySelector: (q) => (q === '.hero h1' ? h1 : null), getElementById: () => null, querySelectorAll: () => [], createDocumentFragment: () => el('frag'), createElement: el, createTextNode: txt };
    const window = { matchMedia: () => ({ matches: reduced }), location: { search }, addEventListener() {} };
    vm.runInNewContext(fs.readFileSync(path.join(site, 'panel.js'), 'utf8'), { window, document, Math });
    const spans = []; (function walk(n) { n.childNodes.forEach((c) => { if (c.className === 'hl-w') spans.push(c); else if (c.childNodes && c.nodeType === 1) walk(c); }); })(h1);
    return { h1, spans };
  }
  const a = run(['Ruru runs your headphones.', 'Noise modes, sound and battery.']);
  check('panel: every word of the headline gets a span, in order, and the headline is marked ready', a.spans.map((s) => s.childNodes[0].nodeValue).join(' ') === 'Ruru runs your headphones. Noise modes, sound and battery.' && a.h1.classList.s.has('sp'));
  check('panel: the words are numbered 0, 1, 2 and so on, and the ones after the tenth wait no longer', a.spans[0].style.v['--w'] === 0 && a.spans[3].style.v['--w'] === 3 && a.spans[a.spans.length - 1].style.v['--w'] === 8 && run(['a b c d e f g h i j k l m n', 'o']).spans.pop().style.v['--w'] === 10);
  const ja = run(['Ruruはヘッドホンを操作します。', 'ノイズモード、音質、バッテリー。']);
  check('panel: a language without spaces keeps each sentence as one piece', ja.spans.length === 2);
  check('panel: reduced motion and ?static leave the headline alone', run(['One two', 'three'], { reduced: true }).spans.length === 0 && run(['One two', 'three'], { search: '?static' }).spans.length === 0);
}

const css = fs.readFileSync(path.join(site, 'styles.css'), 'utf8');
const hides = css.match(/[^{}]*\.sr[^{}]*\{[^}]*opacity:\s*0[^}]*\}/g) || [];
check('the reveal hides things only under html.js and no-preference motion', hides.length > 0 && hides.every((r) => /html\.js /.test(r)) && /@media \(prefers-reduced-motion: no-preference\) \{[^@]*html\.js \.sr \{ opacity: 0/.test(css));

const rmBlock = css.slice(css.lastIndexOf('@media (prefers-reduced-motion: reduce)'));
check('buttons: 8px corners, not pills, and the app picture keeps the app\'s own', /\.pill, \.button, \.file \{[^}]*border-radius: 8px/.test(css) && /\.appwin \.pill \{ border-radius: 999px/.test(css));
check('reduced motion: animations end on their last frame instead of being removed, and loops stop', !/animation:\s*none/.test(rmBlock) && /animation-duration: \.01ms !important/.test(rmBlock) && /animation-iteration-count: 1 !important/.test(rmBlock));
check('reduced motion: fades stay (under 120 ms) and presses do not scale', /transition-duration: 100ms !important/.test(rmBlock) && /:active[^{]*\{ transform: none !important/.test(rmBlock));
// A start state with opacity 0 must sit under html.js (only set when motion is allowed) or be a hover, pseudo-element or control state that shows its finished look.
const unguarded = (css.replace(/\/\*[\s\S]*?\*\//g, '').match(/[^{}]+\{[^{}]*opacity:\s*0[;\s}][^{}]*\}/g) || []).filter((r) => !/html\.js|:hover|::before|::after|\.lk|d-lock|\.sw|\.knob|\.mode|\.size|locked|@keyframes|^[ ]*from /.test(r));
check('reduced motion: nothing starts hidden unless html.js (motion allowed) is on the page', unguarded.length === 0, unguarded.join(' | ').slice(0, 300));

// ---- the fix round: values the CSS must keep (each one fails if the number or rule is changed)
const rule = (sel) => { const m = css.split('\n').find((l) => l.trimStart().startsWith(sel + ' {')); return m || ''; };
check('headline: each word waits 45 ms more than the one before', /\.hero h1\.sp \.hl-w \{[^}]*animation-delay: calc\(var\(--w, 0\) \* 45ms\)/.test(css));
check('headline: a word rises 4 px out of a 4 px blur', /@keyframes hl-rise \{ from \{ opacity: 0; transform: translateY\(4px\); filter: blur\(4px\); \} \}/.test(css));
check('headline: if the words never get split, the headline shows itself after 1.5 s', /html\.js \.hero h1:not\(\.sp\) \{ opacity: 0; animation: hl-show 1ms 1\.5s forwards; \}/.test(css) && /@keyframes hl-show \{ to \{ opacity: 1; \} \}/.test(css));
check('the night ruler leaves vertical scrolling to the page (touch-action: pan-y)', /\.ruler \{[^}]*touch-action: pan-y/.test(css));
const rootBlock = css.slice(css.indexOf(':root'), css.indexOf('}', css.indexOf(':root')));
const rootNames = (rootBlock.match(/^\s*--[\w-]+(?=:)/gm) || []).map((s) => s.trim());
check('the :root block declares no custom property twice', rootNames.length > 20 && new Set(rootNames).size === rootNames.length, rootNames.filter((n, i) => rootNames.indexOf(n) !== i).join(','));
check('the panel colour and the panel duration are separate names that eq.css and the drawer can both use', /--panel: var\(--bough\)/.test(css) && /--dur-panel: 300ms/.test(css) && !/var\(--panel\) var\(--ease\)/.test(css));
// every section that skips rendering off screen remembers its real height after the first look (the "auto" keyword)
const cvSecs = (css.match(/content-visibility: auto/g) || []).length;
const sizes = css.match(/contain-intrinsic-size:\s*[^;}]+/g) || [];
check('every content-visibility rule has a remembered size: contain-intrinsic-size starts with auto', cvSecs > 0 && sizes.length >= cvSecs && sizes.every((s) => /contain-intrinsic-size:\s*auto \d+px$/.test(s.trim())), sizes.filter((s) => !/auto \d+px$/.test(s.trim())).join(' | '));
const secIds = [...(fs.readFileSync(path.join(here, 'template.html'), 'utf8').matchAll(/<section[^>]*class="[^"]*\bsec\b[^"]*"[^>]*id="([\w-]+)"|<section[^>]*id="([\w-]+)"[^>]*class="[^"]*\bsec\b/g))].map((m) => m[1] || m[2]);
check('each section has its own height estimate, for a wide and a phone screen', secIds.length >= 8 && secIds.every((id) => (css.match(new RegExp('#' + id + ' \\{ contain-intrinsic-size: auto \\d+px; \\}', 'g')) || []).length >= 2), secIds.filter((id) => (css.match(new RegExp('#' + id + ' \\{ contain-intrinsic-size', 'g')) || []).length < 2).join(','));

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

// ---- without 404.html the host answers a wrong address with the home page and broken styles, because the home page's links are relative
{
  const nf = fs.existsSync(path.join(site, '404.html')) ? fs.readFileSync(path.join(site, '404.html'), 'utf8') : '';
  check('a wrong address gets its own page, not indexed, with every link from the root', /noindex/.test(nf) && /<h1/.test(nf) && [...nf.matchAll(/(?:href|src)="([^"]+)"/g)].every((m) => m[1].startsWith('/')));
}
// Copy rules that need no judgement: no em or en dashes, no exclamation marks, in any language file.
for (const f of fs.readdirSync(path.join(here, 'i18n')).filter((n) => n.endsWith('.json'))) {
  const data = JSON.parse(fs.readFileSync(path.join(here, 'i18n', f), 'utf8'));
  const bad = Object.entries(data).filter(([k, v]) => !k.startsWith('_') && /[–—!！]/.test(v)).map(([k]) => k);
  check(`${f}: no dashes or exclamation marks in the text`, bad.length === 0, bad.join(', '));
}

if (failures) { console.error(`${failures} failed`); process.exit(1); }
console.log('all passed');
