// Dazz It! — Interactive Site Controller
// Plain ES module. Zero external libraries, zero inline styles/scripts.
// Works seamlessly with or without ./demo/demo.js present.

const motionQuery = window.matchMedia ? window.matchMedia("(prefers-reduced-motion: reduce)") : null;
let reducedMotion = Boolean(motionQuery && motionQuery.matches);
const root = document.documentElement;
let revealObserver = null;

function applyReducedMotion() {
  reducedMotion = Boolean(motionQuery && motionQuery.matches);
  root.dataset.reducedMotion = String(reducedMotion);
  if (reducedMotion && revealObserver) {
    document.querySelectorAll("[data-reveal]").forEach((el) => el.classList.add("is-visible"));
    revealObserver.disconnect();
    revealObserver = null;
  }
}

applyReducedMotion();
if (motionQuery) {
  if (typeof motionQuery.addEventListener === "function") {
    motionQuery.addEventListener("change", applyReducedMotion);
  } else if (typeof motionQuery.addListener === "function") {
    motionQuery.addListener(applyReducedMotion);
  }
}

/* --------------------------------------------------------------------------
 * Color helpers (dynamic song light with guaranteed AA button contrast)
 * -------------------------------------------------------------------------- */
function parseHex(value) {
  if (typeof value !== "string") return null;
  const m = value.trim().match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
  if (!m) return null;
  let hex = m[1];
  if (hex.length === 3) {
    hex = hex[0] + hex[0] + hex[1] + hex[1] + hex[2] + hex[2];
  }
  return [
    parseInt(hex.slice(0, 2), 16),
    parseInt(hex.slice(2, 4), 16),
    parseInt(hex.slice(4, 6), 16)
  ];
}

function relativeLuminance(rgb) {
  const srgb = rgb.map((v) => {
    const n = v / 255;
    return n <= 0.03928 ? n / 12.92 : Math.pow((n + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * srgb[0] + 0.7152 * srgb[1] + 0.0722 * srgb[2];
}

function applyTrackLight(detail) {
  if (!detail) return;
  const c1 = parseHex(detail.accent);
  const c2 = parseHex(detail.accent2 || detail.accent);
  if (c1) {
    root.style.setProperty("--accent", detail.accent);
    root.style.setProperty("--accent-rgb", `${c1[0]}, ${c1[1]}, ${c1[2]}`);
    const lum = relativeLuminance(c1);
    root.style.setProperty("--accent-ink", lum > 0.36 ? "#120e09" : "#f7f4ee");
  }
  if (c2) {
    root.style.setProperty("--accent-2", detail.accent2 || detail.accent);
    root.style.setProperty("--accent2-rgb", `${c2[0]}, ${c2[1]}, ${c2[2]}`);
  }
  const nowPlaying = document.getElementById("device-now-playing");
  if (nowPlaying && (detail.title || detail.artist)) {
    const parts = [detail.title, detail.artist].filter(Boolean);
    nowPlaying.textContent = parts.join(" by ");
    nowPlaying.classList.add("is-visible");
  }
}

document.addEventListener("dazz:track", (ev) => applyTrackLight(ev.detail));

/* --------------------------------------------------------------------------
 * Demo Mount + Pinned Scroll Story
 * -------------------------------------------------------------------------- */
const deviceHalo = document.getElementById("device-halo");
const demoMount = document.getElementById("demo-mount");
const fallbackImg = document.getElementById("fallback-img");
const fallbackSource = document.getElementById("fallback-source");
const chapterTabs = Array.from(document.querySelectorAll("[data-chapter-tab]"));
const chapters = Array.from(document.querySelectorAll("[data-chapter]"));
const deckButtons = Array.from(document.querySelectorAll(".deck-switcher button[data-deck]"));
const deviceHint = document.getElementById("device-hint");

const FALLBACK_BY_SCREEN = {
  player: { png: "assets/img/deck.png", webp: "assets/img/deck.webp", alt: "Dazz It! CD Player deck on Lenovo Legion Y700 showing a Processing status pill and FLAC 16-bit 44.1 kHz badge" },
  lyrics: { png: "assets/img/lyrics.png", webp: "assets/img/lyrics.webp", alt: "Dazz It! synced lyrics screen on Samsung Galaxy A04 highlighting the current word" },
  library: { png: "assets/img/library.png", webp: "assets/img/library.webp", alt: "Dazz It! Card Deck library view showing Local, YouTube, and Spotify filters" },
  draw: { png: "assets/img/home.png", webp: "assets/img/home.webp", alt: "Dazz It! Home and Dazz Wazzit! screen on Lenovo Legion Y700" },
  home: { png: "assets/img/home.png", webp: "assets/img/home.webp", alt: "Dazz It! Home and Dazz Wazzit! screen on Lenovo Legion Y700" },
  settings: { png: "assets/img/settings.png", webp: "assets/img/settings.webp", alt: "Dazz It! grouped Player settings screen on Lenovo Legion Y700" }
};

let demoApi = null;
let currentScreen = "player";
let currentDeck = "cd";
let readingScreen = "player";
let tabScrollTarget = null;

function swapFallback(screen) {
  if (!fallbackImg || demoApi) return;
  const asset = FALLBACK_BY_SCREEN[screen] || FALLBACK_BY_SCREEN.player;
  if (fallbackImg.getAttribute("src") === asset.png) return;
  if (reducedMotion) {
    if (fallbackSource) fallbackSource.setAttribute("srcset", asset.webp);
    fallbackImg.setAttribute("src", asset.png);
    fallbackImg.setAttribute("alt", asset.alt);
    return;
  }
  fallbackImg.classList.add("is-swapping");
  window.setTimeout(() => {
    if (fallbackSource) fallbackSource.setAttribute("srcset", asset.webp);
    fallbackImg.setAttribute("src", asset.png);
    fallbackImg.setAttribute("alt", asset.alt);
    fallbackImg.classList.remove("is-swapping");
  }, 140);
}

function syncUI(screen, deck) {
  currentScreen = screen || currentScreen;
  currentDeck = deck || currentDeck;

  chapterTabs.forEach((tab) => {
    const match = tab.getAttribute("data-screen") === currentScreen;
    tab.setAttribute("aria-selected", String(match));
    tab.setAttribute("tabindex", match ? "0" : "-1");
  });

  deckButtons.forEach((btn) => {
    const match = btn.getAttribute("data-deck") === currentDeck && currentScreen === "player";
    btn.setAttribute("aria-pressed", String(match));
  });
}

// The text follows what is being read, the tabs follow what the device shows.
function setReading(screen) {
  readingScreen = screen;
  chapters.forEach((ch) => {
    ch.classList.toggle("is-active", ch.getAttribute("data-screen") === screen);
  });
}

function setDemoView(screen, deck) {
  const targetScreen = screen || currentScreen;
  const targetDeck = deck || currentDeck;
  syncUI(targetScreen, targetDeck);
  if (demoApi) {
    if (typeof demoApi.setScreen === "function") demoApi.setScreen(targetScreen);
    if (targetScreen === "player" && typeof demoApi.setDeck === "function") {
      demoApi.setDeck(targetDeck);
    }
  } else {
    swapFallback(targetScreen);
  }
}

document.addEventListener("dazz:state", (ev) => {
  const detail = ev.detail;
  if (!detail) return;
  syncUI(detail.screen, detail.deck);
});

if (demoMount) {
  const hideHint = () => {
    if (deviceHint) deviceHint.classList.add("is-hidden");
  };
  demoMount.addEventListener("pointerdown", () => {
    hideHint();
  }, { passive: true });
  demoMount.addEventListener("keydown", hideHint, { once: true });
}

function showMobileDevice() {
  if (window.innerWidth < 960) {
    deviceHalo.scrollIntoView({behavior: reducedMotion ? "instant" : "smooth", block: "center"});
  }
}

function activateChapterTab(tab) {
  const screen = tab.getAttribute("data-screen");
  const deck = tab.getAttribute("data-deck") || currentDeck;
  setDemoView(screen, deck);
  showMobileDevice();
  const targetChapter = document.getElementById(`chapter-${screen}`);
  if (targetChapter && window.innerWidth >= 960) {
    setReading(screen);
    tabScrollTarget = screen;
    targetChapter.scrollIntoView({ behavior: reducedMotion ? "auto" : "smooth", block: "center" });
  }
}

// Direct chapter tabs
chapterTabs.forEach((tab, idx) => {
  tab.addEventListener("click", () => activateChapterTab(tab));
  tab.addEventListener("keydown", (ev) => {
    let nextIdx = -1;
    if (ev.key === "ArrowRight") nextIdx = (idx + 1) % chapterTabs.length;
    else if (ev.key === "ArrowLeft") nextIdx = (idx - 1 + chapterTabs.length) % chapterTabs.length;
    else if (ev.key === "Home") nextIdx = 0;
    else if (ev.key === "End") nextIdx = chapterTabs.length - 1;
    if (nextIdx < 0) return;
    ev.preventDefault();
    const nextTab = chapterTabs[nextIdx];
    nextTab.focus();
    activateChapterTab(nextTab);
  });
});

// Deck switcher buttons
deckButtons.forEach((btn) => {
  btn.addEventListener("click", () => {
    const deck = btn.getAttribute("data-deck");
    setDemoView("player", deck);
    showMobileDevice();
  });
});

// The chapter nearest the middle of the window is the one being read. The device
// changes only when that chapter changes, so using the demo is never interrupted.
function nearestChapter() {
  const middle = window.innerHeight / 2;
  let best = null;
  let bestGap = Infinity;
  chapters.forEach((ch) => {
    const box = ch.getBoundingClientRect();
    const gap = Math.max(box.top - middle, middle - box.bottom, 0);
    if (gap < bestGap) {
      bestGap = gap;
      best = ch;
    }
  });
  return best;
}

if (chapters.length > 0) {
  let frame = 0;
  const readPosition = () => {
    frame = 0;
    const screen = nearestChapter().getAttribute("data-screen");
    // A tab click scrolls past other chapters. Wait until it arrives.
    if (tabScrollTarget) {
      if (screen === tabScrollTarget) tabScrollTarget = null;
      return;
    }
    if (screen === readingScreen) return;
    setReading(screen);
    if (window.innerWidth >= 960) setDemoView(screen, currentDeck);
  };
  const queueRead = () => {
    if (!frame) frame = requestAnimationFrame(readPosition);
  };
  const takeOver = (ev) => {
    if (ev && ev.type === "keydown" && ev.defaultPrevented) return;
    tabScrollTarget = null;
  };
  window.addEventListener("scroll", queueRead, { passive: true });
  window.addEventListener("resize", queueRead, { passive: true });
  window.addEventListener("scrollend", () => { takeOver(); queueRead(); });
  ["wheel", "touchstart", "keydown"].forEach((type) => {
    window.addEventListener(type, takeOver, { passive: true });
  });
  queueRead();
}

// Dynamic import of the live interactive demo per contract
async function loadDemo() {
  if (!demoMount || !deviceHalo) return;
  try {
    const mod = await import("../demo/demo.js");
    if (!mod || typeof mod.mountDazzDemo !== "function") return;

    const compact = window.innerWidth < 640;
    demoApi = mod.mountDazzDemo(demoMount, {
      screen: currentScreen,
      deck: currentDeck,
      compact
    });
    deviceHalo.classList.add("demo-active");
    if (deviceHint) {
      deviceHint.textContent = "Tap or swipe to explore";
    }
    const switcher = document.querySelector(".device-switch");
    switcher.hidden = false;
    switcher.addEventListener("click", (event) => {
      const button = event.target.closest("[data-device-mode]");
      if (!button || button.getAttribute("aria-pressed") === "true") return;
      switcher.querySelectorAll("button").forEach(b => b.setAttribute("aria-pressed", b === button));
      demoApi.setDevice(button.dataset.deviceMode);
    });
    window.addEventListener("pagehide", (event) => {
      if (!event.persisted) demoApi.destroy();
    });
  } catch {
    // Graceful fallback: keep the real v3.0.0 screenshots visible.
  }
}

loadDemo();

/* --------------------------------------------------------------------------
 * Interactive Honest Sound Lab
 * -------------------------------------------------------------------------- */
const soundState = {
  youtube: false,
  usb: true,
  eq: false,
  volume: false,
  resample: false
};

const soundPill = document.getElementById("fidelity-pill");
const soundPillLabel = document.getElementById("fidelity-pill-label");
const soundReason = document.getElementById("fidelity-reason");
const nodeSource = document.getElementById("node-source");
const nodeMixer = document.getElementById("node-mixer");
const nodeDsp = document.getElementById("node-dsp");
const nodeOutput = document.getElementById("node-output");
const toggleButtons = Array.from(document.querySelectorAll("[data-sound-toggle]"));

function setNode(el, label, tone) {
  if (!el) return;
  const val = el.querySelector(".signal-node-state");
  if (val) val.textContent = label;
  el.setAttribute("data-state", tone);
}

function updateHonestSound(bump = false) {
  if (!soundPill || !soundPillLabel || !soundReason) return;

  const hasDsp = soundState.eq || soundState.volume || soundState.resample;
  let status = "direct";
  let badge = "Bit-Perfect";
  let reason = "Nothing touches the sound on a verified direct USB path.";

  if (soundState.youtube) {
    status = "lossy";
    badge = "Lossy";
    reason = "YouTube streams are always lossy and never labeled Bit-Perfect.";
  } else if (hasDsp) {
    status = "processing";
    badge = "Processing";
    const active = [];
    if (soundState.eq) active.push("EQ");
    if (soundState.volume) active.push("app volume");
    if (soundState.resample) active.push("resampling");
    reason = `Active ${active.join(", ")} alters the signal before output.`;
  } else if (!soundState.usb) {
    status = "unverified";
    badge = "Unverified";
    reason = "Without a verified direct path, Android may mix or alter the audio.";
  }

  soundPill.setAttribute("data-status", status);
  soundPillLabel.textContent = badge;
  soundReason.textContent = reason;

  if (bump && !reducedMotion) {
    soundPill.classList.remove("is-bumped");
    void soundPill.offsetWidth;
    soundPill.classList.add("is-bumped");
    window.setTimeout(() => soundPill.classList.remove("is-bumped"), 220);
  }

  setNode(nodeSource, soundState.youtube ? "YouTube" : "Local FLAC", soundState.youtube ? "lossy" : "clean");
  setNode(nodeMixer, soundState.usb ? "Bypassed" : "Android", soundState.usb ? "clean" : "idle");
  setNode(nodeDsp, hasDsp ? "Active" : "Off", hasDsp ? "active" : "clean");
  setNode(nodeOutput, badge, status === "direct" ? "clean" : status === "processing" ? "active" : status === "lossy" ? "lossy" : "idle");
}

toggleButtons.forEach((btn) => {
  const key = btn.getAttribute("data-sound-toggle");
  btn.addEventListener("click", () => {
    soundState[key] = !soundState[key];
    btn.setAttribute("aria-checked", String(soundState[key]));
    updateHonestSound(true);
  });
});

updateHonestSound(false);

/* --------------------------------------------------------------------------
 * Real Screenshots Gallery — Shared-element FLIP, swipe, keyboard
 * -------------------------------------------------------------------------- */
const shotCards = Array.from(document.querySelectorAll("[data-gallery-index]"));
const lightbox = document.getElementById("lightbox");
const lbSource = document.getElementById("lightbox-source");
const lbImg = document.getElementById("lightbox-image");
const lbTitle = document.getElementById("lightbox-title");
const lbDevice = document.getElementById("lightbox-device");
const lbClose = document.getElementById("lightbox-close");
const lbPrev = document.getElementById("lightbox-prev");
const lbNext = document.getElementById("lightbox-next");
const lbStage = document.getElementById("lightbox-stage");

const galleryItems = shotCards.map((card) => {
  const img = card.querySelector("img");
  const fullSrc = card.getAttribute("data-full") || (img ? img.currentSrc || img.src : "");
  const fallbackSrc = card.getAttribute("data-full-fallback") || (img ? img.getAttribute("src") : fullSrc);
  return {
    card,
    thumb: img,
    src: fullSrc,
    fallback: fallbackSrc,
    alt: img ? img.alt : "",
    title: card.getAttribute("data-title") || "",
    device: card.getAttribute("data-device") || ""
  };
});

let activeGalleryIdx = -1;
let lastTriggerEl = null;

function setLightboxContent(idx) {
  const item = galleryItems[idx];
  if (!item || !lbImg || !lbTitle || !lbDevice) return;
  activeGalleryIdx = idx;
  if (lbSource) {
    lbSource.srcset = item.src.endsWith(".webp") ? item.src : "";
  }
  lbImg.src = item.src.endsWith(".webp") && lbSource ? item.fallback : item.src;
  lbImg.alt = item.alt;
  lbTitle.textContent = item.title;
  lbDevice.textContent = item.device;
}

function flipFromThumb(thumbEl, targetEl, opening = true) {
  if (reducedMotion || !thumbEl || !targetEl || typeof targetEl.animate !== "function") {
    return null;
  }
  const first = thumbEl.getBoundingClientRect();
  const last = targetEl.getBoundingClientRect();
  if (!first.width || !last.width) return null;

  const dx = first.left + first.width / 2 - (last.left + last.width / 2);
  const dy = first.top + first.height / 2 - (last.top + last.height / 2);
  const sx = first.width / last.width;
  const sy = first.height / last.height;

  const from = `translate3d(${dx}px, ${dy}px, 0) scale(${sx}, ${sy})`;
  const to = "translate3d(0, 0, 0) scale(1, 1)";
  return targetEl.animate(
    opening ? [{ transform: from, opacity: 0.72 }, { transform: to, opacity: 1 }] : [{ transform: to, opacity: 1 }, { transform: from, opacity: 0.5 }],
    { duration: opening ? 360 : 250, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
  );
}

function openLightbox(idx, triggerEl) {
  if (!lightbox || !lbImg) return;
  lastTriggerEl = triggerEl || galleryItems[idx]?.card || null;
  setLightboxContent(idx);
  lightbox.removeAttribute("inert");
  lightbox.classList.add("is-open");
  lightbox.setAttribute("aria-hidden", "false");
  document.body.style.overflow = "hidden";

  requestAnimationFrame(() => {
    flipFromThumb(galleryItems[idx]?.thumb, lbImg, true);
    if (lbClose) lbClose.focus();
  });
}

function closeLightbox() {
  if (!lightbox || !lbImg || activeGalleryIdx < 0) return;
  const thumb = galleryItems[activeGalleryIdx]?.thumb;
  const anim = flipFromThumb(thumb, lbImg, false);
  const finish = () => {
    lightbox.classList.remove("is-open");
    lightbox.setAttribute("aria-hidden", "true");
    lightbox.setAttribute("inert", "");
    document.body.style.overflow = "";
    lbImg.style.transform = "";
    lbImg.style.opacity = "";
    if (lastTriggerEl && lastTriggerEl.isConnected) lastTriggerEl.focus();
    activeGalleryIdx = -1;
  };
  if (anim) {
    anim.onfinish = finish;
  } else {
    finish();
  }
}

function stepLightbox(dir) {
  if (activeGalleryIdx < 0) return;
  const nextIdx = (activeGalleryIdx + dir + galleryItems.length) % galleryItems.length;
  setLightboxContent(nextIdx);
  if (!reducedMotion && lbImg && typeof lbImg.animate === "function") {
    lbImg.animate(
      [
        { transform: `translate3d(${dir * 38}px, 0, 0) scale(0.97)`, opacity: 0.4 },
        { transform: "translate3d(0, 0, 0) scale(1)", opacity: 1 }
      ],
      { duration: 280, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
    );
  }
}

shotCards.forEach((card, i) => {
  card.addEventListener("click", () => openLightbox(i, card));
});

if (lbClose) lbClose.addEventListener("click", closeLightbox);
if (lbPrev) lbPrev.addEventListener("click", () => stepLightbox(-1));
if (lbNext) lbNext.addEventListener("click", () => stepLightbox(1));

if (lightbox) {
  lightbox.addEventListener("click", (ev) => {
    if (ev.target === lightbox || ev.target.classList.contains("lightbox-backdrop")) {
      closeLightbox();
    }
  });
}

document.addEventListener("keydown", (ev) => {
  if (activeGalleryIdx < 0) return;
  if (ev.key === "Escape") {
    ev.preventDefault();
    closeLightbox();
  } else if (ev.key === "ArrowLeft") {
    ev.preventDefault();
    stepLightbox(-1);
  } else if (ev.key === "ArrowRight") {
    ev.preventDefault();
    stepLightbox(1);
  } else if (ev.key === "Tab" && lightbox) {
    const focusables = Array.from(lightbox.querySelectorAll("button:not([disabled]), [href], [tabindex]:not([tabindex='-1'])"));
    if (focusables.length === 0) return;
    const first = focusables[0];
    const last = focusables[focusables.length - 1];
    if (ev.shiftKey && (!lightbox.contains(document.activeElement) || document.activeElement === first)) {
      ev.preventDefault();
      last.focus();
    } else if (!ev.shiftKey && (!lightbox.contains(document.activeElement) || document.activeElement === last)) {
      ev.preventDefault();
      first.focus();
    }
  }
});

// 1:1 pointer swipe for lightbox (left/right switch, drag down dismiss)
if (lbStage && lbImg) {
  let dragStart = null;
  lbStage.addEventListener("pointerdown", (ev) => {
    if (ev.target.closest("button")) return;
    dragStart = { x: ev.clientX, y: ev.clientY, t: performance.now(), id: ev.pointerId };
    lbStage.setPointerCapture(ev.pointerId);
  });

  lbStage.addEventListener("pointermove", (ev) => {
    if (!dragStart || ev.pointerId !== dragStart.id) return;
    const dx = ev.clientX - dragStart.x;
    const dy = ev.clientY - dragStart.y;
    const scale = Math.max(0.86, 1 - Math.abs(dy) / 900);
    lbImg.style.transform = `translate3d(${dx}px, ${dy}px, 0) scale(${scale})`;
    lbImg.style.opacity = String(Math.max(0.45, 1 - Math.abs(dy) / 520));
  });

  const endDrag = (ev) => {
    if (!dragStart || ev.pointerId !== dragStart.id) return;
    const dx = ev.clientX - dragStart.x;
    const dy = ev.clientY - dragStart.y;
    const dt = Math.max(16, performance.now() - dragStart.t);
    const vx = dx / dt;
    const vy = dy / dt;
    dragStart = null;

    if (dy > 110 || vy > 0.65) {
      closeLightbox();
    } else if (dx < -70 || vx < -0.45) {
      lbImg.style.transform = "";
      lbImg.style.opacity = "";
      stepLightbox(1);
    } else if (dx > 70 || vx > 0.45) {
      lbImg.style.transform = "";
      lbImg.style.opacity = "";
      stepLightbox(-1);
    } else if (!reducedMotion && typeof lbImg.animate === "function") {
      lbImg.animate(
        [{ transform: lbImg.style.transform, opacity: lbImg.style.opacity }, { transform: "translate3d(0,0,0) scale(1)", opacity: 1 }],
        { duration: 240, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
      ).onfinish = () => {
        lbImg.style.transform = "";
        lbImg.style.opacity = "";
      };
    } else {
      lbImg.style.transform = "";
      lbImg.style.opacity = "";
    }
  };

  lbStage.addEventListener("pointerup", endDrag);
  lbStage.addEventListener("pointercancel", endDrag);
}

/* --------------------------------------------------------------------------
 * Smooth FAQ Accordion (interruptible WAAPI, native <details> fallback)
 * -------------------------------------------------------------------------- */
document.querySelectorAll(".faq-item").forEach((details) => {
  const summary = details.querySelector("summary");
  const panel = details.querySelector(".faq-panel");
  if (!summary || !panel) return;
  let activeAnim = null;

  summary.addEventListener("click", (ev) => {
    if (reducedMotion || typeof panel.animate !== "function") return;
    ev.preventDefault();

    const currentlyClosing = details.classList.contains("is-closing");
    const isOpen = details.hasAttribute("open") && !currentlyClosing;

    if (activeAnim) {
      activeAnim.cancel();
      activeAnim = null;
    }

    if (isOpen) {
      const startH = panel.getBoundingClientRect().height;
      details.classList.remove("is-opening");
      details.classList.add("is-closing");
      activeAnim = panel.animate(
        [{ height: `${startH}px`, opacity: 1 }, { height: "0px", opacity: 0 }],
        { duration: 240, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
      );
      activeAnim.onfinish = () => {
        details.removeAttribute("open");
        details.classList.remove("is-closing");
        activeAnim = null;
      };
    } else {
      details.classList.remove("is-closing");
      details.classList.add("is-opening");
      details.setAttribute("open", "");
      const endH = panel.scrollHeight;
      activeAnim = panel.animate(
        [{ height: "0px", opacity: 0 }, { height: `${endH}px`, opacity: 1 }],
        { duration: 300, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
      );
      activeAnim.onfinish = () => {
        activeAnim = null;
      };
    }
  });
});

/* --------------------------------------------------------------------------
 * Gentle scroll reveal for lower bands
 * -------------------------------------------------------------------------- */
if (!reducedMotion && "IntersectionObserver" in window) {
  const reveals = document.querySelectorAll("[data-reveal]");
  if (reveals.length > 0) {
    root.classList.add("reveal-ready");
    revealObserver = new IntersectionObserver((entries, observer) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add("is-visible");
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: 0.08, rootMargin: "0px 0px -28px 0px" });

    reveals.forEach((el) => revealObserver.observe(el));
  }
}
