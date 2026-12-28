// The home page's motion. Everything here is extra: without this script, with reduced motion or with ?static, the page is complete
// and still.
//  - headlines: each word rises out of the line that hid it
//  - on a wide screen, scrolling takes the owl from the lower left to the middle, moves the app window off to the right and brings
//    the settings' icons round the owl
//  - the cards follow the demo window: the chosen mode and its noise level
//  - a link to a folded section opens it
(function () {
  "use strict";

  function clamp(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
  // Slow at both ends, so the owl leaves and arrives without a jolt.
  function ease(t) { t = clamp(t); return t * t * (3 - 2 * t); }
  function part(p, from, to) { return ease((p - from) / (to - from)); }

  if (typeof document === "undefined") { module.exports = { ease: ease, part: part }; return; }

  var d = document, win = window, root = d.documentElement;
  var moving = root.classList.contains("js");   // reveal.js sets it when motion is allowed
  var $ = function (s) { return d.querySelector(s); };

  // ---- headlines
  function pieces(text) {
    if (/\s/.test(text.trim()) || !/[\u3040-\u30ff\u3400-\u9fff]/.test(text)) return text.split(/(\s+)/);
    if (!win.Intl || !Intl.Segmenter) return [text];
    return Array.from(new Intl.Segmenter(root.lang, { granularity: "word" }).segment(text)).map(function (s) { return s.segment; });
  }
  function split(h) {
    var n = 0;
    (function walk(node) {
      Array.from(node.childNodes).forEach(function (c) {
        if (c.nodeType === 1) { walk(c); return; }
        if (c.nodeType !== 3) return;
        var frag = d.createDocumentFragment();
        pieces(c.nodeValue).forEach(function (t) {
          if (!t) return;
          if (/^\s+$/.test(t)) { frag.appendChild(d.createTextNode(" ")); return; }
          var w = d.createElement("span"), s = d.createElement("span");
          w.className = "w"; s.textContent = t; s.style.setProperty("--n", n++);
          w.appendChild(s); frag.appendChild(w);
        });
        node.replaceChild(frag, c);
      });
    })(h);
    h.classList.add("split");
  }

  // ---- the owl's walk to the middle
  function walk() {
    var act = $("#act1"), scene = $("#scene"), ring = $("#settings"), orbit = $("#orbit"), col = $(".win-col"), get = $(".get-it");
    if (!act || !scene || !ring || !orbit || !col) return;
    var wide = win.matchMedia("(min-width: 1180px)"), m = null, raf = 0, lit = null;
    function measure() {
      if (!wide.matches) { m = null; return; }
      var u = Math.min(d.documentElement.clientWidth, 1600) / 1440, a = act.getBoundingClientRect(), r = ring.getBoundingClientRect();
      var x0 = scene.offsetLeft, y0 = scene.offsetTop, end = 0.76 * u;
      // Where the scene must be for the owl (its middle is 402, 380 of the picture) to stand at the middle of the ring.
      var ringY = r.top - a.top + 420 * u;
      m = {
        u: u, start: 0.94 * u, end: end,
        dx: a.width / 2 - 402 * end - x0,
        dy: ringY - 388 * end - y0,
        from: a.top + win.scrollY + 120 * u,
        to: a.top + win.scrollY + ringY - win.innerHeight * 0.5
      };
    }
    function draw() {
      raf = 0;
      if (!m) {
        ["--sx", "--sy", "--ss"].forEach(function (k) { scene.style.removeProperty(k); });
        col.style.transform = col.style.visibility = get.style.opacity = "";
        return;
      }
      var p = clamp((win.scrollY - m.from) / (m.to - m.from));
      var x = part(p, 0.18, 1), y = part(p, 0, 1);
      scene.style.setProperty("--sx", (m.dx * x).toFixed(1) + "px");
      scene.style.setProperty("--sy", (m.dy * y).toFixed(1) + "px");
      scene.style.setProperty("--ss", (m.start + (m.end - m.start) * y).toFixed(4));
      var out = part(p, 0.42, 0.95);
      col.style.transform = out ? "translate3d(" + (out * 640 * m.u).toFixed(1) + "px,0,0)" : "";
      col.style.visibility = out >= 1 ? "hidden" : "";
      get.style.opacity = p > 0.3 ? (1 - part(p, 0.3, 0.6)).toFixed(3) : "";
      orbit.style.setProperty("--turn", ((1 - part(p, 0.6, 1)) * -36).toFixed(2) + "deg");
      var on = p > 0.8;
      if (on !== lit) { lit = on; orbit.classList.toggle("in", on); }
    }
    function ask() { if (!raf) raf = win.requestAnimationFrame(draw); }
    function again() { measure(); ask(); }
    win.addEventListener("scroll", ask, { passive: true });
    win.addEventListener("resize", again);
    win.addEventListener("load", again);
    if (wide.addEventListener) wide.addEventListener("change", again);
    again();
  }

  // ---- the cards follow the demo
  function follow() {
    var rows = Array.from(d.querySelectorAll("#card-modes li")), dial = $("#dial"), num = $("#dial-n");
    function show(st) {
      rows.forEach(function (li, i) { li.classList.toggle("on", i === st.mode); });
      if (dial && num) { dial.style.setProperty("--n", st.noise); num.textContent = st.noise; }
    }
    win.addEventListener("ruru-demo", function (e) { show(e.detail); });
    if (win.ruruDemo) show(win.ruruDemo);
  }

  // ---- links to folded sections
  function unfold() {
    var id = win.location.hash.slice(1), el = id && d.getElementById(id);
    if (el && el.tagName === "DETAILS" && !el.open) { el.open = true; el.scrollIntoView(); }
  }
  d.addEventListener("click", function (e) {
    var a = e.target.closest ? e.target.closest("a[href^='#']") : null, menu = $(".menu");
    if (menu && menu.open && !menu.contains(e.target)) menu.open = false;
    if (!a) return;
    if (menu) menu.open = false;
    if (a.hash === win.location.hash) unfold();
  });
  win.addEventListener("hashchange", unfold);

  // The header has no backing while the page is at its top.
  var header = $(".header");
  function top() { header.classList.toggle("top", win.scrollY < 24); }
  win.addEventListener("scroll", top, { passive: true });
  top();

  follow();
  unfold();
  if (!moving) return;
  var heads = Array.from(d.querySelectorAll(".h1, .rise"));
  heads.forEach(split);
  var io = new win.IntersectionObserver(function (es) {
    es.forEach(function (e) { if (e.isIntersecting) { io.unobserve(e.target); e.target.classList.add("in"); } });
  }, { threshold: 0.3 });
  // One frame hidden first, so the rise has somewhere to start.
  win.requestAnimationFrame(function () { win.requestAnimationFrame(function () { heads.forEach(function (h) { io.observe(h); }); }); });
  walk();
})();
