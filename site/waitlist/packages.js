// The three packages, shown on the "You're on the list" screen straight after someone joins. It asks which one they'd go for.
// Nothing is on sale here: no payment, no card details. The dial behind Gorbert lights further round for each package.
// It only shows when PACKS is true in waitlist.js, and that waits for a yes on showing these prices.
//   showPackages(form, { base: '/img/night/', send: async pick => {...} })   send throws if saving failed
export const SET = 3; // raise this whenever a price or a package's contents change, so old answers are never mixed with new ones
export const PACKAGES = [
  { name: 'Bronze', price: 'US$19', level: 3, what: 'Ruru changes listening mode by itself when a call starts, and changes it back when the call ends. You can add your own rules for games, music and other apps. For one computer.' },
  { name: 'Silver', price: 'US$49', level: 7, what: 'Everything in Bronze, on up to three of your computers. Your rules, modes and sound settings stay the same on all of them.' },
  { name: 'Gold', price: 'US$99', level: 10, what: 'Everything in Silver, plus every paid extra I add later, new versions a week early, and outfits for Gorbert.' },
];
const NONE = 'None of these';

export function showPackages(form, { base, send, chat = '' }) {
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  form.className = 'form packs'; form.noValidate = true;
  form.innerHTML = `<div class="on"><h2 class="nh" tabindex="-1">You’re on the list</h2>
<p>I’ll email you when there’s news about Ruru.</p>
<canvas width="880" height="1010" aria-hidden="true"></canvas></div>
<div class="ask"><fieldset><legend class="nh">Which would you go for?</legend>
<p>These are ideas for paid extras. I haven’t built them, and they aren’t for sale. Controlling your headphones, sharing sound settings and Gorbert’s dances are free, and they stay free.</p>
${PACKAGES.map((p, i) => `<label><input type="radio" name="pick" id="pick${i}" value="${p.name}"><b>${p.name}</b><strong>${p.price} <small>once</small></strong><span>${p.what}</span></label>`).join('')}
<label class="none"><input type="radio" name="pick" id="pick3" value="${NONE}"><b>${NONE}</b></label></fieldset>
<label class="why" for="why">Why that one? What would you add or take out?</label><textarea id="why" rows="2" maxlength="600"></textarea>
<p class="msg" role="status"></p><button class="go-btn">Send my pick</button></div>`;

  // Gorbert on the dial. Each picture is one level of the dial, and the lights run round one at a time to the level of the package.
  const cv = form.querySelector('canvas'), g = cv.getContext('2d'), pics = {};
  const load = n => pics[n] ??= new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => { delete pics[n]; no(); }; i.src = `${base}${n}-m.webp`; });
  let at = 0, run = 0;
  const draw = async n => { const i = await load(n); g.drawImage(i, 0, 0, 880, 1010); };
  const light = async to => {
    const me = ++run;
    while (at !== to && me === run) { at = calm ? to : at + Math.sign(to - at); try { await draw(`l${at}`); } catch {} if (at !== to) await new Promise(r => setTimeout(r, 70)); }
  };
  draw('l0').catch(() => {}); for (let n = 1; n < 11; n++) load(`l${n}`).catch(() => {});

  const msg = form.querySelector('.msg'), btn = form.querySelector('button');
  form.onchange = e => { if (e.target.name !== 'pick') return; msg.textContent = ''; const p = PACKAGES.find(p => p.name === e.target.value); light(p?.level ?? 0); };
  form.onsubmit = async e => {
    e.preventDefault();
    const pick = form.querySelector('[name=pick]:checked')?.value;
    if (!pick) { msg.textContent = 'Choose one first. “None of these” counts too.'; form.querySelector('#pick0').focus(); return; }
    btn.disabled = true;
    try {
      await send({ pick, price: PACKAGES.find(p => p.name === pick)?.price ?? '', set: SET, why: form.querySelector('#why').value.trim() });
      const pal = chat ? `<a class="pal" href="${chat}">Join the Ruru Discord</a>` : '';
      form.querySelector('.ask').innerHTML = `<h3 class="nh" tabindex="-1">Got it, thanks</h3><p>${pick === NONE ? 'That’s useful to know. If you wrote why, I’ll read it.' : `You picked ${pick}. I’ll look at what everyone chose before I build any of them.`}</p>${pal}`;
      form.classList.add('sent'); form.querySelector('h3').focus({ preventScroll: true });
      form.scrollIntoView({ block: 'center', behavior: calm ? 'auto' : 'smooth' });
    } catch { btn.disabled = false; msg.textContent = 'That didn’t save. Please try again in a few minutes. You’re still on the list.'; }
  };
  const h = form.querySelector('h2'); h.focus({ preventScroll: true });
  form.scrollIntoView({ block: 'start', behavior: calm ? 'auto' : 'smooth' });
}
