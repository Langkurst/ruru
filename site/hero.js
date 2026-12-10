// The Quiet field: a strip of fine particles behind the hero, gathered round a yellow core (the owl's eye).
// Raw WebGL, no library. The particles drift toward the pointer, and the demo below sets how calm they are: Quiet settles
// them into rings, Aware lets them drift, Immersion turns them slowly. The page works without any of this.
//
// How it stays smooth: one requestAnimationFrame loop on real elapsed time (long gaps clamped); every particle's motion is
// worked out in the vertex shader from a few uniforms, so the loop does no per-particle work and no layout reads; the pixel
// ratio is capped; the count is chosen from the strip's size and cut once if frames run slow; nothing draws while the strip
// is off screen or the tab is hidden.
// Still picture instead (one settled frame, no loop): reduced motion, Save-Data, ?static, or no WebGL (then a 2D canvas).
(function () {
  "use strict";

  // Springs are Compose-style (mass 1): snap for the pointer, settle for how strongly it pulls.
  var SNAP = { k: 840, c: 2 * 0.97 * Math.sqrt(840) };
  var SETTLE = { k: 320, c: 2 * 0.95 * Math.sqrt(320) };
  var TAU = 0.24;   // calm and swirl ease with this time constant: about 96% of the way in 800 ms
  var RINGS = 9, MAXN = 9000;

  // One spring step with sub-steps of at most 1/240 s, so a long frame cannot make it unstable. s is {x, v}.
  function spring(s, target, p, dt) {
    var n = Math.max(1, Math.ceil(dt * 240)), h = dt / n;
    for (var i = 0; i < n; i++) { s.v += (p.k * (target - s.x) - p.c * s.v) * h; s.x += s.v * h; }
    return s.x;
  }
  function approach(cur, target, dt) { return target + (cur - target) * Math.exp(-dt / TAU); }
  // Where a particle with seed radius r0 (0 to 1) sits, as a share of the field's radius: a loose cloud at calm 0, on its ring at 1.
  function ringRadius(r0, calm) {
    var rc = Math.pow(r0, 1.6), rq = (Math.floor(rc * RINGS) + 0.5) / RINGS;
    return rc + (rq - rc) * calm;
  }
  // What the demo says (listening mode and noise level 0 to 10) as targets for calm and swirl.
  function aim(st) {
    var n = st && typeof st.noise === "number" ? st.noise : 10;
    return { calm: Math.max(0, Math.min(1, n / 10)), swirl: st && st.kind === "immersion" ? 1 : 0 };
  }
  // The core sits behind the owl: right of the text on wide screens, above the headline on narrow ones.
  function coreAt(w, h) {
    if (w >= 1000) return { x: w / 2 + 330, y: 330, r: Math.min(h * 0.45, 260) };
    var narrow = w < 860;
    return { x: w / 2, y: narrow ? 190 : 210, r: Math.min(h * 0.4, narrow ? 130 : 200) };
  }

  if (typeof document === "undefined") { module.exports = { spring: spring, approach: approach, ringRadius: ringRadius, aim: aim, coreAt: coreAt, SNAP: SNAP, SETTLE: SETTLE }; return; }

  var d = document, win = window;
  var box = d.querySelector(".qf"), cv = box && box.querySelector("canvas");
  if (!box || !cv) return;

  var VS = [
    "attribute vec4 a;",
    "uniform vec2 u_res, u_c, u_p;",
    "uniform float u_dpr, u_R, u_T, u_calm, u_swirl, u_pull;",
    "uniform vec3 u_ink, u_eye;",
    "varying vec3 v_col;",
    "varying float v_a;",
    "void main() {",
    "  float rc = pow(a.y, 1.6);",
    "  float rq = (floor(rc * 9.0) + 0.5) / 9.0;",
    "  float r = mix(rc, rq, u_calm);",
    "  r += (fract(a.w * 37.0) - 0.5) * 0.06 * (1.0 - 0.8 * u_calm);",
    "  float ang = a.x + u_T * 0.05 / (0.35 + r) + u_swirl * (3.0 * r + u_T * 0.04);",
    "  vec2 p = u_c + vec2(cos(ang), sin(ang)) * r * u_R;",
    "  p += vec2(sin(u_T * 0.6 + a.z * 5.0 + a.x), cos(u_T * 0.5 + a.z * 3.0 - a.x * 2.0)) * (1.0 - u_calm) * (6.0 + 10.0 * a.w);",
    "  vec2 d = u_p - p;",
    "  float f = exp(-dot(d, d) / 40000.0);",
    "  p += d * f * u_pull * (0.3 + 0.3 * a.w) * (1.0 - 0.5 * u_calm);",
    "  gl_Position = vec4(p.x / u_res.x * 2.0 - 1.0, 1.0 - p.y / u_res.y * 2.0, 0.0, 1.0);",
    "  gl_PointSize = (1.1 + 1.7 * a.w) * u_dpr * (1.0 + 0.5 * f * u_pull);",
    "  v_col = mix(u_ink, u_eye, (1.0 - smoothstep(0.0, 0.55, r)) * 0.85);",
    "  v_a = 0.5 * (0.16 + 0.5 * a.w) * (1.0 - 0.5 * r) * (0.85 + 0.15 * sin(u_T * 0.9 + a.z * 6.0));",
    "}"
  ].join("\n");
  var FS = [
    "precision mediump float;",
    "varying vec3 v_col;",
    "varying float v_a;",
    "void main() {",
    "  float al = v_a * (1.0 - smoothstep(0.1, 0.5, length(gl_PointCoord - 0.5)));",
    "  gl_FragColor = vec4(v_col * al, al);",
    "}"
  ].join("\n");
  var CVS = [
    "attribute vec2 a;",
    "uniform vec2 u_res, u_c;",
    "uniform float u_s;",
    "varying vec2 v;",
    "void main() {",
    "  v = a;",
    "  vec2 p = u_c + a * u_s;",
    "  gl_Position = vec4(p.x / u_res.x * 2.0 - 1.0, 1.0 - p.y / u_res.y * 2.0, 0.0, 1.0);",
    "}"
  ].join("\n");
  var CFS = [
    "precision mediump float;",
    "varying vec2 v;",
    "uniform vec3 u_eye, u_hot;",
    "uniform float u_i, u_k, u_h;",
    "void main() {",
    "  float r = length(v);",
    "  float c = exp(-r * r * u_k);",
    "  float h = exp(-r * u_h) * (1.0 - smoothstep(0.5, 1.0, r));",
    "  float al = clamp(c + 0.55 * h * u_i, 0.0, 1.0);",
    "  gl_FragColor = vec4(mix(u_eye, u_hot, c) * al, al);",
    "}"
  ].join("\n");

  // Seeds: angle, radius, phase, size. A fixed generator, so the still picture is the same every time.
  var P = new Float32Array(MAXN * 4);
  (function () {
    var s = 20260;
    function rnd() { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; }
    for (var i = 0; i < MAXN; i++) { P[i * 4] = rnd() * 6.2832; P[i * 4 + 1] = rnd(); P[i * 4 + 2] = rnd() * 6.2832; P[i * 4 + 3] = rnd(); }
  })();

  var reduceMq = win.matchMedia("(prefers-reduced-motion: reduce)");
  var conn = navigator.connection;
  function wantStill() { return reduceMq.matches || !!(conn && conn.saveData) || /[?&]static\b/.test(win.location.search); }

  var gl = null, pp = null, cp = null, bufP = null, bufQ = null, U = {}, V = {};
  var W = 0, H = 0, dpr = 1, count = 0, core = coreAt(0, 0), cut = 0;
  var ink = [0.93, 0.93, 0.9], eye = [0.91, 0.77, 0.28], hot = [1, 0.95, 0.77];
  var calm = 1, swirl = 0, tCalm = 1, tSwirl = 0, T = 3;
  var px = { x: 0, v: 0 }, py = { x: 0, v: 0 }, pull = { x: 0, v: 0 }, near = 0, tx = 0, ty = 0;
  var vis = 0, raf = 0, last = 0, mode = "", shown = 0;
  var acc = 0, nfr = 0, warm = 0;

  function hex(s, f) {
    var m = /^#([0-9a-f]{6})$/i.exec((s || "").trim());
    if (!m) return f;
    var n = parseInt(m[1], 16);
    return [(n >> 16) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
  }
  function lift(c, t) { return [c[0] + (1 - c[0]) * t, c[1] + (1 - c[1]) * t, c[2] + (1 - c[2]) * t]; }
  // The colours come from the page's own variables, read now and when the colour scheme changes (never in the loop).
  function theme() {
    var cs = win.getComputedStyle(d.documentElement), n = hex(cs.getPropertyValue("--night"), [0.07, 0.07, 0.05]);
    ink = hex(cs.getPropertyValue("--ink"), ink);
    eye = hex(cs.getPropertyValue("--eye"), eye);
    hot = lift(eye, (n[0] + n[1] + n[2]) / 3 < 0.5 ? 0.6 : 0.25);
  }

  function sh(t, s) {
    var o = gl.createShader(t);
    gl.shaderSource(o, s); gl.compileShader(o);
    return gl.getShaderParameter(o, gl.COMPILE_STATUS) ? o : null;
  }
  function prog(v, f, names) {
    var a = sh(gl.VERTEX_SHADER, v), b = sh(gl.FRAGMENT_SHADER, f);
    if (!a || !b) return null;
    var p = gl.createProgram(), u = {};
    gl.attachShader(p, a); gl.attachShader(p, b);
    gl.bindAttribLocation(p, 0, "a");
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) return null;
    names.forEach(function (n) { u[n] = gl.getUniformLocation(p, n); });
    return { p: p, u: u };
  }

  // Compiles and uploads everything. False means this canvas cannot do WebGL (the caller then uses a fresh one for 2D).
  function setup() {
    if (!gl) {
      gl = cv.getContext("webgl", { alpha: true, antialias: false, depth: false, stencil: false, premultipliedAlpha: true, powerPreference: "low-power" });
      if (!gl) return false;
    }
    pp = prog(VS, FS, ["u_res", "u_c", "u_p", "u_dpr", "u_R", "u_T", "u_calm", "u_swirl", "u_pull", "u_ink", "u_eye"]);
    cp = prog(CVS, CFS, ["u_res", "u_c", "u_s", "u_eye", "u_hot", "u_i", "u_k", "u_h"]);
    if (!pp || !cp) { gl = null; return false; }
    bufP = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, bufP); gl.bufferData(gl.ARRAY_BUFFER, P, gl.STATIC_DRAW);
    bufQ = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, bufQ); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0);
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.clearColor(0, 0, 0, 0);
    return true;
  }

  function draw() {
    gl.clear(gl.COLOR_BUFFER_BIT);
    var u = pp.u;
    gl.useProgram(pp.p);
    gl.uniform2f(u.u_res, W, H); gl.uniform2f(u.u_c, core.x, core.y); gl.uniform2f(u.u_p, px.x, py.x);
    gl.uniform1f(u.u_dpr, dpr); gl.uniform1f(u.u_R, core.r); gl.uniform1f(u.u_T, T);
    gl.uniform1f(u.u_calm, calm); gl.uniform1f(u.u_swirl, swirl); gl.uniform1f(u.u_pull, pull.x);
    gl.uniform3fv(u.u_ink, ink); gl.uniform3fv(u.u_eye, eye);
    gl.bindBuffer(gl.ARRAY_BUFFER, bufP); gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 0, 0);
    gl.drawArrays(gl.POINTS, 0, count);
    var c = cp.u, s = Math.max(120, core.r * 0.95);
    gl.useProgram(cp.p);
    gl.uniform2f(c.u_res, W, H); gl.uniform2f(c.u_c, core.x, core.y); gl.uniform1f(c.u_s, s);
    gl.uniform3fv(c.u_eye, eye); gl.uniform3fv(c.u_hot, hot);
    gl.uniform1f(c.u_i, (0.7 + 0.3 * calm) * (1 + 0.1 * (1 - 0.6 * calm) * Math.sin(T * 1.3)));
    gl.uniform1f(c.u_k, s * s / 50); gl.uniform1f(c.u_h, s / (60 + 40 * calm));
    gl.bindBuffer(gl.ARRAY_BUFFER, bufQ); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
  }

  // The same settled picture on a 2D canvas, for a browser with no WebGL.
  function rgba(c, a) { return "rgba(" + Math.round(c[0] * 255) + "," + Math.round(c[1] * 255) + "," + Math.round(c[2] * 255) + "," + a + ")"; }
  function paint2d() {
    var g = cv.getContext("2d");
    if (!g) return;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.clearRect(0, 0, W, H);
    var n = Math.min(count, 2400), i, o, r, a, w, mix;
    for (i = 0; i < n; i++) {
      o = i * 4; r = ringRadius(P[o + 1], 1); a = P[o];
      w = (1 - Math.min(1, r / 0.55)) * 0.85;
      mix = [ink[0] + (eye[0] - ink[0]) * w, ink[1] + (eye[1] - ink[1]) * w, ink[2] + (eye[2] - ink[2]) * w];
      g.fillStyle = rgba(mix, ((0.16 + 0.5 * P[o + 3]) * (1 - 0.5 * r) * 0.5).toFixed(3));
      g.fillRect(core.x + Math.cos(a) * r * core.r, core.y + Math.sin(a) * r * core.r, 1 + P[o + 3], 1 + P[o + 3]);
    }
    var s = Math.max(120, core.r * 0.95), gr = g.createRadialGradient(core.x, core.y, 0, core.x, core.y, s);
    gr.addColorStop(0, rgba(hot, 1)); gr.addColorStop(0.04, rgba(eye, 0.9)); gr.addColorStop(0.2, rgba(eye, 0.22)); gr.addColorStop(1, rgba(eye, 0));
    g.fillStyle = gr; g.fillRect(core.x - s, core.y - s, s * 2, s * 2);
  }

  function show() { if (!shown) { shown = 1; box.classList.add("on"); } }
  function still() { if (gl) draw(); else paint2d(); show(); }

  function size(w, h) {
    if (!(w > 0 && h > 0)) return;
    var narrow = w < 860, phone = narrow || win.matchMedia("(pointer: coarse)").matches;
    dpr = Math.min(win.devicePixelRatio || 1, phone ? 1.5 : 2);
    W = w; H = h; core = coreAt(w, h);
    cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr);
    count = Math.round(Math.min(MAXN, Math.max(2200, w * h / 100)) * (phone ? 0.6 : 1) * (cut ? 0.55 : 1));
    if (gl) gl.viewport(0, 0, cv.width, cv.height);
    if (mode === "still") still();
  }

  function frame(now) {
    raf = 0;
    if (mode !== "live" || !vis || d.hidden) return;
    var raw = last ? (now - last) / 1000 : 0.016, dt = Math.min(raw, 0.05);
    last = now;
    calm = approach(calm, tCalm, dt); swirl = approach(swirl, tSwirl, dt);
    T += dt * (1 - 0.82 * calm);
    spring(px, tx, SNAP, dt); spring(py, ty, SNAP, dt); spring(pull, near ? 1 : 0, SETTLE, dt);
    draw(); show();
    if (!cut && ++warm > 30) {
      acc += Math.min(raw, 0.25); nfr++;
      if (acc >= 1) { if (acc / nfr > 0.028) { cut = 1; count = Math.round(count * 0.55); } acc = 0; nfr = 0; }
    }
    raf = win.requestAnimationFrame(frame);
  }
  function go() {
    var run = mode === "live" && vis && !d.hidden;
    if (run && !raf) { last = 0; raf = win.requestAnimationFrame(frame); }
    else if (!run && raf) { win.cancelAnimationFrame(raf); raf = 0; }
  }

  function target(st) { var t = aim(st); tCalm = t.calm; tSwirl = t.swirl; }

  function start() {
    theme();
    var ok = setup();
    if (!ok && cv.getContext) {
      // A canvas that has been asked for WebGL cannot give a 2D context: use a new one.
      var n = d.createElement("canvas");
      cv.parentNode.replaceChild(n, cv); cv = n;
    }
    mode = wantStill() ? "still" : ok ? "live" : "still";
    if (mode === "still") { calm = 1; swirl = 0; T = 3; }
    else target(win.ruruDemo);
    var box0 = box.getBoundingClientRect();
    size(box0.width, box0.height);
    if (win.ResizeObserver) new win.ResizeObserver(function (es) { var r = es[0].contentRect; size(r.width, r.height); }).observe(box);
    else win.addEventListener("resize", function () { var r = box.getBoundingClientRect(); size(r.width, r.height); });

    if (win.IntersectionObserver) new win.IntersectionObserver(function (es) { vis = es[es.length - 1].isIntersecting ? 1 : 0; go(); }).observe(box);
    else vis = 1;
    d.addEventListener("visibilitychange", go);
    win.addEventListener("ruru-demo", function (e) { if (mode === "live") target(e.detail); });
    win.addEventListener("pointermove", function (e) {
      if (e.pointerType === "touch" || mode !== "live") return;
      tx = e.pageX; ty = e.pageY;
      if (!near) { px.x = tx; py.x = ty; px.v = py.v = 0; near = 1; }
    }, { passive: true });
    d.documentElement.addEventListener("mouseleave", function () { near = 0; });
    win.addEventListener("blur", function () { near = 0; });
    if (gl) {
      cv.addEventListener("webglcontextlost", function (e) { e.preventDefault(); mode = "lost"; go(); box.classList.remove("on"); shown = 0; });
      cv.addEventListener("webglcontextrestored", function () { if (setup()) { mode = wantStill() ? "still" : "live"; size(W, H); if (mode === "live") go(); } });
    }
    var dark = win.matchMedia("(prefers-color-scheme: dark)");
    var recolour = function () { theme(); if (mode === "still") still(); };
    if (dark.addEventListener) dark.addEventListener("change", recolour);
    // A change in the reduced-motion setting while the page is open: switch between the loop and the still.
    var follow = function () {
      var s = wantStill();
      if (s && mode === "live") { mode = "still"; calm = 1; swirl = 0; T = 3; go(); still(); }
      else if (!s && mode === "still" && gl) { mode = "live"; target(win.ruruDemo); go(); }
    };
    if (reduceMq.addEventListener) reduceMq.addEventListener("change", follow);
    // Save-Data can change while the page is open (Chromium fires "change" on navigator.connection); other browsers have no event.
    if (conn && conn.addEventListener) conn.addEventListener("change", follow);
    go();
  }

  // After the first paint and when the browser is idle, so the headline and buttons never wait for it.
  function later() {
    if (win.requestIdleCallback) win.requestIdleCallback(start, { timeout: 2000 });
    else win.setTimeout(start, 200);
  }
  if (d.readyState === "complete") later();
  else win.addEventListener("load", later, { once: true });
})();
