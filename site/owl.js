// The hero owl follows the demo's listening mode: Quiet shuts its eyes (and breathes), Aware looks around, Immersion bobs to the music,
// any other mode is awake. This file sets data-mode on the owl and blinks it now and then; the poses and the loops are CSS (styles.css,
// "owl:start"), which only runs when motion is allowed. Nothing runs while the owl is off screen or the tab is hidden.
// Without this script the owl is a still picture in the Quiet pose, the demo's first mode.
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
  var seen = true, mode = owl.getAttribute("data-mode") || "quiet", t1 = 0, t2 = 0;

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

  if (win.ruruDemo) set(modeFor(win.ruruDemo));
  win.addEventListener("ruru-demo", function (e) { set(modeFor(e.detail)); });
  if (win.IntersectionObserver) new win.IntersectionObserver(function (es) { seen = es[es.length - 1].isIntersecting; sync(); }).observe(owl);
  d.addEventListener("visibilitychange", sync);
  if (reduce.addEventListener) reduce.addEventListener("change", plan);
  sync();
})();