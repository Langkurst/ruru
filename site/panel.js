// Small touches on the home page: the headline rising word by word, and the cards tilting toward the pointer.
// The page is complete without this script; every part is skipped for reduced motion and ?static.
(function () {
  "use strict";
  if (typeof document === "undefined") return;
  var d = document, win = window;
  var reduce = win.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var still = /[?&]static\b/.test(win.location.search);

  // The headline: every word gets a span that rises 4 px out of a 4 px blur, 45 ms after the one before (styles.css does the
  // motion; ten words is the most that wait, so the last word starts about 450 ms in). Until the class "sp" is on the
  // headline it waits, so the words do not flash before they rise; styles.css shows it after 1.5 s if this never runs.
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

  if (!reduce && !still) headline();
})();
