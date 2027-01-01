// The waiting list page: draws the choices, checks the form, locks it and sends it to /api/waitlist.
(() => {
// The Discord invite. Empty until the server is open: then the link shows after joining and in the footer.
const CHAT='';
// The bronze, silver and gold question after joining (packages.js). Set this to false to switch it off.
const PACKS=true;
if(PACKS){document.head.append(Object.assign(document.createElement('link'),{rel:'stylesheet',href:'/waitlist/packages.css'}));document.querySelectorAll('.pk').forEach(e=>e.hidden=false)}
if(CHAT)document.querySelectorAll('.chat').forEach(c=>{c.querySelector('a').href=CHAT;c.hidden=false})
const $=s=>document.querySelector(s),E='cubic-bezier(.116,.418,.13,.98)',CALM=matchMedia('(prefers-reduced-motion: reduce)').matches;
$('h1').innerHTML=$('h1').textContent.split(' ').map(w=>`<span aria-hidden="true">${[...w].map(c=>`<i>${c}</i>`).join('')}</span>`).join(' ');
document.querySelectorAll('.o').forEach(o=>o.innerHTML=o.textContent.split('|').map((t,i)=>`<label><input type="radio" name="${o.dataset.n}" id="${o.dataset.n}${i}" value="${t}">${t}</label>`).join(''));
// The code that locks a sign-up is 42 KB, so it loads once someone starts on the form.
let lock;const locker=()=>lock??=Promise.all([import('/waitlist/seal.js'),import('/waitlist/keys.js')]).catch(x=>{lock=null;throw x});
// The check that a person is joining (person.js) starts with the form too. A sign-up still goes without it if it can't load.
let chk;const person=()=>chk??=import('/waitlist/person.js').then(p=>(p.start($('form')),p)).catch(()=>({answer:async()=>''}));
$('form').addEventListener('focusin',()=>{locker().catch(()=>{});person()},{once:true});
const why=async r=>r.status===400&&(await r.json().catch(()=>({}))).error==='check'?'check':r.status;
const say=t=>$('.msg').textContent=t,show=(e,b)=>e.scrollIntoView({block:b,behavior:CALM?'auto':'smooth'});
$('form').onsubmit=async e=>{e.preventDefault();const f=e.target,bad=[...f.querySelectorAll('[required]')].filter(i=>{const b=!i.value.trim()||!i.checkValidity();i.setAttribute('aria-invalid',b);return b});
if(bad.length){$('.g').before($('.msg'));const m=$('#e'),h=!bad.includes($('#hp'));say(bad.length>1&&!m.value.trim()?'I need your email, and the make and model of your headphones.':[bad.includes(m)&&(m.value.trim()?'That email address doesn’t look right.':'I need your email.'),h||'I need the make and model of your headphones.'].filter(x=>x&&x!==true).join(' '));bad[0].focus();return}
const pick=n=>f.querySelector(`[name=${n}]:checked`)?.value,a={now:pick('now'),want:pick('want'),owners:pick('owners'),held:pick('held'),bud:pick('bud')};
const gap=[...f.querySelectorAll('fieldset')].filter(q=>{const b=!q.querySelector(':checked');q.classList.toggle('miss',b);return b});
f.append($('.msg'));if(gap.length){say('Choose one answer for each question. The ones you missed are marked.');gap[0].querySelector('input').focus({preventScroll:true});show(gap[0],'center');return}
f.querySelector('button').disabled=true;
// Locked here, before it is sent. The site gets a box it can't open, and a scrambled code that spots the same address joining twice.
try{const [{seal},{PUBLIC_KEYS}]=await locker(),locked=await seal(PUBLIC_KEYS,'ruru',{email:$('#e').value,headphones:$('#hp').value.trim(),...a,more:$('#q5').value.trim()});
const r=await fetch('/api/waitlist',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({...locked,web:$('#web').value,turnstile:await (await person()).answer(say)})});say('');if(!r.ok)throw await why(r);if(PACKS){const email=$('#e').value,{showPackages}=await import('/waitlist/packages.js');showPackages(f,{base:'/img/night/',chat:CHAT,send:async p=>{const r=await fetch('/api/packages',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({...await seal(PUBLIC_KEYS,'ruru-packages',{email,...p}),turnstile:await (await person()).answer(t=>{const m=f.querySelector('.msg');if(m)m.textContent=t})})});if(!r.ok)throw r.status}});return}f.classList.add('done');f.innerHTML=`<picture><source type="image/avif" srcset="/img/app/sound-1280.avif"><img src="/img/app/sound-1280.webp" width="1280" height="800" alt=""></picture><div><h2 class="nh">You’re on the list</h2><p role="status">I’ll email you when there’s news about Ruru.</p>${CHAT?`<a class="pal" href="${CHAT}">Join the Ruru Discord</a>`:''}</div>`;const h=f.querySelector('h2');h.tabIndex=-1;h.focus({preventScroll:true});show(f,'center')}
catch(e){say(e===429?'That’s too many tries for today. Please try again tomorrow.':e==='check'?'I couldn’t check that you’re a person. If you use a blocker, switch it off for this page and try again.':'That didn’t save. Please try again in a few minutes.');const b=f.querySelector('button');b.disabled=false;b.focus({preventScroll:true})}};
document.querySelectorAll('[required]').forEach(i=>i.oninput=()=>i.removeAttribute('aria-invalid'));
document.querySelectorAll('fieldset').forEach(q=>q.onchange=()=>q.classList.remove('miss'));
if(!CALM)document.fonts.ready.then(()=>{const an=(e,k,o)=>e.animate(k,{easing:E,fill:'backwards',...o}),up=y=>[{opacity:0,transform:`translateY(${y}px)`},{opacity:1,transform:'none'}];
document.querySelectorAll('h1 i').forEach((c,i)=>an(c,[{transform:'translateY(105%)'},{transform:'none'}],{duration:825,delay:i*16}));an($('.lead'),up(30),{duration:850,delay:300});an($('.cta'),up(30),{duration:850,delay:420})})
})();
