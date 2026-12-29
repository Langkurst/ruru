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
// ---- the waiting list page is what gets posted, so its link needs a preview, and its replies must be seen on a phone
{
  const page = fs.readFileSync(new URL('../site/waitlist/index.html', import.meta.url), 'utf8');
  const js = fs.readFileSync(new URL('../site/waitlist/waitlist.js', import.meta.url), 'utf8');
  const png = fs.readFileSync(new URL('../site/img/waitlist-card.png', import.meta.url));
  check('waiting list: the link preview has a title, words and a 1200 x 630 picture', /og:title/.test(page) && /og:description/.test(page) && page.includes('/img/waitlist-card.png') && png.readUInt32BE(16) === 1200 && png.readUInt32BE(20) === 630);
  check('waiting list: the headline is in the page without scripts', /<h1[^>]*>Run your headphones/.test(page));
  check('waiting list: the email box says what the address is for', /aria-describedby="eh"/.test(page) && /id="eh">I’ll only use this for news about Ruru, and I won’t share it\./.test(page));
  check('waiting list: a missed question and the thank-you are scrolled into view', /show\(gap\[0\]/.test(js) && /show\(f,'center'\)/.test(js));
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
    check(`${rel}: links to its own language's library, in the nav, the phone menu, the library section and the footer`, (html.match(new RegExp('href="' + home + 'eq/"', 'g')) || []).length === 4);
    check(`${rel}: the waiting list is the main button and the downloads are on their own page`, /<div class="cta">\s*<a class="pill primary big" href="\/waitlist\/">/.test(html) && !/data-asset=/.test(html) && html.includes(`href="${home}download/"`));
    const dl = fs.readFileSync(path.join(site, rel.replace('index.html', 'download/index.html')), 'utf8');
    check(`${rel}: the download page has all seven files, the big button and the version line`, (dl.match(/data-asset=/g) || []).length === 7 && /id="hero-button"/.test(dl) && /id="version"/.test(dl) && /<h1/.test(dl));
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
  check('hero: the core sits behind the owl: right of the text on a wide screen, above the headline on a phone', wide.x === 1050 && wide.y < 340 && phone.x === 195 && phone.y < 380);
  // size budget and the fallbacks, from the source
  const src = fs.readFileSync(path.join(site, 'hero.js'), 'utf8');
  const gz = zlib.gzipSync(src).length;
  check('hero: hero.js is at most 8 KB gzipped', gz <= 8192, gz + ' bytes');
  check('hero: reduced motion, Save-Data and ?static give the still picture, and there is a 2D picture without WebGL', /prefers-reduced-motion: reduce/.test(src) && /saveData/.test(src) && /[?&]static/.test(src) && /paint2d/.test(src));
  check('hero: starts after load and when idle', /requestIdleCallback/.test(src) && /"load"/.test(src));
  const frameSrc = src.slice(src.indexOf('function frame'), src.indexOf('function go'));
  check('hero: the frame loop reads no layout', !/getBoundingClientRect|offsetWidth|offsetHeight|clientWidth|getComputedStyle/.test(frameSrc));
  // Run the browser half against a pretend page and a pretend WebGL: it must start after load, draw, follow the demo, and stop.
  function runHero({ gl = true, reduced = false, saveData = false, fail = false, w = 1440, h = 520, dpr = 2, coarse = false } = {}) {
    const log = { draws: 0, points: 0, canvases: 0, still2d: 0, u: {} };
    const listeners = {}, docL = {};
    const classes = new Set();
    const fakeGl = new Proxy({ POINTS: 0, TRIANGLE_STRIP: 5, COMPILE_STATUS: 1, LINK_STATUS: 2, getShaderParameter: () => !fail, getProgramParameter: () => !fail,
      drawArrays: (mode, a, n) => { log.draws++; if (mode === 0) log.points = n; }, getUniformLocation: (p, n) => n, uniform1f: (loc, v) => { log.u[loc] = v; } }, { get: (t, k) => (k in t ? t[k] : (k === k.toUpperCase() ? 0 : () => ({}))) });
    const canvas = () => { log.canvases++; return { width: 0, height: 0, parentNode: { replaceChild() {} }, addEventListener() {}, getContext: (t) => (t === 'webgl' ? (gl ? fakeGl : null) : { setTransform() {}, clearRect() { log.still2d++; }, fillRect() {}, createRadialGradient: () => ({ addColorStop() {} }) }) }; };
    const cv = canvas();
    const box = { querySelector: () => cv, getBoundingClientRect: () => ({ width: w, height: h }), classList: { add: (c) => classes.add(c), remove: (c) => classes.delete(c) } };
    let rafs = new Map(), rid = 0, now = 0, ioCb = null;
    const rmq = { matches: reduced, ls: [], addEventListener(n, f) { this.ls.push(f); } };
    const conn = { saveData, ls: [], addEventListener(n, f) { this.ls.push(f); } };
    const window = {
      location: { search: '' }, devicePixelRatio: dpr, ruruDemo: undefined,
      matchMedia: (q) => (/reduce/.test(q) ? rmq : { matches: /coarse/.test(q) ? coarse : false, addEventListener() {} }),
      getComputedStyle: () => ({ getPropertyValue: (v) => ({ '--ink': '#EDECE6', '--eye': '#E8C547', '--night': '#13120D' })[v] || '' }),
      requestIdleCallback: (f) => f(), requestAnimationFrame: (f) => { rafs.set(++rid, f); return rid; }, cancelAnimationFrame: (i) => { rafs.delete(i); },
      addEventListener: (n, f) => { listeners[n] = f; },
      ResizeObserver: function () { this.observe = () => {}; }, IntersectionObserver: function (f) { ioCb = f; this.observe = () => f([{ isIntersecting: true }]); },
    };
    const document = { readyState: 'complete', hidden: false, querySelector: () => box, createElement: canvas, addEventListener: (n, f) => { docL[n] = f; }, documentElement: { addEventListener() {} } };
    vm.runInNewContext(fs.readFileSync(path.join(site, 'hero.js'), 'utf8'), { window, document, navigator: { connection: conn }, Math, Float32Array, parseInt });
    const step = (n, ms = 16.7) => { for (let i = 0; i < n; i++) { const e = [...rafs.entries()][0]; if (!e) return; rafs.delete(e[0]); now += ms; e[1](now); } };
    return {
      log, classes, listeners, step, cv, pending: () => rafs.size,
      setHiddenQuiet: (v) => { document.hidden = v; },
      setHidden: (v) => { document.hidden = v; if (docL.visibilitychange) docL.visibilitychange(); },
      io: (v) => ioCb([{ isIntersecting: v }]),
      setSaveData: (v) => { conn.saveData = v; conn.ls.forEach((f) => f()); },
      setReduced: (v) => { rmq.matches = v; rmq.ls.forEach((f) => f()); },
    };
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

  // pixel ratio: 2 at most on a desktop, 1.5 on a narrow screen or a touch screen
  check('hero: the pixel ratio is capped at 2 on a desktop, 1.5 on a phone and on a touch screen', runHero({ dpr: 3 }).cv.width === 2880 && runHero({ dpr: 1 }).cv.width === 1440 && runHero({ dpr: 3, w: 390, h: 380 }).cv.width === 585 && runHero({ dpr: 3, coarse: true }).cv.width === 2160);
  // a long gap (a throttled tab) is cut to 50 ms of animation: the shader's clock moves by at most that
  const gap = runHero();
  gap.step(40);
  const t0 = gap.log.u.u_T;
  gap.step(1, 5000);
  const moved = gap.log.u.u_T - t0;
  check('hero: a 5 s gap between frames moves the animation clock by at most 50 ms', moved > 0 && moved <= 0.0501, String(moved));
  // a hidden tab draws nothing and holds no frame; coming back starts it again
  const hid = runHero();
  hid.step(5);
  const d0 = hid.log.draws;
  hid.setHidden(true);
  const heldWhileHidden = hid.pending();
  hid.step(5);
  check('hero: a hidden tab draws nothing and has no frame waiting', hid.log.draws === d0 && heldWhileHidden === 0, JSON.stringify([hid.log.draws - d0, heldWhileHidden]));
  // a frame that was already queued when the tab hid, before the event arrived, draws nothing and queues no more
  const hid2 = runHero();
  hid2.step(5);
  const e0 = hid2.log.draws;
  hid2.setHiddenQuiet(true);
  hid2.step(1);
  check('hero: a frame that fires in a hidden tab draws nothing and asks for no more', hid2.log.draws === e0 && hid2.pending() === 0, JSON.stringify([hid2.log.draws - e0, hid2.pending()]));
  hid.setHidden(false);
  hid.step(3);
  check('hero: coming back to the tab starts drawing again', hid.log.draws > d0 && hid.pending() === 1);
  // off screen: no frame waiting; back on screen: it starts again
  const off = runHero();
  off.step(5);
  off.io(false);
  const heldOff = off.pending();
  off.io(true);
  check('hero: off screen it holds no frame, and it starts again when the strip returns', heldOff === 0 && off.pending() === 1);
  // frames that run slow for a second cut the particle count once, and only once
  const slow = runHero();
  slow.step(60);
  const full = slow.log.points;
  slow.step(120, 50);
  const cut1 = slow.log.points;
  slow.step(200, 50);
  check('hero: a second of slow frames cuts the count once (to about 55%) and not again', cut1 < full * 0.6 && cut1 > full * 0.5 && slow.log.points === cut1, JSON.stringify([full, cut1, slow.log.points]));
  // settings that change while the page is open
  const sdc = runHero();
  sdc.step(3);
  sdc.setSaveData(true);
  const stoppedBySd = sdc.pending() === 0;
  sdc.setSaveData(false);
  check('hero: Save-Data turned on while open stops the loop, and off starts it again', stoppedBySd && sdc.pending() === 1);
  const rmc = runHero();
  rmc.step(3);
  rmc.setReduced(true);
  const stoppedByRm = rmc.pending() === 0;
  rmc.setReduced(false);
  check('hero: reduced motion turned on while open stops the loop, and off starts it again', stoppedByRm && rmc.pending() === 1);

  const idx = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
  check('hero: the home page has the field, loads hero.js deferred, and the CSP lets it run', /<div class="qf" aria-hidden="true">/.test(idx) && /<script src="hero.js" defer>/.test(idx) && /script-src 'self'/.test(fs.readFileSync(path.join(site, '_headers'), 'utf8')));
}

// ---- the hero owl (site/owl.js, the "owl:start" block in site/styles.css, the inline SVG from art/owl/owl.py)
{
  const require = createRequire(import.meta.url);
  const owl = require(path.join(site, 'owl.js'));
  const src = fs.readFileSync(path.join(site, 'owl.js'), 'utf8');
  const css = fs.readFileSync(path.join(site, 'styles.css'), 'utf8');
  const owlCss = css.slice(css.indexOf('/* owl:start'), css.indexOf('/* owl:end */') + 13);
  const idx = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
  const svg = (idx.match(/<svg class="owl"[\s\S]*?<\/svg>/) || [''])[0];
  check('owl: the css block and the inline svg are on the home page', owlCss.length > 500 && svg.length > 2000);

  // the demo's mode picks the owl's mood
  check('owl: Quiet, Aware and Immersion give their own mood; every other mode (Commute, Focus, your own) is awake',
    owl.modeFor({ kind: 'quiet' }) === 'quiet' && owl.modeFor({ kind: 'aware' }) === 'aware' && owl.modeFor({ kind: 'immersion' }) === 'immersion'
    && owl.modeFor({ kind: 'custom' }) === 'awake' && owl.modeFor(undefined) === 'awake' && owl.modeFor({ kind: 'constructor' }) === 'awake');
  check('owl: Quiet does not blink (its eyes are shut), the others do, 3.8 to 5.2 s apart',
    owl.blinks('quiet') === false && owl.blinks('aware') && owl.blinks('immersion') && owl.blinks('awake') && owl.blinkGap(0) === 3800 && owl.blinkGap(1) === 5200);

  // the css has a pose for every mood, and the poses do not depend on motion
  const moodRules = (m) => (owlCss.match(new RegExp(`\\.owl\\[data-mode="${m}"\\]`, 'g')) || []).length;
  check('owl: the css has poses for quiet, aware and immersion (eyes shut, looking, lids half down)', moodRules('quiet') >= 3 && moodRules('aware') >= 4 && moodRules('immersion') >= 2);
  check('owl: Quiet shuts the eyes (the closed line shows, the open eye hides) and Aware and Immersion set their lids',
    /\.owl\[data-mode="quiet"\] \.o-cl[^{]*\{ opacity: 1/.test(owlCss) && /\.owl\[data-mode="quiet"\] \.o-op \{ opacity: 0/.test(owlCss)
    && /\.owl\[data-mode="aware"\] \.o-ld-r \{ transform: none/.test(owlCss) && /\.owl\[data-mode="immersion"\] \.o-ld \{ transform: translateY\(-11px\)/.test(owlCss));
  check('owl: the markup starts as the awake pose, so without the script it is a still awake owl', /<svg class="owl" data-mode="awake"/.test(svg));

  // reduced motion and no script: every loop sits under html.js and "no-preference", the poses outside it
  const moving = owlCss.match(/animation:[^;}]*/g) || [];
  const gated = (owlCss.match(/@media \(prefers-reduced-motion: no-preference\) \{[\s\S]*?\n\}/) || [''])[0];
  const loops = gated.match(/animation:[^;}]*/g) || [];
  check('owl: every loop is declared inside the no-preference block (reduced motion gets the still pose)', moving.length >= 6 && loops.length === moving.length, `${moving.length} loops, ${loops.length} gated`);
  check('owl: every loop is under html.js (no script, no loop)', gated.split('\n').filter((l) => /animation:/.test(l)).every((l) => /^\s*html\.js /.test(l)));
  check('owl: nothing in the owl css removes its still pose for reduced motion', !/prefers-reduced-motion: reduce\)[^}]*\.owl/.test(owlCss) && !/animation:\s*none/.test(owlCss));
  check('owl: the loops are the spec: bob 600 ms, sway 1200, breathe 3200, look 6640 (4 holds of 1400 and 4 moves of 260), blink 110 and 140',
    /o-bob 600ms/.test(gated) && /o-sway 1200ms/.test(gated) && /o-breathe 3200ms/.test(gated) && /o-look 6640ms/.test(gated) && /o-pulse 600ms/.test(gated)
    && /\.owl\.bk \.o-op \{[^}]*scaleY\(\.06\)[^}]*transform 110ms/.test(owlCss) && /\.o-op \{ transition: transform 140ms/.test(owlCss) && 4 * (1400 + 260) === 6640);
  check('owl: Quiet breathes by 2 percent, Immersion bobs by 8 units (about 3 percent) and sways 3 degrees',
    /@keyframes o-breathe \{[\s\S]*?scaleY\(calc\(1 \+ var\(--o-br\) \* \.02\)\)/.test(owlCss) && /@keyframes o-bob \{[\s\S]*?translateY\(calc\(var\(--o-bob\) \* -8px\)\)/.test(owlCss)
    && /rotate\(calc\(var\(--o-sw\) \* -3deg\)\)/.test(owlCss) && /rotate\(calc\(var\(--o-sw\) \* 3deg\)\)/.test(owlCss));
  check('owl: a loop pauses while the owl is off screen or the tab is hidden (is-off)', /\.owl\.is-off \* \{ animation-play-state: paused !important/.test(owlCss));

  // no layout shift, hidden from screen readers, nothing the page's content security policy would block
  check('owl: it is decorative (aria-hidden) and its box is reserved: width and height in the markup and in the css, out of the page flow',
    /^<svg class="owl"[^>]* aria-hidden="true"/.test(svg) && /<svg class="owl"[^>]* width="300" height="300"/.test(svg) && /\.owl \{[^}]*position: absolute[^}]*width: var\(--ow\); height: var\(--ow\)/.test(owlCss) && /\.owl-hero \{[^}]*pointer-events: none/.test(owlCss) && /<div class="owl-hero" aria-hidden="true">/.test(idx));
  check('owl: no style attribute, style element or script handler in the markup (style-src and script-src are \'self\')', !/\sstyle=|<style|\son[a-z]+=/.test(svg));
  check('owl: the page loads owl.js deferred, after the demo it listens to', idx.indexOf('<script src="demo.js" defer>') > 0 && idx.indexOf('<script src="owl.js" defer>') > idx.indexOf('<script src="demo.js" defer>'));

  // the size: everything the owl adds (the markup, the css, the script), each gzipped on its own, is at most 8 KB
  const gz = (t) => zlib.gzipSync(t, { level: 9 }).length;
  const added = gz(svg) + gz(owlCss) + gz(src);
  console.log('     owl adds ' + added + ' bytes gzipped (' + gz(svg) + ' markup + ' + gz(owlCss) + ' css + ' + gz(src) + ' script)');
  check('owl: the markup, css and script add at most 8 KB gzipped', added <= 8192, `${added} bytes (${gz(svg)} + ${gz(owlCss)} + ${gz(src)})`);

  // the browser half, against a pretend page and clock
  function runOwl({ reduced = false, demo, intersect = true } = {}) {
    const timers = new Map();
    let tid = 0;
    const attrs = { 'data-mode': 'awake' };
    const classes = new Set();
    const el = { getAttribute: (n) => attrs[n] ?? null, setAttribute: (n, v) => { attrs[n] = v; }, classList: { add: (c) => classes.add(c), remove: (c) => classes.delete(c), toggle: (c, on) => { if (on) classes.add(c); else classes.delete(c); } } };
    const listeners = {}, docL = {};
    let io = null;
    const rmq = { matches: reduced, ls: [], addEventListener(n, f) { this.ls.push(f); } };
    const window = {
      ruruDemo: demo, matchMedia: () => rmq,
      setTimeout: (f, ms) => { timers.set(++tid, { f, ms }); return tid; }, clearTimeout: (i) => { timers.delete(i); },
      addEventListener: (n, f) => { listeners[n] = f; },
      IntersectionObserver: function (f) { io = f; this.observe = () => f([{ isIntersecting: intersect }]); },
    };
    const document = { hidden: false, querySelector: () => el, addEventListener: (n, f) => { docL[n] = f; } };
    vm.runInNewContext(src, { window, document, Math });
    const fire = () => { const e = [...timers.entries()][0]; if (!e) return false; timers.delete(e[0]); e[1].f(); return true; };
    return {
      attrs, classes, timers, fire, delays: () => [...timers.values()].map((t) => t.ms),
      demo: (kind) => listeners['ruru-demo']({ detail: { kind, noise: 5 } }),
      hide: (v) => { document.hidden = v; docL.visibilitychange(); },
      screen: (v) => io([{ isIntersecting: v }]),
      reduce: (v) => { rmq.matches = v; rmq.ls.forEach((f) => f()); },
    };
  }
  const a = runOwl();
  check('owl: it starts awake and plans a blink', a.attrs['data-mode'] === 'awake' && a.timers.size === 1);
  a.demo('quiet');
  check('owl: the demo\'s first mode (Quiet) is not followed, so the owl stays awake and blinking', a.attrs['data-mode'] === 'awake' && a.timers.size === 1);
  a.demo('aware');
  check('owl: the demo picks Aware, and the owl now plans a blink 3.8 to 5.2 s ahead', a.attrs['data-mode'] === 'aware' && a.timers.size === 1 && a.delays()[0] >= 3800 && a.delays()[0] <= 5200, JSON.stringify(a.delays()));
  a.fire();
  check('owl: a blink closes the eyes (bk) for 170 ms, then opens them and plans the next', a.classes.has('bk') && a.delays()[0] === 170);
  a.fire();
  check('owl: after the blink the eyes are open and another blink is planned', !a.classes.has('bk') && a.timers.size === 1 && a.delays()[0] >= 3800);
  a.demo('immersion');
  check('owl: Immersion is a mood of its own and keeps blinking', a.attrs['data-mode'] === 'immersion' && a.timers.size === 1);
  a.demo('custom');
  check('owl: a mode of your own (Commute, Focus) is awake', a.attrs['data-mode'] === 'awake' && a.timers.size === 1);
  a.demo('quiet');
  check('owl: back to Quiet the eyes shut: no blink waits and none is half done', a.attrs['data-mode'] === 'quiet' && a.timers.size === 0 && !a.classes.has('bk'));
  const early = runOwl({ demo: { kind: 'immersion' } });
  early.demo('immersion');
  check('owl: if the demo spoke before the script ran, its starting mode is not followed either', early.attrs['data-mode'] === 'awake' && early.timers.size === 1);
  early.demo('quiet');
  early.demo('immersion');
  check('owl: after the first change, choosing the starting mode again is followed', early.attrs['data-mode'] === 'immersion');
  const rm = runOwl({ reduced: true, demo: { kind: 'aware' } });
  rm.demo('quiet'); rm.demo('aware');
  check('owl: with reduced motion it takes the mode\'s pose but never blinks', rm.attrs['data-mode'] === 'aware' && rm.timers.size === 0);
  const gone = runOwl({ demo: { kind: 'aware' } });
  gone.screen(false);
  check('owl: off screen it pauses the loops (is-off) and plans no blink; back on screen it carries on', gone.classes.has('is-off') && gone.timers.size === 0 && (gone.screen(true), !gone.classes.has('is-off') && gone.timers.size === 1));
  const tab = runOwl({ demo: { kind: 'aware' } });
  tab.hide(true);
  const stopped = tab.classes.has('is-off') && tab.timers.size === 0;
  tab.hide(false);
  check('owl: a hidden tab pauses it and stops the blink timer; coming back starts both again', stopped && !tab.classes.has('is-off') && tab.timers.size === 1);
  const live = runOwl({ demo: { kind: 'aware' } });
  live.reduce(true);
  const stopRm = live.timers.size === 0;
  live.reduce(false);
  check('owl: reduced motion turned on while open stops the blinks, and off starts them again', stopRm && live.timers.size === 1);

  // the vector files are what the generator gives (needs Python; skipped where there is none)
  try {
    execFileSync('python', [path.join(here, '..', 'art', 'owl', 'owl.py'), '--check'], { stdio: 'pipe' });
    check('owl: art/*.svg, the website owl and the Android vectors are what art/owl/owl.py gives', true);
  } catch (e) {
    const msg = String(e.stdout || '') + String(e.stderr || e.message || e);
    if (e.code === 'ENOENT') console.log('skip owl: python is not installed, so owl.py --check did not run');
    else check('owl: art/*.svg, the website owl and the Android vectors are what art/owl/owl.py gives', false, msg.slice(0, 300));
  }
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
    const e = { attrs: { ...attrs }, vars: {}, handlers: {}, cls: new Set(), text: '', style: { setProperty(k, v) { e.vars[k] = v; }, removeProperty(k) { delete e.vars[k]; }, transform: '', transition: '', willChange: '' },
      getAttribute: (k) => e.attrs[k], setAttribute: (k, v) => { e.attrs[k] = String(v); },
      addEventListener: (n, f) => { e.handlers[n] = f; }, setPointerCapture(id) { if (e.noCapture) throw new Error('gone'); (e.captured = e.captured || []).push(id); }, focus() {},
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
    const supportsCalls = [];
    const rmq = { matches: reduced, ls: [], addEventListener(n, f) { this.ls.push(f); } };
    const document = { querySelector: (q) => (q === '.drum' ? drum : null), getElementById: (i) => ids[i], querySelectorAll: () => cards };
    const window = {
      location: { search }, innerHeight: 800, performance: { now: () => now },
      matchMedia: (q) => (/reduce/.test(q) ? rmq : { matches: /hover/.test(q) ? tiltOk : false }),
      CSS: { supports: (q) => { supportsCalls.push(q); return supportsView; } }, requestAnimationFrame: (f) => rafs.push(f),
      IntersectionObserver: function (f) { io = f; this.observe = () => {}; },
      addEventListener: (n, f) => { listeners[n] = f; }, removeEventListener() {},
    };
    vm.runInNewContext(code, { window, document, Math, parseFloat });
    const frames = (n) => { for (let i = 0; i < n; i++) { const f = rafs.shift(); if (!f) break; now += 16.7; f(now); } };
    return { ids, drum, cards, frames, io: (v) => io([{ isIntersecting: v }]), listeners, pending: () => rafs.length, supportsCalls, setReduced: (v) => { rmq.matches = v; rmq.ls.forEach((f) => f()); } };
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
  check('tilt: touch never tilts, and neither do reduced motion or a screen without hover', tt.pending() === 0 && (() => { const r = page({ reduced: true }); r.cards[0].handlers.pointermove({ pointerType: 'mouse', clientX: 800, clientY: 100 }); return r.pending() === 0 && r.cards[0].style.transform === ''; })() && page({ tiltOk: false }).cards[0].handlers.pointermove === undefined);
  // reduced motion switched on while the page is open: the tilt flattens, the band lands, the drum goes still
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
  const ld = page(); ld.io(true);
  const hadTurn = ld.drum.vars['--turn'] !== undefined;
  ld.setReduced(true);
  check('reduced motion while open: the JS drum drops its turn and shows the finished position', hadTurn && ld.drum.vars['--turn'] === undefined);
  const lo = page({ reduced: true }); lo.io(true);
  lo.setReduced(false);
  check('reduced motion turned off while open: the drum starts turning again', lo.drum.vars['--turn'] !== undefined);
  // the pointer is captured while dragging, and a pointer that has gone does not break the ruler
  const pc = page({ reduced: true });
  pc.ids.ruler.handlers.pointerdown({ button: 0, clientX: 100 + 20 / 72 * 720, pointerId: 7 });
  check('night: pressing the ruler captures the pointer', pc.ids.ruler.captured && pc.ids.ruler.captured[0] === 7, JSON.stringify(pc.ids.ruler.captured));
  const pg = page({ reduced: true }); pg.ids.ruler.noCapture = true;
  let threw = false; try { pg.ids.ruler.handlers.pointerdown({ button: 0, clientX: 100 + 20 / 72 * 720, pointerId: 7 }); } catch (e) { threw = true; }
  check('night: a pointer that has gone does not throw', !threw);
  // the drum asks the browser for scroll-driven animation by its real name
  check('drum: it asks CSS.supports for animation-timeline: view()', page().supportsCalls.some((q) => q === 'animation-timeline: view()'), JSON.stringify(page().supportsCalls));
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
const unguarded = (css.replace(/\/\*[\s\S]*?\*\//g, '').match(/[^{}]+\{[^{}]*opacity:\s*0[;\s}][^{}]*\}/g) || []).filter((r) => !/html\.js|:hover|::before|::after|\.lk|d-lock|\.sw|\.knob|\.mode|\.size|locked|\.qf canvas|@keyframes|^[ ]*from |\.owl/.test(r));
check('reduced motion: nothing starts hidden unless html.js (motion allowed) is on the page', unguarded.length === 0, unguarded.join(' | ').slice(0, 300));

// ---- the fix round: values the CSS must keep (each one fails if the number or rule is changed)
const rule = (sel) => { const m = css.split('\n').find((l) => l.trimStart().startsWith(sel + ' {')); return m || ''; };
check('headline: each word waits 45 ms more than the one before', /\.hero h1\.sp \.hl-w \{[^}]*animation-delay: calc\(var\(--w, 0\) \* 45ms\)/.test(css));
check('headline: a word rises 4 px out of a 4 px blur', /@keyframes hl-rise \{ from \{ opacity: 0; transform: translateY\(4px\); filter: blur\(4px\); \} \}/.test(css));
check('headline: if the words never get split, the headline shows itself after 1.5 s', /html\.js \.hero h1:not\(\.sp\) \{ opacity: 0; animation: hl-show 1ms 1\.5s forwards; \}/.test(css) && /@keyframes hl-show \{ to \{ opacity: 1; \} \}/.test(css));
check('the night ruler leaves vertical scrolling to the page (touch-action: pan-y)', /\.ruler \{[^}]*touch-action: pan-y/.test(css));
check('the drum turns on scroll only where the browser supports animation-timeline: view(), and only with motion allowed', /@media \(prefers-reduced-motion: no-preference\) \{\s*@supports \(animation-timeline: view\(\)\) \{\s*\.drum \{[^}]*animation-timeline: view\(\)/.test(css));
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
// the section clips what sticks out of it (paint containment, at its padding edge), so the widest drum card must stay inside half the section
const drumVars = (maxW) => { const m = new RegExp('@media \\(max-width: ' + maxW + 'px\\) \\{ \\.drum \\{ ([^}]*)\\}').exec(css); const g = (n) => { const x = m && new RegExp('--' + n + ': (\\d+)px').exec(m[1]); return x ? +x[1] : null; }; return { cw: g('cw'), r: g('r') }; };
const fits = (v, vw) => v.cw && v.r && Math.hypot(v.r, v.cw / 2) <= (vw - 2 * 20) / 2;
check('drum: its widest card stays inside the section at 390 px (up to 519) and at 360 px (up to 419)', fits(drumVars(519), 390) && fits(drumVars(519), 420) && fits(drumVars(419), 360) && fits(drumVars(419), 320), JSON.stringify([drumVars(519), drumVars(419)]));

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
