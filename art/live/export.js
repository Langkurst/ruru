// Not under the MIT licence. See LICENSE-OWL.md.
// Writes the dances and the light tables for the app: node export.js ../../app/shared/src/commonMain/composeResources/files/night/ruru.bin
// Every joint is sampled 16 times a beat. A joint that never moves is one number; the others are steps from one sample to the next, which pack well.
global.window = global;
const fs = require('fs'), vm = require('vm'), here = __dirname + '/page/';
vm.runInThisContext(['light.js', 'owl.js', 'moves.js'].map(f => fs.readFileSync(here + f, 'utf8')).join('\n') + '\nObject.assign(global,{CH,NC,LIGHT})');
const PER = 16, out = [];
const u8 = v => out.push(v & 255), u16 = v => { u8(v >> 8); u8(v) }, f32 = v => { const b = Buffer.alloc(4); b.writeFloatBE(v); out.push(...b) }, str = s => { const b = Buffer.from(s); u8(b.length); out.push(...b) };
str('RURU1'); for (const k of 'fbdw') for (const v of LIGHT[k]) u8(v);
u8(NC); for (const v of REST) f32(v);
const ids = [...MOVELIST, 'idle']; u8(ids.length); u8(PER);
const ANGLE = /^(yaw|pitch|roll|hy|hp|hr|[lr][ABFG]|[lR][tp]|bang)$/;
let worst = 0;
for (const id of ids) {
  const d = MOVES[id], n = d.len * PER, S = []; str(id); str(d.name); u16(d.bpm); u16(d.len);
  for (let i = -1; i < n + 2; i++) { const p = new Float32Array(NC); pose(id, i / PER, p); S.push(p) } // one before and two after, so the curve through them has no seam
  const yaw = CH.indexOf('yaw'); for (let i = 1; i < S.length; i++) S[i][yaw] -= 360 * Math.round((S[i][yaw] - S[i - 1][yaw]) / 360);
  for (let c = 0; c < NC; c++) {
    const v = S.map(p => p[c]), lo = Math.min(...v), hi = Math.max(...v), fine = ANGLE.test(CH[c]) ? .12 : .0016;
    if (hi - lo < fine) { u8(0); f32((lo + hi) / 2); continue }
    const wide = (hi - lo) / 255 > fine * 2.5, top = wide ? 65535 : 255, q = v.map(x => Math.round((x - lo) / (hi - lo) * top)), step = q.map((x, i) => x - (i ? q[i - 1] : 0));
    u8(wide ? 2 : 1); f32(lo); f32((hi - lo) / top); if (wide) for (const x of step) u8(x >> 8); for (const x of step) u8(x);
    worst = Math.max(worst, (hi - lo) / top / fine);
  }
}
const file = process.argv[2]; fs.writeFileSync(file, Buffer.from(out));
console.log(ids.length, 'dances', out.length, 'bytes,', require('zlib').deflateRawSync(Buffer.from(out), { level: 9 }).length, 'packed');
