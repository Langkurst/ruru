// The share page. The profile comes from the address after the # (so nothing leaves the browser until Submit),
// or is pasted in. It is checked here with the very rules the server uses, then sent with the Turnstile token.
// Nothing is fetched or loaded from anywhere until Submit is pressed: only then is the bot check (Cloudflare Turnstile)
// loaded, and the profile is sent as soon as it passes.
import { asBands, parse, toCode, validateForLibrary } from './eqcore.js';
import { t, h, api, curveSvg, initLanguageMenu, SOUND_TAGS, MUSIC_TAGS, tagName, savedName, saveName, ownerKey, adoptOwnerKey } from './lib.js';

const $ = (id) => document.getElementById(id);
const form = $('share-form'), paste = $('share-paste'), codeBox = $('s-code'), problem = $('share-problem');
const curveBox = $('share-curve'), peakEl = $('share-peak'), submitBtn = $('s-submit');
let code = '', token = '', widgetId = null, siteKey = null, scriptAsked = false, sendWhenChecked = false;

initLanguageMenu();

// The nickname is remembered in this browser; up to three tags can be ticked.
$('s-name').value = savedName();
const tagBox = $('s-tags');
for (const [label, list] of [[t('js.tags.sound'), SOUND_TAGS], [t('js.tags.music'), MUSIC_TAGS]]) {
  tagBox.append(h('p', { class: 'tag-kind' }, label), h('div', { class: 'tag-row' }, list.map((tg) => h('label', { class: 'tag-pick' }, h('input', { type: 'checkbox', value: tg }), h('span', {}, tagName(tg))))));
}
const ticked = () => [...tagBox.querySelectorAll('input:checked')].map((i) => i.value);
tagBox.addEventListener('change', (e) => {
  if (ticked().length > 3) e.target.checked = false;
});

function say(message) { problem.textContent = message || ''; problem.hidden = !message; }

const CODE_PROBLEMS = {
  DEVICE_NOT_SUPPORTED: 'js.share.errEmpty', EMPTY_CURVE: 'js.share.errEmpty', PEAK_ABOVE_ZERO: 'js.share.errPeak', BAND_GAIN: 'js.share.errPeak',
};

function show(text) {
  code = '';
  curveBox.querySelector('svg')?.remove();
  form.hidden = true; curveBox.hidden = true;
  const typed = String(text || '').trim();
  if (!typed) { say(''); return; }
  // The headphones' own bass, mid and treble are sent as three bands, because that is what the library keeps.
  const read = parse(typed);
  const clean = read.ok && read.profile.curve.kind === 'device' ? toCode(asBands(read.profile)) : typed;
  const r = validateForLibrary(clean);
  if (!r.ok) { say(t(CODE_PROBLEMS[r.error] || 'js.share.errCode')); return; }
  say('');
  code = clean;
  const svg = curveSvg(clean, 320, 120);
  if (svg) curveBox.prepend(svg);
  peakEl.textContent = t('js.share.peak', { peak: r.peakDb.toFixed(1).replace(/^-(?=0\.0$)/, '') });
  curveBox.hidden = false; form.hidden = false;
  if (!$('s-title').value) $('s-title').value = r.profile.name || '';
  if (!$('s-maker').value) $('s-maker').value = r.profile.maker || '';
  if (!$('s-model').value) $('s-model').value = r.profile.model || '';
}

async function startTurnstile() {
  if (scriptAsked) return;
  scriptAsked = true;
  const r = await api('/api/config').catch(() => ({ ok: false }));
  siteKey = r.ok ? r.body.turnstileSiteKey : '';
  if (!siteKey) { sendWhenChecked = false; say(t('js.share.errGeneric')); scriptAsked = false; return; }
  const s = document.createElement('script');
  s.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';
  s.async = true;
  // A blocker can stop the check from loading. Say so, and let the next press of Submit ask for it again.
  s.onerror = () => { s.remove(); scriptAsked = false; sendWhenChecked = false; say(t('js.share.errGeneric')); };
  s.onload = () => {
    widgetId = window.turnstile.render('#s-turnstile', {
      sitekey: siteKey,
      callback: (tk) => { token = tk; if (sendWhenChecked) { sendWhenChecked = false; form.requestSubmit(); } },
      'expired-callback': () => { token = ''; },
      'error-callback': () => { token = ''; },
    });
  };
  document.head.append(s);
}

// The address after the # holds the profile code and, from the app, "&k=<key>": the key that makes the uploads yours.
// It is read once and the address is cleared at once, so the key does not stay in the history or the address bar.
function fromAddress() {
  let raw = '';
  try { raw = decodeURIComponent(location.hash.slice(1)); } catch (e) { raw = location.hash.slice(1); }
  const m = /&k=([A-Za-z0-9_-]{43})$/.exec(raw);
  if (m) { adoptOwnerKey(m[1]); raw = raw.slice(0, m.index); }
  if (location.hash) history.replaceState(null, '', location.pathname + location.search);
  return raw;
}

const ERRORS = {
  rate_limited: 'js.share.errRate', turnstile_failed: 'js.share.errTurnstileFailed', turnstile_missing: 'js.share.errTurnstile',
  not_allowed: 'js.share.errWords', no_links: 'js.share.errLinks', already_shared: 'js.share.errDup', busy: 'js.share.errBusy',
  missing_title: 'js.share.errFields', missing_maker: 'js.share.errFields', missing_model: 'js.share.errFields',
};

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  say('');
  const val = (id) => $(id).value.trim();
  if (!code) { say(t('js.share.errCode')); return; }
  if (!val('s-title') || !val('s-maker') || !val('s-model')) { say(t('js.share.errFields')); return; }
  if (!token) {
    // The first press loads the check; the form is sent when it passes (most people see nothing more than a tick).
    sendWhenChecked = true;
    say(t('js.share.errTurnstile'));
    startTurnstile();
    return;
  }
  submitBtn.disabled = true;
  const label = submitBtn.textContent;
  submitBtn.textContent = t('js.share.sending');
  const r = await api('/api/submit', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ title: val('s-title'), maker: val('s-maker'), model: val('s-model'), generation: val('s-generation'), note: val('s-note'), name: val('s-name'), tags: ticked(), ownerKey: ownerKey(), code, turnstile: token }),
  }).catch(() => ({ ok: false, status: 0, body: null }));
  submitBtn.disabled = false; submitBtn.textContent = label;
  if (r.ok) {
    saveName(val('s-name'));
    $('share-form-wrap').hidden = true; $('share-done').hidden = false;
    if (r.body && r.body.status === 'approved' && r.body.id) {
      const view = $('share-view');
      view.href = view.href.split('#')[0] + '#p=' + encodeURIComponent(r.body.id); view.hidden = false;
    } else $('share-thanks').textContent = t('js.share.held');
    return;
  }
  say(t(ERRORS[r.body && r.body.error] || 'js.share.errGeneric'));
  token = '';
  if (window.turnstile && widgetId !== null) window.turnstile.reset(widgetId);
});

const initial = fromAddress();
if (parse(initial).ok || initial) { codeBox.value = initial; }
paste.hidden = false;
codeBox.addEventListener('input', () => show(codeBox.value));
show(initial);
