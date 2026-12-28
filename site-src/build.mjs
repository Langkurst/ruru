// Builds the website pages from site-src/template.html and the language files in site-src/i18n/.
// Plain Node 20+, no packages.
//
//   node site-src/build.mjs                  writes site/index.html (English) and site/<lang>/index.html
//   node site-src/build.mjs --check          writes nothing; exits 1 if site/ is not what the build gives
//   node site-src/build.mjs --all            also builds languages marked "_status": "pending" (for tests)
//   node site-src/build.mjs --out <dir>      writes into <dir> instead of site/
//   node site-src/build.mjs --i18n <dir>     reads the language files from <dir>
//
// A language file is flat JSON: "key": "text". Keys starting with "_" are settings:
//   _name       the language's own name, shown in the menu (required)
//   _htmlLang   the lang attribute of its page (default: the file name)
//   _status     "pending" keeps the language out of the build until it is removed
// Keys starting with "js." are also written into the page as <script type="application/json" id="strings">
// for app.js and demo.js (without the "js." prefix). A text may hold {name} values and one <a>...</a> link, plus the
// two headline marks: <b>...</b> for the bright words and <i>...</i> for the small box around a model name.
//
// Pages: template.html is the home page; the others are listed in PAGES (templates in site-src/pages/).
// {{>name}} includes site-src/pages/_name.html. library/src/eqcore.mjs is copied to site/eq/eqcore.js.
//
// Template slots: {{key}}, {{key|name=value|a=https://...}} and the page-wide {{@base}} (where the site's files are:
// "" on the English home page, "/" elsewhere), {{@home}} (this language's home: "/" or "/de/"), {{@htmlLang}},
// {{@head}}, {{@strings}}, {{@langmenu}}, and from release.json {{@release}} ("Version 0.3.9, released ...") and
// {{@size.exe}}, {{@size.msi}} and so on. app.js replaces those with GitHub's latest when the page loads, so release.json
// is only what a visitor sees before that, or without it. Parameter values are trusted HTML written in the template.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const flag = (n) => args.includes(n);
const opt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? path.resolve(args[i + 1]) : d; };
const OUT = opt('--out', path.join(here, '..', 'site'));
const I18N = opt('--i18n', path.join(here, 'i18n'));
const SITE = 'https://ruru-app.pages.dev';
// The pages every language gets: where its template is and its folder under the language's root.
const PAGES = [
  { src: 'template.html', dir: '' },
  { src: 'pages/eq.html', dir: 'eq/' },
  { src: 'pages/share.html', dir: 'eq/share/' },
];
const ORDER = ['en', 'de', 'fr', 'es', 'it', 'nl', 'pt-BR', 'ja', 'zh-CN', 'ko', 'pl'];

const fail = (m) => { console.error('build: ' + m); process.exit(1); };
const esc = (t) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const lf = (t) => t.replace(/\r\n/g, '\n');
const read = (p) => lf(fs.readFileSync(p, 'utf8'));

// ---- languages
const files = fs.readdirSync(I18N).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -5));
if (!files.includes('en')) fail('i18n/en.json is missing');
const known = (c) => (ORDER.includes(c) ? ORDER.indexOf(c) : 100);
files.sort((a, b) => known(a) - known(b) || a.localeCompare(b));
const data = {};
for (const c of files) {
  try { data[c] = JSON.parse(read(path.join(I18N, c + '.json'))); } catch (e) { fail(`${c}.json: ${e.message}`); }
}
const pending = files.filter((c) => data[c]._status === 'pending' && !flag('--all'));
const built = files.filter((c) => !pending.includes(c));
const en = data.en;
const textKeys = (o) => Object.keys(o).filter((k) => !k.startsWith('_'));
const holes = (t) => (t.match(/\{[A-Za-z]+\}/g) || []).sort().join(',');
const anchors = (t) => (t.match(/<\/?a>/g) || []).join('');
const marks = (t) => (t.match(/<\/?[bi]>/g) || []).sort().join('');
const paired = (t) => /^(?:[^<]|<\/?a>|<b>[^<]*<\/b>|<i>[^<]*<\/i>)*$/.test(t);

// The release the page names before GitHub has answered.
const release = JSON.parse(read(path.join(here, 'release.json')));
// Written out here instead of with Intl, so every Node version builds the same page.
const MONTHS = {
  en: 'January February March April May June July August September October November December',
  de: 'Januar Februar März April Mai Juni Juli August September Oktober November Dezember',
  fr: 'janvier février mars avril mai juin juillet août septembre octobre novembre décembre',
  es: 'enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre',
  it: 'gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre',
  nl: 'januari februari maart april mei juni juli augustus september oktober november december',
  'pt-BR': 'janeiro fevereiro março abril maio junho julho agosto setembro outubro novembro dezembro',
  pl: 'stycznia lutego marca kwietnia maja czerwca lipca sierpnia września października listopada grudnia',
};
function releaseDate(code) {
  const [y, m, d] = new Intl.DateTimeFormat('en-CA', { timeZone: 'Pacific/Auckland', year: 'numeric', month: '2-digit', day: '2-digit' })
    .formatToParts(new Date(release.published)).filter((p) => p.type !== 'literal').map((p) => Number(p.value));
  if (code === 'ja' || code === 'zh-CN') return `${y}年${m}月${d}日`;
  if (code === 'ko') return `${y}년 ${m}월 ${d}일`;
  const month = (MONTHS[code] || MONTHS.en).split(' ')[m - 1];
  if (code === 'de') return `${d}. ${month} ${y}`;
  if (code === 'es' || code === 'pt-BR') return `${d} de ${month} de ${y}`;
  return `${d} ${month} ${y}`;
}
const sizeOf = (code, bytes) => { const n = (bytes / 1e6).toFixed(1); return ['en', 'ja', 'zh-CN', 'ko'].includes(code) ? n : n.replace('.', ','); };

// Every built language must have exactly the English keys, the same {values} and the same links.
for (const c of built) {
  const d = data[c];
  if (typeof d._name !== 'string' || !d._name) fail(`${c}.json has no "_name"`);
  if (c === 'en') continue;
  const missing = textKeys(en).filter((k) => typeof d[k] !== 'string');
  const extra = textKeys(d).filter((k) => typeof en[k] !== 'string');
  if (missing.length || extra.length) fail(`${c}.json: missing ${missing.join(', ') || 'none'}; unknown ${extra.join(', ') || 'none'}`);
  for (const k of textKeys(en)) {
    if (!d[k].trim()) fail(`${c}.json: "${k}" is empty`);
    if (holes(d[k]) !== holes(en[k])) fail(`${c}.json: "${k}" has values ${holes(d[k]) || 'none'}, English has ${holes(en[k]) || 'none'}`);
    if (anchors(d[k]) !== anchors(en[k])) fail(`${c}.json: "${k}" must keep the <a>...</a> link of the English text`);
    if (marks(d[k]) !== marks(en[k]) || !paired(d[k])) fail(`${c}.json: "${k}" must keep the <b> and <i> marks of the English text`);
  }
}

// ---- text slots
function renderText(S, key, params) {
  const value = S[key];
  if (typeof value !== 'string') fail(`template uses "${key}", which the language file does not have`);
  const hasLink = anchors(value) === '<a></a>';
  if (hasLink !== ('a' in params)) fail(`"${key}": the template and the text disagree about a link`);
  let out = value.split(/(<\/?[abi]>)/).map((part) => {
    if (part === '<a>') return `<a href="${esc(params.a)}">`;
    if (/^<\/?[abi]>$/.test(part)) return part;
    return esc(part);
  }).join('');
  out = out.replace(/\{([A-Za-z]+)\}/g, (m, n) => { if (!(n in params)) fail(`"${key}": no value for {${n}}`); return params[n]; });
  return out;
}

function renderPage(code, page, template, used) {
  const S = data[code];
  const root = code === 'en';
  const home = page.dir === '';
  const base = root && home ? '' : '/';
  const langRoot = (c) => (c === 'en' ? '/' : `/${c}/`);
  const urlOf = (c) => langRoot(c) + page.dir;
  const self = urlOf(code);
  const others = built.filter((c) => c !== 'en');

  const head = [
    `<link rel="canonical" href="${SITE}${self}">`,
    ...built.map((c) => `<link rel="alternate" hreflang="${c}" href="${SITE}${urlOf(c)}">`),
    `<link rel="alternate" hreflang="x-default" href="${SITE}${urlOf('en')}">`,
    ...(root && home && others.length ? ['<script src="lang-redirect.js"></script>'] : []),
  ].join('\n');

  const strings = {};
  for (const k of textKeys(S).filter((k) => k.startsWith('js.'))) { strings[k.slice(3)] = S[k]; used.add(k); }
  const stringsJson = JSON.stringify(strings, null, 1).replace(/</g, String.raw`\u003c`);

  const langmenu = [
    '    <div class="lang">',
    '      <svg class="globe" width="16" height="16" viewBox="0 0 16 16" aria-hidden="true" focusable="false"><g fill="none" stroke="currentColor" stroke-width="1.25"><circle cx="8" cy="8" r="6.5"/><ellipse cx="8" cy="8" rx="2.8" ry="6.5"/><path d="M1.5 8h13"/></g></svg>',
    `      <select id="lang" aria-label="${renderText(S, 'lang.label', {})}">`,
    ...built.map((c) => `        <option value="${urlOf(c)}" lang="${c}"${c === code ? ' selected' : ''}>${esc(data[c]._name)}</option>`),
    '      </select>',
    '    </div>',
  ].join('\n');
  used.add('lang.label');

  const special = {
    base,
    home: langRoot(code),
    htmlLang: esc(S._htmlLang || code),
    head,
    strings: stringsJson,
    langmenu,
    release: esc(S['js.version'].replace('{version}', release.version).replace('{date}', releaseDate(code))),
    ...Object.fromEntries(Object.entries(release.bytes).map(([k, n]) => [`size.${k}`, esc(S['js.size'].replace('{n}', sizeOf(code, n)))])),
  };
  const included = template.replace(/\{\{>([a-z-]+)\}\}/g, (m, n) => read(path.join(here, 'pages', `_${n}.html`)));
  return included.replace(/\{\{([^{}]*)\}\}/g, (m, inner) => {
    const parts = inner.trim().split('|');
    const name = parts[0].trim();
    if (name.startsWith('@')) {
      const v = special[name.slice(1)];
      if (v === undefined) fail(`unknown slot ${m}`);
      return v;
    }
    const params = {};
    for (const p of parts.slice(1)) { const i = p.indexOf('='); params[p.slice(0, i)] = p.slice(i + 1); }
    used.add(name);
    return renderText(S, name, params);
  });
}

// ---- build
const templates = PAGES.map((p) => read(path.join(here, p.src)));
const pages = new Map();
let used = new Set();
for (const c of built) {
  used = new Set();
  PAGES.forEach((p, i) => pages.set(`${c === 'en' ? '' : c + '/'}${p.dir}index.html`, renderPage(c, p, templates[i], used)));
  const unused = textKeys(data[c]).filter((k) => !used.has(k));
  if (unused.length) fail(`${c}.json has keys the template never uses: ${unused.join(', ')}`);
}

// The profile rules are one module: the server and the website run the same file.
const EQCORE_FROM = path.join(here, '..', 'library', 'src', 'eqcore.mjs');
const EQCORE_TO = 'eq/eqcore.js';
const eqcore = '// Copied from library/src/eqcore.mjs by site-src/build.mjs. Do not edit here.\n' + read(EQCORE_FROM);
const CARDTEXT_FROM = path.join(here, '..', 'library', 'src', 'cardtext.mjs');
const CARDTEXT_TO = 'eq/cardtext.js';
const cardtext = '// Copied from library/src/cardtext.mjs by site-src/build.mjs. Do not edit here.\n' + read(CARDTEXT_FROM);

// Pages of languages that are pending (or gone) must not stay in the site.
const stale = [];
for (const c of files.filter((f) => f !== 'en')) {
  for (const p of PAGES) {
    const rel = `${c}/${p.dir}index.html`;
    if (!pages.has(rel) && fs.existsSync(path.join(OUT, rel))) stale.push(rel);
  }
}

if (flag('--check')) {
  const bad = [];
  for (const [rel, html] of pages) {
    const p = path.join(OUT, rel);
    if (!fs.existsSync(p)) bad.push(`${rel} is missing`);
    else if (read(p) !== html) bad.push(`${rel} is out of date`);
  }
  for (const rel of stale) bad.push(`${rel} should not exist`);
  if (!fs.existsSync(path.join(OUT, EQCORE_TO))) bad.push(`${EQCORE_TO} is missing`);
  else if (read(path.join(OUT, EQCORE_TO)) !== eqcore) bad.push(`${EQCORE_TO} is out of date`);
  if (!fs.existsSync(path.join(OUT, CARDTEXT_TO))) bad.push(`${CARDTEXT_TO} is missing`);
  else if (read(path.join(OUT, CARDTEXT_TO)) !== cardtext) bad.push(`${CARDTEXT_TO} is out of date`);
  if (bad.length) { console.error('site/ is not what the build gives:\n  ' + bad.join('\n  ') + '\nRun: node site-src/build.mjs'); process.exit(1); }
  console.log(`site/ is up to date (${built.join(', ')})`);
} else {
  for (const [rel, html] of pages) {
    const p = path.join(OUT, rel);
    fs.mkdirSync(path.dirname(p), { recursive: true });
    fs.writeFileSync(p, html);
  }
  fs.mkdirSync(path.join(OUT, 'eq'), { recursive: true });
  fs.writeFileSync(path.join(OUT, EQCORE_TO), eqcore);
  fs.writeFileSync(path.join(OUT, CARDTEXT_TO), cardtext);
  for (const rel of stale) {
    fs.rmSync(path.join(OUT, rel));
    try { fs.rmdirSync(path.dirname(path.join(OUT, rel))); } catch { /* not empty: leave it */ }
  }
  console.log(`built ${[...pages].map(([r, h]) => `${r} (${Buffer.byteLength(h)} bytes)`).join(', ')}`);
  if (pending.length) console.log(`skipped (pending): ${pending.join(', ')}`);
}
