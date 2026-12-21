/* MODS - MOSFET OEL Deck Simulator — clickable faceplate + Case Logic binder.
 * Geometry is expressed as fractions of the photo (1600x893) so every hotspot
 * scales with the image and never drifts.
 */
// the photo has a wide black surround; we display the cropped faceplate and
// shift every coordinate by CROP so hotspots stay glued to the buttons.
const CROP = { x: 14, y: 196, w: 1575, h: 519 };
const PHOTO_W = CROP.w, PHOTO_H = CROP.h;
// measured on the crop (1575x519) and shifted by CROP: 538..1130 x 388..530
const PANEL = { x1: 500 / 1600, y1: 400 / 893, x2: 1156 / 1600, y2: 566 / 893 };

// positions measured off the rendered faceplate (photo space, 1600x893)
const HOTSPOTS = [
  { a: "eject",   r: [1371, 300, 1415, 319], label: "OPEN (face drops, changer out)" },
  { a: "source",  r: [133, 540, 198, 588],  label: "SRC/OFF (press = source, hold = power)" },
  { a: "text",    r: [397, 406, 434, 421],  label: "TEXT (clock / disc title)" },
  { a: "disp",    r: [375, 471, 444, 497],  label: "DISP/SCRL (FULL / PART / OFF)" },
  { a: "eq",      r: [244, 602, 307, 622],  label: "EQ" },
  { a: "sfeq",    r: [1313, 578, 1367, 598], label: "SFEQ" },
  { a: "esc",     r: [1450, 323, 1491, 343], label: "ESC" },
  { a: "ent",     r: [1432, 578, 1502, 603], label: "ENT / MODE" },
  { a: "audio_btn", r: [1194, 382, 1242, 402], label: "AUDIO" },
  { a: "menu",    r: [1300, 410, 1390, 510], label: "MULTI-CONTROL press (menu)" },
  { a: "mc_up",   r: [1257, 368, 1435, 410], label: "MULTI-CONTROL up" },
  { a: "mc_down", r: [1257, 510, 1435, 553], label: "MULTI-CONTROL down" },
  { a: "mc_left", r: [1257, 410, 1300, 510], label: "MULTI-CONTROL left" },
  { a: "mc_right", r: [1390, 410, 1435, 510], label: "MULTI-CONTROL right" },
  { a: "vol_up",   r: [139, 356, 311, 435],  label: "VOLUME up" },
  { a: "vol_down", r: [139, 462, 311, 541],  label: "VOLUME down" },
  { a: "att",      r: [169, 435, 281, 462],  label: "VOLUME press (ATT)" },
  { a: "func",    r: [1194, 471, 1242, 491], label: "FUNC (function menu)" },
];

// the 1-6 preset row
for (let i = 0; i < 6; i++) {
  HOTSPOTS.push({
    a: "preset", v: i + 1,
    r: [499 + i * 105, 558, 499 + i * 105 + 88, 610],
    label: "PRESET " + (i + 1),
  });
}

let state = null;
const player = document.getElementById("player");
const canvas = document.getElementById("screen");
const ctx = canvas.getContext("2d");
let frames = [];
let frameIdx = 0;

// The real unit sits on its readout until you leave it alone, then cuts to the
// entertainment animation. Same behaviour here: any touch resets the clock.
const IDLE_MS = Number(new URLSearchParams(location.search).get("idle")) > 0
  ? Number(new URLSearchParams(location.search).get("idle")) * 1000
  : 10000;          // 10s untouched and the panel goes to the saver
let lastTouch = Date.now();
let lastPhoneLevel = null;
let saverFrames = [];
let clipMode = null;
function touched() { lastTouch = Date.now(); }
["pointerdown", "wheel", "keydown", "touchstart"].forEach(
  (ev) => document.addEventListener(ev, touched, { passive: true, capture: true }));
let hotVisible = false;

/* ---------------- layout ---------------- */
const IMG_W = 1575, IMG_H = 519;   // deck_crop.png

function layout() {
  const stage = document.getElementById("stage");
  const wrap = document.getElementById("deckWrap");
  const img = document.getElementById("deck");
  const W = stage.clientWidth, H = stage.clientHeight;
  const trayOut = !!(state && state.changer && state.changer.open);

  // Fit the faceplate to the FULL width of the screen, and give whatever height is
  // left to the changer bay. The unit is ~3.1:1, so on a phone this is the only way
  // to fill the screen without cutting the knobs or the OPEN key.
  // the radio always keeps the full width — the bay lives in the strip the 3:1
  // faceplate cannot use on a phone-shaped screen
  const reserve = 84;
  const scale = Math.min((W - 10) / IMG_W, (H - reserve) / IMG_H);
  const deckW = IMG_W * scale, deckH = IMG_H * scale;
  img.style.width = deckW + "px";
  img.style.height = deckH + "px";
  const top = 4;
  wrap.style.top = top + "px";

  const root = document.documentElement;
  const bandH = Math.max(0, H - top - deckH - 6);
  const disc = Math.round(Math.min(deckH * 0.62, bandH * 0.80));
  const cs = Math.round(Math.min(bandH * 0.86, W / 4.6));
  root.style.setProperty("--disc", disc + "px");
  root.style.setProperty("--case", cs + "px");
  root.style.setProperty("--gap", Math.round(cs * 0.64) + "px");
  const binder = document.getElementById("binder");
  if (binder) binder.style.top = Math.round(top + deckH - 4) + "px";

  const p = document.getElementById("panel");
  const PX = 1600, PY = 893;   // coordinates below are in original photo space
  p.style.left = ((PANEL.x1 * PX - CROP.x) * scale) + "px";
  p.style.top = ((PANEL.y1 * PY - CROP.y) * scale) + "px";
  p.style.width = ((PANEL.x2 - PANEL.x1) * PX * scale) + "px";
  p.style.height = ((PANEL.y2 - PANEL.y1) * PY * scale) + "px";
  p.style.transformOrigin = "top left";

  const hs = document.getElementById("hotspots");
  hs.innerHTML = "";
  for (const h of HOTSPOTS) {
    const d = document.createElement("div");
    d.className = "hot";
    const [x1, y1, x2, y2] = h.r;
    d.style.left = ((x1 - CROP.x) * scale) + "px";
    d.style.top = ((y1 - CROP.y) * scale) + "px";
    d.style.width = ((x2 - x1) * scale) + "px";
    d.style.height = ((y2 - y1) * scale) + "px";
    d.title = h.label;
    d.onclick = () => send(h.a, h.v);
    if (h.a === "source") {
      d.style.touchAction = "none";
      // press = change source, hold = power down, exactly like the deck's SRC/OFF key
      d.__pressAt = 0;
      d.addEventListener("pointerdown", () => {
        d.__pressAt = Date.now();
        d.__held = false;
        d.__hold = setTimeout(() => {
          d.__held = true;
          send("power");
          if (navigator.vibrate) navigator.vibrate(40);
        }, 900);
      });
      d.addEventListener("pointerup", () => {
        clearTimeout(d.__hold);
        if (!d.__held) send("source");
        d.__held = false;
      });
      d.onclick = () => {};
    }
    hs.appendChild(d);
  }
  hs.id = hotVisible ? "hints" : "hotspots";
}

/* ---------------- server ---------------- */
let holdTimer = null, pressTimer = null;
function startHold(action) {
  stopHold();
  send(action);
  holdTimer = setInterval(() => send(action), 140);
}
function stopHold() { if (holdTimer) { clearInterval(holdTimer); holdTimer = null; } }

let lastPowerAt = 0;
function pushVolume() {
  const bridge = (typeof window.AndroidAudio !== "undefined") ? window.AndroidAudio : null;
  if (!bridge || !state) return;
  try { bridge.setLevel(state.muted ? 0 : state.volume, 62); } catch (e) {}
}

async function send(action, value) {
  if (action === "power") {
    // a touch can deliver two clicks; without this the deck powers off then straight back on
    if (Date.now() - lastPowerAt < 700) return;
    lastPowerAt = Date.now();
  }
  if (state && state.power === false && !["power", "power_hold"].includes(action)) {
    await send("power");            // any button wakes the deck first
    await new Promise(r => setTimeout(r, 350));
    state = Object.assign({}, state, { power: true });
  }
  const inMenu = state && state.ui && state.ui.open;
  const magOut = !!(state && state.changer && state.changer.open);
  const src = (state && state.source) || "Library";
  // on a CD, the multi-control and display buttons are the disc transport;
  // in radio they tune. FUNCTION always opens the function menu.
  const cd = src === "CD";
  const map = {
    mc_up:    inMenu ? ["menu_move", -1] : (cd ? ["next", null] : ["seek", 1]),
    mc_down:  inMenu ? ["menu_move", 1]  : (cd ? ["prev", null] : ["seek", -1]),
    att:      ["att", null],
    power:    ["power", null],
    mc_left:  inMenu ? ["menu_move", -1] : (cd ? ["prev", null] : ["tune_down", null]),
    mc_right: inMenu ? ["menu_enter", null] : (cd ? ["next", null] : ["tune_up", null]),
    esc_btn:  ["esc", null],
    menu:     ["menu", null],
    func:     ["function_menu", null],
    audio_btn:["audio_menu", null],
    ent:      ["ent", null],
    sfeq:     ["eq", null],
    playpause: inMenu ? ["menu_enter", null] : ["playpause", null],
  };
  if (map[action]) [action, value] = map[action];
  try {
    const r = await fetch("/api/action", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action, value }),
    });
    const j = await r.json();
    if (j.ok) {
      state = j.state;
      if (["vol_up", "vol_down", "volume", "att"].includes(action)) pushVolume();
      render();
      pulse(action, value);
      if (["vol_up", "vol_down", "volume", "att", "eq"].includes(action)) {
        // drive the screen immediately so the meter is actually seen
        if (typeof drawScreen === "function") drawScreen();
        setTimeout(drawScreen, 900);
        setTimeout(drawScreen, 1800);
      }
    }
  } catch (e) { toast("deck offline"); }
}

async function loadState() {
  const r = await fetch("/api/state");
  state = await r.json();
  render();
}

/* ---------------- rendering ---------------- */
const CREDITS = [
  ["h1", "PIONEER DEH-P7600MP"],
  ["sub", "MOSFET 50W x 4  \u00b7  OEL DISPLAY"],
  ["gap", ""],
  ["line", "A simulator, built from the manual"],
  ["gap", ""],
  ["role", "IDEA, EARS & FIELD TESTING", "mods-deck project"],
  ["role", "VIBE CODED WITH", "Blossom Folker"],
  ["gap", ""],
  ["small", "RADIO DIRECTORY   radio-browser.info"],
  ["small", "GTA DIALS         GTARadio.net"],
  ["small", "MUSIC LIBRARY     Your own music server"],
  ["small", "CHANGER ART       the albums themselves"],
  ["gap", ""],
  ["line", "No metal. No cropping. No French talk."],
  ["gap", ""],
  ["sub", "thanks for listening"],
  ["gap", ""],
  ["small", "power off, then press any key"],
  ["gap", ""],
];

function creditsHTML() {
  return CREDITS.map(([kind, a, b]) => {
    if (kind === "gap") return '<div class="cr-gap"></div>';
    if (kind === "h1") return `<div class="cr-h1">${a}</div>`;
    if (kind === "sub") return `<div class="cr-sub">${a}</div>`;
    if (kind === "line") return `<div class="cr-line">${a}</div>`;
    if (kind === "small") return `<div class="cr-small">${a}</div>`;
    return `<div class="cr-role"><span>${a}</span><b>${b}</b></div>`;
  }).join("");
}

function renderCredits() {
  const el = document.getElementById("credits");
  if (!el) return;
  el.classList.remove("on");
  return;
  const off = state.power === false;
  el.classList.toggle("on", off);
  if (off) {
    const roll = el.querySelector(".roll");
    if (!roll.dataset.built) {
      roll.innerHTML = creditsHTML();
      roll.dataset.built = "1";
    }
  } else {
    const roll = el.querySelector(".roll");
    if (roll) { roll.classList.remove("run"); void roll.offsetWidth; roll.dataset.built = ""; roll.innerHTML = ""; }
  }
}

function render() {
  if (!state) return;
  renderCredits();
  // the deck is sized to the space the tray leaves, so re-fit on every state change
  if (typeof layout === "function") layout();
  const wrap = document.getElementById("deckWrap");
  if (wrap) wrap.classList.toggle("poweroff", state.power === false);
  renderBinder();
  applyAudio();
  if (!document.__audioTapped) {
    document.__audioTapped = true;
    const kick = () => { if (state && state.playing) player.play().catch(() => {}); };
    ["pointerdown", "keydown"].forEach(ev => document.addEventListener(ev, kick, { once: false }));
  }
}

/* ---------- the CD changer: a stack of discs, label side up, in a crescent ---------- */
let changerView = { start: 0, hover: -1, spin: 0 };

function flipChanger(step) {
  const discs = (state.changer && state.changer.discs) || [];
  const perPage = 5;
  if (!discs.length) return false;
  const max = Math.max(0, discs.length - perPage);
  const next = Math.min(max, Math.max(0, changerView.start + step));
  if (next === changerView.start) return false;
  changerView.start = next;
  renderBinder();
  return true;
}

// wheel, drag and arrow keys all fan the discs, only while the tray is out
function changerWheel(e) {
  if (!(state && state.changer && state.changer.open)) return false;
  const raw = e.deltaY || e.deltaX;
  const step = (Math.abs(raw) > 240 ? 2 : 1) * (raw > 0 ? 1 : -1);
  if (!flipChanger(step)) return false;
  e.preventDefault();
  return true;
}


/* the moment the changer takes a disc: it lifts out of its bay and slides into the deck */
function liftAndLoad(bayEl, slot) {
  if (bayEl) {
    bayEl.classList.add("out");
    const ghost = bayEl.cloneNode(true);
    ghost.className = "mbay ghost";
    ghost.style.left = bayEl.style.left;
    bayEl.parentNode.appendChild(ghost);
    setTimeout(() => ghost.remove(), 700);
  }
  // close the face first, then the changer reports the disc as in
  setTimeout(() => send("eject"), 360);
  setTimeout(() => send("load", slot), 640);
}

function renderBinder() {
  const pages = document.getElementById("pages");
  pages.innerHTML = "";
  const ch = state.changer || {};
  ch.stateLoaded = ch.loaded || null;
  const discs = ch.discs || [];
  const open = false;   // no tray any more: the bay always carries the EQ panel

  if (!open) {
    // tray shut: the bay still fills the bottom of the screen, so the faceplate can
    // use the full width and nothing looks cropped
    const bay = document.createElement("div");
    bay.className = "bay";
    // no changer, no equalizer: the deck stands alone under the faceplate
    return;
    const loaded = ch.loaded ? (discs.find(d => d.slot === ch.loaded) || null) : null;
    bay.innerHTML = loaded
      ? '<span class="bay-label">CHANGER</span><span class="bay-disc">CD ' + loaded.slot +
        " \u00b7 " + loaded.album + " \u2014 " + loaded.artist +
        '</span><span class="bay-hint">OPEN to change disc</span>'
      : '<span class="bay-label">CHANGER</span><span class="bay-disc">no disc loaded</span>' +
        '<span class="bay-hint">OPEN to load a CD</span>';
    pages.appendChild(bay);
    return;
  }

  // ---- the six-disc magazine: a real cartridge, discs lift out of their bays ----
  const mag = document.createElement("div");
  mag.className = "mag";
  pages.appendChild(mag);

  const body = document.createElement("img");
  body.className = "magbody";
  body.src = "assets/magazine.png";
  mag.appendChild(body);

  const sel = Math.min(Math.max(0, changerView.start), Math.max(0, discs.length - 1));

  discs.slice(0, 6).forEach((d, i) => {
    const mbay = document.createElement("div");
    mbay.className = "mbay" + (i === sel ? " sel" : "") + (ch.stateLoaded === d.slot ? " in" : "");
    // bay centres measured off magazine.png (1440x480): x = 140 + i*230, y = 280
    mbay.style.left = ((140 + i * 230) / 1440 * 100) + "%";
    mbay.title = `DISC ${i + 1} \u2014 ${d.artist} \u2013 ${d.album}`;

    const art = document.createElement("img");
    art.className = "discface";
    art.src = d.cover || `assets/discs/disc${d.slot}.jpg`;
    mbay.appendChild(art);

    mbay.addEventListener("click", () => {
      changerView.start = i;
      liftAndLoad(mbay, d.slot);
    });
    mag.appendChild(mbay);
  });

  const cap = document.createElement("div");
  cap.className = "changer-caption";
  const f = discs[sel];
  cap.innerHTML = f ? `<b>DISC ${sel + 1}</b> <span>${f.album} \u2014 ${f.artist}</span>` : "";
  pages.appendChild(cap);




}

function applyAudio() {
  const t = state.track || {};
  const tunerUrl = state.source === "Tuner" ? (state.stream || "") : "";
  const wanted = tunerUrl || t.stream;
  if (wanted && player.src !== wanted) player.src = wanted;
  if (state.muted !== player.muted) player.muted = !!state.muted;
  // the knob drives the phone's media volume itself, so the element always plays at full
  const bridge = (typeof window.AndroidAudio !== "undefined") ? window.AndroidAudio : null;
  if (bridge && player.volume !== 1) player.volume = 1;   // the knob owns the stream, not the element
  if (state.playing && wanted) { if (!bridge) player.volume = state.muted ? 0 : state.volume / 62; player.play().catch(() => {}); }
  else if (state.playing && !wanted) { /* nothing tuned yet */ }
  else if (!state.playing) { try { player.pause(); } catch (e) {} }
}

function escapeHtml(s) {
  return (s || "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

/* ---------------- the OEL screen ---------------- */
function drawScreen() {
  const mode = state && state.power === false ? "off" : (state ? state.mode : "bgv1");
  ctx.fillStyle = "#02060b"; ctx.fillRect(0, 0, 256, 64);

  // powered down: the little screen rolls the credits, the way a deck shows its demo text
  if (state && state.power === false) {
    const LINES = [
      "PIONEER", "DEH-P7600MP", "SIMULATOR  v1.0", "",
      "A DECK BUILT FROM", "THE ORIGINAL MANUAL", "",
      "CONCEIVED BY", "MODS-DECK", "",
      "VIBE CODED WITH", "BLOSSOM FOLKER", "",
      "DECEMBER 2026", "",
      "ORIGINAL WORK", "UI / CHANGER / LOGIC", "",
      "(C) 2026 MODS-DECK", "ALL RIGHTS RESERVED", "",
      "PIONEER AND DEH ARE", "TRADEMARKS OF PIONEER CORP", "UNAFFILIATED TRIBUTE", "",
      "THANKS FOR LISTENING", "", "",
    ];
    ctx.shadowBlur = 1;           // keep the credit text crisp
    const LH = 10;
    const total = LINES.length * LH + 64;
    const t = (Date.now() / 55) % total;
    ctx.textAlign = "center"; ctx.textBaseline = "top";
    LINES.forEach((ln, i) => {
      const y = 64 - t + i * LH;
      if (y < -10 || y > 66) return;
      const head = i <= 2;
      ctx.font = head ? "bold 9px monospace" : "8px monospace";
      ctx.fillStyle = head ? "#bdeaff" : (ln === "" ? "#02060b" : "#5fb6dd");
      if (ln) ctx.fillText(ln, 128, y);
    });
    return;
  }
  ctx.shadowColor = "rgba(79,195,255,.85)"; ctx.shadowBlur = 3;

  // idle: the panel goes to the animation, the way the deck did when left alone
  const idle = Date.now() - lastTouch > IDLE_MS
            && !(state && state.ui && state.ui.open);
  if (idle && (saverFrames.length ? saverFrames : frames).length) {
    const clip = saverFrames.length ? saverFrames : frames;
    const fr = clip[frameIdx % clip.length];
    if (fr) {
      ctx.imageSmoothingEnabled = false;
      ctx.drawImage(fr, 0, 0, 256, 64);
      frameIdx++;
    }
    return;
  }

  if (mode === "off") return;

  // --- menu overlay: FUNCTION / AUDIO / ENTERTAINMENT lists, as on the deck ---
  const ui = state && state.ui;
  if (ui && ui.open) {
    ctx.fillStyle = "#7fd4ff";
    ctx.font = "bold 9px monospace";
    ctx.textAlign = "left"; ctx.textBaseline = "top";
    const title = ui.menu === "function" ? "FUNCTION" : ui.menu.toUpperCase();
    ctx.fillText(title, 4, 2);
    const rows = 4;
    const start = Math.max(0, Math.min(ui.cursor - 1, ui.items.length - rows));
    for (let i = 0; i < rows && start + i < ui.items.length; i++) {
      const idx = start + i;
      const y = 14 + i * 12;
      const sel = idx === ui.cursor;
      if (sel) { ctx.fillStyle = "#12405a"; ctx.fillRect(0, y - 2, 256, 12); }
      ctx.fillStyle = sel ? "#d8f4ff" : "#3f9dc4";
      ctx.fillText((sel ? "\u25b6 " : "  ") + ui.items[idx].slice(0, 25), 4, y);
    }
    ctx.fillStyle = "#2b6c8c";
    ctx.textAlign = "right";
    ctx.fillText(ui.cursor + 1 + "/" + ui.items.length, 252, 2);
    return;
  }

  // --- CD player screen: track number, elapsed / total time, scrolling title ---
  if (state.source === "CD" && state.cd && state.cd.loaded) {
    const c = state.cd;
    const el = player && !player.paused ? player.currentTime : 0;
    const dur = c.duration || 0;
    const mmss = (v) => `${String(Math.floor(v / 60)).padStart(2, "0")}:${String(Math.floor(v % 60)).padStart(2, "0")}`;
    ctx.fillStyle = "#7fd4ff"; ctx.font = "bold 9px monospace"; ctx.textBaseline = "top";
    ctx.textAlign = "left";
    ctx.fillText(`TRACK ${String(c.track).padStart(2, "0")}/${String(c.total).padStart(2, "0")}`, 4, 3);
    ctx.textAlign = "right";
    ctx.fillText(`${mmss(el)}/${mmss(dur)}`, 252, 3);
    // progress bar across the panel, the way the deck drew its CD line
    ctx.fillStyle = "#123a52"; ctx.fillRect(4, 16, 248, 3);
    ctx.fillStyle = "#8fe0ff"; ctx.fillRect(4, 16, dur ? Math.min(248, 248 * el / dur) : 0, 3);
    ctx.textAlign = "left"; ctx.fillStyle = "#d8f4ff"; ctx.font = "bold 10px monospace";
    const title = (c.title || "").replace(/\s*\(Remastered\)|\s*\[Remastered\]/i, "").trim();
    const room = 30;
    if (title.length <= room) {
      ctx.fillText(title, 4, 24);          // fits: printed once, no scrolling
    } else {
      const pad = "   \u2022   ";
      const cycle = title.length + pad.length;
      const off = !player.paused ? Math.floor(el * 4) % cycle : 0;
      const strip = title + pad + title;
      ctx.fillText(strip.slice(off, off + room), 4, 24);
    }
    ctx.fillStyle = "#57a5c9"; ctx.font = "9px monospace";
    ctx.fillText(`${c.artist} \u2014 ${c.album}`.slice(0, 44), 4, 40);
    return;
  }

  // --- transient overlays, exactly how the deck shows "VOL 40" / "BAL/FAD" ---
  const now = Date.now();
  const ov = state && state.overlay;
  if (ov && ov.until > now && !(state.ui && state.ui.open)) {
    const label = ov.kind === "volume" ? "VOLUME"
                : ov.kind === "fader" ? (ov.axis || "BALANCE / FADER")
                : ov.kind === "eq" ? (ov.name || "EQUALIZER")
                : ov.kind.toUpperCase();
    ctx.fillStyle = "#7fd4ff"; ctx.font = "bold 9px monospace";
    ctx.textAlign = "left"; ctx.textBaseline = "top";
    ctx.fillText(label, 4, 3);

    if (ov.kind === "volume") {
      // the server sends text, the phone's own keys send value: accept either
      const num = (ov.value !== undefined && ov.value !== null) ? Number(ov.value) : Number(ov.text);
      const v = Math.max(0, Math.min(62, isNaN(num) ? 0 : num));
      const n = Math.round(v / 62 * 24);
      ctx.textAlign = "right";
      ctx.fillText(v === 0 ? "MIN" : (v >= 62 ? "MAX" : String(v)), 252, 3);
      ctx.fillStyle = "#1d4d68";
      for (let i = 0; i < 24; i++) ctx.fillRect(6 + i * 10, 22, 8, 30);
      ctx.fillStyle = "#8fe0ff";
      for (let i = 0; i < n; i++) {
        const h = 8 + i * (22 / 24);
        ctx.fillRect(6 + i * 10, 52 - h, 8, h);
      }
      return;
    }
    // balance / fader: a cross with a dot, as the deck draws its position page
    if (ov.kind === "fader") {
      const cx = 128, cy = 40;
      ctx.strokeStyle = "#2f7ea3"; ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(40, cy); ctx.lineTo(216, cy); ctx.moveTo(cx, 14); ctx.lineTo(cx, 60); ctx.stroke();
      ctx.fillStyle = "#a8ecff";
      ctx.beginPath(); ctx.arc(cx + (ov.balance || 0) * 1.6, cy - (ov.fader || 0) * 0.7, 3, 0, 7); ctx.fill();
      ctx.textAlign = "center"; ctx.fillStyle = "#3f9dc4"; ctx.font = "8px monospace";
      ctx.fillText("L", 34, 36); ctx.fillText("R", 222, 36);
      ctx.fillText("F", cx - 4, 4); ctx.fillText("R", cx - 4, 58);
      return;
    }
    ctx.fillStyle = "#d8f4ff"; ctx.font = "bold 12px monospace"; ctx.textAlign = "center";
    ctx.fillText(String(ov.text || ""), 128, 26);
    return;
  }

  // --- tuner RDS screen: station, band, distance, bitrate, tuning bar ---
  // animation modes: bgv/bgp/movie run their own clip and own the whole panel, exactly
  // as the unit did - the readout does not show through underneath
  if (frames.length && !(state && state.ui && state.ui.open)) {
    const fr = frames[frameIdx % frames.length];
    ctx.imageSmoothingEnabled = false;
    if (fr) ctx.drawImage(fr, 0, 0, 256, 64);
    frameIdx++;
    return;
  }
  if (state && state.source === "Tuner") {
    const tu = state.tuner || {};
    const st = tu.station;
    ctx.fillStyle = "#7fd4ff";
    ctx.font = "bold 11px monospace";
    ctx.textAlign = "left"; ctx.textBaseline = "top";
    const g = state.gps || {};
    const gpsTxt = g.fix ? `GPS ${g.lat.toFixed(2)},${g.lon.toFixed(2)}` : `GPS ${g.sats || 0} sats`;
    // short top line: band, place, and a compact position/fix readout
    // the unit prints band and preset number, the station in its own line, then the type
    const presetNo = (state.preset || (tu.index !== undefined ? tu.index + 1 : null));
    const top = `${tu.band || "FM1"}  ${presetNo ? "P" + presetNo : ""}`.trim();
    ctx.fillText(top.slice(0, 22), 4, 3);
    ctx.textAlign = "right";
    ctx.fillStyle = "#7fd4ff";                       // ST lights when a stereo stream is tuned
    ctx.fillText(st ? "ST" : "", 252, 3);
    ctx.textAlign = "left";
    if (st) {
      ctx.font = "bold 13px monospace";
      ctx.fillText((st.name || "").slice(0, 26), 4, 18);
      ctx.font = "9px monospace";
      ctx.fillStyle = "#4fc3ff";
      const sub = `${st.state || st.note || ""}`.replace(/\s+/g, " ").trim();
      ctx.fillText(sub.slice(0, 30), 4, 36);
    } else {
      ctx.fillText("tuning...", 4, 22);
    }
    // signal bars
    for (let i = 0; i < 12; i++) {
      const on = i < 4 + ((tu.index || 0) % 8);
      ctx.fillStyle = on ? "#7fd4ff" : "#12303f";
      ctx.fillRect(196 + i * 5, 40 - i, 3, i + 6);
    }
    return;
  }

  if (mode === "eclk") {
    const d = new Date();
    const hh = String(d.getHours()).padStart(2, "0");
    const mm = String(d.getMinutes()).padStart(2, "0");
    const ss = String(d.getSeconds()).padStart(2, "0");
    ctx.fillStyle = "#7fd4ff";
    ctx.font = "bold 28px monospace";
    ctx.textAlign = "center"; ctx.textBaseline = "middle";
    ctx.fillText(`${hh}:${mm}`, 128, 26);
    ctx.font = "12px monospace";
    ctx.fillText(`${ss}`, 128, 50);
    return;
  }

  if (mode.startsWith("sa") || mode.startsWith("level")) {
    const bars = 32;
    for (let i = 0; i < bars; i++) {
      const v = 0.5 + 0.5 * Math.sin(Date.now() / 220 + i * 0.55) * (0.4 + 0.6 * Math.random());
      const h = Math.max(2, Math.floor(v * 56));
      ctx.fillStyle = i % 3 === 0 ? "#9fe6ff" : "#4fc3ff";
      ctx.fillRect(i * 8, 64 - h, 6, h);
    }
    return;
  }


  // now-playing overlay strip
  const t = state && state.track ? state.track : null;
  const loaded = state && state.disc !== null;
  if (t && t.title && loaded && t.title !== "No disc") {
    ctx.fillStyle = "rgba(2,6,11,.78)";
    ctx.fillRect(0, 46, 256, 18);
    ctx.fillStyle = "#bfe9ff";
    ctx.font = "9px monospace";
    ctx.textAlign = "left"; ctx.textBaseline = "middle";
    const label = `${t.title} — ${t.artist}`.slice(0, 44);
    ctx.fillText(label, 4, 55);
  }
}

/* ---------------- effects ---------------- */
function pulse(action, value) {
  if (action === "disc") {
    const el = document.getElementById("disc");
    el.classList.add("show");
    el.style.transition = "none";
    el.style.left = "50%"; el.style.top = window.innerHeight - 260 + "px";
    requestAnimationFrame(() => {
      el.style.transition = "all .55s cubic-bezier(.2,.8,.2,1)";
      el.style.left = "50%";
      el.style.top = "26%";
      el.style.transform = "scale(.55)";
      setTimeout(() => { el.classList.remove("show"); el.style.transform = ""; }, 700);
    });
    toast("LOADING DISC " + value);
  } else if (action === "eject") {
    // the tray opening is the feedback; no debug toast
  } else if (action === "mode") {
    toast("DISPLAY: " + state.mode.toUpperCase());
  } else if (action === "preset") {
    toast("PRESET " + value);
  } else if (action === "source") {
    toast("SOURCE: " + state.source.toUpperCase());
  }
}

let toastTimer = null;
function toast(msg) {
  let el = document.getElementById("toast");
  if (!el) {
    el = document.createElement("div");
    el.id = "toast";
    el.className = "toast";
    document.body.appendChild(el);
  }
  el.textContent = msg;
  el.classList.add("on");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("on"), 1400);
}


/* ---------------- operation manual ---------------- */
const MANUAL = [
  ["h3", "Before you start"],
  ["p", "This is a working simulator of the Pioneer DEH-P7600MP head unit, rebuilt from the original operation manual. The faceplate, the buttons, the OEL display and the six-disc changer all behave the way the paper manual describes."],
  ["p", "It is our own build: not a skin, not a mock-up. Pioneer and DEH are trademarks of Pioneer Corporation; this is an unaffiliated tribute."],
  ["h3", "1  Controls and displays"],
  ["kv", "VOLUME", "turn up/down (tap the top or bottom of the knob, or scroll over it)"],
  ["kv", "VOLUME press", "attenuate (ATT) the sound to about one tenth"],
  ["kv", "SRC / OFF", "tap changes the source; hold powers the unit off and rolls the credits"],
  ["kv", "MULTI-CONTROL", "press for the menus; left/right/up/down to move, tune or skip"],
  ["kv", "FUNCTION", "function list for the current source"],
  ["kv", "AUDIO", "position, balance, EQ curve and the other sound settings"],
  ["kv", "EQ / SFEQ", "step through the equaliser and source-level curves"],
  ["kv", "TEXT", "clock, disc title or station text"],
  ["kv", "DISP / SCRL", "display brightness (FULL, PART, OFF) and scrolling titles"],
  ["kv", "BAND / ESC", "FM1 \u2192 FM2 \u2192 FM3 \u2192 AM \u2192 GTA; ESC backs out of a menu"],
  ["kv", "1 - 6", "preset stations, or disc 1-6 in the magazine"],
  ["kv", "OPEN", "drops the face and shows the changer"],
  ["h3", "2  Power and source"],
  ["p", "Tap SRC/OFF to step Tuner \u2192 CD \u2192 AUX. Hold it to shut the deck down: the faceplate dims and the little screen rolls the credits. Any press brings it back."],
  ["h3", "3  Tuner"],
  ["p", "FM1 holds the local presets, FM2 the rock dial, FM3 news and talk, AM the talk and music band, and GTA the in-game dials of GTA IV and III. MULTI-CONTROL left/right tunes through the band; presets 1-6 recall a stored station."],
  ["p", "The screen shows the band, the station note, the bitrate and a signal bar. Stations stream over the internet; the dial itself is stored in the app."],
  ["h3", "4  Playing your own music"],
  ["p", "There is no disc mechanism in this build, because the deck plays MP3s straight off the phone. MULTI-CONTROL left and right step the tracks, the panel shows track number, elapsed and total time, a progress bar and the title, exactly as the CD player did."],
  ["kv", "next / prev", "MULTI-CONTROL right or left (or the arrow keys)"],
  ["kv", "SCAN", "plays a track at random"],
  ["h3", "5  Display and entertainment"],
  ["p", "DISP steps the panel through FULL, PART and OFF. The entertainment list (MULTI-CONTROL \u2192 ENTERTAINMENT) holds the old backgrounds and patterns, from BGV1 to the clock."],
  ["p", "Setup lives at <a href=\"/setup.html\" style=\"color:#2f7d32;font-weight:bold\">/setup.html \u2014 presets and music server</a>. Saved on this device; nothing leaves it."],
  ["h3", "6  Function and audio menus"],
  ["p", "FUNCTION gives the per-source actions: BSM memory, local seek, seek mode and the preset list, which really recalls a station. AUDIO holds the sound settings; on this build they show and store their values, but only volume, ATT and mute change the sound itself."],
  ["h3", "7  Graphic equalizer"],
  ["p", "Below the deck sits the graphic-equalizer face, in the space the changer used to fill: twelve sliders, a spectrum window and the badge. The sliders are the setting display."],
  ["h3", "8  Using this app"],
  ["p", "Everything is one screen: the faceplate at full width, the changer bay underneath. Tap any printed button; the ones that need a hold say so. MANUAL (top right) opens this page, and tapping it again closes it."],
  ["kv", "Version", "1.7.6, built December 2026"],
  ["kv", "Conceived by", "the mods-deck project"],
  ["kv", "Vibe coded with", "Blossom Folker"],
  ["kv", "Rights", "\u00a9 2026 the mods-deck project contributors."],
];

function manualHTML() {
  const body = MANUAL.map(([k, a, b]) => {
    if (k === "h3") return `<h3>${a}</h3>`;
    if (k === "p") return `<p>${a}</p>`;
    return `<div class="kv"><b>${a}</b><span>${b}</span></div>`;
  }).join("");
  return `<div class="sheet"><span class="m-close">CLOSE \u2715</span>
    <div class="m-model">OPERATION MANUAL</div>
    <div class="m-title">Multi-CD control high power CD/MP3/WMA player with FM/AM tuner</div>
    <div class="m-rule"></div>
    ${body}
    <div class="m-foot">MODS \u00b7 MOSFET OEL DECK SIMULATOR \u00b7 v1.7.0 \u00b7 an unaffiliated tribute</div>
  </div>`;
}

function wireManual() {
  const btn = document.getElementById("manBtn");
  const box = document.getElementById("manual");
  if (!btn || !box) return;
  btn.addEventListener("click", () => {
    if (!box.dataset.built) { box.innerHTML = manualHTML(); box.dataset.built = "1"; }
    box.classList.add("on");
  });
  box.addEventListener("click", (e) => {
    if (e.target.closest(".m-close") || e.target === box) box.classList.remove("on");
  });
}


/* ---------------- the floating telemetry line: speed and weather ---------------- */
const WX = { temp: null, text: "", at: 0, lat: 0.0, lon: 0.0 };

function wxWord(c) {
  if (c === 0) return "CLEAR";
  if (c <= 3) return "PARTLY CLOUDY";
  if (c === 45 || c === 48) return "FOG";
  if (c >= 51 && c <= 57) return "DRIZZLE";
  if (c >= 61 && c <= 67) return "RAIN";
  if (c >= 71 && c <= 77) return "SNOW";
  if (c >= 80 && c <= 82) return "SHOWERS";
  if (c >= 85 && c <= 86) return "SNOW SHOWERS";
  if (c >= 95) return "THUNDER";
  return "\u2014";
}

function readTel() {
  let raw = "";
  try { if (window.AndroidTel && window.AndroidTel.tel) raw = String(window.AndroidTel.tel() || ""); } catch (e) {}
  const out = { mph: null, lat: WX.lat, lon: WX.lon, fix: false };
  if (raw) {
    const a = raw.split(",");
    if (a.length === 3) {
      const la = parseFloat(a[0]), lo = parseFloat(a[1]);
      if (!isNaN(la) && !isNaN(lo) && la !== 0) { out.lat = la; out.lon = lo; out.fix = true; }
      out.mph = parseInt(a[2], 10) || 0;
    }
  }
  return out;
}

async function refreshWeather(lat, lon) {
  if (Date.now() - WX.at < 600000) return;
  try {
    const u = `https://api.open-meteo.com/v1/forecast?latitude=${lat.toFixed(3)}&longitude=${lon.toFixed(3)}` +
              `&current=temperature_2m,weather_code&temperature_unit=fahrenheit`;
    const r = await fetch(u, { cache: "no-store" });
    const j = await r.json();
    WX.temp = Math.round(j.current.temperature_2m);
    WX.text = wxWord(j.current.weather_code);
    WX.at = Date.now();
  } catch (e) { /* offline: keep the last reading */ }
}

function drawTel() {
  let el = document.getElementById("tel");
  if (!el) {
    el = document.createElement("div");
    el.id = "tel";
    document.body.appendChild(el);
  }
  const t = readTel();
  const speed = t.mph === null ? "--" : String(t.mph).padStart(2, "0");
  const temp = WX.temp === null ? "--" : String(WX.temp);
  el.innerHTML =
    `<span class="t-item"><b>${speed}</b> MPH</span>` +
    `<span class="t-dot">\u00b7</span>` +
    `<span class="t-item"><b>${temp}</b>\u00b0F</span>` +
    `<span class="t-dot">\u00b7</span>` +
    `<span class="t-item t-wx">${WX.text || "WEATHER"}</span>` +
    (state && state.power === false ? "" : "");
}

function startTelemetry() {
  drawTel();
  setInterval(() => {
    const t = readTel();
    refreshWeather(t.lat, t.lon);
    drawTel();
  }, 1500);
}


/* Load one clip into a frame array. The panel asks for the set by mode name, so switching
   mode in the ENTERTAINMENT list is just another call to this. */
async function loadClip(mode, target) {
  let set = "frames_" + mode, count = 0;
  try {
    const meta = await (await fetch("/api/frames?mode=" + encodeURIComponent(mode))).json();
    set = meta.set || set;
    count = meta.count || 0;
  } catch (e) { return; }
  if (!count) { target.length = 0; return; }   // a readout mode clears the last clip
  const tint = document.createElement("canvas");
  tint.width = 256; tint.height = 64;
  const tctx = tint.getContext("2d");
  target.length = 0;
  await Promise.all(Array.from({ length: count }, (_, i) => new Promise(res => {
    const img = new Image();
    img.onload = () => {
      // pixel art in, pixel art out: no smoothing, quantised to the panel's few blue levels
      tctx.imageSmoothingEnabled = false;
      tctx.clearRect(0, 0, 256, 64);
      tctx.drawImage(img, 0, 0, 256, 64);
      const d = tctx.getImageData(0, 0, 256, 64);
      const px = d.data;
      for (let k = 0; k < px.length; k += 4) {
        const v = (px[k] * 0.3 + px[k + 1] * 0.59 + px[k + 2] * 0.11);
        const norm = Math.min(255, v * 1.25);
        px[k] = Math.min(255, norm * 0.32);
        px[k + 1] = Math.min(255, norm * 0.78);
        px[k + 2] = Math.min(255, norm * 1.0 + 26);   // the glow V1 had
      }
      tctx.putImageData(d, 0, 0);
      const out = document.createElement("canvas");
      out.width = 256; out.height = 64;
      const octx = out.getContext("2d");
      octx.imageSmoothingEnabled = false;
      octx.drawImage(tint, 0, 0);
      target[i] = out;
      res();
    };
    img.onerror = res;
    img.src = `assets/${set}/f${String(i).padStart(4, "0")}.png`;
  })));
}

/* ---------------- boot ---------------- */
async function boot() {
  // Load the state first: the frame set depends on state.mode, and asking for the
  // clip before the state exists always fell back to the default set, which meant
  // the entertainment modes drew nothing at all.
  await loadState();
  // The decoded art is greyscale; the deck's panel was one colour. Map every
  // frame's luminance to the OEL blue once, at load, instead of tinting per draw.
  const tintCanvas = document.createElement("canvas");
  tintCanvas.width = 256; tintCanvas.height = 64;
  const tctx = tintCanvas.getContext("2d");
  await loadClip((state && state.mode) || "bgv1", frames);
  if (!(state && state.mode === "movie1")) await loadClip("movie1", saverFrames);
  layout();
  wireManual();
  startTelemetry();
  // the station/CD is already running on the server: pick it up without a click
  if (state && state.playing && state.stream) {
    document.addEventListener("pointerdown", () => { player.play().catch(() => {}); }, { once: true });
  }
  setInterval(drawScreen, 60);
  setInterval(async () => {
    // always resync: while a stream plays the server is still the truth for volume,
    // mute and which station is tuned. Track position is never written from here,
    // so this cannot make the readout jump.
    try {
      const j = await (await fetch("/api/state")).json();
      state = j;
      if (state.mode !== clipMode) {           // a new entertainment entry: pull its clip
        clipMode = state.mode;
        if (state.mode !== "movie1") await loadClip(state.mode, frames);
      }
      render();
      applyAudio();
    } catch (e) {}
    // the phone's own volume keys move the media stream; let the deck's screen follow them
    if (window.AndroidAudio && window.AndroidAudio.getLevel) {
      try {
        const lvl = window.AndroidAudio.getLevel(62);
        // Only a CHANGE means the phone's keys were used. Comparing the phone's level
        // against the deck's own volume re-armed this overlay on every poll, because the
        // two scales never agree - the screen then sat on VOLUME forever.
        if (lastPhoneLevel === null) {
          lastPhoneLevel = lvl;
        } else if (lvl !== lastPhoneLevel) {
          lastPhoneLevel = lvl;
          state.volume = lvl;
          state.overlay = { kind: "volume", value: lvl, text: String(lvl), until: Date.now() + 1800 };
          send("volume", lvl);                // keep the deck's own scale in step
          drawScreen();
        }
      } catch (e) {}
    }
  }, 1200);
}

window.addEventListener("resize", layout);
window.addEventListener("keydown", e => {
  if (e.code === "Space") { e.preventDefault(); send("playpause"); }
  else if (e.key === "ArrowRight") {
    if (!(state && state.changer && state.changer.open && flipChanger(1))) send("next");
  }
  else if (e.key === "s" || e.key === "S") send("source");
  else if (e.key === "ArrowLeft") {
    if (!(state && state.changer && state.changer.open && flipChanger(-1))) send("prev");
  }
  else if (e.key === "e" || e.key === "E") send("eject");
  else if (e.key === "s" || e.key === "S") send("source");
  else if (e.key === "d" || e.key === "D") send("mode");
  else if (e.key === "h" || e.key === "H") { hotVisible = !hotVisible; layout(); }
  else if (/^[1-6]$/.test(e.key)) {
    const n = Number(e.key);
    if (e.shiftKey) send("store_preset", n); else send("tune_preset", n);
  }
  else if (e.key === "b" || e.key === "B") send("band");
  else if (e.key === "ArrowUp") send("seek", 1);
  else if (e.key === "ArrowDown") send("seek", -1);
});
player.addEventListener("ended", () => send("next"));

// a horizontal drag across the tray fans the stack, the way you'd riffle discs
(() => {
  let dragX = null, moved = 0;
  document.addEventListener("pointerdown", (e) => {
    if (!(state && state.changer && state.changer.open)) return;
    if (!e.target.closest("#binder")) return;
    dragX = e.clientX; moved = 0;
  });
  document.addEventListener("pointermove", (e) => {
    if (dragX === null) return;
    const d = e.clientX - dragX;
    if (Math.abs(d) > 60) { flipChanger(d < 0 ? 1 : -1); dragX = e.clientX; moved++; }
  });
  document.addEventListener("pointerup", () => { dragX = null; });
})();

// if a station refuses to play (dead URL, HLS), say so on the screen and skip on
let playTries = 0;
player.addEventListener("error", () => {
  if (!player.src) return;
  if (playTries++ < 2) { toast("stream failed - trying next"); setTimeout(() => send("next"), 900); }
  else { toast("stream failed"); playTries = 0; }
});
player.addEventListener("playing", () => { playTries = 0; });

// a radio stream can stall (dead Icecast edge, Bluetooth hiccup). Nudge it back.
setInterval(() => {
  if (!state || !state.playing || !state.stream) return;
  if (player.paused) player.play().catch(() => {});
  else if (player.readyState === 0) { try { player.load(); player.play().catch(() => {}); } catch (e) {} }
}, 8000);

function stepVolume(delta) {
  const v = (state ? state.volume : 40) + delta;
  send("volume", Math.max(0, Math.min(62, v)));
}

// turning the volume knob with the wheel, and clicking it for ATT
window.addEventListener("wheel", (e) => {
  const knob = [...document.querySelectorAll('.hot')].find(h => h.title.startsWith('VOLUME'));
  const overKnob = knob && (() => {
    const r = knob.getBoundingClientRect();
    return e.clientX >= r.left && e.clientX <= r.right && e.clientY >= r.top && e.clientY <= r.bottom;
  })();
  if (overKnob) { e.preventDefault(); stepVolume(e.deltaY < 0 ? 2 : -2); return; }
  if (changerWheel(e)) return;
}, { passive: false });

boot();
