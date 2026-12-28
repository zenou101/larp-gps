"use strict";
const $ = s => document.querySelector(s);
const esc = t => String(t ?? "").replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const ICONS = {
  phone: "M8 2.5h8a2 2 0 0 1 2 2v15a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-15a2 2 0 0 1 2-2zM10.5 18.5h3",
  pin: "M12 21s7-6.2 7-11.5A7 7 0 0 0 5 9.500C5 14.800 12 21 12 21zM12 12a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5z",
  link: "M5 12.500a10 10 0 0 1 14 0M8 15.700a5.600 5.600 0 0 1 8 0M12 19.200h.01M2.500 9.200a14 14 0 0 1 19 0",
  gear: "M4 7h10M18 7h2M4 17h2M10 17h10M16 9.500a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5zM8 19.500a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5z",
  play: "M8 5.500v13l10.500-6.500z", pause: "M9 5.500v13M15 5.500v13", stop: "M7 7h10v10H7z", file: "M6 3h8l4 4v14H6zM14 3v4h4"
};
const icon = n => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[n]}"/></svg>`;
// bg, bg2, surface, accent, deep, soft, on, ink, muted, line: the same colours as the Larp GPS apps.
const THEMES = {
  amethyst: ["#000000", "#101016", "#17131F", "#A855F7", "#7C3AED", "#C084FC", "#FFFFFF", "#F5F3FF", "#9994AA", "#30283D"],
  obsidian: ["#000000", "#0B0B0C", "#141416", "#C9CDD6", "#9CA3AF", "#E5E7EB", "#0A0A0C", "#F5F5F7", "#9A98A8", "#2A2A2E"],
  glacier: ["#000000", "#101016", "#121920", "#7DD3FC", "#38BDF8", "#BAE6FD", "#04131C", "#F5F5F7", "#9A98A8", "#243440"],
  emerald: ["#000000", "#0B110F", "#121A17", "#34D399", "#10B981", "#6EE7B7", "#03140E", "#F5F5F7", "#9A98A8", "#22332C"],
  crimson: ["#000000", "#101016", "#1B1215", "#DC2F4B", "#9F1239", "#FB7185", "#FFFFFF", "#F5F5F7", "#9A98A8", "#3A242A"],
  midnight: ["#070B17", "#0D1324", "#131B31", "#6C8CFF", "#4F6BE8", "#A5B8FF", "#FFFFFF", "#F5F5F7", "#9A98A8", "#26324F"],
  pearl: ["#F4F4F6", "#FFFFFF", "#FFFFFF", "#4B5563", "#374151", "#4B5563", "#FFFFFF", "#17171C", "#62626E", "#D9D9E0"]
};
const LIGHT_MAP = { "#08080C": "#F4F4F6", "#0D0F12": "#E9ECE7", "#0C1211": "#DFEBDD", "#151028": "#CBD9E6", "#121119": "#E4E4E9", "#1D1A27": "#D6D6DE", "#24212E": "#C9C9D1", "#1F1D28": "#FFFFFF", "#2E2A3D": "#FFFFFF", "#4C3575": "#B9BEC9", "#2A2733": "#C4C4CC", "#3B2F55": "#B4B4BE", "#77718A": "#55555F", "#6B5B95": "#51677A", "#B9B3CC": "#2E2E36", "#D6CFF0": "#17171C" };

let boot, map, st = null, tab = "phone", mode = "place", theme = "amethyst", lineRev = -1, busy = "";
let target = null, targetName = "", stops = [], road = null, roads = "routed-car", end = "stop", gpx = null, rate = 1, pace = 1.4, results = [], reset = "";
const pins = [];
let me = null;

async function call(name, ...args) {
  const r = await window.pywebview.api[name](...args);
  if (!r.ok && r.message) toast(r.message, true);
  return r;
}
let toastTimer;
function toast(text, bad = false) {
  const t = $("#toast"); t.textContent = text; t.className = bad ? "bad" : ""; t.hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.hidden = true, bad ? 8000 : 3500);
}
const km = m => m < 1000 ? `${Math.round(m)} m` : `${(m / 1000).toFixed(2)} km`;
const kmh = v => `${(v * 3.6).toFixed(v < 2.8 ? 1 : 0)} km/h`;
const clock = s => { s = Math.max(0, Math.round(s)); const h = s / 3600 | 0, m = s % 3600 / 60 | 0; return h ? `${h}h ${m}m` : m ? `${m}m ${s % 60}s` : `${s}s`; };
const LO = Math.log(.1), HI = Math.log(340);
const toSlider = v => Math.round((Math.log(v) - LO) / (HI - LO) * 1000), fromSlider = p => Math.exp(LO + p / 1000 * (HI - LO));
function metres(a, b) {
  const r = Math.PI / 180, h = Math.sin((b[0] - a[0]) * r / 2) ** 2 + Math.cos(a[0] * r) * Math.cos(b[0] * r) * Math.sin((b[1] - a[1]) * r / 2) ** 2;
  return 12742017.6 * Math.asin(Math.sqrt(Math.min(1, h)));
}
const long = l => l.slice(1).reduce((s, p, i) => s + metres(l[i], p), 0);

// Theme and map
function mix(a, b, t) {
  const n = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16)), x = n(a), y = n(b);
  return "#" + x.map((v, i) => Math.round(v * (1 - t) + y[i] * t).toString(16).padStart(2, "0")).join("");
}
function mapStyle() {
  const [bg, , , accent, deep] = THEMES[theme];
  const swap = theme === "pearl" ? LIGHT_MAP : { "#4C3575": mix(deep, bg, .5), "#151028": mix(accent, bg, .88), "#3B2F55": mix(accent, bg, .65), "#6B5B95": mix(accent, bg, .4), "#08080C": bg };
  return JSON.parse(boot.style.replace(/#[0-9A-Fa-f]{6}/g, c => swap[c.toUpperCase()] || c));
}
function applyTheme(name) {
  theme = THEMES[name] ? name : "amethyst";
  const names = ["bg", "bg2", "surface", "accent", "deep", "soft", "on", "ink", "muted", "line"], root = document.documentElement.style;
  THEMES[theme].forEach((v, i) => root.setProperty("--" + names[i], v));
  const light = theme === "pearl";
  root.setProperty("--glass", light ? "rgba(255,255,255,.82)" : "rgba(12,11,17,.78)");
  root.setProperty("--danger", light ? "#B91C1C" : "#F87171"); root.setProperty("--ok", light ? "#047857" : "#34D399"); root.setProperty("--warn", light ? "#92600A" : "#FBBF24");
  if (map) { map.setStyle(mapStyle()); map.once("styledata", drawLine); }
}
function startMap() {
  try {
    map = new maplibregl.Map({ container: "map", style: mapStyle(), center: [-40, 35], zoom: 2, attributionControl: false, padding: { left: 392 } });
  } catch { toast("The map could not start. Coordinates and GPX files still work.", true); return; }
  map.addControl(new maplibregl.AttributionControl({ compact: true, customAttribution: "OpenFreeMap © OpenMapTiles · Data © OpenStreetMap contributors" }), "top-right");
  map.on("load", drawLine);
  map.on("click", e => {
    const p = [+e.lngLat.wrap().lat.toFixed(6), +e.lngLat.wrap().lng.toFixed(6)];
    if (tab !== "move") return;
    if (mode === "place") choose(p);
    if (mode === "route") { stops.push(p); planRoad(); }
  });
}
function planned() { return mode === "route" ? road || stops : mode === "gpx" && gpx ? gpx.line : []; }
let shown = [];
function drawLine(line = shown) {
  if (!Array.isArray(line)) line = shown;
  shown = line;
  if (!map || !map.isStyleLoaded()) { map?.once("idle", () => drawLine()); return; }
  // Unwrapped, so a line across the 180th meridian is drawn the short way.
  let last = null;
  const c = line.map(p => { let x = p[1]; if (last !== null) { while (x - last > 180) x -= 360; while (x - last < -180) x += 360; } last = x; return [x, p[0]]; });
  const data = { type: "Feature", properties: {}, geometry: { type: "LineString", coordinates: c.length > 1 ? c : [] } };
  if (map.getSource("line")) { map.getSource("line").setData(data); }
  else {
    map.addSource("line", { type: "geojson", data });
    map.addLayer({ id: "glow", type: "line", source: "line", layout: { "line-cap": "round", "line-join": "round" }, paint: { "line-color": THEMES[theme][3], "line-width": 14, "line-opacity": .25, "line-blur": 8 } });
    map.addLayer({ id: "line", type: "line", source: "line", layout: { "line-cap": "round", "line-join": "round" }, paint: { "line-color": THEMES[theme][5], "line-width": 4.5 } });
  }
}
function drawPins() {
  pins.splice(0).forEach(p => p.remove());
  if (!map || tab !== "move") return;
  const list = mode === "place" ? target ? [[target, ""]] : [] : mode === "route" ? stops.map((p, i) => [p, String.fromCharCode(65 + i % 26)]) : [];
  for (const [p, label] of list) {
    const e = document.createElement("div"); e.innerHTML = `<div class="pin"><span>${label}</span></div>`;
    pins.push(new maplibregl.Marker({ element: e, anchor: "bottom" }).setLngLat([p[1], p[0]]).addTo(map));
  }
}
function fit(line) {
  if (!map || line.length < 2) return;
  const b = new maplibregl.LngLatBounds(); line.forEach(p => b.extend([p[1], p[0]]));
  map.fitBounds(b, { padding: { left: 60, right: 60, top: 60, bottom: 130 }, maxZoom: 16, duration: 700 });
}
function choose(p, name = "", fly = false) {
  target = p; targetName = name; results = []; drawPins(); render();
  if (fly && map) map.flyTo({ center: [p[1], p[0]], zoom: 15, duration: 1200 });
}
let planNo = 0;
async function planRoad() {
  const n = ++planNo; road = null; drawPins(); drawLine(planned()); render();
  if (stops.length < 2 || !roads) return;
  try {
    const r = await fetch(`https://routing.openstreetmap.de/${roads}/route/v1/driving/${stops.map(p => p[1] + "," + p[0]).join(";")}?overview=full&geometries=geojson`, { signal: AbortSignal.timeout(15000) });
    const line = (await r.json()).routes[0].geometry.coordinates.map(c => [c[1], c[0]]);
    if (n !== planNo) return;
    if (line.length > 1) road = line;
  } catch { if (n === planNo) toast("No road route was found. A straight line is used instead.", true); }
  if (n === planNo) { drawLine(planned()); render(); }
}
async function search(text) {
  const m = text.trim().match(/^\(?\s*([+-]?\d{1,3}(?:\.\d+)?)\s*[,;\s]\s*([+-]?\d{1,3}(?:\.\d+)?)\s*\)?$/);
  if (m) {
    if (Math.abs(m[1]) > 90 || Math.abs(m[2]) > 180) return toast("Latitude must be -90 to 90 and longitude -180 to 180.", true);
    return choose([+m[1], +m[2]], "", true);
  }
  if (!text.trim()) return;
  try {
    const r = await fetch("https://photon.komoot.io/api/?limit=5&q=" + encodeURIComponent(text), { signal: AbortSignal.timeout(12000) });
    results = (await r.json()).features.map(f => ({ p: [f.geometry.coordinates[1], f.geometry.coordinates[0]], name: f.properties.name || f.properties.street || "Place", more: [f.properties.city, f.properties.state, f.properties.country].filter(Boolean).join(", ") }));
    if (!results.length) toast("Nothing was found. Check the spelling or enter coordinates.");
  } catch { toast("The search is not reachable. Coordinates still work.", true); }
  render();
}

// Pages. `render` runs only when something it shows has changed, so typing is never interrupted.
const STEPS = [
  ["driver", "Windows can talk to iPhones", "Install Apple Devices from the Microsoft Store and open it once. Then come back here."],
  ["plug", "iPhone plugged in", "Use a data cable and unlock the iPhone."],
  ["trust", "iPhone trusts this PC", "Tap Trust on the iPhone and enter its passcode. Only do this on your own PC."],
  ["developer", "Developer Mode is on", "On the iPhone: Settings › Privacy & Security › Developer Mode. The iPhone restarts, then asks once more."],
  ["image", "Developer support is ready", "The first time, this downloads Apple's developer files and needs the internet."],
  ["location", "Location channel is open", "Keep the iPhone unlocked for a moment."]
];
function stepState(id) {
  if (id === "driver") return st.found.driver ? "ok" : "fail";
  if (id === "plug") return st.conn === "connected" || st.found.usb ? "ok" : "";
  if (id === "location") return st.steps.location || (st.steps.tunnel === "ok" ? "busy" : st.steps.tunnel) || "";
  return st.steps[id] || "";
}
function phonePage() {
  if (st.conn === "connected") return `<h1>iPhone connected</h1>
    <div class="card"><h2>iOS ${esc(st.ios)}</h2><p>Connected ${st.wireless ? "over Wi-Fi" : "by cable"}. Apps that use Apple's location service, such as Maps, get the place you choose here.</p>
    <button class="main" data-do="go-move">${icon("pin")}Choose a location</button><button data-do="disconnect">Disconnect and restore real location</button></div>
    ${st.wireless ? "" : `<div class="card"><h2>Use it without the cable</h2><p>${st.found.wireless ? "Wi-Fi is set up. Disconnect, unplug the cable, then choose Connect over Wi-Fi." : "Set up Wi-Fi once now. Later the iPhone only has to be on the same network and awake."}</p>
    ${st.found.wireless ? `<button class="link" data-do="forget-wifi">Remove Wi-Fi access</button>` : `<button data-do="wifi">${icon("link")}Set up Wi-Fi</button>`}</div>`}
    <p class="small">Check the result in Apple Maps on the iPhone. Bridge does not hide that the location is simulated, and apps may notice.</p>`;
  const working = st.conn === "connecting" || busy === "connect", lost = st.conn === "lost";
  let first = true;
  const steps = STEPS.map(([id, title, help]) => {
    const s = stepState(id), now = s !== "ok" && first; if (now) first = false;
    const extra = !now || working ? "" : id === "driver" ? `<p><button class="link" data-do="store">Open Microsoft Store</button></p>` : id === "developer" && s === "fail" ? `<p><button class="link" data-do="devmode">Show the Developer Mode switch on the iPhone</button></p>` : "";
    return `<div class="step ${s} ${now ? "now" : ""}"><span class="dot">${s === "ok" ? "✓" : s === "fail" ? "!" : ""}</span><b>${title}</b>${now ? `<p>${help}</p>${extra}` : ""}</div>`;
  }).join("");
  return `<h1>${lost ? "Reconnecting" : "Connect your iPhone"}</h1>
    ${lost ? `<p>${st.sim === "idle" ? "Waiting for the iPhone." : "The simulation is waiting and continues where it was."}</p>` : ""}
    <div class="card">${steps}</div>
    ${st.error && !working ? `<div class="card warn"><h2>${lost ? "Connection lost" : "Not connected"}</h2><p>${esc(st.error.message)}</p></div>` : ""}
    ${lost || working ? `<button data-do="disconnect">Cancel</button>` : `<button class="main" data-do="connect" ${st.found.usb ? "" : "disabled"}>${icon("phone")}Connect iPhone</button>
    ${st.found.wireless ? `<button data-do="connect-wifi">${icon("link")}Connect over Wi-Fi</button>` : ""}`}
    <p class="small">Needs iOS 17.4 or newer. Trusting a PC gives it access to data on the iPhone, so only use an iPhone and a PC that are yours.</p>`;
}
const chips = (list, value, name) => `<div class="chips" role="group">${list.map(([v, t]) => `<button data-set="${name}" data-v="${v}" aria-pressed="${v === value}">${t}</button>`).join("")}</div>`;
const speedRow = () => `<label class="small"><span id="paceText">Speed ${kmh(pace)}</span><input type="range" id="pace" min="0" max="1000" value="${toSlider(pace)}"></label>`;
const ENDS = [["stop", "Stop at end"], ["loop", "Restart"], ["pingPong", "Back and forth"]];
function movePage() {
  const off = st.conn === "connected" ? "" : "disabled";
  let body = "";
  if (mode === "place") body = `<input type="text" id="search" placeholder="Search or paste coordinates" aria-label="Search or paste coordinates">
    ${results.length ? `<div class="results">${results.map((r, i) => `<button data-do="result" data-v="${i}"><span><b>${esc(r.name)}</b><br><span class="small">${esc(r.more)}</span></span></button>`).join("")}</div>` : ""}
    <div class="card">${target ? `<h2>${esc(targetName || "Chosen place")}</h2><p>${target[0].toFixed(6)}, ${target[1].toFixed(6)}</p>` : "<h2>No place chosen</h2><p>Click the map, search, or paste coordinates.</p>"}
    <button class="main" data-do="place" ${target ? off : "disabled"}>${icon("play")}Set iPhone location</button></div>`;
  if (mode === "route") { const l = planned(); body = `<div class="card"><h2>${stops.length < 2 ? stops.length ? "Now click where it ends" : "Click the map where the route begins" : km(long(l))}</h2>
    ${stops.length > 1 ? `<p>${road ? "Follows the roads" : "Straight lines"} · about ${clock(long(l) / pace)}</p>` : `<p>Keep clicking to add more stops.</p>`}
    ${chips([["routed-car", "Car"], ["routed-bike", "Bike"], ["routed-foot", "Foot"], ["", "Straight"]], roads, "roads")}
    ${speedRow()}${chips(ENDS, end, "end")}
    <button class="main" data-do="route" ${stops.length > 1 ? off : "disabled"}>${icon("play")}Start route</button>
    ${stops.length ? `<div class="row"><button data-do="undo">Remove last stop</button><button data-do="clear">Clear</button></div>` : ""}</div>`; }
  if (mode === "gpx") body = `<div class="card">${gpx ? `<h2>${esc(gpx.name)}</h2><p>${gpx.count} points · ${km(gpx.length)}${gpx.duration ? ` · recorded over ${clock(gpx.duration)}` : " · no times in this file"}</p>
    ${gpx.count < 2 ? "" : gpx.duration ? chips([[.5, "Half speed"], [1, "As recorded"], [2, "2×"], [5, "5×"], [10, "10×"]], rate, "rate") : speedRow() + chips(ENDS, end, "end")}
    <button class="main" data-do="play" ${off}>${icon("play")}Play on iPhone</button><button data-do="open">Open another file</button>` : `<h2>Play a GPX file</h2><p>Files with times play exactly as they were recorded. Others play at the speed you choose. The files Larp GPS exports work too.</p><button class="main" data-do="open">${icon("file")}Open GPX file</button>`}</div>`;
  return `<h1>Move</h1>${chips([["place", "Place"], ["route", "Route"], ["gpx", "GPX file"]], mode, "mode")}
    ${off ? `<div class="card warn"><h2>No iPhone connected</h2><p>You can plan here. Connect the iPhone to start.</p><button data-do="go-phone">Connect iPhone</button></div>` : ""}${body}`;
}
function linkPage() {
  const p = st.phone;
  return `<h1>Phone control</h1>
    <div class="card"><div class="row"><div><h2>Control from Larp GPS</h2><p>Start places and routes, change speed and use the joystick from the iPhone app.</p></div><input type="checkbox" class="switch" id="control" ${p.on ? "checked" : ""} aria-label="Control from Larp GPS"></div></div>
    ${p.on ? `<button class="main" data-do="pair">${icon("link")}Pair an iPhone</button>
    ${p.phones.length ? `<div class="card">${p.phones.map(x => `<div class="row"><div><b>${esc(x.name)}</b><p class="small">${x.online ? "Connected now" : "Paired"}</p></div><button class="fit" data-do="forget" data-v="${esc(x.id)}">Remove</button></div>`).join("")}</div>` : ""}
    <p class="small">Windows may ask whether Bridge may use the network. Allow private networks only.</p>` : ""}
    <p class="small">The iPhone and this PC talk directly on your own network, encrypted, and only after pairing. Nothing goes through a server. While this is off, Bridge accepts no connections.</p>`;
}
function morePage() {
  return `<h1>Settings</h1><div class="card"><h2>Theme</h2><div class="swatches">${Object.entries(THEMES).map(([n, c]) => `<button data-do="theme" data-v="${n}" aria-pressed="${n === theme}"><i style="background:linear-gradient(135deg,${c[5]},${c[4]})"></i>${n[0].toUpperCase() + n.slice(1)}</button>`).join("")}</div></div>
    <div class="card"><h2>If the location stays wrong</h2><p>Reset asks iOS for the real location. If the iPhone cannot be reached, restarting it does the same.</p><button data-do="reset">Reset iPhone location</button></div>
    <div class="card"><h2>Diagnostics</h2><p>Contains versions and connection steps. No location, address or device number.</p><button data-do="diagnostics">Copy diagnostics</button></div>
    <div class="card"><h2>Privacy</h2><p>No account, tracking or history. Map areas go to openfreemap.org, searches to photon.komoot.io, and route stops to routing.openstreetmap.de. The first connection gets developer files from GitHub and has them signed by Apple.</p></div>
    <div class="card"><h2>About and open source</h2>${[["source", "View source code"], ["licence", "Software licences"], ["thirdparty", "Third-party acknowledgements"], ["bug", "Report an issue"], ["idea", "Suggest a feature"], ["contribute", "Contribute on GitHub"], ["privacy", "Privacy policy"]].map(([k, t]) => `<button class="link" data-do="web" data-v="${k}">${t}</button>`).join("")}</div>
    <p class="small">Larp GPS Bridge ${esc(boot.version)} is free software under the GNU GPL, version 3 or later, and comes without any warranty. It uses pymobiledevice3. Not affiliated with Apple.</p>`;
}
const TABS = [["phone", "phone", "iPhone"], ["move", "pin", "Move"], ["link", "link", "Phone control"], ["more", "gear", "Settings"]];
let lastHtml = "", lastTabs = "";
function render() {
  if (!st) return;
  const html = { phone: phonePage, move: movePage, link: linkPage, more: morePage }[tab]();
  if (html !== lastHtml) {
    const page = $("#page"), typed = $("#search")?.value, focus = document.activeElement?.id, top = page.scrollTop;
    lastHtml = html; page.innerHTML = html; page.scrollTop = top;
    if (typed && $("#search")) $("#search").value = typed;
    if (focus && $("#page #" + CSS.escape(focus))) $("#page #" + CSS.escape(focus)).focus();
    page.querySelectorAll("input[type=range]").forEach(fill);
  }
  const tabs = TABS.map(([id, i, t]) => `<button role="tab" data-tab="${id}" aria-selected="${id === tab}">${icon(i)}${t}</button>`).join("");
  if (tabs !== lastTabs) $("#tabs").innerHTML = lastTabs = tabs;
}
const fill = e => e.style.setProperty("--fill", e.value / 10 + "%");
function show(next) { tab = next; drawPins(); if (st.sim === "idle") drawLine(tab === "move" ? planned() : []); render(); }

function live() {
  const sim = st.sim, pill = $("#pill");
  const [text, cls] = st.conn === "lost" ? ["Reconnecting", "warn"] : st.conn === "connecting" ? ["Connecting", "busy"] : st.conn !== "connected" ? ["Not connected", ""] : sim === "active" ? ["Simulating", "ok"] : sim === "paused" ? ["Paused", "warn"] : ["Connected", "ok"];
  if (pill.textContent !== text) pill.textContent = text; pill.className = "pill " + cls;
  $("#transport").hidden = sim === "idle";
  $("#stick").hidden = sim === "idle" || st.conn !== "connected";
  if (sim !== "idle") {
    const p = st.progress, part = p ? p.total !== undefined ? p.done / p.total : p.clock / p.duration : 0;
    const what = { place: "Fixed place", route: "Route", track: "GPX file", area: "Wandering", joystick: "Joystick" }[st.mode];
    $("#nowTitle").textContent = st.name || what;
    $("#nowText").textContent = [st.conn === "lost" ? "Waiting for the iPhone" : sim === "paused" ? "Paused" : st.name ? what : "", `${st.lat.toFixed(5)}, ${st.lon.toFixed(5)}`, st.moving > 0 ? kmh(st.moving) : "", p ? p.total !== undefined ? `${km(p.done)} of ${km(p.total)}` : `${clock(p.clock)} of ${clock(p.duration)}` : "", st.source === "iphone" ? "from iPhone" : ""].filter(Boolean).join(" · ");
    document.querySelector(".bar").hidden = !p; $("#nowBar").style.width = part * 100 + "%";
    $("#speedBox").hidden = !["route", "area", "joystick"].includes(st.mode);
    if (document.activeElement !== $("#speed")) { $("#speed").value = toSlider(st.speed); $("#speedText").textContent = "Speed " + kmh(st.speed); fill($("#speed")); }
    $("#pause").hidden = st.mode === "place"; const i = sim === "paused" ? "play" : "pause";
    if ($("#pause").dataset.i !== i) { $("#pause").innerHTML = icon($("#pause").dataset.i = i); $("#pause").setAttribute("aria-label", i === "play" ? "Resume" : "Pause"); }
  }
  if (map) {
    if (sim === "idle") { me?.remove(); me = null; }
    else if (!me) {
      const e = document.createElement("div"); e.className = "me";
      me = new maplibregl.Marker({ element: e }).setLngLat([st.lon, st.lat]).addTo(map); glide = null;
      map.easeTo({ center: [st.lon, st.lat], zoom: Math.max(map.getZoom(), 14), duration: 900 });
    }
    if (me) glideTo(st.lat, st.lon);
  }
  if (st.line !== lineRev) {
    lineRev = st.line;
    if (sim !== "idle") window.pywebview.api.line().then(r => r.ok && drawLine(r.line)); else drawLine(tab === "move" ? planned() : []);
  }
  if (st.needsReset && st.conn !== "connected" && reset !== "told") { reset = "told"; toast("The iPhone may still show a simulated location. Connect it and Bridge resets it.", true); }
  if (!st.needsReset) reset = "";
}
let glide = null;
function glideTo(lat, lon) {
  if (glide && glide.lat === lat && glide.lon === lon) return;
  const from = me.getLngLat(), dx = ((lon - from.lng + 540) % 360) - 180, dy = lat - from.lat, t0 = performance.now(), g = glide = { lat, lon };
  const far = Math.abs(dx) + Math.abs(dy) > .05;
  (function frame(t) { if (g !== glide || !me) return; const k = far ? 1 : Math.min(1, Math.max(0, (t - t0) / 1000)); me.setLngLat([from.lng + dx * k, from.lat + dy * k]); if (k < 1) requestAnimationFrame(frame); })(t0);
}
let polling = false;
async function poll() {
  if (polling) return; polling = true;
  try { const r = await window.pywebview.api.state(); if (r.ok) { st = r; live(); render(); codeTick(); } } finally { polling = false; }
}

// Pairing window
function codeTick() {
  const c = $("#cover"); if (c.hidden) return;
  if (st.phone.codeLeft) { $("#left").textContent = `Works once, for ${clock(st.phone.codeLeft)} more.`; return; }
  const done = st.phone.phones.length > +c.dataset.n || st.phone.phones.some(p => !c.dataset.ids.includes(p.id));
  c.hidden = true; toast(done ? "iPhone paired." : "The code has expired. Make a new one.", !done);
}
async function pair() {
  const r = await call("new_code"); if (!r.ok) return;
  const c = $("#cover"); c.dataset.n = st.phone.phones.length; c.dataset.ids = st.phone.phones.map(p => p.id).join(" ");
  c.firstElementChild.innerHTML = `<h1>Pair your iPhone</h1><p>Open the Camera on the iPhone, point it at this code and tap the Larp GPS link. Both have to be on the same Wi-Fi.</p><img class="qr" alt="Pairing code" src="${r.qr}"><p class="small" id="left">Works once, for 5 minutes.</p><div class="row"><button data-do="copy-code">Copy link instead</button><button data-do="cancel-code">Cancel</button></div>`;
  c.dataset.text = r.text; st.phone.codeLeft = 300; c.hidden = false;
}
async function copy(text, done) { try { await navigator.clipboard.writeText(text); toast(done); } catch { toast("Windows did not allow copying.", true); } }

const DO = {
  "go-move": () => show("move"), "go-phone": () => show("phone"),
  connect: () => connect(false), "connect-wifi": () => connect(true),
  disconnect: () => call("disconnect"),
  store: () => call("store"), web: e => call("open_link", e.dataset.v),
  devmode: async () => { if ((await call("developer_mode")).ok) toast("The switch is now in Settings › Privacy & Security on the iPhone."); },
  wifi: async () => { toast("Setting up Wi-Fi. Keep the iPhone unlocked."); if ((await call("allow_wireless")).ok) toast("Wi-Fi is set up."); },
  "forget-wifi": () => call("forget_wireless"),
  result: e => { const r = results[+e.dataset.v]; choose(r.p, r.name, true); },
  place: () => call("command", "place", { lat: target[0], lon: target[1], name: targetName }),
  route: () => call("command", "route", { line: planned(), speed: pace, end, name: "Route" }),
  undo: () => { stops.pop(); planRoad(); }, clear: () => { stops = []; planRoad(); },
  open: async () => { const r = await call("open_gpx"); if (r.ok) { gpx = r; rate = 1; drawLine(planned()); fit(gpx.line); render(); } },
  play: () => call("play_gpx", gpx.name, rate, pace, end),
  pair, "cancel-code": () => { $("#cover").hidden = true; call("cancel_code"); },
  "copy-code": () => copy($("#cover").dataset.text, "Link copied. Paste it in Larp GPS › Settings › Whole iPhone."),
  forget: e => call("forget_phone", e.dataset.v),
  theme: e => { applyTheme(e.dataset.v); call("theme", theme); render(); },
  reset: async () => { if ((await call("command", "stop")).ok) toast(st.conn === "connected" ? "Reset sent. Check Apple Maps on the iPhone." : "Connect the iPhone, then reset."); },
  diagnostics: async () => copy((await call("diagnostics")).text, "Diagnostics copied.")
};
async function connect(wireless) {
  busy = "connect"; render();
  const r = await window.pywebview.api.connect(wireless); busy = "";
  if (r.ok && st?.conn !== "none") toast("iPhone connected."); await poll(); render();
}
document.addEventListener("click", async e => {
  const b = e.target.closest("button"); if (!b) return;
  if (b.dataset.tab) return show(b.dataset.tab);
  if (b.dataset.set) {
    const v = b.dataset.v;
    if (b.dataset.set === "mode") { mode = v; drawPins(); if (st.sim === "idle") drawLine(planned()); }
    if (b.dataset.set === "roads") { roads = v; pace = { "routed-car": 60, "routed-bike": 20, "routed-foot": 5 }[v] / 3.6 || pace; planRoad(); }
    if (b.dataset.set === "end") end = v;
    if (b.dataset.set === "rate") rate = +v;
    return render();
  }
  if (DO[b.dataset.do]) { b.disabled = true; try { await DO[b.dataset.do](b); } finally { b.disabled = false; lastHtml = ""; await poll(); render(); } }
});
document.addEventListener("input", e => {
  if (e.target.type === "range") fill(e.target);
  if (e.target.id === "pace") { pace = fromSlider(+e.target.value); $("#paceText").textContent = "Speed " + kmh(pace); }
  if (e.target.id === "speed") $("#speedText").textContent = "Speed " + kmh(fromSlider(+e.target.value));
});
document.addEventListener("change", async e => {
  if (e.target.id === "speed") { await call("command", "speed", { speed: fromSlider(+e.target.value) }); e.target.blur(); }
  if (e.target.id === "pace") render();
  if (e.target.id === "control") { await call("phone_control", e.target.checked); lastHtml = ""; await poll(); render(); }
});
document.addEventListener("keydown", e => { if (e.key === "Enter" && e.target.id === "search") search(e.target.value); });
$("#stop").innerHTML = icon("stop") + "Stop";
$("#stop").onclick = async () => { const r = await call("command", "stop"); if (r.ok) toast("Reset sent. Check in Apple Maps that your real location is back."); poll(); };
$("#pause").onclick = async () => { await call("command", st.sim === "paused" ? "resume" : "pause"); poll(); };

// Joystick: mouse, touch, or arrow keys
(() => {
  const pad = $("#stick"), knob = pad.firstElementChild, keys = new Set(); let x = 0, y = 0, timer = null;
  const send = () => { const t = Math.min(1, Math.hypot(x, y)); window.pywebview.api.command("stick", { heading: (Math.atan2(x, y) * 180 / Math.PI + 360) % 360, throttle: t > .15 ? t : 0 }); };
  const set = (a, b) => {
    const n = Math.max(1, Math.hypot(a, b)); x = a / n; y = b / n; knob.style.transform = `translate(${x * 41}px,${-y * 41}px)`;
    if ((x || y) && !timer) { send(); timer = setInterval(send, 300); }
    if (!x && !y && timer) { clearInterval(timer); timer = null; send(); }
  };
  const move = e => { const r = pad.getBoundingClientRect(); set((e.clientX - r.left - 66) / 41, -(e.clientY - r.top - 66) / 41); };
  pad.onpointerdown = e => { pad.setPointerCapture(e.pointerId); move(e); pad.onpointermove = move; };
  pad.onpointerup = pad.onpointercancel = () => { pad.onpointermove = null; set(0, 0); };
  const arrows = () => set(+keys.has("ArrowRight") - +keys.has("ArrowLeft"), +keys.has("ArrowUp") - +keys.has("ArrowDown"));
  addEventListener("keydown", e => { if (!e.key.startsWith("Arrow") || pad.hidden || e.target.matches("input,select,canvas")) return; e.preventDefault(); keys.add(e.key); arrows(); });
  addEventListener("keyup", e => { if (keys.delete(e.key)) arrows(); });
  addEventListener("blur", () => { keys.clear(); if (timer) set(0, 0); });
})();

async function begin() {
  boot = await window.pywebview.api.boot();
  applyTheme(boot.theme); startMap();
  if (boot.demo) document.body.insertAdjacentHTML("beforeend", `<div class="demo">Demo with a pretend iPhone</div>`);
  await poll(); setInterval(poll, 500);
}
if (window.pywebview?.api?.boot) begin(); else addEventListener("pywebviewready", begin, { once: true });
