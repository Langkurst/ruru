/* The goose as film. night.js loads this instead of goose.js when the scene has data-film="disco-1 pop-1": the names of the films in img/night,
   made by site-src/film.sh. Each one is a video with the picture in its upper half and, below it, how solid each point is, because no one kind of
   see-through video plays in every browser. A little WebGL puts the two together, so he stands on the dial and the room's lights change around him.
   The first frame comes as a small picture, and the film itself only after the page has loaded. On a slow line, or with data saver on, it waits for
   the play button. night.js never loads this with reduced motion. */
(function () {
  "use strict";
  var SHAPE = "attribute vec2 p;varying vec2 v;void main(){v=p*.5+.5;gl_Position=vec4(p,0.,1.);}";
  // The halves meet in the middle: staying half a point away keeps one from showing in the other.
  var PIXEL = "precision mediump float;varying vec2 v;uniform sampler2D s;uniform vec2 g;void main(){float y=clamp(v.y,g.y,1.-g.y)*.5;"
    + "float a=smoothstep(.02,.98,texture2D(s,vec2(v.x,y)).g);vec3 c=texture2D(s,vec2(v.x,y+.5)).rgb*g.x;gl_FragColor=vec4(min(c,vec3(a)),a);}";
  function open(canvas) {
    // Kept between frames: there are only 24 a second, and Safari's engine once showed an empty canvas in between on a very slow computer.
    var gl = canvas.getContext("webgl", { alpha: true, antialias: false, preserveDrawingBuffer: true, powerPreference: "low-power" });
    if (!gl) throw 0;
    var o = gl.createProgram();
    [[gl.VERTEX_SHADER, SHAPE], [gl.FRAGMENT_SHADER, PIXEL]].forEach(function (x) { var s = gl.createShader(x[0]); gl.shaderSource(s, x[1]); gl.compileShader(s); gl.attachShader(o, s); });
    gl.linkProgram(o); if (!gl.getProgramParameter(o, gl.LINK_STATUS)) throw 0;
    gl.useProgram(o);
    var p = gl.getAttribLocation(o, "p"), g = gl.getUniformLocation(o, "g"), high = 1;
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(p); gl.vertexAttribPointer(p, 2, gl.FLOAT, false, 0, 0);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture()); gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, true);
    [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR]].forEach(function (x) { gl.texParameteri(gl.TEXTURE_2D, x[0], x[1]); });
    return {
      take: function (from) { high = from.videoHeight || from.naturalHeight; gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, from); },
      show: function (level) { gl.viewport(0, 0, canvas.width, canvas.height); gl.uniform2f(g, 0.8 + 0.02 * level, 1 / high); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); },
    };
  }
  // A line that is slow or paid for by the megabyte, as far as the browser says.
  function thrifty(line) { return !!line && (line.saveData === true || /^(slow-2g|2g|3g)$/.test(line.effectiveType || "")); }

  // ---- on the page. o: the folder of the files, the box to draw in, the noise level, and whether anybody can see it.
  function mount(o) {
    var d = document, win = window, all = function (s) { return [].slice.call(d.querySelectorAll(s)); };
    var films = o.films.split(/\s+/), kind = win.matchMedia("(max-width: 719px)").matches ? "-m" : "", id = function (n) { return films[n].replace(/-\d+$/, ""); };
    return new Promise(function (ok, no) { var i = new Image(); i.onload = function () { ok(i); }; i.onerror = no; i.src = o.base + films[0] + kind + ".webp"; }).then(function (first) {
      var canvas = d.createElement("canvas"), gl = open(canvas), video = d.createElement("video"), stop = d.querySelector(".mv"), said = d.querySelector(".c-dance .c-now");
      var at = 0, chosen = false, on = false, held = {}, asked = -1, waiting = 0, times = !!video.requestVideoFrameCallback;
      canvas.className = "goose"; canvas.setAttribute("aria-hidden", "true"); canvas.width = first.naturalWidth; canvas.height = first.naturalHeight / 2;
      video.muted = true; video.playsInline = true; video.setAttribute("playsinline", ""); video.className = "reel"; video.setAttribute("aria-hidden", "true"); video.tabIndex = -1;
      o.box.appendChild(video); o.box.appendChild(canvas);
      function paint() { gl.show(o.level()); }
      gl.take(first); paint();
      function next() { if (!waiting && !video.paused) { waiting = 1; if (times) video.requestVideoFrameCallback(turn); else win.requestAnimationFrame(turn); } }
      function turn() { waiting = 0; if (video.readyState > 1) { gl.take(video); paint(); } next(); }
      video.addEventListener("playing", next);
      video.addEventListener("ended", function () { if (on) film((at + 1) % films.length); });
      // The whole film first, then play: Safari only streams from servers that send parts of a file, and not every host does.
      function fetched(n) {
        return held[n] || (held[n] = win.fetch(o.base + films[n] + kind + ".mp4").then(function (r) { if (!r.ok) throw 0; return r.blob(); }).then(function (b) { return win.URL.createObjectURL(b); }));
      }
      function label() {
        var w = stop.getAttribute("data-words").split("|")[on ? 0 : 1]; stop.setAttribute("aria-label", w); stop.title = w; stop.classList.toggle("off", !on);
        picks.forEach(function (b) { var is = on && b.getAttribute("data-dance") === id(at); b.setAttribute("aria-pressed", is); if (is) said.textContent = b.textContent; });
      }
      function off() { on = false; label(); }
      function play() {
        if (!on || !o.awake() || !video.src) return;
        var p = video.play(); if (p) p.catch(function (e) { if (e && e.name === "NotAllowedError") off(); }); // a phone saving its battery lets nothing start by itself
      }
      function film(n) {
        on = true; at = asked = n; label();
        fetched(n).then(function (src) { if (asked !== n || !on) return; if (video.src !== src) video.src = src; video.loop = films.length < 2 || chosen; play(); }, function () { delete held[n]; if (asked === n) off(); });
      }
      stop.addEventListener("click", function () { if (on) { off(); video.pause(); } else film(at); });
      var picks = all(".c-dance [data-dance]").filter(function (b) {
        var n = films.map(function (_, i) { return id(i); }).indexOf(b.getAttribute("data-dance")); b.hidden = n < 0;
        if (n >= 0) b.addEventListener("click", function () { chosen = true; film(n); });
        return n >= 0;
      });
      // With one film there is nothing to choose between.
      if (films.length > 1) {
        all(".c-dance").forEach(function (c) { c.hidden = false; });
        all(".hop").forEach(function (b) { b.hidden = false; b.addEventListener("click", function () { chosen = true; film((at + 1) % films.length); }); });
      }
      stop.hidden = false; label();
      canvas.addEventListener("webglcontextlost", function () { off(); video.pause(); o.lost(); });
      if (!thrifty(win.navigator.connection)) { if (d.readyState === "complete") film(0); else win.addEventListener("load", function () { if (asked < 0) film(0); }); }
      return {
        wake: function () { if (!on) return; if (o.awake()) play(); else video.pause(); },
        light: function () { if (video.paused || !video.src) paint(); },
        calm: function () { off(); video.pause(); },
      };
    });
  }
  var api = { mount: mount, thrifty: thrifty };
  if (typeof document === "undefined") module.exports = api; else window.Goose = api;
})();
