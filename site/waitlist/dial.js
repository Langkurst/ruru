// The noise dial on the waiting list page. Turning it from 0 to 10 calms the lines behind it and, if the visitor
// presses the button, a made-up engine noise too. It is a demo: it never touches anyone's headphones.
(() => {
const $=s=>document.querySelector(s),knob=$('#knob'),face=$('.face'),out=$('#lvl'),cv=$('#wave'),g=cv.getContext('2d'),snd=$('#snd');
const CALM=matchMedia('(prefers-reduced-motion: reduce)').matches,TAU=Math.PI*2,SWEEP=270;
let want=0,now=0,t=0,last=0,frame=0,seen=true,touched=false,w=0,h=0,audio=null;

function draw(){
  const dpr=Math.min(devicePixelRatio||1,2);
  if(cv.width!==Math.round(w*dpr)||cv.height!==Math.round(h*dpr)){cv.width=Math.round(w*dpr);cv.height=Math.round(h*dpr)}
  g.setTransform(dpr,0,0,dpr,0,0);g.clearRect(0,0,w,h);
  const k=knob.offsetTop+knob.offsetHeight/2,cx=w/2,loud=1-now/10,n=26,step=w<600?7:9;
  for(let i=0;i<n;i++){
    const o=i-(n-1)/2,y0=k+o*Math.min(12,h/n);
    g.beginPath();
    for(let x=0;x<=w+step;x+=step){
      const side=Math.min(1,Math.abs(x-cx)/(w*.5)),amp=loud*(8+34*side);
      const y=y0+amp*(.55*Math.sin(x*.021+t*2.1+i*.9)+.3*Math.sin(x*.057-t*3.3+i*2.3)+.25*Math.sin(x*.13+t*5.2+i*4.1));
      x?g.lineTo(x,y):g.moveTo(x,y);
    }
    g.strokeStyle=`rgba(255,255,255,${(.1+.32*loud)*(1-Math.abs(o)/n*1.5)})`;g.lineWidth=1;g.stroke();
  }
  // a clear disc for the dial, then its marks
  g.fillStyle='#101010';g.beginPath();g.arc(cx,k,99,0,TAU);g.fill();
  for(let i=0;i<=40;i++){
    const a=(-SWEEP/2+SWEEP*i/40-90)*Math.PI/180,on=i/4<=now+.01,r=i%4?88:92;
    g.strokeStyle=on?'#e9c547':'#5a5a5a';g.lineWidth=2;g.beginPath();
    g.moveTo(cx+Math.cos(a)*82,k+Math.sin(a)*82);g.lineTo(cx+Math.cos(a)*r,k+Math.sin(a)*r);g.stroke();
  }
}
function show(){
  face.style.transform=`rotate(${-SWEEP/2+SWEEP*now/10}deg)`;
  const v=Math.round(want);out.textContent=v;knob.setAttribute('aria-valuenow',v);
  if(audio){const q=1-now/10,at=audio.c.currentTime;audio.v.gain.setTargetAtTime(audio.on?.16*q*q+.004:0,at,.06);audio.f.frequency.setTargetAtTime(160+1900*q*q,at,.06)}
}
function tick(ms){
  frame=0;const dt=Math.min(.05,(ms-last)/1000||0);last=ms;t+=dt*(.25+.75*(1-now/10));now+=(want-now)*(1-Math.exp(-dt*9));
  if(Math.abs(want-now)<.004)now=want;
  show();draw();go();
}
function go(){if(!frame&&seen&&!document.hidden&&!CALM)frame=requestAnimationFrame(tick)}
function set(v,by){
  want=Math.max(0,Math.min(10,v));
  if(by){touched=true;$('#hint').textContent=want>=9.5?'Quiet':want<=.5?'Turn the dial to quieten the noise':'Keep turning'}
  if(CALM){now=want;show();draw()}else go();
}
function size(){const r=cv.getBoundingClientRect();w=cv.clientWidth||r.width;h=cv.clientHeight||r.height;draw()}

// Drag round the dial. The angle is unwrapped, so passing the gap at the bottom never jumps from 10 to 0.
let from=null;const angle=e=>{const r=knob.getBoundingClientRect();return Math.atan2(e.clientY-r.top-r.height/2,e.clientX-r.left-r.width/2)*180/Math.PI};
knob.addEventListener('pointerdown',e=>{if(e.button)return;knob.setPointerCapture(e.pointerId);from=angle(e);touched=true;want=now});
knob.addEventListener('pointermove',e=>{if(from===null)return;const a=angle(e);let d=a-from;d-=360*Math.round(d/360);from=a;set(want+d/SWEEP*10,true)});
for(const k of['pointerup','pointercancel'])knob.addEventListener(k,()=>{if(from===null)return;from=null;set(Math.round(want),true)});
knob.addEventListener('keydown',e=>{
  const v=Math.round(want),to={ArrowUp:v+1,ArrowRight:v+1,ArrowDown:v-1,ArrowLeft:v-1,PageUp:v+3,PageDown:v-3,Home:0,End:10}[e.key];
  if(to===undefined)return;e.preventDefault();set(to,true);
});

// Sound only ever starts from the button.
const AC=window.AudioContext||window.webkitAudioContext;
if(AC){snd.hidden=false;snd.addEventListener('click',()=>{
  if(!audio){
    const c=new AC(),b=c.createBuffer(1,c.sampleRate*4,c.sampleRate),d=b.getChannelData(0);let l=0;
    for(let i=0;i<d.length;i++){l=(l+.02*(Math.random()*2-1))/1.02;d[i]=l*3.2}
    for(let i=0;i<4000;i++){const m=i/4000;d[d.length-4000+i]=d[d.length-4000+i]*(1-m)+d[i]*m}
    const s=c.createBufferSource(),f=c.createBiquadFilter(),v=c.createGain();s.buffer=b;s.loop=true;s.loopStart=4000/c.sampleRate;s.loopEnd=4;f.type='lowpass';v.gain.value=0;
    s.connect(f).connect(v).connect(c.destination);s.start();audio={c,f,v,on:false};
  }
  audio.on=!audio.on;if(audio.on)audio.c.resume();
  snd.setAttribute('aria-pressed',audio.on);snd.textContent=audio.on?'Stop the noise':'Play the noise';show();
});
document.addEventListener('visibilitychange',()=>{if(document.hidden&&audio&&audio.on)snd.click()})}

new ResizeObserver(size).observe(cv);
new IntersectionObserver(e=>{seen=e[e.length-1].isIntersecting;if(seen){last=performance.now();go()}}).observe(cv);
document.addEventListener('visibilitychange',()=>{last=performance.now();go()});
size();show();go();
// One turn on arrival shows what the dial does, then it waits.
if(!CALM)setTimeout(()=>{if(!touched)set(4)},1900);
})();
