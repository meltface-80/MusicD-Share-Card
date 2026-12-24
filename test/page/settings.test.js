// @ts-check
/* The settings screens, from the menu down. */
import assert from "node:assert/strict";
import fs from "node:fs";
import { after, before, test } from "node:test";
import { onPhone, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** @param {import("./support.js").House} house @param {string} row @param {any} [options] */
async function openScreen(house, row, options) {
  const page = await app.open({ here: onPhone, ...house }, options);
  await page.waitForSelector("#stage > img");
  await page.click("#settings");
  await page.click("#settings-" + row);
  return page;
}

test("the menu opens over a card that is still loading, and stays", async () => {
  const page = await app.open({ full: onPhone, lan: 300 });
  await page.click("#settings");
  await page.waitForSelector("#settings-updates");
  await page.waitForTimeout(1200);
  assert.ok(await page.isVisible("#settings-updates"));
  assert.match(await page.textContent(".set-foot"), /1\.0\.99/);
});

test("a switch is saved, and one refused goes back and says why", async () => {
  /** @type {string[]} */
  const saved = [];
  let pin = "";
  const page = await openScreen({
    on: ["spotify"], setup: { onDevice: false, mayConfigure: false, pin: null },
    answer(method, u, body) {
      if (method !== "POST" || u.pathname !== "/api/settings") return undefined;
      pin = u.searchParams.get("pin") || "";
      if (pin !== "4321") return { status: 403, json: { error: "That is not the PIN" } };
      saved.push(body);
      return { json: { services: [{ id: "spotify", name: "Spotify", enabled: false }] } };
    }
  }, "services");
  await page.click(".set-toggle >> nth=2");
  await page.waitForFunction(() => document.getElementById("err")?.textContent === "That is not the PIN");
  assert.ok(await page.isChecked('input[data-key="spotify"]'), "the switch is back where it was");
  await page.fill("#wh-pin", "4321");
  await page.click(".set-toggle >> nth=2");
  await page.waitForFunction(() => document.getElementById("err")?.textContent === "");
  assert.deepEqual(saved.map((s) => JSON.parse(s)), [{ services: { spotify: false } }]);
  await page.waitForFunction(() =>
    /** @type {HTMLInputElement} */ (document.getElementById("wh-pin"))?.value === "4321");
  await page.click(".set-toggle >> nth=0");
  await page.waitForTimeout(300);
  assert.equal(saved.length, 2, "the PIN is still there for the next switch");
});

test("a webhook is added with its picture, and removed", async () => {
  /** @type {string[]} */
  const sent = [];
  const page = await openScreen({ answer(method, u, body) {
    if (!u.pathname.startsWith("/api/webhooks") || method === "GET") return undefined;
    sent.push(`${method} ${u.pathname} ${body.slice(0, 21)}`);
    return { json: { ok: true, id: "7" } };
  } }, "webhooks");
  await page.click("#wh-add");
  assert.match(await page.textContent("#err"), /Paste the webhook URL/);
  await page.fill("#wh-name", "Now Playing");
  await page.fill("#wh-url", "https://discord.com/api/webhooks/1/x");
  const picture = fs.readFileSync(new URL("../../app/src/main/assets/web/icons/icon-192.png", import.meta.url));
  await page.setInputFiles("#wh-avatar", { name: "me.png", mimeType: "image/png", buffer: picture });
  await page.waitForSelector("text=Picture ready");
  await page.click("#wh-add");
  await page.waitForSelector("text=Choose a picture");
  await page.click(".wh-del");
  await page.waitForTimeout(200);
  assert.deepEqual(sent, ['POST /api/webhooks {"name":"Now Playing"', "POST /api/webhooks/7/avatar data:image/png;base64",
    "DELETE /api/webhooks/1 "]);
});

test("the diagnostics are drawn and saved as a text file through the app", async () => {
  const answer = (/** @type {string} */ _, /** @type {URL} */ u) => {
    if (u.pathname === "/api/debug") return { json: { advice: "All well", app: ["1.0.99 <x>"], zones: [] } };
    return u.pathname === "/api/log" ? { text: "the whole log\n" } : undefined;
  };
  const page = await openScreen({ answer }, "diagnostics");
  await page.waitForSelector(".diag");
  assert.match(await page.textContent(".diag"), /1\.0\.99 <x>/);
  await page.click("text=Save diagnostics file");
  await page.waitForSelector("text=Saved to Downloads");
  const saved = await page.evaluate(() => /** @type {any} */ (window).saved);
  assert.equal(saved.text, "the whole log\n");
  assert.match(saved.name, /^share-card-diagnostics-\d{4}-\d\d-\d\d-\d{6}\.txt$/);
  await page.evaluate(() => { /** @type {any} */ (window).saveProblem = "The phone is full"; });
  await page.click("#actions .primary");
  await page.waitForFunction(() => document.getElementById("err")?.textContent?.includes("The phone is full"));

  const browser = await openScreen({ answer }, "diagnostics", { shell: false });
  const download = browser.waitForEvent("download");
  await browser.click("text=Save diagnostics file");
  assert.match((await download).suggestedFilename(), /\.txt$/);
});

test("another device saves the diagnostics once it has the PIN", async () => {
  const page = await openScreen({
    setup: { onDevice: false, mayConfigure: false, pin: null },
    answer(_, u) {
      if (u.pathname === "/api/debug") return { json: { advice: "All well", zones: [] } };
      if (u.pathname !== "/api/log") return undefined;
      return u.searchParams.get("pin") === "4321" ? { text: "log" }
        : { status: 401, json: { error: "Enter the PIN" } };
    }
  }, "diagnostics", { shell: false });
  await page.click("text=Save diagnostics file");
  await page.waitForFunction(() => document.getElementById("err")?.textContent?.includes("Enter the PIN"));
  const download = page.waitForEvent("download");
  await page.fill("#wh-pin", "4321");
  await page.click("text=Save diagnostics file");
  await download;
});

test("the log can be saved when the report itself fails", async () => {
  const page = await openScreen({ answer: (_, u) => u.pathname === "/api/debug"
    ? { status: 500, json: { error: "no report" } }
    : u.pathname === "/api/log" ? { text: "log" } : undefined }, "diagnostics");
  await page.click("text=Save diagnostics file");
  await page.waitForSelector("text=Saved to Downloads");
});

/** @param {string} phase @param {any} [more] */
const update = (phase, more) => ({ json: { onDevice: true, current: "1.0.31", latest: "1.0.32",
  available: true, blocked: null, phase: { name: phase, error: null }, ...more } });

test("an update is found, downloaded and handed to Android from Settings", async () => {
  const steps = [update("downloading", { progress: 40 }), update("verifying"), update("installing")];
  let applied = false;
  const page = await openScreen({ answer(_, u) {
    if (u.pathname === "/api/update/apply") { applied = true; return update("downloading"); }
    if (!u.pathname.startsWith("/api/update/")) return undefined;
    return applied ? steps.shift() || update("installing") : update("idle");
  } }, "updates");
  await page.click("text=Update to 1.0.32");
  await page.waitForSelector("text=Downloading 1.0.32… 40%");
  await page.waitForSelector("text=Checking the download…");
  await page.waitForSelector("#update-says >> text=Android is asking you to confirm");
  assert.deepEqual(page.faults, []);
});

test("looking again says that it looked, and when", async () => {
  const page = await openScreen({}, "updates");
  await page.waitForSelector("#update-says >> text=/newest version. Checked at .*\\d:\\d\\d/");
  const looks = () => app.asked.filter((a) => a.includes("/api/update/check")).length;
  const first = looks();
  await page.click("#update-check");
  await page.waitForSelector("#update-says >> text=Checked at");
  assert.equal(looks(), first + 1);
});

test("an update is not offered where it cannot be installed", async () => {
  const page = await openScreen({ answer: (_, u) => u.pathname.startsWith("/api/update/")
    ? update("idle", { onDevice: false }) : undefined }, "updates");
  await page.waitForSelector("text=Open Share Card on the phone");
  assert.equal(await page.locator("#update-install").count(), 0);
  assert.ok(!(await page.isVisible("#update")), "and the bar above the card stays away");
  assert.ok(!app.asked.some((a) => a.includes("/api/update/check")));
});

test("the bar above the card updates too, and a failure can be tried again", async () => {
  const page = await app.open({ here: onPhone, answer: (_, u) => {
    if (u.pathname === "/api/update/apply") return update("error", { phase: { name: "error", error: "The download failed" } });
    return u.pathname.startsWith("/api/update/") ? update("idle") : undefined;
  } });
  await page.waitForSelector("text=Version 1.0.32 is available.");
  await page.click(".update-go");
  await page.waitForSelector("#update >> text=The download failed");
  assert.equal(await page.textContent(".update-go"), "Try again");
});
