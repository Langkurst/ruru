// Small touches on the home page: the headline rising word by word, the library drum turning with the scroll (only where the
// browser has no scroll-driven CSS), the night ruler, and the cards tilting toward the pointer.
// The page is complete without this script. Reduced motion skips the headline, the drum's turning and the tilt, and moves the
// night band without easing (and it is followed if the setting changes while the page is open); ?static skips everything
// that moves by itself.
(function () {
  "use strict";

  // Compose-style springs (mass 1): snap for following a pointer, settle for coming to rest. The same step as hero.js.
  var SNAP = { k: 840, c: 2 * 0.97 * Math.sqrt(840) };
  var SETTLE = { k: 320, c: 2 * 0.95 * Math.sqrt(320) };
  function spring(s, target, p, dt) {
    var n = Math.max(1, Math.ceil(dt * 240)), h = dt / n;
    for (var i = 0; i < n; i++) { s.v += (p.k * (target - s.x) - p.c * s.v) * h; s.x += s.v * h; }
    return s.x;
  }
  // The night ruler counts 15-minute steps from 18:00; this is the clock time of a step (wrapping past midnight).
  function fmtStep(step) {
    var m = (1080 + step * 15) % 1440;
    return (m < 600 ? "0" : "") + Math.floor(m / 60) + ":" + (m % 60 < 10 ? "0" : "") + (m % 60);
  }
  if (typeof document === "undefined") { module.exports = { spring: spring, fmtStep: fmtStep, SNAP: SNAP, SETTLE: SETTLE }; return; }

  var d = document, win = window;
  var reduceMq = win.matchMedia("(prefers-reduced-motion: reduce)");
  function reduced() { return reduceMq.matches; }
  var onReduce = [];   // what to call when the setting changes
  var still = /[?&]static\b/.test(win.location.search);
  var raf = function (f) { return win.requestAnimationFrame(f); };

  // The headline: every word gets a span that rises 4 px out of a 4 px blur, 45 ms after the one before (styles.css does the
  // motion; at most ten words wait, so the last one starts about 450 ms in). Until the class "sp" is on the headline it waits,
  // so the words do not flash before they rise; styles.css shows it after 1.5 s if this never runs.
  function headline() {
    var h = d.querySelector(".hero h1");
    if (!h) return;
    var n = 0;
    try {
      (function walk(node) {
        [].slice.call(node.childNodes).forEach(function (c) {
          if (c.nodeType === 1) { walk(c); return; }
          if (c.nodeType !== 3) return;
          var f = d.createDocumentFragment();
          c.nodeValue.split(/(\s+)/).forEach(function (p) {
            if (!p) return;
            if (/^\s+$/.test(p)) { f.appendChild(d.createTextNode(p)); return; }
            var s = d.createElement("span");
            s.className = "hl-w"; s.style.setProperty("--w", Math.min(n++, 10)); s.textContent = p;
            f.appendChild(s);
          });
          node.replaceChild(f, c);
        });
      })(h);
    } catch (e) { /* the headline stays as it is */ }
    h.classList.add("sp");
  }

  // The library drum turns with the scroll. Browsers with scroll-driven CSS do it in styles.css; for the rest this sets --turn
  // from where the drum is on the screen, only while it is on screen.
  function drum() {
    var el = d.querySelector(".drum");
    if (!el || still) return;
    if (win.CSS && win.CSS.supports && win.CSS.supports("animation-timeline: view()")) return;
    var queued = 0, on = 0;
    function update() {
      queued = 0;
      var r = el.getBoundingClientRect(), vh = win.innerHeight;
      var p = Math.max(0, Math.min(1, (vh - r.top) / (vh + r.height)));
      el.style.setProperty("--turn", ((p * 2 - 1) * 115).toFixed(1) + "deg");
    }
    function onScroll() { if (!queued) { queued = 1; raf(update); } }
    function listen(yes) {
      if (yes === !!on) return;
      on = yes ? 1 : 0;
      var f = yes ? "addEventListener" : "removeEventListener";
      win[f]("scroll", onScroll, yes ? { passive: true } : undefined); win[f]("resize", onScroll);
    }
    var seen = 0;
    // With reduced motion the drum stays at its finished, still position.
    function sync() { if (reduced()) { listen(false); el.style.removeProperty("--turn"); } else if (seen) { listen(true); update(); } }
    onReduce.push(sync);
    if (!win.IntersectionObserver) { if (!reduced()) update(); return; }
    new win.IntersectionObserver(function (es) {
      seen = es[es.length - 1].isIntersecting ? 1 : 0;
      if (!seen) listen(false); else if (!reduced()) { listen(true); update(); }
    }).observe(el);
  }

  // The night ruler: 18:00 to 12:00 in 15-minute steps, with an 8-hour band for bedtime to wake. Drag it (it follows the
  // pointer on the snap spring), or use the arrow keys: one step, Page Up and Down: an hour, Home and End: the ends.
  function night() {
    var r = d.getElementById("ruler");
    if (!r) return;
    var bedEl = d.getElementById("n-bed"), wakeEl = d.getElementById("n-wake"), wakeWord = d.getElementById("n-wl");
    var bedWord = r.parentNode.querySelector(".nt .grp");
    var STEPS = 72, LEN = 32, MAX = STEPS - LEN;
    var pos = +r.getAttribute("aria-valuenow") || 18;
    var shown = { x: pos, v: 0 }, frameId = 0, last = 0, dragging = 0, grab = 0, box = null;

    function text() {
      var a = fmtStep(pos), b = fmtStep(pos + LEN);
      bedEl.textContent = a; wakeEl.textContent = b;
      r.setAttribute("aria-valuenow", pos);
      r.setAttribute("aria-valuetext", bedWord.textContent + " " + a + ", " + wakeWord.textContent + " " + b);
    }
    function paint(v) { r.style.setProperty("--a", (v / STEPS * 100).toFixed(3)); }
    function frame(now) {
      frameId = 0;
      if (reduced()) { shown.x = pos; shown.v = 0; paint(pos); return; }   // turned on while the band was gliding: finish at once
      var dt = Math.min((now - last) / 1000, 0.05);
      last = now;
      spring(shown, pos, SNAP, dt);
      if (Math.abs(shown.x - pos) < 0.01 && Math.abs(shown.v) < 0.05) { shown.x = pos; shown.v = 0; paint(pos); return; }
      paint(shown.x);
      frameId = raf(frame);
    }
    function move(p) {
      p = Math.max(0, Math.min(MAX, Math.round(p)));
      if (p === pos) return;
      pos = p; text();
      if (reduced()) { shown.x = pos; shown.v = 0; paint(pos); }
      else if (!frameId) { last = win.performance.now(); frameId = raf(frame); }
    }
    function stepAt(e) { return (e.clientX - box.left) / box.width * STEPS; }

    r.addEventListener("pointerdown", function (e) {
      if (e.button) return;
      box = r.getBoundingClientRect();
      var f = stepAt(e);
      // Pressing on the band keeps the spot you hold; pressing beside it brings the band's middle to the pointer.
      grab = f >= pos && f <= pos + LEN ? f - pos : LEN / 2;
      dragging = 1; r.classList.add("drag");
      try { r.setPointerCapture(e.pointerId); } catch (x) { /* a pointer that has gone */ }
      move(f - grab);
    });
    r.addEventListener("pointermove", function (e) { if (dragging) move(stepAt(e) - grab); });
    function end() { dragging = 0; r.classList.remove("drag"); }
    r.addEventListener("pointerup", end);
    r.addEventListener("pointercancel", end);
    r.addEventListener("keydown", function (e) {
      var k = e.key;
      var p = k === "ArrowLeft" || k === "ArrowDown" ? pos - 1 : k === "ArrowRight" || k === "ArrowUp" ? pos + 1 :
        k === "PageDown" ? pos - 4 : k === "PageUp" ? pos + 4 : k === "Home" ? 0 : k === "End" ? MAX : null;
      if (p === null) return;
      e.preventDefault(); move(p);
    });
    text(); paint(pos);
  }

  // Cards tilt toward the pointer, 4 degrees at the most, and settle back on a spring. Mouse and pen only, never touch.
  function tilt() {
    if (still || !win.matchMedia("(hover: hover) and (pointer: fine)").matches) return;
    var MAX = 4;
    [].forEach.call(d.querySelectorAll("[data-tilt]"), function (el) {
      var sx = { x: 0, v: 0 }, sy = { x: 0, v: 0 }, tx = 0, ty = 0, id = 0, last = 0;
      function flat() { tx = ty = 0; sx.x = sy.x = sx.v = sy.v = 0; el.style.transform = ""; el.style.transition = ""; el.style.willChange = ""; }
      onReduce.push(function () { if (reduced()) flat(); });
      function frame(now) {
        id = 0;
        if (reduced()) { flat(); return; }
        var dt = Math.min((now - last) / 1000, 0.05);
        last = now;
        spring(sx, tx, SETTLE, dt); spring(sy, ty, SETTLE, dt);
        // At rest on the target the loop stops; at rest flat, the page's own styles take over again.
        var rest = Math.abs(sx.x - tx) < 0.01 && Math.abs(sy.x - ty) < 0.01 && Math.abs(sx.v) < 0.05 && Math.abs(sy.v) < 0.05;
        if (rest && !tx && !ty) { flat(); return; }
        el.style.transform = "perspective(900px) rotateX(" + sx.x.toFixed(2) + "deg) rotateY(" + sy.x.toFixed(2) + "deg)";
        if (!rest) id = raf(frame);
      }
      function kick() {
        if (id) return;
        last = win.performance.now();
        el.style.transition = "none"; el.style.willChange = "transform";
        id = raf(frame);
      }
      el.addEventListener("pointermove", function (e) {
        if (e.pointerType === "touch" || reduced()) return;
        var b = el.getBoundingClientRect();
        // The card turns to face the pointer: its front tips toward it, so the side under the pointer moves back a little
        // and the opposite side comes forward.
        ty = ((e.clientX - b.left) / b.width - 0.5) * 2 * MAX;
        tx = -((e.clientY - b.top) / b.height - 0.5) * 2 * MAX;
        kick();
      });
      el.addEventListener("pointerleave", function () { if (reduced()) return; tx = 0; ty = 0; kick(); });
    });
  }

  if (!reduced() && !still) headline();
  drum(); night(); tilt();
  var follow = function () { onReduce.forEach(function (f) { f(); }); };
  if (reduceMq.addEventListener) reduceMq.addEventListener("change", follow);
})();
