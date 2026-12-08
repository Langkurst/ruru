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
    check(`${rel}: links to its own language's library, in the nav, the library section and the footer`, (html.match(new RegExp('href="' + home + 'eq/"', 'g')) || []).length === 3);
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

// ---- the hero's particle field (site/hero.js): the pure parts, the size budget and the fallbacks
{
  const require = createRequire(import.meta.url);
  const hero = require(path.join(site, 'hero.js'));
  // the snap spring (the pointer) settles on its target, fast, without wandering off, and a long frame cannot blow it up
  const s = { x: 0, v: 0 };
  let peak = 0;
  for (let i = 0; i < 60; i++) { hero.spring(s, 100, hero.SNAP, 1 / 60); peak = Math.max(peak, s.x); }
  check('hero: the snap spring reaches its target within a second without a big overshoot', Math.abs(s.x - 100) < 0.5 && peak < 103, `x=${s.x} peak=${peak}`);
  const big = { x: 0, v: 0 };
  hero.spring(big, 100, hero.SETTLE, 0.25);
  check('hero: a long frame leaves the settle spring finite and near its target', Number.isFinite(big.x) && big.x > 0 && big.x < 130, String(big.x));
  // calm eases in about 800 ms (never a jump), from either side
  let c = 0;
  for (let t = 0; t < 0.8; t += 1 / 60) c = hero.approach(c, 1, 1 / 60);
  check('hero: calm is at least 95% of the way after 800 ms and not there in one frame', c > 0.95 && hero.approach(0, 1, 1 / 60) < 0.25, String(c));
  // settled: every particle sits on one of the rings; loose: they are spread between them
  const onRing = (r) => { const q = r * 9 - 0.5; return Math.abs(q - Math.round(q)) < 1e-9; };
  const seeds = Array.from({ length: 400 }, (_, i) => i / 399);
  check('hero: at full calm every particle sits on a ring', seeds.every((r0) => onRing(hero.ringRadius(r0, 1))));
  check('hero: with no calm the particles are not on rings', seeds.filter((r0) => !onRing(hero.ringRadius(r0, 0))).length > 300);
  check('hero: the radius moves smoothly with calm (no jump between 0.49 and 0.51)', seeds.every((r0) => Math.abs(hero.ringRadius(r0, 0.51) - hero.ringRadius(r0, 0.49)) < 0.02));
  // the demo's modes and noise level
  check('hero: Quiet at noise 10 is fully calm, Aware at noise 3 mostly loose, Immersion turns', hero.aim({ kind: 'quiet', noise: 10 }).calm === 1 && hero.aim({ kind: 'aware', noise: 3 }).calm === 0.3 && hero.aim({ kind: 'immersion', noise: 6 }).swirl === 1 && hero.aim({ kind: 'custom', noise: 7 }).swirl === 0 && hero.aim(undefined).calm === 1);
  const wide = hero.coreAt(1440, 520), phone = hero.coreAt(390, 380);
  check('hero: the core sits right of the headline on a wide screen and inside the strip on a phone', wide.x > 1000 && wide.x < 1440 - wide.r && phone.x > 200 && phone.x < 390 && phone.y < 380);
  // size budget and the fallbacks, from the source
  const src = fs.readFileSync(path.join(site, 'hero.js'), 'utf8');
  const gz = zlib.gzipSync(src).length;
  check('hero: hero.js is at most 8 KB gzipped', gz <= 8192, gz + ' bytes');
  check('hero: reduced motion, Save-Data and ?static give the still picture, and there is a 2D picture without WebGL', /prefers-reduced-motion: reduce/.test(src) && /saveData/.test(src) && /[?&]static/.test(src) && /paint2d/.test(src));
  check('hero: the loop stops when the strip is off screen or the tab is hidden', /IntersectionObserver/.test(src) && /d.hidden/.test(src) && /cancelAnimationFrame/.test(src));
  check('hero: starts after load and when idle', /requestIdleCallback/.test(src) && /"load"/.test(src));
  const frameSrc = src.slice(src.indexOf('function frame'), src.indexOf('function go'));
  check('hero: the frame loop reads no layout', !/getBoundingClientRect|offsetWidth|offsetHeight|clientWidth|getComputedStyle/.test(frameSrc));
  // Run the browser half against a pretend page and a pretend WebGL: it must start after load, draw, follow the demo, and stop.
  function runHero({ gl = true, reduced = false, saveData = false, fail = false } = {}) {
    const log = { draws: 0, points: 0, calls: [], canvases: 0, still2d: 0 };
    const listeners = {};
    const classes = new Set();
    const fakeGl = new Proxy({ POINTS: 0, TRIANGLE_STRIP: 5, COMPILE_STATUS: 1, LINK_STATUS: 2, getShaderParameter: () => !fail, getProgramParameter: () => !fail,
      drawArrays: (mode, a, n) => { log.draws++; if (mode === 0) log.points = n; }, getUniformLocation: (p, n) => n }, { get: (t, k) => (k in t ? t[k] : (k === k.toUpperCase() ? 0 : () => ({}))) });
    const canvas = () => { log.canvases++; return { width: 0, height: 0, parentNode: { replaceChild() {} }, addEventListener() {}, getContext: (t) => (t === 'webgl' ? (gl ? fakeGl : null) : { setTransform() {}, clearRect() { log.still2d++; }, fillRect() {}, createRadialGradient: () => ({ addColorStop() {} }) }) }; };
    const cv = canvas();
    const box = { querySelector: () => cv, getBoundingClientRect: () => ({ width: 1440, height: 520 }), classList: { add: (c) => classes.add(c), remove: (c) => classes.delete(c) } };
    let rafs = [], now = 0;
    const mq = (m) => ({ matches: m, addEventListener() {} });
    const window = {
      location: { search: '' }, devicePixelRatio: 2, ruruDemo: undefined,
      matchMedia: (q) => mq(/reduce/.test(q) ? reduced : false),
      getComputedStyle: () => ({ getPropertyValue: (v) => ({ '--ink': '#EDECE6', '--eye': '#E8C547', '--night': '#13120D' })[v] || '' }),
      requestIdleCallback: (f) => f(), requestAnimationFrame: (f) => rafs.push(f), cancelAnimationFrame: () => { rafs = []; },
      addEventListener: (n, f) => { listeners[n] = f; },
      ResizeObserver: function (f) { this.observe = () => {}; }, IntersectionObserver: function (f) { this.observe = () => f([{ isIntersecting: true }]); },
    };
    const document = { readyState: 'complete', hidden: false, querySelector: () => box, createElement: canvas, addEventListener() {}, documentElement: { addEventListener() {} } };
    vm.runInNewContext(fs.readFileSync(path.join(site, 'hero.js'), 'utf8'), { window, document, navigator: { connection: { saveData } }, Math, Float32Array, parseInt });
    const step = (n) => { for (let i = 0; i < n; i++) { const f = rafs.shift(); if (f) { now += 16.7; f(now); } } };
    return { log, classes, listeners, step, pending: () => rafs.length };
  }
  const live = runHero();
  live.step(40);
  check('hero: with WebGL it draws every frame (particles, then the core) and fades in', live.log.draws >= 80 && live.log.points > 2000 && live.classes.has('on') && live.pending() === 1, JSON.stringify([live.log.draws, live.log.points, [...live.classes]]));
  live.listeners['ruru-demo']({ detail: { kind: 'aware', noise: 3 } });
  live.step(5);
  check('hero: it keeps running after the demo changes', live.pending() === 1);
  const rm = runHero({ reduced: true });
  check('hero: reduced motion draws one still frame and starts no loop', rm.log.draws === 2 && rm.pending() === 0 && rm.classes.has('on'), JSON.stringify([rm.log.draws, rm.pending()]));
  const sd = runHero({ saveData: true });
  check('hero: Save-Data draws one still frame and starts no loop', sd.log.draws === 2 && sd.pending() === 0);
  const nogl = runHero({ gl: false });
  check('hero: without WebGL it paints a 2D still and starts no loop', nogl.log.still2d >= 1 && nogl.pending() === 0 && nogl.classes.has('on'));
  const bad = runHero({ fail: true });
  check('hero: if the shaders fail it falls back to the 2D still instead of throwing', bad.log.still2d >= 1 && bad.pending() === 0);

  const idx = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
  check('hero: the home page has the field, loads hero.js deferred, and the CSP lets it run', /<div class="qf" aria-hidden="true">/.test(idx) && /<script src="hero.js" defer>/.test(idx) && /script-src 'self'/.test(fs.readFileSync(path.join(site, '_headers'), 'utf8')));
}

// ---- panel.js: the night ruler, the drum fallback and the card tilt (a pretend page; pure parts checked directly)
{
  const require = createRequire(import.meta.url);
  const pj = require(path.join(site, 'panel.js'));
  check('panel: times on the night ruler count 15-minute steps from 18:00 and wrap past midnight', pj.fmtStep(0) === '18:00' && pj.fmtStep(18) === '22:30' && pj.fmtStep(24) === '00:00' && pj.fmtStep(50) === '06:30' && pj.fmtStep(72) === '12:00');
  const s = { x: 0, v: 0 };
  for (let i = 0; i < 60; i++) pj.spring(s, 10, pj.SETTLE, 1 / 60);
  check('panel: the settle spring comes to rest on its target', Math.abs(s.x - 10) < 0.05);

  const code = fs.readFileSync(path.join(site, 'panel.js'), 'utf8');
  function el(attrs = {}) {
    const e = { attrs: { ...attrs }, vars: {}, handlers: {}, cls: new Set(), text: '', style: { setProperty(k, v) { e.vars[k] = v; }, transform: '', transition: '', willChange: '' },
      getAttribute: (k) => e.attrs[k], setAttribute: (k, v) => { e.attrs[k] = String(v); },
      addEventListener: (n, f) => { e.handlers[n] = f; }, setPointerCapture() {}, focus() {},
      classList: { add: (c) => e.cls.add(c), remove: (c) => e.cls.delete(c) },
      getBoundingClientRect: () => ({ left: 100, top: 100, width: 720, height: 84 }) };
    Object.defineProperty(e, 'textContent', { get: () => e.text, set: (v) => { e.text = v; } });
    return e;
  }
  function page({ reduced = false, supportsView = false, tiltOk = true, search = '' } = {}) {
    const ids = { ruler: el({ 'aria-valuenow': '18' }), 'n-bed': el(), 'n-wake': el(), 'n-wl': el() };
    ids['n-wl'].text = 'Wake';
    const bedWord = el(); bedWord.text = 'Bedtime';
    ids.ruler.parentNode = { querySelector: () => bedWord };
    const drum = el(); const cards = [el(), el()];
    let rafs = [], io = null, now = 0;
    const listeners = {};
    const document = { querySelector: (q) => (q === '.drum' ? drum : null), getElementById: (i) => ids[i], querySelectorAll: () => cards };
    const window = {
      location: { search }, innerHeight: 800, performance: { now: () => now },
      matchMedia: (q) => ({ matches: /reduce/.test(q) ? reduced : /hover/.test(q) ? tiltOk : false }),
      CSS: { supports: () => supportsView }, requestAnimationFrame: (f) => rafs.push(f),
      IntersectionObserver: function (f) { io = f; this.observe = () => {}; },
      addEventListener: (n, f) => { listeners[n] = f; }, removeEventListener() {},
    };
    vm.runInNewContext(code, { window, document, Math, parseFloat });
    const frames = (n) => { for (let i = 0; i < n; i++) { const f = rafs.shift(); if (!f) break; now += 16.7; f(now); } };
    return { ids, drum, cards, frames, io: (v) => io([{ isIntersecting: v }]), listeners, pending: () => rafs.length };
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
  // the drum
  const dm = page({ supportsView: true });
  check('drum: where the browser has scroll-driven CSS the script leaves it alone', dm.io === undefined || Object.keys(dm.drum.vars).length === 0);
  const df = page();
  df.io(true);
  const turn = parseFloat(df.drum.vars['--turn']);
  check('drum: without it the script turns the drum from where it is on the screen (-115 to 115 degrees)', Math.abs(turn) <= 115 && df.drum.vars['--turn'].endsWith('deg'), df.drum.vars['--turn']);
  check('drum: reduced motion and ?static leave it still', Object.keys(page({ reduced: true }).drum.vars).length === 0 && Object.keys(page({ search: '?static' }).drum.vars).length === 0);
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
  check('tilt: touch never tilts, and neither do reduced motion or a screen without hover', tt.pending() === 0 && page({ reduced: true }).cards[0].handlers.pointermove === undefined && page({ tiltOk: false }).cards[0].handlers.pointermove === undefined);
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
check('reduced motion: animations end on their last frame instead of being removed, and loops stop', !/animation:\s*none/.test(rmBlock) && /animation-duration: \.01ms !important/.test(rmBlock) && /animation-iteration-count: 1 !important/.test(rmBlock));
check('reduced motion: fades stay (under 120 ms) and presses do not scale', /transition-duration: 100ms !important/.test(rmBlock) && /:active[^{]*\{ transform: none !important/.test(rmBlock));
// A start state with opacity 0 must sit under html.js (only set when motion is allowed) or be a hover, pseudo-element or control state that shows its finished look.
const unguarded = (css.replace(/\/\*[\s\S]*?\*\//g, '').match(/[^{}]+\{[^{}]*opacity:\s*0[;\s}][^{}]*\}/g) || []).filter((r) => !/html\.js|:hover|::before|::after|\.lk|d-lock|\.sw|\.knob|\.mode|\.size|locked|\.qf canvas|@keyframes|^[ ]*from /.test(r));
check('reduced motion: nothing starts hidden unless html.js (motion allowed) is on the page', unguarded.length === 0, unguarded.join(' | ').slice(0, 300));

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
