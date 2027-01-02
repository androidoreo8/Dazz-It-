/* Reactive silk wave ribbons for Dazz It!
 * Smoothly shifts palette on bubbling 'dazz:track' events.
 * Stops off-screen and on hidden tabs. Respects prefers-reduced-motion.
 */
(function () {
  "use strict";

  var motionQuery = window.matchMedia ? window.matchMedia("(prefers-reduced-motion: reduce)") : null;
  var reducedMotion = Boolean(motionQuery && motionQuery.matches);
  var canvases = Array.prototype.slice.call(document.querySelectorAll("canvas[data-wave]"));
  if (canvases.length === 0) {
    return;
  }

  var controllers = [];

  var colorState = {
    c1: [251, 182, 90],
    c2: [255, 208, 138],
    t1: [251, 182, 90],
    t2: [255, 208, 138]
  };

  function parseHex(value) {
    if (typeof value !== "string") {
      return null;
    }
    var m = value.trim().match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
    if (!m) {
      return null;
    }
    var hex = m[1];
    if (hex.length === 3) {
      hex = hex[0] + hex[0] + hex[1] + hex[1] + hex[2] + hex[2];
    }
    return [
      parseInt(hex.slice(0, 2), 16),
      parseInt(hex.slice(2, 4), 16),
      parseInt(hex.slice(4, 6), 16)
    ];
  }

  function stepColors(dt) {
    var k = reducedMotion ? 1 : 1 - Math.exp(-dt * 4.2);
    for (var i = 0; i < 3; i += 1) {
      colorState.c1[i] += (colorState.t1[i] - colorState.c1[i]) * k;
      colorState.c2[i] += (colorState.t2[i] - colorState.c2[i]) * k;
    }
  }

  function rgb(arr, alpha) {
    return "rgba(" + Math.round(arr[0]) + "," + Math.round(arr[1]) + "," + Math.round(arr[2]) + "," + alpha.toFixed(3) + ")";
  }

  var redrawStatic = [];

  document.addEventListener("dazz:track", function (ev) {
    var detail = ev && ev.detail;
    if (!detail) {
      return;
    }
    var next1 = parseHex(detail.accent);
    var next2 = parseHex(detail.accent2 || detail.accent);
    if (next1) {
      colorState.t1 = next1;
    }
    if (next2) {
      colorState.t2 = next2;
    }
    if (reducedMotion) {
      stepColors(1);
      for (var i = 0; i < redrawStatic.length; i += 1) {
        redrawStatic[i]();
      }
    }
  });

  function setupWave(canvas) {
    var ctx = canvas.getContext("2d");
    if (!ctx) {
      return;
    }

    var mode = canvas.getAttribute("data-wave");
    var intensity = mode === "soft" ? 0.56 : 1;
    var width = 0;
    var height = 0;
    var dpr = 1;
    var rafId = 0;
    var inView = true;
    var lastTime = performance.now();
    var lastPaint = 0;
    var phase = mode === "soft" ? 2.1 : 0;

    var ribbons = [
      { amp: 0.088, freq: 1.45, speed: 0.00032, yBase: 0.54, lw: 1.5, alpha: 0.34 },
      { amp: 0.064, freq: 1.95, speed: 0.00024, yBase: 0.59, lw: 1.1, alpha: 0.24 },
      { amp: 0.11, freq: 1.2, speed: 0.0002, yBase: 0.5, lw: 1.2, alpha: 0.2 },
      { amp: 0.052, freq: 2.35, speed: 0.00038, yBase: 0.64, lw: 0.9, alpha: 0.16 },
      { amp: 0.072, freq: 1.65, speed: 0.00018, yBase: 0.46, lw: 0.85, alpha: 0.13 }
    ];

    function resize() {
      var rect = canvas.getBoundingClientRect();
      width = Math.max(1, rect.width);
      height = Math.max(1, rect.height);
      dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      canvas.width = Math.round(width * dpr);
      canvas.height = Math.round(height * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    }

    function draw(timeMs) {
      ctx.clearRect(0, 0, width, height);
      var t = timeMs || 0;
      var steps = Math.max(36, Math.min(84, Math.floor(width / 24)));

      for (var i = 0; i < ribbons.length; i += 1) {
        var r = ribbons[i];
        var grad = ctx.createLinearGradient(0, 0, width, 0);
        var a = r.alpha * intensity;
        grad.addColorStop(0, rgb(colorState.c1, 0));
        grad.addColorStop(0.28, rgb(colorState.c1, a));
        grad.addColorStop(0.66, rgb(colorState.c2, a * 1.15));
        grad.addColorStop(1, rgb(colorState.c1, 0));

        ctx.beginPath();
        ctx.strokeStyle = grad;
        ctx.lineWidth = r.lw;

        for (var s = 0; s <= steps; s += 1) {
          var p = s / steps;
          var x = p * width;
          var drift = t * r.speed + phase + i * 0.92;
          var wave =
            Math.sin(p * Math.PI * r.freq + drift) * height * r.amp +
            Math.cos(p * Math.PI * (r.freq * 0.62) - drift * 0.78) * height * (r.amp * 0.42);
          var y = height * r.yBase + wave;
          if (s === 0) {
            ctx.moveTo(x, y);
          } else {
            ctx.lineTo(x, y);
          }
        }
        ctx.stroke();
      }
    }

    function stop() {
      if (rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
    }

    function tick(now) {
      rafId = 0;
      if (!inView || document.hidden || reducedMotion) {
        return;
      }
      var dt = Math.min(0.08, Math.max(0.001, (now - lastTime) / 1000));
      lastTime = now;
      stepColors(dt);
      // These slow background ribbons share the frame budget with the decks.
      if (now - lastPaint >= 32) {
        draw(now);
        lastPaint = now;
      }
      rafId = requestAnimationFrame(tick);
    }

    function start() {
      if (reducedMotion) {
        draw(2200);
        return;
      }
      if (!rafId && inView && !document.hidden) {
        lastTime = performance.now();
        rafId = requestAnimationFrame(tick);
      }
    }

    resize();
    draw(2200);
    redrawStatic.push(function () { draw(2200); });

    var resizeTimer = 0;
    window.addEventListener("resize", function () {
      window.clearTimeout(resizeTimer);
      resizeTimer = window.setTimeout(function () {
        resize();
        draw(reducedMotion ? 2200 : performance.now());
      }, 120);
    });

    if ("IntersectionObserver" in window) {
      var io = new IntersectionObserver(function (entries) {
        inView = entries[0].isIntersecting;
        if (inView) {
          start();
        } else {
          stop();
        }
      }, { threshold: 0.01 });
      io.observe(canvas);
    }

    document.addEventListener("visibilitychange", function () {
      if (document.hidden) {
        stop();
      } else {
        start();
      }
    });

    start();
    controllers.push({ start: start, stop: stop, drawStatic: function () { draw(2200); } });
  }

  for (var i = 0; i < canvases.length; i += 1) {
    setupWave(canvases[i]);
  }

  function onMotionChange() {
    reducedMotion = Boolean(motionQuery && motionQuery.matches);
    for (var j = 0; j < controllers.length; j += 1) {
      if (reducedMotion) {
        controllers[j].stop();
        controllers[j].drawStatic();
      } else {
        controllers[j].start();
      }
    }
  }

  if (motionQuery) {
    if (typeof motionQuery.addEventListener === "function") {
      motionQuery.addEventListener("change", onMotionChange);
    } else if (typeof motionQuery.addListener === "function") {
      motionQuery.addListener(onMotionChange);
    }
  }
})();
