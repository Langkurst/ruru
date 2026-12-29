// The waiting list page: draws the choices, checks the form and sends it to /api/waitlist.
(() => {
const $=s=>document.querySelector(s),E='cubic-bezier(.116,.418,.13,.98)',CALM=matchMedia('(prefers-reduced-motion: reduce)').matches;
$('h1').innerHTML='Run your headphones from your computer'.split(' ').map(w=>`<span aria-hidden="true">${[...w].map(c=>`<i>${c}</i>`).join('')}</span>`).join(' ');
document.querySelectorAll('.o').forEach(o=>o.innerHTML=o.textContent.split('|').map((t,i)=>`<label><input type="radio" name="${o.dataset.n}" id="${o.dataset.n}${i}" value="${t}">${t}</label>`).join(''));
const say=t=>$('.msg').textContent=t,show=(e,b)=>e.scrollIntoView({block:b,behavior:CALM?'auto':'smooth'});
$('form').onsubmit=async e=>{e.preventDefault();const f=e.target,bad=[...f.querySelectorAll('[required]')].filter(i=>{const b=!i.value.trim()||!i.checkValidity();i.setAttribute('aria-invalid',b);return b});
if(bad.length){say('Please add your email and your headphones.');bad[0].focus();return}
const pick=n=>f.querySelector(`[name=${n}]:checked`)?.value,a={now:pick('now'),want:pick('want'),held:pick('held'),bud:pick('bud')};
const gap=[...f.querySelectorAll('fieldset')].filter(q=>{const b=!q.querySelector(':checked');q.classList.toggle('miss',b);return b});
if(gap.length){say('Please choose one answer for each question.');gap[0].querySelector('input').focus({preventScroll:true});show(gap[0],'center');return}
f.querySelector('button').disabled=true;
try{const r=await fetch('/api/waitlist',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({email:$('#e').value,headphones:$('#hp').value,...a,more:$('#q5').value,web:$('#web').value})});if(!r.ok)throw 0;f.innerHTML='<h2>You’re on the list</h2><p role="status">I’ll email you when there is news about Ruru.</p>';show(f,'center')}
catch{say('That didn’t save. Please try again in a few minutes.');f.querySelector('button').disabled=false}};
document.querySelectorAll('fieldset').forEach(q=>q.onchange=()=>q.classList.remove('miss'));
if(!CALM)document.fonts.ready.then(()=>{const an=(e,k,o)=>e.animate(k,{easing:E,fill:'backwards',...o}),up=y=>[{opacity:0,transform:`translateY(${y}px)`},{opacity:1,transform:'none'}];
document.querySelectorAll('h1 i').forEach((c,i)=>an(c,[{transform:'translateY(105%)'},{transform:'none'}],{duration:825,delay:i*24}));an($('.lead'),up(30),{duration:850,delay:300});an($('.cta'),up(30),{duration:850,delay:420});an($('.demo'),[{opacity:0,transform:'translateY(260px) scale(.8)'},{opacity:1,transform:'none'}],{duration:1150,delay:450})})
})();
