(function () {
  "use strict";

  var reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var canvases = Array.prototype.slice.call(document.querySelectorAll("canvas[data-wave]"));

  function setupWave(canvas) {
    var ctx = canvas.getContext("2d");
    if (!ctx) {
      return;
    }

    var intensity = canvas.getAttribute("data-wave") === "soft" ? 0.55 : 1;
    var width = 0;
    var height = 0;
    var dpr = 1;
    var rafId = 0;
    var inView = true;
    var phase = canvas.getAttribute("data-wave") === "soft" ? 1.8 : 0;

    var ribbons = [
      { amp: 0.085, freq: 1.5, speed: 0.00034, yBase: 0.56, lw: 1.5, alpha: 0.34 },
      { amp: 0.068, freq: 1.9, speed: 0.00026, yBase: 0.60, lw: 1.1, alpha: 0.24 },
      { amp: 0.105, freq: 1.25, speed: 0.00022, yBase: 0.52, lw: 1.15, alpha: 0.2 },
      { amp: 0.052, freq: 2.35, speed: 0.00040, yBase: 0.64, lw: 0.95, alpha: 0.16 },
      { amp: 0.075, freq: 1.65, speed: 0.00018, yBase: 0.48, lw: 0.9, alpha: 0.13 }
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
      var steps = Math.max(36, Math.min(88, Math.floor(width / 22)));

      for (var i = 0; i < ribbons.length; i += 1) {
        var r = ribbons[i];
        var grad = ctx.createLinearGradient(0, 0, width, 0);
        var a = r.alpha * intensity;
        grad.addColorStop(0, "rgba(251, 182, 90, 0)");
        grad.addColorStop(0.28, "rgba(251, 182, 90, " + a.toFixed(3) + ")");
        grad.addColorStop(0.62, "rgba(255, 208, 138, " + (a * 1.15).toFixed(3) + ")");
        grad.addColorStop(1, "rgba(226, 155, 62, 0)");

        ctx.beginPath();
        ctx.strokeStyle = grad;
        ctx.lineWidth = r.lw;

        for (var s = 0; s <= steps; s += 1) {
          var p = s / steps;
          var x = p * width;
          var drift = t * r.speed + phase + i * 0.9;
          var wave =
            Math.sin(p * Math.PI * r.freq + drift) * height * r.amp +
            Math.cos(p * Math.PI * (r.freq * 0.6) - drift * 0.8) * height * (r.amp * 0.42);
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
      draw(now);
      rafId = requestAnimationFrame(tick);
    }

    function start() {
      if (reducedMotion) {
        draw(1800);
        return;
      }
      if (!rafId && inView && !document.hidden) {
        rafId = requestAnimationFrame(tick);
      }
    }

    resize();
    draw(1800);

    var resizeTimer = 0;
    window.addEventListener("resize", function () {
      window.clearTimeout(resizeTimer);
      resizeTimer = window.setTimeout(function () {
        resize();
        draw(performance.now());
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
  }

  for (var i = 0; i < canvases.length; i += 1) {
    setupWave(canvases[i]);
  }

  // Gentle scroll reveal for sections (only if IntersectionObserver is available and motion is enabled)
  if (!reducedMotion && "IntersectionObserver" in window) {
    var reveals = document.querySelectorAll("[data-reveal]");
    if (reveals.length > 0) {
      document.documentElement.classList.add("reveal-ready");
      var revObserver = new IntersectionObserver(function (entries, observer) {
        for (var j = 0; j < entries.length; j += 1) {
          if (entries[j].isIntersecting) {
            entries[j].target.classList.add("is-visible");
            observer.unobserve(entries[j].target);
          }
        }
      }, { threshold: 0.08, rootMargin: "0px 0px -32px 0px" });

      for (var k = 0; k < reveals.length; k += 1) {
        revObserver.observe(reveals[k]);
      }
    }
  }
})();
