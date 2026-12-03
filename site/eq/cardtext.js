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
  const first = p.source === 'community' && p.name ? t('js.eq.by', { name: p.name }) : p.source === 'autoeq' ? t('js.eq.sourceAutoeq') : t('js.eq.sourceCommunity');
  const credit = p.credit ? t('js.eq.credit', { credit: p.credit }) : '';
  const version = p.versions > 1 ? t('js.eq.version', { n: p.version }) : '';
  return [first, credit, version].filter(Boolean).join(' · ');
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
