// The goose on the dial, drawn live with WebGL: the same model and the same eight dances as in the app (ui/dance there; keep the two in step).
// night.js loads this file only when the visitor allows motion, and draws the pictures of the empty room under it.
(function () {
  "use strict";
  var PI = Math.PI, TAU = 2 * PI, sin = Math.sin, cos = Math.cos, abs = Math.abs, max = Math.max, min = Math.min, pow = Math.pow, floor = Math.floor;

  // ---- a pose. One unit is a third of the goose's height; angles are radians, wings 0 straight out and up from there.
  var X = 0, Y = 1, DIP = 2, TWIST = 3, L = 4, L_BEND = 5, L_FORE = 6, R = 7, R_BEND = 8, R_FORE = 9, L_LIFT = 10, L_X = 11, L_Y = 12, R_LIFT = 13, R_X = 14, R_Y = 15, HEAD_Z = 18, HEAD_TURN = 19, COUNT = 20;
  var DOWN = -0.62, LIMP = -0.86;
  function mod(a, n) { return ((a % n) + n) % n; }
  function stand(q) { q.fill(0); q[L] = q[R] = DOWN; q[L_BEND] = q[R_BEND] = LIMP; }
  function wave(t) { return sin(TAU * t); }
  function smooth(a, b, x) { var t = max(0, min(1, (x - a) / (b - a))); return t * t * (3 - 2 * t); }
  function between(a, b, c, e, x) { return smooth(a, b, x) * (1 - smooth(c, e, x)); }
  function hit(b) { return pow(abs(cos(PI * b)), 1.6); }
  function sides(b, quick) { var n = floor(b); return (n % 2 ? -1 : 1) * (2 * smooth(0, quick || 0.5, b - n) - 1); }
  function hop(b, part) { var t = b - floor(b); return t < part ? sin(PI * t / part) : 0; }
  function mix(a, b, t) { return a + (b - a) * t; }
  function wing(q, left, angle, bend, fore) { var i = left ? L : R; q[i] = angle; q[i + 1] = bend; q[i + 2] = fore || 0; }

  // Every dance is 16 beats, then it starts again. The head is never touched, which is the joke.
  var DANCES = {
    listen: [112, function (q, b) {
      q[DIP] = 0.055 * hit(b); q[X] = 0.07 * wave(b / 8);
      q[b >= 8 ? L_LIFT : R_LIFT] = 0.085 * (1 - hit(b)) * between(0, 0.5, 7.5, 8, b % 8);
    }],
    pop: [116, function (q, b) {
      var s = sides(b), up = between(5.8, 6.2, 7.6, 8, b % 8), n = floor(b) % 2;
      q[X] = 0.4 * s; q[DIP] = 0.1 * hit(b) - 0.05 * up; q[TWIST] = 0.28 * s;
      q[n ? R_LIFT : L_LIFT] = 0.2 * hop(b, 0.55); q[n ? R_X : L_X] = (n ? -0.12 : 0.12) * hop(b, 1);
      wing(q, 1, mix(-0.25 + 0.58 * s, 1.1 + 0.12 * wave(b), up), mix(-0.45, 0.1, up)); wing(q, 0, mix(-0.25 - 0.58 * s, 1.1 - 0.12 * wave(b), up), mix(-0.45, 0.1, up));
    }],
    house: [124, function (q, b) {
      var r = between(7.6, 8.2, 15.5, 16, b), s = sides(b), step = mix(wave(b / 2), wave(b), r), f = wave(b * 2);
      q[X] = mix(0.34 * s, 0.5 * wave(b), r); q[Y] = mix(-0.16 * wave(b), 0.32 * cos(TAU * b), r);
      q[DIP] = 0.1 * hit(b) + 0.06 * r; q[TWIST] = mix(0.35 * s, 0.5 * wave(b + 0.16), r);
      q[L_LIFT] = 0.19 * max(0, step); q[R_LIFT] = 0.19 * max(0, -step);
      wing(q, 1, mix(-0.3 + 0.35 * wave(b / 2), 0.35 + 0.75 * f, r), mix(-0.7, 0.5 * wave(2 * b - 0.17), r)); wing(q, 0, mix(-0.3 - 0.35 * wave(b / 2), 0.35 - 0.75 * f, r), mix(-0.7, -0.5 * wave(2 * b - 0.17), r));
    }],
    disco: [118, function (q, b) {
      var left = b % 8 >= 4, side = left ? -1 : 1, high = between(0, 0.38, 1, 1.38, b % 2), come = between(0, 0.35, 3.65, 4, b % 4);
      q[X] = side * mix(0.26, -0.4, high) * come; q[DIP] = mix(0.13, 0, high) + 0.05 * hit(b); q[TWIST] = side * mix(-0.45, 0.3, high) * come;
      wing(q, left, mix(-1.05, 0.92, high) * come + DOWN * (1 - come), mix(-0.95, 0.05, high) * come + LIMP * (1 - come), mix(0.55, 0, high) * come);
      wing(q, !left, mix(DOWN, -0.15, come), mix(LIMP, -1.55, come));
      q[left ? L_LIFT : R_LIFT] = 0.14 * hop(b, 0.4) * come; q[left ? L_X : R_X] = side * 0.16 * high * come;
    }],
    hiphop: [92, function (q, b) {
      var s = sides(b / 2, 0.55), flip = b >= 8, pat = hit(b), change = between(0, 0.5, 7.5, 8, b % 8);
      q[X] = 0.38 * s; q[DIP] = 0.12 + 0.15 * pat + 0.05 * hit(2 * b); q[TWIST] = 0.4 * s; q[Y] = -0.1 * pat;
      wing(q, flip, mix(DOWN + 0.2 * s, 0.72 - 0.34 * pat, change), mix(LIMP, 0.42, change), 0.25 * change); wing(q, !flip, DOWN + 0.2 * s, LIMP);
      q[floor(b / 2) % 2 ? R_LIFT : L_LIFT] = 0.13 * hop(b / 2, 0.3); q[L_X] = -0.1; q[R_X] = 0.1;
    }],
    dnb: [174, function (q, b) {
      var h = wave(b / 2), k = wave(b / 2 - 0.08), w = b % 8 >= 6 ? between(6, 6.4, 7.6, 8, b % 8) : 0;
      q[L_LIFT] = 0.26 * pow(max(0, h), 0.8); q[R_LIFT] = 0.26 * pow(max(0, -h), 0.8);
      q[L_X] = -0.2 * max(0, k); q[R_X] = 0.2 * max(0, -k); q[L_Y] = -0.18 * max(0, h); q[R_Y] = -0.18 * max(0, -h);
      q[X] = 0.2 * wave(b / 2 + 0.25) + 0.16 * wave(b / 8); q[DIP] = 0.06 + 0.09 * hit(b); q[TWIST] = 0.24 * wave(b / 2 + 0.1);
      wing(q, 1, mix(-0.2 + 0.22 * h, 0.55 + 0.5 * wave(b), w), mix(-1.25, 0.1, w)); wing(q, 0, mix(-0.2 - 0.22 * h, 0.55 - 0.5 * wave(b), w), mix(-1.25, 0.1, w));
    }],
    hardstyle: [150, function (q, b) {
      var n = floor(b) % 2, k = pow(hop(b, 0.86), 0.7), s = n ? -1 : 1, spin = between(11.7, 12.3, 15.5, 16, b);
      q[n ? R_LIFT : L_LIFT] = 0.4 * k; q[n ? R_Y : L_Y] = -0.42 * k; q[n ? R_X : L_X] = -s * 0.1 * k;
      q[X] = 0.2 * s * k + 0.22 * spin * wave(b / 2); q[Y] = 0.16 * k; q[DIP] = 0.1 * (1 - k) - 0.06 * k; q[TWIST] = -0.42 * s * k;
      wing(q, !n, mix(-0.45, 0.3, k), mix(-0.9, -0.25, k), 0.35 * k); wing(q, n, mix(-0.45, -0.75, k), -0.9);
      q[L] = mix(q[L], 0.95 + 0.2 * wave(b), spin); q[R] = mix(q[R], 0.95 - 0.2 * wave(b), spin); q[L_BEND] = mix(q[L_BEND], 0.1, spin); q[R_BEND] = mix(q[R_BEND], 0.1, spin);
    }],
    metal: [140, function (q, b) {
      var r = between(7.7, 8.3, 15.5, 16, b), bang = cos(TAU * b), shake = 0.1 * wave(b * 2);
      q[L_X] = -0.17; q[R_X] = 0.17;
      q[Y] = mix(-0.34 * bang, 0.34 * cos(PI * b), r); q[X] = 0.46 * wave(b / 2) * r; q[DIP] = 0.12 + 0.12 * bang * (1 - r); q[TWIST] = 0.3 * wave(b / 2 + 0.2) * r;
      wing(q, 1, mix(1.02 + shake, 0.15, r), mix(0.18, -1.1, r), 0.1); wing(q, 0, mix(1.02 - shake, -0.4 + 0.45 * wave(b * 2), r), mix(0.18, -1, r), mix(0.1, 0.55, r));
    }],
    lofi: [78, function (q, b) {
      var up = between(8, 10, 13, 15, b), s = 0.05 * wave(b / 4);
      q[X] = 0.17 * wave(b / 4); q[DIP] = 0.035 + 0.05 * hit(b / 2); q[TWIST] = 0.13 * wave(b / 4 - 0.1);
      wing(q, 0, mix(DOWN, 0.85, up) + s, mix(LIMP, 0.25, up)); wing(q, 1, DOWN + s, LIMP);
      q[L_LIFT] = 0.06 * (1 - hit(b)) * between(0, 1, 6, 7, b);
    }]
  };
  function pose(id, seconds, q) {
    stand(q);
    if (id === "still") return;
    var d = DANCES[id]; d[1](q, mod(seconds * d[0] / 60, 16));
  }

  // ---- the model: what art/goose/export.py in the app wrote
  var BODY = 0, WING_L = 1, WING_R = 2, FOOT_L = 3, FOOT_R = 4, HEAD = 5, WING = 1.3, BENDS = 16;
  function read(buffer) {
    var d = new DataView(buffer), at = 6, u8 = function () { return d.getUint8(at++); }, u16 = function () { at += 2; return d.getUint16(at - 2); };
    if (d.byteLength < 7 || d.getUint32(0) !== 0x474f4f53) throw 0;
    var kind = [], rest = [], look = [], near = [], back = [], front = [], parts = u8();
    while (parts--) {
      var limb = u8(), shine = u8() === 1, r = u8(), g = u8(), b = u8(), points = u16(), faces = u16(), first = kind.length, leg = false, i;
      for (i = 0; i < points; i++) { for (var k = 0; k < 3; k++) { rest.push(d.getInt16(at) / 8000); at += 2; } if (rest[rest.length - 1] > 0.3) leg = true; }
      for (i = 0; i < points; i++) {
        // Where little light reaches, the clay turns warm and dark instead of grey.
        var lit = u8() / 255, open = shine ? 1 : min(1, 0.16 + 0.92 * lit);
        look.push(r / 255 * mix(0.3, 1, open), g / 255 * mix(0.15, 1, open), b / 255 * mix(0.11, 1, open), shine ? 1 : 0);
        kind.push(limb); near.push(limb === HEAD && (shine || (r > 200 && g > 120)) ? 0.1 : 0);
      }
      // Wings, legs and ear pads go in behind the body, so where they meet it the edge is the body's own and clean.
      var into = limb === WING_L || limb === WING_R || (leg && (limb === FOOT_L || limb === FOOT_R)) || (limb === HEAD && !shine && r < 90) ? back : front;
      for (i = 0; i < faces * 3; i++) into.push(u16() + first);
    }
    return { kind: kind, rest: new Float32Array(rest), look: new Float32Array(look), near: near, tri: new Uint16Array(back.concat(front)), back: back.length };
  }
  // How much of the body's move reaches a height: nothing at the head and at the floor, all of it at the belly.
  function sway(z) { return (1 - smooth(1.1, 2.5, z)) * smooth(0, 0.62, z); }
  // Writes five numbers a point: its place on the screen, its depth, and which way it faces. The head stays where it is while the body moves under it.
  function bender(m) {
    var n = m.kind.length, p = new Float32Array(n * 3), f = new Float32Array(n * 3), out = new Float32Array(n * 5), wx = new Float32Array(BENDS + 1), wz = new Float32Array(BENDS + 1), rest = m.rest, tri = m.tri;
    var rise = new Float32Array(n), up = new Float32Array(n), v;
    for (v = 0; v < n; v++) { var limb = m.kind[v], h = limb === WING_L || limb === WING_R ? 1.52 : rest[v * 3 + 2]; rise[v] = sway(h); up[v] = smooth(1.1, 2.55, h); }
    function under(q, i, v, x, y, z) {
      var w = rise[v], t = q[TWIST] * w, c = cos(t), s = sin(t);
      p[i] = c * x - s * y + q[X] * w; p[i + 1] = s * x + c * y + q[Y] * w; p[i + 2] = z - q[DIP] * w + q[HEAD_Z] * up[v];
    }
    return function (q) {
      var hc = cos(q[HEAD_TURN]), hs = sin(q[HEAD_TURN]), last = -1, i, j, v;
      for (v = 0; v < n; v++) {
        i = v * 3; var x = rest[i], y = rest[i + 1], z = rest[i + 2], limb = m.kind[v];
        if (limb === BODY) under(q, i, v, x, y, z);
        else if (limb === HEAD) { p[i] = hc * x - hs * y; p[i + 1] = hs * x + hc * y; p[i + 2] = z + q[HEAD_Z]; }
        else if (limb === WING_L || limb === WING_R) {
          var o = limb === WING_L ? L : R, a = q[o], k = q[o + 1], side = limb === WING_L ? -1 : 1;
          if (last !== limb) { last = limb; for (j = 0; j < BENDS; j++) { var g = a + k * (j + 0.5) * WING / BENDS; wx[j + 1] = wx[j] + cos(g) * WING / BENDS; wz[j + 1] = wz[j] + sin(g) * WING / BENDS; } }
          var l = max(0, min(WING, x)), e = x - l, at = a + k * l, u = l / WING * BENDS; j = min(BENDS - 1, floor(u)); u -= j;
          under(q, i, v, side * 0.33, 0.03, 1.52);
          p[i] += side * (mix(wx[j], wx[j + 1], u) - sin(at) * z + e * cos(at)); p[i + 1] += y - (0.12 + q[o + 2]) * smooth(0, 1, l); p[i + 2] += mix(wz[j], wz[j + 1], u) + cos(at) * z + e * sin(at);
        } else {
          var t = limb === FOOT_L ? L_LIFT : R_LIFT, low = smooth(0.08, 0.34, z), ground = 1 - low;
          under(q, i, v, x, y, z);
          p[i] = mix(x, p[i], low) + q[t + 1] * ground; p[i + 1] = mix(y, p[i + 1], low) + q[t + 2] * ground; p[i + 2] = mix(z, p[i + 2], low) + q[t] * (1 - 0.35 * low);
        }
      }
      f.fill(0);
      for (j = 0; j < tri.length; j += 3) {
        var A = tri[j] * 3, B = tri[j + 1] * 3, C = tri[j + 2] * 3, ux = p[B] - p[A], uy = p[B + 1] - p[A + 1], uz = p[B + 2] - p[A + 2], vx = p[C] - p[A], vy = p[C + 1] - p[A + 1], vz = p[C + 2] - p[A + 2];
        var nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        f[A] += nx; f[A + 1] += ny; f[A + 2] += nz; f[B] += nx; f[B + 1] += ny; f[B + 2] += nz; f[C] += nx; f[C + 1] += ny; f[C + 2] += nz;
      }
      for (v = 0; v < n; v++) {
        i = v * 3; j = v * 5; var s = 9.3 / (9.3 + p[i + 1]), long = Math.sqrt(f[i] * f[i] + (f[i + 1] > 0 ? 0 : f[i + 1] * f[i + 1]) + f[i + 2] * f[i + 2]) || 1;
        out[j] = p[i] * s; out[j + 1] = (p[i + 2] - 1.6) * s + 1.6 + p[i + 1] * 0.06; out[j + 2] = p[i + 1] - m.near[v]; out[j + 3] = f[i] / long; out[j + 4] = f[i + 2] / long;
      }
      return out;
    };
  }

  // ---- drawing. The canvas is W by H units, with the feet FLOOR above its lower edge (night.css puts it on the dial).
  var W = 4.6, H = 4.1, FLOOR = 0.55;
  var POINT = "attribute vec3 p;attribute vec2 n;attribute vec4 k;varying vec2 d;varying vec4 c;void main(){d=n;c=k;gl_Position=vec4(p.x*" + 2 / W + ",(p.y+" + FLOOR + ")*" + 2 / H + "-1.,p.z*.3,1.);}";
  // The light is a picture of a clay ball (and a shiny one), read by the way each point faces. The lit part of the ring adds its orange from the side.
  var PIXEL = "precision mediump float;varying vec2 d;varying vec4 c;uniform sampler2D s;uniform vec3 g;void main(){vec2 b=vec2(.5+.485*d.x,.5-.485*d.y);vec3 l=texture2D(s,vec2((2.+128.*b.x+132.*c.a)/264.,(2.+128.*b.y)/132.)).rgb;"
    + "float e=g.x*smoothstep(.35,1.,-d.x)+g.y*smoothstep(.35,1.,d.x);l=l*g.z+vec3(.95,.27,.1)*e*.42;gl_FragColor=vec4(l*c.rgb,1.);}";
  var SHADE = "attribute vec2 p;varying vec3 d;uniform vec3 g;void main(){d=vec3(p,g.y);gl_Position=vec4((p.x*1.05+g.x)*" + 2 / W + ",(p.y*.21-.02+" + FLOOR + ")*" + 2 / H + "-1.,0.,1.);}";
  var DARK = "precision mediump float;varying vec3 d;void main(){float r=length(d.xy);float a=r<.55?mix(.62-.4*d.z,.34-.2*d.z,r/.55):(.34-.2*d.z)*max(0.,1.-(r-.55)/.45);gl_FragColor=vec4(0.,0.,0.,a);}";
  function open(canvas, model, picture) {
    var gl = canvas.getContext("webgl", { alpha: true, antialias: true, powerPreference: "low-power" });
    if (!gl) throw 0;
    function program(a, b) {
      var o = gl.createProgram();
      [[gl.VERTEX_SHADER, a], [gl.FRAGMENT_SHADER, b]].forEach(function (x) { var s = gl.createShader(x[0]); gl.shaderSource(s, x[1]); gl.compileShader(s); gl.attachShader(o, s); });
      gl.linkProgram(o); if (!gl.getProgramParameter(o, gl.LINK_STATUS)) throw 0;
      return o;
    }
    var body = program(POINT, PIXEL), floorP = program(SHADE, DARK), bend = bender(model), moving = gl.createBuffer(), look = gl.createBuffer(), tri = gl.createBuffer(), quad = gl.createBuffer();
    var ap = gl.getAttribLocation(body, "p"), an = gl.getAttribLocation(body, "n"), ak = gl.getAttribLocation(body, "k"), ag = gl.getUniformLocation(body, "g"), sp = gl.getAttribLocation(floorP, "p"), sg = gl.getUniformLocation(floorP, "g");
    gl.bindBuffer(gl.ARRAY_BUFFER, look); gl.bufferData(gl.ARRAY_BUFFER, model.look, gl.STATIC_DRAW);
    gl.bindBuffer(gl.ARRAY_BUFFER, quad); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, tri); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, model.tri, gl.STATIC_DRAW);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture()); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, picture);
    [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR]].forEach(function (x) { gl.texParameteri(gl.TEXTURE_2D, x[0], x[1]); });
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.cullFace(gl.BACK); gl.clearColor(0, 0, 0, 0);
    return function (q, level) {
      gl.viewport(0, 0, canvas.width, canvas.height); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      gl.useProgram(floorP); gl.enable(gl.BLEND); gl.disable(gl.DEPTH_TEST); gl.disable(gl.CULL_FACE);
      gl.uniform3f(sg, q[X] * 0.45, max(q[L_LIFT], q[R_LIFT]), 0); gl.bindBuffer(gl.ARRAY_BUFFER, quad); gl.enableVertexAttribArray(sp); gl.vertexAttribPointer(sp, 2, gl.FLOAT, false, 0, 0); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); gl.disableVertexAttribArray(sp);
      gl.useProgram(body); gl.disable(gl.BLEND); gl.enable(gl.DEPTH_TEST); gl.enable(gl.CULL_FACE);
      gl.uniform3f(ag, min(1, level / 4), max(0, min(1, (level - 6) / 3)), 0.8 + 0.02 * level);
      gl.bindBuffer(gl.ARRAY_BUFFER, moving); gl.bufferData(gl.ARRAY_BUFFER, bend(q), gl.DYNAMIC_DRAW);
      gl.enableVertexAttribArray(ap); gl.vertexAttribPointer(ap, 3, gl.FLOAT, false, 20, 0); gl.enableVertexAttribArray(an); gl.vertexAttribPointer(an, 2, gl.FLOAT, false, 20, 12);
      gl.bindBuffer(gl.ARRAY_BUFFER, look); gl.enableVertexAttribArray(ak); gl.vertexAttribPointer(ak, 4, gl.FLOAT, false, 0, 0);
      gl.drawElements(gl.TRIANGLES, model.back, gl.UNSIGNED_SHORT, 0); gl.clear(gl.DEPTH_BUFFER_BIT); gl.drawElements(gl.TRIANGLES, model.tri.length - model.back, gl.UNSIGNED_SHORT, model.back * 2);
    };
  }

  // ---- what it does: one dance after another, with a rest between them, until somebody picks one
  var ORDER = ["disco", "hardstyle", "pop", "metal", "hiphop", "house", "lofi", "dnb"], MELT = 0.35;
  function dancer(changed) {
    var q = new Float32Array(COUNT), other = new Float32Array(COUNT), now = "still", from = "still", clock = 0, fromClock = 0, since = MELT, turn = -1, picked = null, on = true, neck = 0;
    function go(id) { if (id === now) return; from = now; fromClock = clock; now = id; clock = 0; since = 0; changed(id); }
    return {
      pose: q, name: function () { return now; }, dancing: function () { return on; },
      pick: function (id) { on = true; picked = id; turn = ORDER.indexOf(id); go(id); },
      next: function () { this.pick(ORDER[(turn + 1) % ORDER.length]); },
      set: function (v) { on = v; go(v ? picked || "listen" : "still"); },
      settled: function () { return !on && since >= MELT; },
      step: function (s, level) {
        clock += s; fromClock += s; since += s;
        if (on && !picked) {
          // Two rounds of a dance, then four beats of only listening.
          if (now === "still") go("listen");
          else if (now === "listen" ? clock * 112 / 60 >= 4 : clock * DANCES[now][0] / 60 >= 32) { if (now === "listen") { turn = (turn + 1) % ORDER.length; go(ORDER[turn]); } else go("listen"); }
        }
        pose(now, clock, q);
        if (since < MELT) { pose(from, fromClock, other); var e = smooth(0, MELT, since); for (var i = 0; i < COUNT; i++) q[i] = mix(other[i], q[i], e); }
        // Listening to the room, the neck gets longer. With the noise shut out, a little shorter. The face has no opinion.
        neck += ((level < 3.5 ? 0.2 : level > 8.5 ? -0.07 : 0) - neck) * (1 - Math.exp(-6 * s)); q[HEAD_Z] += neck;
      }
    };
  }

  // ---- on the page. o: the folder of the files, the box to draw in, the noise level, and whether anybody can see it.
  function mount(o) {
    var d = document, win = window, all = function (s) { return [].slice.call(d.querySelectorAll(s)); };
    function clay() { return new Promise(function (ok, no) { var i = new Image(); i.onload = function () { ok(i); }; i.onerror = no; i.src = o.base + "goose.webp"; }); }
    return Promise.all([win.fetch(o.base + "goose.bin").then(function (r) { if (!r.ok) throw 0; return r.arrayBuffer(); }), clay()]).then(function (got) {
      var canvas = d.createElement("canvas"), draw = open(canvas, read(got[0]), got[1]);
      canvas.className = "goose"; canvas.setAttribute("aria-hidden", "true"); o.box.appendChild(canvas);
      var frame = 0, last = 0, sharp = min(2, win.devicePixelRatio || 1), skip = 1, count = 0, late = 0, frames = 0;
      var picks = all(".c-dance [data-dance]"), said = d.querySelector(".c-dance .c-now"), stop = d.querySelector(".mv"), g = dancer(function (id) {
        picks.forEach(function (b) { var is = b.getAttribute("data-dance") === id; b.setAttribute("aria-pressed", is); if (is) said.textContent = b.textContent; });
      });
      function size() { var h = Math.round(canvas.clientHeight * sharp), w = Math.round(canvas.clientWidth * sharp); if (w && (canvas.width !== w || canvas.height !== h)) { canvas.width = w; canvas.height = h; paint(0); } }
      function paint(s) { g.step(s, o.level()); draw(g.pose, o.level()); }
      function tick(ms) {
        frame = 0;
        var gap = ms - last;
        if (++count % skip === 0) { last = ms; paint(min(0.1, gap / 1000)); pace(gap / skip); }
        if (!g.settled()) wake();
      }
      // A computer that can't keep up gets fewer pixels first, then every second frame.
      function pace(gap) {
        if (gap > 200) return;
        frames++; if (gap > 24) late++;
        if (frames < 120) return;
        if (late > 50) { if (sharp > 1) { sharp = 1; size(); } else if (skip < 2) skip = 2; }
        frames = late = 0;
      }
      function wake() { if (!frame && o.awake()) { frame = win.requestAnimationFrame(tick); } }
      function again() { if (!frame) last = win.performance.now(); wake(); }
      function label() { var w = stop.getAttribute("data-words").split("|")[g.dancing() ? 0 : 1]; stop.setAttribute("aria-label", w); stop.title = w; stop.classList.toggle("off", !g.dancing()); }
      stop.addEventListener("click", function () { g.set(!g.dancing()); label(); again(); });
      all(".hop").forEach(function (b) { b.hidden = false; b.addEventListener("click", function () { g.next(); label(); again(); }); });
      picks.forEach(function (b) { b.addEventListener("click", function () { g.pick(b.getAttribute("data-dance")); label(); again(); }); });
      stop.hidden = false; label(); all(".c-dance").forEach(function (c) { c.hidden = false; });
      canvas.addEventListener("webglcontextlost", o.lost);
      if (win.ResizeObserver) new win.ResizeObserver(size).observe(canvas); else win.addEventListener("resize", size);
      size(); paint(0);
      return { wake: again, light: function () { if (g.settled()) paint(0); }, calm: function () { g.set(false); label(); again(); } };
    });
  }
  var api = { mount: mount, ORDER: ORDER, DANCES: DANCES, pose: pose, read: read, bender: bender, dancer: dancer, open: open };
  if (typeof document === "undefined") module.exports = api; else window.Goose = api;
})();
