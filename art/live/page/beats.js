// Not under the MIT licence. See LICENSE-OWL.md.
// Short loops made here with the browser's own sound tools. No recordings. 16 steps to a bar; x = hit.
// ch: one chord a bar (semitones from A2), bass: steps, stab: steps the chord plays on, mel: note of the chord (0-6) or '.'
const N_='................',Am=[[0,3,7],[-4,0,3],[3,7,10],[-2,2,5]],BEATS={
 pop:{bpm:118,k:'x...x...x...x...',s:'....x.......x...',h:'..x...x...x...x.',bass:'x..x..x.x..x..x.',stab:'x.....x...x.....',mel:'2.3.4..3..2.1...',ch:[[0,4,7],[7,11,14],[9,12,16],[5,9,12]],tone:'triangle'},
 kpop:{k:'x...x.x.x...x...',s:'....x.......x..x',h:'x.xxx.xxx.xxx.xx',bass:'x..x..x...x.x...',stab:'..x..x....x..x..',mel:'4.4.3.4...5.4.2.',ch:[[5,9,12],[7,11,14],[4,7,11],[9,12,16]],tone:'square'},
 rock:{k:'x.....x.x.......',s:'....x.......x...',h:'x.x.x.x.x.x.x.x.',bass:'x.x.x.x.x.x.x.x.',stab:'x.x...x.x.x...x.',mel:N_,ch:[[0,7,12],[3,10,15],[5,12,17],[-2,5,10]],tone:'sawtooth',drive:1},
 metal:{k:'xxx.xxx.xxx.xxxx',s:'....x.......x...',h:'x...x...x...x...',bass:'xxx.xxx.xxx.xx..',stab:'xxx.xxx.x..x.x..',mel:N_,ch:[[-5,2,7],[-5,2,7],[-4,3,8],[-2,5,10]],tone:'sawtooth',drive:1},
 punk:{k:'x..x..x.x..x..x.',s:'..x...x...x...x.',h:'x.x.x.x.x.x.x.x.',bass:'x.x.x.x.x.x.x.x.',stab:'x.x.x.x.x.x.x.x.',mel:N_,ch:[[0,7,12],[5,12,17],[7,14,19],[5,12,17]],tone:'sawtooth',drive:1},
 ska:{k:'x.......x.......',s:'....x.......x...',h:'..x...x...x...x.',bass:'x...x...x...x...',walk:1,stab:'..x...x...x...x.',mel:'....4.3.2...3...',ch:[[0,4,7],[5,9,12],[7,11,14],[5,9,12]],tone:'square'},
 hiphop:{k:'x......x..x.....',s:'....x.......x...',h:'x.x.x.xxx.x.x.x.',swing:1,bass:'x......x..x.....',stab:'x...............',mel:'....3...2.....1.',ch:[[0,3,7,10],[0,3,7,10],[-4,0,3,7],[-2,2,5,9]],tone:'sine'},
 trap:{k:'x.....x...x.....',s:'........x.......',h:'x.x.xxx.x.xxx.xx',bass:'x.....x...x.....',sub:1,stab:N_,mel:'3...2...3...1.0.',ch:[[0,3,7],[0,3,7],[-4,0,3],[-5,-1,2]],tone:'sine'},
 rnb:{k:'x.....x..x......',s:'....x.......x...',h:'x.x.x.x.x.xxx.x.',bass:'x.....x..x......',stab:'x.......x.......',mel:'....4..3....2...',ch:[[5,9,12,16],[4,7,11,14],[9,12,16,19],[2,5,9,12]],tone:'sine',soft:1},
 dnb:{k:'x.........x.....',s:'....x.......x...',h:'x.x.x.x.x.x.x.x.',ghost:'.......x.x....x.',bass:'x..x..x...x.....',wob:3,stab:'x...............',mel:N_,ch:[[0,3,7],[0,3,7],[-4,0,3],[-2,2,5]],tone:'sine'},
 garage:{k:'x.........x.....',s:'....x.......x...',h:'..xx..x...xx..x.',swing:1,bass:'x..x...x..x...x.',stab:'...x..x....x..x.',mel:N_,ch:[[0,3,7,10],[5,8,12,15],[-4,0,3,7],[-2,2,5,8]],tone:'square'},
 hardstyle:{k:'x...x...x...x...',hard:1,s:N_,h:'..x...x...x...x.',bass:N_,stab:N_,mel:'4.4.3.4.5.4.3.2.',ch:Am,tone:'sawtooth'},
 jumpstyle:{k:'x...x...x...x...',hard:1,s:'....x.......x...',h:'..x...x...x...x.',bass:'..x...x...x...x.',stab:N_,mel:'2..2..2.3..3..1.',ch:Am,tone:'sawtooth'},
 shuffle:{k:'x...x...x...x...',s:'....x.......x...',h:'..x...x...x...x.',bass:'..xx..xx..xx..xx',stab:'x..x..x...x..x..',mel:N_,ch:[[0,3,7],[0,3,7],[3,7,10],[-2,2,5]],tone:'sawtooth'},
 techno:{k:'x...x...x...x...',s:N_,h:'..x...x...x...x.',ghost:'...x...x..x....x',bass:'..xx..xx..xx..xx',stab:'...x......x.....',mel:N_,ch:[[0,3,7],[0,3,7],[0,3,7],[1,4,8]],tone:'sawtooth',dark:1},
 house:{k:'x...x...x...x...',s:'....x.......x...',h:'..x...x...x...x.',bass:'x..x..x...x..x..',stab:'..x..x....x..x..',mel:N_,ch:[[0,3,7,10],[5,8,12,15],[-2,2,5,9],[3,7,10,14]],tone:'triangle'},
 edm:{k:'x...x...x...x...',s:'....x.......x...',h:'..x...x...x...x.',bass:'..x...x...x...x.',stab:'x..x..x...x..x..',mel:'..4...3...4...5.',ch:Am,tone:'sawtooth',build:1},
 dubstep:{k:'x...............',s:'........x.......',h:'x...x...x...x...',bass:'x...x.x.x..x..x.',wob:6,stab:N_,mel:N_,ch:[[0,3,7],[0,3,7],[1,4,8],[-2,1,5]],tone:'sine'},
 disco:{k:'x...x...x...x...',s:'....x.......x...',h:'x.xxx.xxx.xxx.xx',r:'..x...x...x...x.',bass:'x.x.x.x.x.x.x.x.',oct:1,stab:'....x..x....x..x',mel:'4...3.4...2.1...',ch:[[0,3,7,10],[5,9,12,15],[-2,2,5,9],[3,7,10,14]],tone:'triangle'},
 funk:{k:'x..x..x...x..x..',s:'....x..x....x...',h:'x.x.x.x.x.x.x.x.',bass:'x..x..xx..x.x..x',oct:1,stab:'..x..x....x.x...',mel:N_,ch:[[0,4,7,10],[0,4,7,10],[5,9,12,15],[0,4,7,10]],tone:'square'},
 jazz:{swing:1,k:'x...............',s:'..............x.',r:'x...x.x.x...x.x.',bass:'x...x...x...x...',walk:1,stab:'......x.......x.',mel:'x.3...4.2...1...',ch:[[2,5,9,12],[7,11,14,17],[0,4,7,11],[9,12,16,19]],tone:'sine'},
 swing:{swing:1,k:'x...x...x...x...',s:'....x.......x...',r:'x...x.x.x...x.x.',bass:'x...x...x...x...',walk:1,stab:'x.....x...x.....',mel:'4.5.4.3.4...2...',ch:[[0,4,7,9],[5,9,12,14],[7,11,14,17],[0,4,7,9]],tone:'square'},
 classical:{k:'',s:'',h:'',bass:'x.......x.......',stab:'',arp:1,strings:1,mel:N_,ch:[[0,4,7,12],[7,11,14,19],[9,12,16,21],[5,9,12,17]],tone:'triangle'},
 country:{k:'x.......x.......',s:'....x.......x...',h:'x.xxx.xxx.xxx.xx',bass:'x.......x.......',stab:'....x.......x...',mel:'2.3.4.3.2.1.2...',ch:[[0,4,7],[5,9,12],[7,11,14],[0,4,7]],tone:'triangle'},
 reggae:{k:'........x.......',s:'........x.......',h:'x.x.x.x.x.x.x.x.',bass:'x..x..x...x.x...',stab:'....x.......x...',mel:N_,ch:[[0,3,7],[0,3,7],[5,8,12],[7,10,14]],tone:'square',soft:1},
 salsa:{k:'...x..x....x..x.',s:N_,h:'x.xxx.xxx.xxx.xx',clave:'x..x..x...x.x...',bass:'...x..x....x..x.',stab:'x.xx.x.xx.xx.x.x',mel:N_,ch:[[0,3,7],[5,8,12],[7,11,14],[0,3,7]],tone:'triangle'},
 reggaeton:{k:'x...x...x...x...',s:'...x..x....x..x.',h:'x.x.x.x.x.x.x.x.',bass:'x..x..x.x..x..x.',stab:'..x...x...x...x.',mel:'..3.4...3.2.1...',ch:Am,tone:'triangle'},
 afrobeats:{k:'x..x..x...x.x...',s:N_,clave:'x..x...x..x.x...',h:'x.xxx.xxx.xxx.xx',bass:'x..x..x...x.....',stab:'...x..x....x..x.',mel:'4...3.2...3.4...',ch:[[5,9,12],[7,11,14],[4,7,11],[9,12,16]],tone:'sine'},
 bhangra:{k:'x.....x.x.......',s:'..x.x...x.x.x...',h:'x.x.x.x.x.x.x.x.',bass:'x.....x.x.......',stab:N_,mel:'2.2.3.2.1.1.2...',ch:[[0,1,4,7],[0,1,4,7],[1,5,8,10],[0,1,4,7]],tone:'sawtooth'},
 irish:{k:'x.......x.......',s:'....x.......x...',h:'',bass:'x...x...x...x...',stab:'',mel:'2.34.3.24.5.4.32',ch:[[0,2,4,7],[-2,0,2,5],[0,2,4,7],[7,9,11,14]],tone:'triangle'},
 lofi:{swing:1,k:'x.....x.x.......',s:'....x.......x...',h:'x.x.x.x.x.x.x.x.',bass:'x.......x.....x.',stab:'x...............',mel:'......4.3.....2.',ch:[[5,9,12,16],[4,7,11,14],[2,5,9,12],[0,4,7,11]],tone:'sine',soft:1},
 ambient:{k:'',s:'',h:'',bass:'x...............',stab:'',strings:1,mel:'....4.......2...',ch:[[0,7,12,16],[5,9,12,19],[-3,4,9,12],[7,11,14,19]],tone:'sine',soft:1}
};
let AC,OUT,NOISE;
const hz=n=>110*2**(n/12);
function audioOn(){
  if(!AC){AC=new(window.AudioContext||webkitAudioContext)();OUT=AC.createGain();const c=AC.createDynamicsCompressor();OUT.connect(c).connect(AC.destination);
    NOISE=AC.createBuffer(1,AC.sampleRate,AC.sampleRate);const d=NOISE.getChannelData(0);for(let i=0;i<d.length;i++)d[i]=Math.random()*2-1}
  return AC.resume();
}
function env(t,a,peak,len,bus){const g=AC.createGain();g.gain.setValueAtTime(.0001,t);g.gain.linearRampToValueAtTime(peak,t+a);g.gain.exponentialRampToValueAtTime(.0001,t+a+len);g.connect(bus);return g}
function kickAt(t,bus,v){const o=AC.createOscillator();o.frequency.setValueAtTime(150,t);o.frequency.exponentialRampToValueAtTime(46,t+.11);o.connect(env(t,.002,.8*v,.28,bus));o.start(t);o.stop(t+.4)}
function hiss(t,bus,type,f,peak,len){const n=AC.createBufferSource();n.buffer=NOISE;const q=AC.createBiquadFilter();q.type=type;q.frequency.value=f;n.connect(q).connect(env(t,.001,peak,len,bus));n.start(t,Math.random()*.5);n.stop(t+len+.1)}
function note(t,bus,n,type,peak,len,cut,a=.006){const o=AC.createOscillator();o.type=type;o.frequency.value=hz(n);const q=AC.createBiquadFilter();q.type='lowpass';q.frequency.value=cut;o.connect(q).connect(env(t,a,peak,len,bus));o.start(t);o.stop(t+a+len+.1)}
// one step of a beat, at time t. len = seconds in a step
function step(b,i,t,len,bus){
  const s=i%16,ch=b.ch[(i>>4)%4],v=b.soft?.6:1,on=p=>p&&p[s]==='x';if(b.swing&&s%4===2)t+=len*.66;
  const quiet=b.build&&i%64<32;if(quiet&&s>=12&&i%64>=28)return hiss(t,bus,'highpass',3000,.12,.1);
  if(on(b.k)){if(b.hard){note(t,bus,-21,'square',.34,len*2.6,700,.001);kickAt(t,bus,1.15)}else kickAt(t,bus,quiet?.35:v)}
  if(on(b.clave)){note(t,bus,38,'triangle',.16,.05,6000,.001)}
  if(on(b.ghost))hiss(t,bus,'bandpass',2400,.10,.05);
  if(b.sub&&on(b.bass)){note(t,bus,ch[0]-24+12,'sine',.55,len*5,300);return void(on(b.s)&&hiss(t,bus,'bandpass',1900,.42,.13),on(b.h)&&hiss(t,bus,'highpass',8000,.09,.04))}
  if(b.wob&&on(b.bass)){const o=AC.createOscillator(),q=AC.createBiquadFilter(),l=AC.createOscillator(),g=AC.createGain();o.type='sawtooth';o.frequency.value=hz(ch[0]-24);q.type='lowpass';q.Q.value=6;q.frequency.value=420;l.frequency.value=b.wob;g.gain.value=330;l.connect(g).connect(q.frequency);const d=len*3;o.connect(q).connect(env(t,.01,.30,d,bus));o.start(t);l.start(t);o.stop(t+d+.1);l.stop(t+d+.1)}
  if(on(b.s)){hiss(t,bus,'bandpass',b.soft?1300:1900,.42*v,.13);note(t,bus,9,'triangle',.18*v,.08,2000)}
  if(on(b.h))hiss(t,bus,'highpass',8000,(s%4===2?.13:.07)*v,.045);
  if(on(b.r))hiss(t,bus,'highpass',6500,.09,.22);
  if(!b.wob&&on(b.bass)){const n=b.oct&&s%4>1?ch[0]+12:b.walk?[ch[0],ch[1],ch[2],ch[1]+1][s>>2]:ch[0];note(t,bus,n-12,b.drive?'sawtooth':'triangle',b.drive?.2:.4,len*(b.walk?3.4:2.2),b.drive?500:420)}
  if(on(b.stab))ch.forEach(n=>note(t,bus,n+12,b.tone,(b.drive?.07:b.tone==='sawtooth'?.045:.075),b.stab.indexOf('x',1)<0?len*13:len*2.6,b.drive?1500:1800));
  if(b.arp&&s%2===0)note(t,bus,ch[[0,1,2,3,2,3,2,1][s>>1]]+12,'triangle',.16,len*5,2200);
  if(b.strings&&s===0)ch.forEach(n=>note(t,bus,n+12,'sawtooth',.03,len*13,1100,len*2.5));
  if(b.mel[s]>='0'&&b.mel[s]<='9'){const m=+b.mel[s];note(t,bus,ch[m%ch.length]+12*(1+(m/ch.length|0))+12,b.tone==='sawtooth'?'square':b.tone,b.tone==='sine'?.13:.07,len*3.5,2600)}
}
