// Copied from library/src/cardtext.mjs by site-src/build.mjs. Do not edit here.
// The small lines of text on a library card, as plain functions so a test can run them (no page needed).
// Copied to site/eq/cardtext.js by site-src/build.mjs.

/**
 * The one line under a card's tags. A profile shared by a person shows who shared it ("Shared by Kiri"); one without a name
 * shows where it came from ("Shared by the community", "From AutoEq"). The credit and the version follow. Never empty strings,
 * never two ways of saying who shared it.
 * @param p      the profile as the server sends it
 * @param t      t(key, vars) of the page
 */
export function sourceLine(p, t) {
  return sourceParts(p, t).map((x) => x.text).join('');
}

/** The same line in pieces, { text, href }: a credit written as "Name (https://...)" becomes the name with the address as its link. */
export function sourceParts(p, t) {
  const first = p.source === 'community' && p.name ? t('js.eq.by', { name: p.name }) : p.source === 'autoeq' ? t('js.eq.sourceAutoeq') : t('js.eq.sourceCommunity');
  const parts = [{ text: first }];
  if (p.credit) {
    const [before, after] = t('js.eq.credit', { credit: '\n' }).split('\n');
    parts.push({ text: ' · ' + before });
    let at = 0;
    // The address may hold brackets of its own, so it ends at the bracket before a comma, a space or the end.
    for (const m of p.credit.matchAll(/([^,\s][^,]*?) \((https:\/\/\S+?)\)(?=[,\s]|$)/g)) {
      if (m.index > at) parts.push({ text: p.credit.slice(at, m.index) });
      parts.push({ text: m[1], href: m[2] });
      at = m.index + m[0].length;
    }
    parts.push({ text: p.credit.slice(at) + (after || '') });
  }
  if (p.versions > 1) parts.push({ text: ' · ' + t('js.eq.version', { n: p.version }) });
  return parts.filter((x) => x.text);
}

/** The owner page's small lines for one profile; a line that has nothing to say is left out (never the word "null"). */
export function adminLines(p, peak, reported) {
  const who = [p.name ? 'by ' + p.name : '', (p.tags || []).join(', ')].filter(Boolean).join(' · ');
  return [
    { text: `${peak} · ${p.votes} upvotes · ${p.source}` },
    who ? { text: who } : null,
    reported ? { text: reported, cls: 'problem' } : null,
    { text: p.note || '', cls: 'eq-note' },
  ].filter(Boolean);
}
