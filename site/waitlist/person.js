// The check that a sign-up comes from a person: Cloudflare Turnstile. It starts when someone begins the form, so nothing is
// loaded from Cloudflare for a visitor who only reads the page. It shows nothing unless Cloudflare wants a box ticked.
// If it can't load (a blocker, no connection to Cloudflare), token() answers '' and the sign-up is sent without it.
let asked = false, off = false, id = null, token = '', tap = false, waiting = [];
const give = (t) => { token = t; if (t) waiting.splice(0).forEach((w) => w()); };
const stop = () => { off = true; waiting.splice(0).forEach((w) => w()); };

export async function start(form) {
  if (asked) return;
  asked = true;
  const key = await fetch('/api/config').then((r) => (r.ok ? r.json() : {})).then((c) => c.turnstileSiteKey || '').catch(() => '');
  if (!key) return stop();
  const box = Object.assign(document.createElement('div'), { className: 'person' });
  form.after(box); // after the form, not in it: the form is redrawn for the package step and the check must outlive that
  const s = Object.assign(document.createElement('script'), { src: 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit', async: true });
  s.onerror = stop;
  s.onload = () => {
    try {
      id = window.turnstile.render(box, {
        sitekey: key, appearance: 'interaction-only', size: innerWidth < 380 ? 'compact' : 'normal', theme: 'dark',
        callback: give, 'expired-callback': () => give(''), 'timeout-callback': () => give(''), 'error-callback': () => { stop(); return true; },
        'unsupported-callback': stop, 'before-interactive-callback': () => { tap = true; box.style.marginTop = '16px'; }, 'after-interactive-callback': () => { tap = false; box.style.marginTop = ''; },
      });
    } catch { stop(); }
  };
  document.head.append(s);
}

/** The answer to send with one sign-up, or '' when there is none. Each answer works once, so the next one is asked for straight away. */
export async function answer(say) {
  if (!token && !off) {
    if (tap) say('Tick the box under this to show you’re a person.');
    // A few seconds for the quiet check; two minutes when Cloudflare has asked for a tick.
    await new Promise((done) => { waiting.push(done); const wait = () => (tap ? setTimeout(done, 120000) : done()); setTimeout(wait, 6000); });
  }
  const t = token;
  token = '';
  if (t && id !== null) try { window.turnstile.reset(id); } catch { off = true; }
  return t;
}
