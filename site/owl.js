// The hero owl follows the demo's listening mode: Quiet shuts its eyes (and breathes), Aware looks around, Immersion bobs to the music,
// any other mode is awake. This file sets data-mode on the owl and blinks it now and then; the poses and the loops are CSS (styles.css,
// "owl:start"), which only runs when motion is allowed. Nothing runs while the owl is off screen or the tab is hidden.
// The owl starts awake and blinking whatever mode the demo begins in, and follows the demo from its first change. Without this script it is a still awake owl.
(function () {
  "use strict";

  // The owl's mood for what the demo says (window.ruruDemo and the "ruru-demo" event hold {kind}).
  function modeFor(st) {
    var k = st && st.kind;
    return k === "quiet" || k === "aware" || k === "immersion" ? k : "awake";
  }
  // Open eyes blink every 3.8 to 5.2 s; a sleeping owl does not.
  function blinks(mode) { return mode !== "quiet"; }
  function blinkGap(r) { return 3800 + r * 1400; }

  if (typeof document === "undefined") { module.exports = { modeFor: modeFor, blinks: blinks, blinkGap: blinkGap }; return; }

  var d = document, win = window, owl = d.querySelector(".owl");
  if (!owl) return;
  var reduce = win.matchMedia("(prefers-reduced-motion: reduce)");
  var seen = true, mode = owl.getAttribute("data-mode") || "awake", t1 = 0, t2 = 0;

  function live() { return seen && !d.hidden && !reduce.matches; }
  function stop() { win.clearTimeout(t1); win.clearTimeout(t2); t1 = t2 = 0; owl.classList.remove("bk"); }
  function plan() {
    stop();
    if (!live() || !blinks(mode)) return;
    t1 = win.setTimeout(function () {
      owl.classList.add("bk");   // the eyes close in 110 ms (CSS), then open again in 140 ms
      t2 = win.setTimeout(function () { owl.classList.remove("bk"); plan(); }, 170);
    }, blinkGap(Math.random()));
  }
  function set(m) {
    if (m !== mode) { mode = m; owl.setAttribute("data-mode", m); }
    plan();
  }
  function sync() { owl.classList.toggle("is-off", !(seen && !d.hidden)); plan(); }

  // The mode the demo starts in is not followed: the owl stays awake until the first change. Choosing that mode again later is followed.
  var known = !!win.ruruDemo, baseline = known ? modeFor(win.ruruDemo) : "";
  win.addEventListener("ruru-demo", function (e) {
    var m = modeFor(e.detail);
    if (!known) { known = true; baseline = m; return; }
    if (baseline) { if (m === baseline) return; baseline = ""; }
    set(m);
  });

  // Pointer: the eyes follow it, the head tilts a little, and a click on the owl makes it hop. Only while it is awake and on screen.
  var gx = 0, gy = 0, tx = 0, ty = 0, raf = 0;
  function easeLook() {
    gx += (tx - gx) * 0.14; gy += (ty - gy) * 0.14;
    owl.style.setProperty("--gx", gx.toFixed(3)); owl.style.setProperty("--gy", gy.toFixed(3));
    raf = Math.abs(tx - gx) + Math.abs(ty - gy) > 0.004 ? win.requestAnimationFrame(easeLook) : 0;
  }
  win.addEventListener("pointermove", function (e) {
    if (!live() || mode === "quiet" || e.pointerType === "touch") return;
    var r = owl.getBoundingClientRect();
    tx = Math.max(-1, Math.min(1, (e.clientX - (r.left + r.width / 2)) / (win.innerWidth * 0.4)));
    ty = Math.max(-1, Math.min(1, (e.clientY - (r.top + r.height * 0.4)) / (win.innerHeight * 0.4)));
    if (!raf) raf = win.requestAnimationFrame(easeLook);
  }, { passive: true });
  win.addEventListener("click", function (e) {
    if (!live()) return;
    var r = owl.getBoundingClientRect();
    if (e.clientX < r.left + r.width * 0.15 || e.clientX > r.right - r.width * 0.15 || e.clientY < r.top + r.height * 0.1 || e.clientY > r.bottom - r.height * 0.1) return;
    owl.classList.remove("hop"); void owl.getBoundingClientRect(); owl.classList.add("hop");
    win.setTimeout(function () { owl.classList.remove("hop"); }, 700);
  });
  if (win.IntersectionObserver) new win.IntersectionObserver(function (es) { seen = es[es.length - 1].isIntersecting; sync(); }).observe(owl);
  d.addEventListener("visibilitychange", sync);
  if (reduce.addEventListener) reduce.addEventListener("change", plan);
  sync();
})();