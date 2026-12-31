// The goose's noise dial, on the home page and the waiting list page. Turning it from 0 to 10 lights the ring
// and quietens a made-up engine noise, if the visitor has pressed the button that plays it. It is a demo: it never touches
// anyone's headphones. On the home page the cards beside the goose join in: a mode sets the dial, and the equaliser and Wind Block
// change the noise.
// The page is complete without this script (a still picture). Reduced motion keeps the dial working, without anything gliding.
(function () {
  "use strict";
  var SWEEP = 270, START = 225, MAX = 10;

  // The angle of the bead at a level, in degrees, anticlockwise from three o'clock.
  function beadAngle(v) { return START - v / MAX * SWEEP; }
  // Which two pictures to blend for a level between whole numbers.
  function blend(v) { var a = Math.max(0, Math.min(MAX, Math.floor(v))); return { a: a, b: Math.min(MAX, a + 1), t: v - a }; }
  // The shortest way round from one angle to another, so passing the gap at the bottom never jumps from 10 to 0.
  function turn(from, to) { var d = to - from; return d - 360 * Math.round(d / 360); }
  // Loudness, and how bright the noise is, at a level.
  function sound(v) { var q = 1 - v / MAX; return { gain: 0.16 * q * q + 0.004, tone: 160 + 1900 * q * q }; }
  // A smooth line through the equaliser's three points, flat at each point.
  function curve(xs, ys, w) {
    var X = [-xs[0]].concat(xs, [2 * w - xs[2]]), Y = [ys[0] + 14].concat(ys, [ys[2] + 14]), p = "M" + X[0] + " " + Y[0];
    for (var i = 1; i < X.length; i++) { var m = (X[i - 1] + X[i]) / 2; p += "C" + m + " " + Y[i - 1] + " " + m + " " + Y[i] + " " + X[i] + " " + Y[i]; }
    return p;
  }
  if (typeof document === "undefined") { module.exports = { beadAngle: beadAngle, blend: blend, turn: turn, sound: sound, curve: curve }; return; }

  var d = document, win = window, $ = function (s) { return d.querySelector(s); };
  var scene = $(".scene");
  if (!scene) return;
  var art = $(".scene-art"), img = art.querySelector("img"), cv = art.querySelector("canvas"), g = cv.getContext("2d");
  var ring = $(".ring"), bead = $(".bead"), out = $(".desk output"), snd = $(".snd");
  var words = snd.getAttribute("data-words").split("|");
  var calm = win.matchMedia("(prefers-reduced-motion: reduce)");
  function still() { return calm.matches || /[?&]static\b/.test(win.location.search); }
  var REST = 7, want = REST, now = REST, frame = 0, last = 0, seen = true, touched = false, ready = false;
  var frames = [], setKey = "", listeners = [], goose = null, kind = "l";

  // ---- pictures. The set (wide or phone, AVIF or WebP) is the one the browser picked for the still picture.
  function load(src) { return new Promise(function (ok, no) { var i = new Image(); i.onload = function () { (i.decode ? i.decode() : Promise.resolve()).then(function () { ok(i); }, function () { ok(i); }); }; i.onerror = no; i.src = src; }); }
  function fetchSet() {
    var m = /^(.*\/)l7(-m)?\.(avif|webp)$/.exec(img.currentSrc || "");
    if (!m) return Promise.reject();
    var key = kind + m[0], at = function (k, n) { return m[1] + k + n + (m[2] || "") + "." + m[3]; };
    if (key === setKey) return Promise.resolve();
    var all = []; for (var n = 0; n <= MAX; n++) all.push(load(at(kind, n)));
    return Promise.all(all).then(function (got) {
      frames = got; setKey = key;
      cv.width = got[0].naturalWidth; cv.height = got[0].naturalHeight;
    });
  }
  // The moving goose: film (film.js) when the scene names one in data-film, otherwise drawn live (goose.js). Then the pictures are of the empty room.
  // Without it, or with reduced motion, the goose is in the pictures and stands still.
  function live() {
    var film = scene.getAttribute("data-film"), m = /^(.*\/)l7(-m)?\.\w+$/.exec(img.currentSrc || ""), me = d.querySelector('script[src$="night.js"]');
    if (still() || !m || !me || !win.WebGLRenderingContext || !win.fetch) return Promise.resolve();
    return new Promise(function (ok, no) { var s = d.createElement("script"); s.src = me.src.replace(/night\.js$/, film ? "film.js" : "goose.js"); s.onload = ok; s.onerror = no; d.head.appendChild(s); }).then(function () {
      return win.Goose.mount({ base: m[1], films: film, box: art, level: function () { return now; }, awake: function () { return seen && !d.hidden; }, lost: function () { goose = null; kind = "l"; scene.classList.remove("live"); fetchSet().then(draw); } });
    }).then(function (g) { goose = g; kind = "r"; scene.classList.add("live"); if (calm.addEventListener) calm.addEventListener("change", function () { if (goose && calm.matches) goose.calm(); }); }).catch(function () {});
  }
  function draw() {
    if (goose) goose.light();
    if (!frames.length) return;
    var k = blend(now);
    g.globalAlpha = 1; g.drawImage(frames[k.a], 0, 0);
    if (k.t > 0.002) { g.globalAlpha = k.t; g.drawImage(frames[k.b], 0, 0); g.globalAlpha = 1; }
  }

  // ---- the dial
  function place() {
    var a = beadAngle(now) * Math.PI / 180, r = ring.offsetWidth / 2.25;
    bead.style.transform = "translate(" + (Math.cos(a) * r).toFixed(1) + "px," + (-Math.sin(a) * r).toFixed(1) + "px)";
  }
  function show() {
    var v = Math.round(want);
    if (out.textContent !== String(v)) { out.textContent = v; bead.setAttribute("aria-valuenow", v); listeners.forEach(function (f) { f(v); }); }
    place(); draw(); hear();
  }
  function tick(ms) {
    frame = 0;
    var dt = Math.min(0.05, (ms - last) / 1000 || 0); last = ms;
    now += (want - now) * (1 - Math.exp(-dt * (touched ? 14 : 3.2)));
    if (Math.abs(want - now) < 0.004) now = want;
    show();
    if (now !== want) go();
  }
  function go() { if (!frame && seen && !d.hidden) { frame = win.requestAnimationFrame(tick); } }
  function wake() { last = win.performance.now(); go(); if (goose) goose.wake(); }
  function set(v, by) {
    want = Math.max(0, Math.min(MAX, v));
    if (by) touched = true;
    if (still() || !ready) { now = want; show(); } else { if (!frame) last = win.performance.now(); go(); }
  }
  var from = null, moved = 0, by = "";
  function where(e) { var r = ring.getBoundingClientRect(), x = e.clientX - r.left - r.width / 2, y = r.top + r.height / 2 - e.clientY; return { a: Math.atan2(y, x) * 180 / Math.PI, r: Math.hypot(x, y) / (r.width / 2.25) }; }
  function levelAt(a) { var v = turn(a, START); if (v < 0) v += 360; return v > SWEEP ? (v > SWEEP + 45 ? 0 : MAX) : v / SWEEP * MAX; }
  function near(p) { return p.r > 0.78 && p.r < 1.12; }
  function down(e) {
    by = e.pointerType; // Safari calls a finger's click a mouse (WebKit bug 282988), so the click below asks what pressed.
    if (e.button) return;
    var p = where(e), onBead = e.target === bead;
    if (!onBead && !near(p)) return;
    // A finger on the ring may be scrolling the page, so it only counts as a tap (click, below); the bead always drags.
    if (!onBead && e.pointerType === "touch") return;
    e.preventDefault(); bead.focus({ preventScroll: true });
    (onBead ? bead : ring).setPointerCapture(e.pointerId);
    from = p.a; moved = 0; touched = true; ring.classList.add("drag");
    if (!onBead) set(levelAt(p.a), true); else want = now;
  }
  function move(e) {
    if (from === null) { ring.classList.toggle("near", near(where(e))); return; }
    var a = where(e).a, s = turn(from, a); from = a; moved += Math.abs(s);
    set(want - s / SWEEP * MAX, true);
  }
  function up() { if (from === null) return; from = null; ring.classList.remove("drag"); set(Math.round(want), true); }
  ring.addEventListener("pointerdown", down); ring.addEventListener("pointermove", move);
  ring.addEventListener("pointerup", up); ring.addEventListener("pointercancel", up);
  ring.addEventListener("click", function (e) { if (by === "touch" && e.target !== bead) { var p = where(e); if (near(p)) set(Math.round(levelAt(p.a)), true); } });
  bead.addEventListener("keydown", function (e) {
    var v = Math.round(want), to = { ArrowUp: v + 1, ArrowRight: v + 1, ArrowDown: v - 1, ArrowLeft: v - 1, PageUp: v + 3, PageDown: v - 3, Home: 0, End: MAX }[e.key];
    if (to === undefined) return;
    e.preventDefault(); set(to, true);
  });

  // ---- the sound: brown noise through the equaliser, plus gusts while Wind Block is off. It only ever starts from the button.
  var au = null, eq = [0, 0, 0], wind = true;
  function hear() {
    if (!au) return;
    var s = sound(now), t = au.c.currentTime;
    au.v.gain.setTargetAtTime(au.on ? s.gain : 0, t, 0.06); au.f.frequency.setTargetAtTime(s.tone, t, 0.06);
    au.w.gain.setTargetAtTime(au.on && !wind ? 0.05 : 0, t, 0.15);
    eq.forEach(function (x, i) { au.q[i].gain.setTargetAtTime(x * 1.6, t, 0.04); });
  }
  var AC = win.AudioContext || win.webkitAudioContext;
  if (!AC) snd.hidden = true;
  else {
    snd.addEventListener("click", function () {
      if (!au) {
        var c = new AC(), n = c.sampleRate * 4, b = c.createBuffer(1, n, c.sampleRate), a = b.getChannelData(0), l = 0, i;
        for (i = 0; i < n; i++) { l = (l + 0.02 * (Math.random() * 2 - 1)) / 1.02; a[i] = l * 3.2; }
        for (i = 0; i < 4000; i++) { var m = i / 4000; a[n - 4000 + i] = a[n - 4000 + i] * (1 - m) + a[i] * m; }
        var src = c.createBufferSource(), f = c.createBiquadFilter(), v = c.createGain(), q = ["lowshelf", "peaking", "highshelf"].map(function (type, k) { var x = c.createBiquadFilter(); x.type = type; x.frequency.value = [140, 700, 2600][k]; return x; });
        src.buffer = b; src.loop = true; src.loopStart = 4000 / c.sampleRate; src.loopEnd = 4; f.type = "lowpass"; v.gain.value = 0;
        src.connect(f); f.connect(q[0]); q[0].connect(q[1]); q[1].connect(q[2]); q[2].connect(v); v.connect(c.destination); src.start();
        // The gusts: a slow sway of the same noise, higher up.
        var w = c.createGain(), hp = c.createBiquadFilter(), sway = c.createGain(), o = c.createOscillator(), od = c.createGain();
        w.gain.value = 0; hp.type = "bandpass"; hp.frequency.value = 420; hp.Q.value = 0.5; sway.gain.value = 1; o.frequency.value = 0.31; od.gain.value = 0.9;
        o.connect(od); od.connect(sway.gain); src.connect(hp); hp.connect(sway); sway.connect(w); w.connect(c.destination); o.start();
        au = { c: c, f: f, v: v, q: q, w: w, on: false };
      }
      au.on = !au.on; if (au.on) au.c.resume();
      snd.setAttribute("aria-pressed", au.on); snd.querySelector("span").textContent = words[au.on ? 1 : 0]; hear();
    });
    d.addEventListener("visibilitychange", function () { if (d.hidden && au && au.on) snd.click(); });
  }

  // ---- the cards beside the goose (home page only)
  var modes = [].slice.call(d.querySelectorAll(".c-mode"));
  modes.forEach(function (b, i) {
    b.addEventListener("click", function () { pick(b); set(+b.getAttribute("data-n"), true); });
    b.addEventListener("keydown", function (e) {
      var to = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
      if (!to) return;
      e.preventDefault(); var n = modes[(i + to + modes.length) % modes.length]; n.focus(); n.click();
    });
  });
  function pick(b) {
    modes.forEach(function (x) { var on = x === b; x.setAttribute("aria-checked", on); x.tabIndex = on ? 0 : -1; });
    $(".c-now").textContent = b.querySelector("span").textContent;
  }
  // Turning the dial by hand moves to the mode that belongs to the visitor, because the built-in modes have a fixed level.
  listeners.push(function (v) {
    var own = $(".c-own"); if (!own) return;
    var cur = modes.filter(function (x) { return x.getAttribute("aria-checked") === "true"; })[0];
    if (cur !== own && touched && want !== +cur.getAttribute("data-n")) { pick(own); cur = own; }
    if (cur === own) { own.setAttribute("data-n", v); own.querySelector("small").textContent = own.getAttribute("data-t").replace("{n}", v); }
  });
  var wb = $(".c-wind .tg");
  if (wb) wb.addEventListener("click", function () { wind = !wind; wb.setAttribute("aria-checked", wind); hear(); });

  var eqBox = $(".c-eq");
  if (eqBox) {
    var svg = eqBox.querySelector("svg"), W = 204, xs = [34, 102, 170], mid = 118, step = 6.4, pts = [].slice.call(eqBox.querySelectorAll(".pt-h"));
    eq = pts.map(function (p) { return +p.getAttribute("aria-valuenow"); });
    var paintEq = function () {
      var ys = eq.map(function (v) { return mid - v * step; }), p = curve(xs, ys, W);
      eqBox.querySelector(".c-line").setAttribute("d", p); eqBox.querySelector(".c-fill").setAttribute("d", p + "V230H0Z");
      pts.forEach(function (h, i) {
        h.style.transform = "translate(" + (xs[i] / W * svg.clientWidth) + "px," + (ys[i] / 214 * svg.clientHeight) + "px)";
        var t = (eq[i] > 0 ? "+" : eq[i] < 0 ? "\u2212" : "") + Math.abs(eq[i]);
        h.querySelector("b").textContent = t; h.setAttribute("aria-valuenow", eq[i]); h.setAttribute("aria-valuetext", t + " dB");
      });
      hear();
    };
    pts.forEach(function (h, i) {
      var y0 = null, v0 = 0;
      h.addEventListener("pointerdown", function (e) { if (e.button) return; h.setPointerCapture(e.pointerId); y0 = e.clientY; v0 = eq[i]; });
      h.addEventListener("pointermove", function (e) { if (y0 === null) return; var v = Math.max(-10, Math.min(10, Math.round(v0 - (e.clientY - y0) / (step * svg.clientHeight / 214)))); if (v !== eq[i]) { eq[i] = v; paintEq(); } });
      ["pointerup", "pointercancel"].forEach(function (n) { h.addEventListener(n, function () { y0 = null; }); });
      h.addEventListener("keydown", function (e) {
        var to = { ArrowUp: eq[i] + 1, ArrowRight: eq[i] + 1, ArrowDown: eq[i] - 1, ArrowLeft: eq[i] - 1, PageUp: eq[i] + 3, PageDown: eq[i] - 3, Home: -10, End: 10 }[e.key];
        if (to === undefined) return;
        e.preventDefault(); eq[i] = Math.max(-10, Math.min(10, to)); paintEq();
      });
    });
    paintEq(); win.addEventListener("resize", paintEq);
  }

  // ---- life: the room leans a little toward the pointer. It stops off screen and with reduced motion. The goose keeps still on purpose.
  var tx = 0, ty = 0, px = 0, py = 0, lean = 0, floats = [].slice.call(d.querySelectorAll(".float"));
  function leaning() {
    lean = 0; px += (tx - px) * 0.08; py += (ty - py) * 0.08;
    art.style.transform = "translate(" + (px * -7).toFixed(2) + "px," + (py * -4).toFixed(2) + "px) scale(1.012)";
    ring.style.transform = "translate(" + (px * -7).toFixed(2) + "px," + (py * -4).toFixed(2) + "px)";
    floats.forEach(function (f, i) { var k = 9 + i * 5; f.style.transform = "translate(" + (px * k).toFixed(2) + "px," + (py * k * 0.7).toFixed(2) + "px)"; });
    if (Math.abs(tx - px) + Math.abs(ty - py) > 0.004) lean = win.requestAnimationFrame(leaning);
  }
  if (win.matchMedia("(hover: hover) and (pointer: fine)").matches) win.addEventListener("pointermove", function (e) {
    if (!seen || still() || !ready || from !== null) return;
    tx = e.clientX / win.innerWidth * 2 - 1; ty = Math.min(1, e.clientY / win.innerHeight * 2 - 1);
    if (!lean) lean = win.requestAnimationFrame(leaning);
  }, { passive: true });

  // ---- arrival
  function start() {
    (ready || goose ? Promise.resolve() : live()).then(fetchSet).then(function () {
      if (ready) { draw(); return; }
      ready = true;
      if (!still() && !touched && !late) { now = 0; want = 0; show(); scene.classList.add("on"); win.setTimeout(function () { if (!touched) set(REST); }, 450); }
      else { show(); scene.classList.add("on"); }
    }, function () { late = true; scene.classList.add("late"); });
  }
  // On a slow line the still picture shows after 1.5 s, and the dial joins it when the rest has arrived.
  var late = false;
  win.setTimeout(function () { if (!ready) { late = true; scene.classList.add("late"); } }, 1500);
  place();
  if (img.complete && img.naturalWidth) start(); else { img.addEventListener("load", start); img.addEventListener("error", function () { late = true; scene.classList.add("late"); }); }
  img.addEventListener("load", function () { if (ready) start(); });
  if (win.ResizeObserver) new win.ResizeObserver(place).observe(ring); else win.addEventListener("resize", place);
  if (win.IntersectionObserver) new win.IntersectionObserver(function (es) { seen = es[es.length - 1].isIntersecting; wake(); }).observe(scene);
  d.addEventListener("visibilitychange", wake);
})();
