// Not under the MIT licence. See LICENSE-OWL.md.
{
const $=i=>document.getElementById(i),c=$('c'),still=matchMedia('(prefers-reduced-motion: reduce)');
let now='idle',from='idle',t0=performance.now()/1e3,ft=t0,sw=-9,bus,next=0,idx=0,owl,paint,img,qual='full',turn=0,vel=0,last=0,drag=null,slow=0,frames=0,view;
const LIST=['idle',...MOVELIST],A=REST.slice(),B=REST.slice(),P=REST.slice();
$('picks').innerHTML=LIST.map(k=>`<button class="g" data-k="${k}" aria-pressed="${k===now}">${MOVES[k].name}</button>`).join('');
const press=(box,at,v)=>box.querySelectorAll('.g').forEach(b=>b.setAttribute('aria-pressed',b.dataset[at]===v));
const clock=()=>bus&&now!=='idle'?AC.currentTime:performance.now()/1e3;
function size(){
  const w=c.clientWidth,h=c.clientHeight,d=Math.min(devicePixelRatio||1,qual==='light'?1.25:2);if(!w)return;c.width=Math.round(w*d);c.height=Math.round(h*d);
  const u=c.width/.5/1920*126,T=Math.max(28,Math.min(128,Math.round(u*.56))),S=qual==='light'?6:12;view={x:c.width/2,y:(632/1013-.06)/.62*c.height,u};
  if(!owl||owl.shells!==S||Math.abs(owl.tile-T)/T>.2){owl=new Owl({shells:S,tile:T});if(!paint)paint=Painter(c,img,owl);else paint.reload(owl)}
}
function sound(){if(bus){const o=bus;o.gain.linearRampToValueAtTime(0,AC.currentTime+.08);setTimeout(()=>o.disconnect(),2000)}
  bus=AC.createGain();bus.gain.value=.55;bus.connect(OUT);idx=0;next=t0=AC.currentTime+.06}
function pick(k){const was=clock();from=now;ft=bus&&from!=='idle'?performance.now()/1e3-(was-t0):t0;now=k;sw=performance.now()/1e3;press($('picks'),'k',k);{const b=$('picks').querySelector(`[data-k=${k}]`),x=$('picks');if(x.scrollWidth>x.clientWidth)x.scrollTo({left:b.offsetLeft-x.offsetLeft-x.clientWidth/2+b.offsetWidth/2,behavior:still.matches?'auto':'smooth'})}if(bus)sound();if(!bus||k==='idle')t0=sw;if(still.matches)frame(0)}
let bl=1.5;const blink=t=>{if(t>bl+.24)bl=t+1.8+Math.random()*3.6*(Math.random()<.18?.06:1);const u=(t-bl)/.2;return u>0&&u<1?Math.sin(Math.PI*u)**.6:0};
function frame(dt){
  const t=performance.now()/1e3,m=MOVES[now],beat=Math.max(0,(clock()-t0-(bus&&now!=='idle'?AC.outputLatency||0:0))*m.bpm/60),x=still.matches?1:Math.min(1,(t-sw)/.45),e=x*x*(3-2*x);
  pose(now,still.matches?(now==='idle'?0:.55):beat,B);if(e<1){const f=MOVES[from];pose(from,(t-ft)*f.bpm/60,A);for(let i=0;i<NC;i++)P[i]=A[i]+(B[i]-A[i])*e}else P.set(B);
  if(!still.matches)P[IX.lid]=Math.max(P[IX.lid],blink(t));P[IX.yaw]+=turn;
  if(dt)owl.step(P,dt);owl.draw(P,view);paint.paint();
  const b=BEATS[now];$('glow').style.opacity=b&&dt?(.12+.7*Math.exp(-4*(beat%1)))*(b.soft||b.arp?.35:.8):0;
}
function loop(ms){
  requestAnimationFrame(loop);if(document.hidden||!paint)return;const t=ms/1e3,dt=t-last;if(qual==='light'&&dt<.030)return;last=t;
  const b=BEATS[now];if(bus&&b){const sp=60/MOVES[now].bpm/4;while(next<AC.currentTime+.18){step(b,idx,next,sp,bus);idx++;next+=sp}}
  if(!drag){turn+=vel*dt;vel*=Math.exp(-3*dt);if(Math.abs(vel)<20)turn-=Math.sin(turn*Math.PI/180)*60*dt}
  if(still.matches)return;const s=performance.now();frame(Math.min(.1,dt));
  if(qual==='full'&&dt<.5){frames++;if(dt>.03)slow++;if(frames>90){if(slow>55){qual='light';press($('qual'),'q',qual);size()}frames=slow=0}} // too slow here: use the lighter coat
}
$('picks').onclick=e=>{const k=e.target.dataset.k;if(k)pick(k)};
$('qual').onclick=e=>{const k=e.target.dataset.q;if(k){qual=k;frames=slow=-120;press($('qual'),'q',k);size();if(still.matches)frame(0)}};
c.onpointerdown=e=>{drag={x:e.clientX,t:turn};vel=0;c.setPointerCapture(e.pointerId)};
c.onpointermove=e=>{if(drag){const n=drag.t+(e.clientX-drag.x)*.6;vel=(n-turn)*30;turn=n;if(still.matches)frame(0)}};c.onpointerup=c.onpointercancel=()=>{drag=null;vel=Math.max(-500,Math.min(500,vel))};
c.onkeydown=e=>{const d={ArrowLeft:-1,ArrowRight:1}[e.key];if(d){e.preventDefault();if(still.matches){turn+=30*d;frame(0)}else vel=d*330}};
$('snd').onclick=async()=>{const S=$('snd'),L=S.querySelector('span');
  if(bus){bus.disconnect();bus=null;t0=performance.now()/1e3;AC.suspend();S.setAttribute('aria-pressed',false);L.textContent='Play a beat';return}
  try{await audioOn();if(now==='idle')pick('shuffle');sound();S.setAttribute('aria-pressed',true);L.textContent='Stop the beat'}catch{L.textContent="Sound isn't available here"}};
document.addEventListener('visibilitychange',()=>{if(!AC||!bus)return;if(document.hidden)AC.suspend();else AC.resume()});
still.addEventListener('change',()=>frame(0));
(async()=>{img=new Image;img.src='ruru.webp';await img.decode();size();if(!paint){$('say').textContent="This browser can't draw Ruru.";return}new ResizeObserver(()=>{size();if(still.matches)frame(0)}).observe(c);const q=location.hash.slice(1);if(MOVES[q])pick(q);if(still.matches)frame(0);requestAnimationFrame(loop)})();
window.RURU={at(k,b,tr=0){now=k;sw=-9;turn=tr;pose(k,b,P);P[IX.yaw]+=tr;for(let i=0;i<3;i++)owl.step(P,.016);owl.draw(P,view);paint.paint()}};
}
