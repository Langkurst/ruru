// The website's small pieces of text: the card's source line, the owner page's lines, the German tag word, the owl on the vote button.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { sourceLine, sourceParts, adminLines } from '../src/cardtext.mjs';

const en = JSON.parse(fs.readFileSync(new URL('../../site-src/i18n/en.json', import.meta.url), 'utf8'));
const t = (key, vars) => (en[key.replace(/^js\./, 'js.')] ?? key).replace(/\{(\w+)\}/g, (m, n) => (vars && n in vars ? vars[n] : m));

test('the card shows one line about who shared it, never both "the community" and a name', () => {
  assert.equal(sourceLine({ source: 'community', name: 'Kiri', credit: '', versions: 1 }, t), 'Shared by Kiri');
  assert.equal(sourceLine({ source: 'community', name: '', credit: '', versions: 1 }, t), 'Shared by the community');
  assert.equal(sourceLine({ source: 'community', name: 'Kiri', credit: '', versions: 3, version: 3 }, t), 'Shared by Kiri · ' + t('js.eq.version', { n: 3 }));
  const auto = sourceLine({ source: 'autoeq', name: '', credit: 'Someone', versions: 1 }, t);
  assert.ok(auto.startsWith(t('js.eq.sourceAutoeq')) && !/community/i.test(auto));
  for (const line of [sourceLine({ source: 'community', name: 'Kiri', credit: '' }, t), sourceLine({ source: 'community', name: '' }, t)]) assert.ok(!/community.*Kiri|Kiri.*community/.test(line) && !/null|undefined/.test(line));
});

test('a credit shows names as links, never the web addresses', () => {
  const p = { source: 'autoeq', name: '', versions: 1, credit: 'AutoEq by Jaakko Pasanen (https://github.com/x/tree/1/over-ear/Bose%20QC%20(ANC%20on)), measurement by Kuulokenurkka (https://kuulokenurkka.squig.link/)' };
  assert.equal(sourceLine(p, t), t('js.eq.sourceAutoeq') + ' · ' + t('js.eq.credit', { credit: 'AutoEq by Jaakko Pasanen, measurement by Kuulokenurkka' }));
  assert.deepEqual(sourceParts(p, t).filter((x) => x.href), [
    { text: 'AutoEq by Jaakko Pasanen', href: 'https://github.com/x/tree/1/over-ear/Bose%20QC%20(ANC%20on)' },
    { text: 'measurement by Kuulokenurkka', href: 'https://kuulokenurkka.squig.link/' },
  ]);
  assert.equal(sourceParts({ ...p, credit: 'Sam (javascript:alert(1))' }, t).filter((x) => x.href).length, 0);
});

test('the owner page draws no "null" for a profile with no name, tags or note', () => {
  const lines = adminLines({ votes: 0, source: 'community', name: '', tags: [], note: '' }, 'Peak 0.0 dB after preamp', '');
  assert.ok(lines.every((l) => typeof l.text === 'string' && !/null|undefined/.test(l.text)));
  assert.equal(lines.filter((l) => l.cls === 'problem').length, 0);
  assert.equal(adminLines({ votes: 1, source: 'community', name: 'Kiri', tags: ['bass'], note: 'n' }, 'p', 'Reports: 1 open of 1').length, 4);
  // and the page uses those lines instead of appending null children (which the DOM writes as the text "null")
  const page = fs.readFileSync(new URL('../../site/admin/admin.js', import.meta.url), 'utf8');
  assert.ok(page.includes('adminLines(') && !/\? h\('p'[^)]*\) : null/.test(page));
});

test('German calls the tag filter "Schlagwort", not "Tag" (which reads as "day"); no language uses a day word for it', () => {
  const de = JSON.parse(fs.readFileSync(new URL('../../site-src/i18n/de.json', import.meta.url), 'utf8'));
  assert.equal(de['eq.tag'], 'Schlagwort');
  assert.ok(/Schlagw/.test(de['share.fTags']) && !/\bTags?\b/.test(de['share.fTags']) && !/\bTags\b/.test(de['priv.lib.stored1']));
  const dayWords = { nl: /^dag$/i, es: /^d[ií]a$/i, fr: /^jour$/i, it: /^giorno$/i, pl: /^dzie/i, 'pt-BR': /^dia$/i };
  for (const [c, re] of Object.entries(dayWords)) assert.ok(!re.test(JSON.parse(fs.readFileSync(new URL(`../../site-src/i18n/${c}.json`, import.meta.url), 'utf8'))['eq.tag']), c);
});

test('the vote button holds a small drawn arrow (not the text triangle) and keeps its accessible label', () => {
  const eq = fs.readFileSync(new URL('../../site/eq/eq.js', import.meta.url), 'utf8');
  const lib = fs.readFileSync(new URL('../../site/eq/lib.js', import.meta.url), 'utf8');
  assert.ok(!eq.includes('▲') && eq.includes('upIcon(') && eq.includes("setAttribute('aria-label'"));
  assert.ok(/createElementNS/.test(lib) && /currentColor/.test(lib) && /aria-hidden/.test(lib));
});
