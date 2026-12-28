// Drives the real window in demo mode and saves screenshots.
// Usage: node tests/window.mjs <output folder> <program> [arguments...]
import { spawn } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync, existsSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import assert from "node:assert/strict";

const [out, program, ...args] = process.argv.slice(2), port = 9341;
mkdirSync(out, { recursive: true });
const data = mkdtempSync(join(tmpdir(), "bridge-"));
const app = spawn(program, [...args, "--demo", "--data", data], { env: { ...process.env, BRIDGE_TEST_PORT: String(port) }, stdio: "inherit" });
const exited = new Promise(r => app.on("exit", r));
let closing = false;
exited.then(code => { if (!closing) { console.error("FAILED: the program ended by itself with code", code); process.exit(1); } });
const sleep = ms => new Promise(r => setTimeout(r, ms));
let ws, n = 0; const waiting = new Map(), problems = [];
async function attach() {
  for (let i = 0; i < 120; i++) {
    try { const t = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find(t => t.type === "page" && t.url.includes("index.html")); if (t) return t.webSocketDebuggerUrl; } catch { }
    await sleep(500);
  }
  throw new Error("the window did not open");
}
const send = (method, params = {}) => new Promise(r => { waiting.set(++n, r); ws.send(JSON.stringify({ id: n, method, params })); });
async function js(expression) {
  const r = await send("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
  if (r.result?.exceptionDetails) throw new Error(JSON.stringify(r.result.exceptionDetails.exception?.description ?? r.result.exceptionDetails));
  return r.result?.result?.value;
}
async function until(expression, seconds = 15) {
  for (const stop = Date.now() + seconds * 1000; Date.now() < stop; await sleep(150)) if (await js(expression)) return;
  throw new Error("never became true: " + expression);
}
const click = what => js(`(()=>{const b=document.querySelector(${JSON.stringify(what)});if(!b||b.disabled)throw new Error("cannot click ${what.replace(/"/g, "'")}");b.click()})()`);
async function shot(name) { await sleep(900); const r = await send("Page.captureScreenshot", { format: "png" }); writeFileSync(join(out, name + ".png"), Buffer.from(r.result.data, "base64")); console.log("ok", name); }

try {
  ws = new WebSocket(await attach());
  await new Promise(r => ws.onopen = r);
  ws.onmessage = e => {
    const m = JSON.parse(e.data);
    if (m.id) { waiting.get(m.id)?.(m); waiting.delete(m.id); }
    if (m.method === "Runtime.exceptionThrown") problems.push(m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text);
    if (m.method === "Log.entryAdded" && m.params.entry.level === "error" && m.params.entry.source !== "network") problems.push(m.params.entry.text);
  };
  await send("Runtime.enable"); await send("Log.enable");
  await until(`document.querySelector("[data-do=connect]") && !document.querySelector("[data-do=connect]").disabled`, 30);
  await sleep(2500);
  await shot("1-connect");
  await click("[data-do=connect]");
  await until(`st.conn === "connected"`);
  await shot("2-connected");
  await click("[data-do=wifi]"); await until(`st.found.wireless === 1`);
  await click("[data-do=go-move]");
  await js(`search("51.500700, -0.124600")`); await until(`!!target`);
  await click("[data-do=place]");
  await until(`st.sim === "active" && st.mode === "place" && st.lat === 51.5007`);
  await sleep(2500); await shot("3-place");
  await js(`(()=>{const d={bubbles:true,key:"ArrowUp"};document.body.dispatchEvent(new KeyboardEvent("keydown",d))})()`);
  await until(`st.mode === "joystick" && st.lat > 51.5007`);
  await js(`document.body.dispatchEvent(new KeyboardEvent("keyup",{bubbles:true,key:"ArrowUp"}))`);
  await click("#stop"); await until(`st.sim === "idle"`);
  await click("[data-set=mode][data-v=route]"); await click('[data-set=roads][data-v=""]');
  await js(`stops=[[51.5007,-0.1246],[51.5033,-0.1196],[51.5081,-0.0759]]; pace=15; planRoad(); fit(stops)`);
  await click("[data-do=route]"); await until(`st.mode === "route" && st.progress.done > 20`);
  await shot("4-route");
  await click("#pause"); await until(`st.sim === "paused"`);
  const held = await js(`st.lat`); await sleep(1500); assert.equal(await js(`st.lat`), held);
  await click("#pause"); await until(`st.sim === "active"`); await click("#stop"); await until(`st.sim === "idle"`);
  await click("[data-set=mode][data-v=gpx]"); await shot("5-gpx");
  await click("[data-tab=link]"); await js(`document.querySelector("#control").click()`); await until(`st.phone.on`);
  await click("[data-do=pair]"); await until(`!document.querySelector("#cover").hidden`);
  assert.match(await js(`document.querySelector("#cover").dataset.text`), /^larpgps:\/\/bridge\?v=1&h=.+&p=\d+&f=[\w-]{43}&s=[\w-]{32}$/);
  await shot("6-pair"); await click("[data-do=cancel-code]"); await until(`st.phone.codeLeft === 0`);
  await js(`document.querySelector("#control").click()`); await until(`!st.phone.on`);
  await click("[data-tab=more]"); await shot("7-settings");
  await until(`document.querySelectorAll("[data-do=web]").length === 7`);
  await js(`document.querySelector("[data-do=web][data-v=privacy]").scrollIntoView({ block: "center" })`); await shot("7b-open-source");
  for (const t of ["pearl", "emerald"]) { await click(`[data-do=theme][data-v=${t}]`); await click("[data-tab=phone]"); await sleep(1500); await shot("8-" + t); await click("[data-tab=more]"); }
  // Close while simulating: the reset must be sent before the program ends.
  await js(`window.pywebview.api.command("place",{lat:1,lon:2})`); await until(`st.sim === "active" && st.needsReset === false`);
  await sleep(1200); assert.ok(existsSync(join(data, "reset-needed")));
  closing = true; js(`window.pywebview.api.test_close()`).catch(() => { });
  const code = await Promise.race([exited, sleep(25000).then(() => "still running")]);
  assert.equal(code, 0); assert.ok(!existsSync(join(data, "reset-needed")), "the reset was not sent on closing");
  console.log("ok closing resets"); assert.deepEqual(problems, []);
  console.log("window test passed");
} catch (e) { console.error("FAILED", e, problems); try { console.error(readFileSync(join(data, "bridge.log"), "utf8")); } catch { } closing = true; app.kill(); process.exit(1); }
process.exit(0);
