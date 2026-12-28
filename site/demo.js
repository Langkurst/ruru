(function () {
  "use strict";

  // Pointer x to a slider value. left and width describe the rail the thumb's centre travels.
  function valueAt(x, left, width, min, max) {
    var f = width > 0 ? (x - left) / width : 0;
    return min + Math.round(Math.min(1, Math.max(0, f)) * (max - min));
  }
  if (typeof document === "undefined") { module.exports = { valueAt: valueAt }; return; }

  var d = document, win = window;
  var reduce = win.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var $ = function (s, r) { return (r || d).querySelector(s); };
  var $$ = function (s, r) { return [].slice.call((r || d).querySelectorAll(s)); };

  // The words come from the page: build.mjs writes them as JSON in <script id="strings">.
  var S = {};
  try { S = JSON.parse(d.getElementById("strings").textContent) || {}; } catch (e) { S = {}; }

  // will-change only while an element moves: set now, cleared ms later.
  function hold(el, ms) {
    el.style.willChange = "transform";
    win.clearTimeout(el._w);
    el._w = win.setTimeout(function () { el.style.willChange = ""; }, ms);
  }

  var demo = $("#demo");
  if (!demo) return;
  var modesEl = $(".modes", demo), mb = $$(".mode", demo), nz = $("#nz"), lockName = $("#ln");
  var sls = $$(".sl", demo), noise = sls[0], eqs = sls.slice(1);
  var reset = $("#d-reset", demo), actName = $("#am", demo);
  // p marks the built-in modes; the names are the ones written in the page, so they follow its language.
  var M = [{ p: 1, v: 10 }, { p: 1, v: 3 }, { p: 1, v: 6 }, { v: 7 }, { v: 10 }];   // v: the noise cancelling level
  M.forEach(function (m, i) { m.n = $(".lb", mb[i]).textContent; });
  var cur = 0;

  // Every status glyph gets a spinner (eight short bars); it shows only while its row is waiting for the headphones.
  $$(".gl", demo).forEach(function (g) {
    var s = d.createElement("span");
    s.className = "spin"; s.setAttribute("aria-hidden", "true");
    for (var k = 0; k < 8; k++) { var b = d.createElement("i"); b.style.setProperty("--n", k); s.appendChild(b); }
    g.appendChild(s);
  });
  $$(".end .w", demo).forEach(function (w) { w.textContent = S.switching || ""; });

  function fmt(el, v) { return v < 0 ? "−" + -v : v > 0 && el._min < 0 ? "+" + v : "" + v; }

  function put(el, v, noText) {
    v = Math.max(el._min, Math.min(el._max, v));
    el._v = v; el._g = (el._g || 0) + 1;
    el.style.setProperty("--f", (v - el._min) / (el._max - el._min));
    el.setAttribute("aria-valuenow", v);
    el.setAttribute("aria-valuetext", fmt(el, v));
    if (!noText) el._o.textContent = fmt(el, v);
  }

  function move(el, ms) { $$(".th,.trk > *", el).forEach(function (n) { hold(n, ms); }); }

  // Slide to a value with the compositor; the number steps through the values the thumb passes.
  function glide(el, to) {
    var from = el._v;
    if (from === to) return;
    if (reduce) return put(el, to);
    el.style.setProperty("--t", "300ms");
    move(el, 450);
    put(el, to, 1);
    var n = Math.abs(to - from), g = el._g;
    for (var k = 1; k <= n; k++) (function (k) {
      win.setTimeout(function () { if (el._g === g) el._o.textContent = fmt(el, from + (to > from ? k : -k)); }, 300 * (1 - Math.pow(1 - (k - .5) / n, .2)));
    })(k);
  }

  function summary(i) {
    if (!M[i].p && S.noiseN) $(".end .a", mb[i]).textContent = S.noiseN.replace("{n}", M[i].v);
  }

  // The owl (owl.js) and the cards (home.js) listen: window.ruruDemo holds the listening mode and noise level, and "ruru-demo" fires on every change.
  var KIND = ["quiet", "aware", "immersion"];
  function announce() {
    var st = win.ruruDemo = { mode: cur, kind: KIND[cur] || "custom", noise: M[cur].v };
    try { win.dispatchEvent(new win.CustomEvent("ruru-demo", { detail: st })); } catch (e) { /* an old browser: they keep their last state */ }
  }

  // The row shows the spinner and a shimmering "Switching" for about 600 ms, then the dot settles (scale 0.6 to 1) and the
  // activity line says the headphones confirmed it. With reduced motion there is no wait and nothing moves.
  var pendT = 0, settleT = 0, DELAY = 600;
  function clearPending() { mb.forEach(function (el) { el.classList.remove("pending", "settle"); }); }
  function confirmed(i) {
    actName.textContent = M[i].n;
  }
  function pending(i) {
    win.clearTimeout(pendT); win.clearTimeout(settleT);
    clearPending();
    if (reduce) { confirmed(i); return; }
    var row = mb[i];
    row.classList.add("pending");
    pendT = win.setTimeout(function () {
      row.classList.remove("pending"); row.classList.add("settle");
      confirmed(i);
      settleT = win.setTimeout(function () { row.classList.remove("settle"); }, 260);
    }, DELAY);
  }

  function pick(i, silent) {
    var m = M[cur = i];
    modesEl.style.setProperty("--i", i);
    hold($(".mk", modesEl), 450);
    mb.forEach(function (b, j) { b.setAttribute("aria-checked", j === i ? "true" : "false"); b.tabIndex = j === i ? 0 : -1; });
    nz.classList.toggle("locked", !!m.p);
    lockName.textContent = m.n;
    noise.setAttribute("aria-disabled", m.p ? "true" : "false");
    noise.tabIndex = m.p ? -1 : 0;
    glide(noise, m.v);
    if (!silent) pending(i);
    announce();
  }

  function flat() { eqs.forEach(function (s) { glide(s, 0); }); }

  sls.forEach(function (el) {
    el._min = +el.getAttribute("data-min"); el._max = +el.getAttribute("data-max");
    el._o = $("#" + el.getAttribute("data-o"));
    put(el, +el.getAttribute("aria-valuenow"));
    var rail = $(".rail", el), r, x, raf, drag;
    function edit() { if (el === noise) { M[cur].v = el._v; summary(cur); announce(); } }
    function draw() {
      raf = 0;
      var v = valueAt(x, r.left, r.width, el._min, el._max);
      if (v !== el._v) { put(el, v); edit(); }
    }
    el.addEventListener("pointerdown", function (e) {
      if (e.button || el.getAttribute("aria-disabled") === "true") return;
      r = rail.getBoundingClientRect(); x = e.clientX; drag = 1;
      el.setPointerCapture(e.pointerId);
      el.style.setProperty("--t", "90ms");
      move(el, 6e5);
      draw();
    }, { passive: true });
    el.addEventListener("pointermove", function (e) {
      if (!drag) return;
      x = e.clientX;
      if (!raf) raf = win.requestAnimationFrame(draw);
    }, { passive: true });
    function up() { if (!drag) return; drag = 0; move(el, 250); el.style.setProperty("--t", "160ms"); }
    el.addEventListener("pointerup", up);
    el.addEventListener("pointercancel", up);
    el.addEventListener("keydown", function (e) {
      var k = e.key, v = el._v;
      if (el.getAttribute("aria-disabled") === "true") return;
      v = k === "ArrowRight" || k === "ArrowUp" ? v + 1 : k === "ArrowLeft" || k === "ArrowDown" ? v - 1 : k === "Home" ? el._min : k === "End" ? el._max : null;
      if (v === null) return;
      e.preventDefault();
      el.style.setProperty("--t", "160ms"); move(el, 300);
      put(el, v); edit();
    });
  });

  // Radio groups: arrow keys move the choice, as in the app.
  function arrows(group, items, choose) {
    group.addEventListener("keydown", function (e) {
      var k = e.key, i = items.indexOf(d.activeElement);
      var j = k === "ArrowDown" || k === "ArrowRight" ? i + 1 : k === "ArrowUp" || k === "ArrowLeft" ? i - 1 : -1;
      if (i < 0 || j < 0 || j >= items.length) return;
      e.preventDefault(); items[j].focus(); choose(j);
    });
  }
  mb.forEach(function (b, i) { b.addEventListener("click", function () { pick(i); }); });
  reset.addEventListener("click", flat);
  arrows(modesEl, mb, pick);
  pick(0, true);

  // Autoplay: while the window is on screen and nobody has touched it, the next listening mode is chosen every 3.5 s.
  // Any pointer or key input in the window stops it for good. It also waits while the tab is hidden, the window is off
  // screen or a control has keyboard focus. With reduced motion it never starts.
  var still = /[?&]static(&|$)/.test(win.location.search);
  var STEP = 3500, auto = !reduce && !still, vis = 0, foc = 0, timer = 0;
  var actLine = $(".act", demo);
  function arm() {
    win.clearTimeout(timer);
    if (auto && vis && !foc && !d.hidden) timer = win.setTimeout(tick, STEP);
  }
  function tick() { pick((cur + 1) % M.length); arm(); }
  function stop(e) {
    if (e.isTrusted === false || e.key === "Tab" || e.key === "Shift" || !auto) return;
    auto = 0; win.clearTimeout(timer);
    if (actLine) actLine.setAttribute("aria-live", "polite");
  }
  if (actLine) actLine.setAttribute("aria-live", "off");
  if (!reduce && !still) {
    new win.IntersectionObserver(function (es) { vis = es[es.length - 1].isIntersecting ? 1 : 0; arm(); }, { threshold: 0.15 }).observe(demo);
    d.addEventListener("visibilitychange", arm);
    demo.addEventListener("focusin", function (e) { try { foc = e.target.matches(":focus-visible") ? 1 : 0; } catch (x) { foc = 0; } arm(); });
    demo.addEventListener("focusout", function () { foc = 0; arm(); });
    demo.addEventListener("pointerdown", stop, true);
    demo.addEventListener("keydown", stop, true);
  }
  if (typeof module !== "undefined" && module.exports) module.exports = { valueAt: valueAt };
})();
