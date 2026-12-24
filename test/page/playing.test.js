// @ts-check
/* The Playing tab: the phone first, the house after it, and what Android withholds. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { cutOff, inKitchen, onPhone, pause, start, steered } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

test("this phone's card is drawn before the network has answered", async () => {
  const page = await app.open({ lan: 3000, here: onPhone, full: inKitchen });
  await page.waitForSelector("#stage img", { timeout: 2000 });
  assert.match(await page.textContent("#now"), /This device/);
  await page.waitForSelector("#zone", { state: "visible", timeout: 5000 });
  assert.match(await page.textContent("#now"), /This device/, "the house does not take the card over");
  assert.deepEqual(page.faults, []);
});

test("a record this phone plays on a speaker is drawn at once, and the speaker named when it answers", async () => {
  const speaker = { ...onPhone, zone: { uid: "upnp:w", name: "WiiM", source: "UPnP" }, source: "UPnP" };
  const page = await app.open({ lan: 1500, here: steered, full: speaker });
  const card = await page.waitForSelector("#stage img", { timeout: 1400 });
  assert.equal(await page.textContent("#now"), "", "no room is made up meanwhile");
  await page.waitForFunction(() => document.getElementById("now")?.textContent === "Playing in WiiM · via UPnP");
  assert.ok(await card.evaluate((/** @type {Element} */ img) => img.isConnected), "and the card is not drawn again for it");
  assert.equal(app.asked.filter((a) => a.startsWith("GET /api/similar?fast")).length, 1);
  assert.deepEqual(page.faults, []);
});

test("nothing yet is waited on until the house has been searched", async () => {
  const page = await app.open({ async answer(_, u) {
    if (u.pathname === "/api/zones") {
      const found = u.searchParams.has("found");
      if (found) await pause(600);
      return { json: { zones: found ? [onPhone.zone, inKitchen.zone] : [], searching: !found, selected: null } };
    }
    if (u.pathname !== "/api/now-playing") return undefined;
    if (!u.searchParams.has("found")) return { json: { playing: false, settled: false, reason: "No players found" } };
    await pause(600);
    return { json: inKitchen };
  } });
  await pause(300);
  assert.match(await page.textContent("#stage"), /Looking for what’s playing/, "it does not say that nothing is there");
  await page.waitForSelector("#stage img");
  assert.match(await page.textContent("#now"), /Kitchen/);
  await page.waitForSelector("#zone", { state: "visible" });
  assert.deepEqual(app.asked.filter((a) => a.includes("now-playing")),
    ["GET /api/now-playing?here=1", "GET /api/now-playing?", "GET /api/now-playing?found=1"]);
});

test("Refresh leaves the card up until there is another, and searches once", async () => {
  const page = await app.open({ here: onPhone });
  await page.waitForSelector("#similar a");
  const old = await page.$("#stage img");
  app.asked.length = 0;
  app.set({ lan: 700, full: inKitchen });
  await page.click("#refresh");
  await pause(400);
  assert.ok(await old.evaluate((/** @type {Element} */ img) => img.isConnected), "the card is still there");
  assert.ok(await page.isDisabled("#refresh"));
  await page.waitForSelector('#stage img[alt="Share card for Spiderland by Slint"]');
  assert.match(await page.textContent("#now"), /Kitchen/);
  await page.waitForSelector("#similar a");
  assert.deepEqual(app.asked.filter((a) => a.includes("refresh=1")).sort(),
    ["GET /api/now-playing?refresh=1", "GET /api/zones?refresh=1"]);

  app.set({ full: { playing: false, settled: true, reason: "Nothing is playing." } });
  await page.click("#refresh");
  await page.waitForFunction(() => document.getElementById("stage")?.textContent === "Nothing is playing.");
  assert.ok(!(await page.isVisible("#similar")), "nothing is left of the last card");
  assert.equal(await page.textContent("#now"), "");
});

test("the list of rooms is left alone when it has not changed", async () => {
  const page = await app.open({ here: onPhone });
  await page.waitForSelector("#zone", { state: "visible" });
  const row = await page.$("#zone option >> nth=1");
  await page.click("#refresh");
  await page.waitForFunction(() => !(/** @type {HTMLButtonElement} */ (document.getElementById("refresh")).disabled));
  await pause(200);
  assert.ok(await row.evaluate((/** @type {Element} */ option) => option.isConnected));
});

test("a room that is picked is the room that is shown", async () => {
  const page = await app.open({ here: onPhone, full: inKitchen });
  await page.waitForSelector("#zone", { state: "visible" });
  await page.selectOption("#zone", "sonos:k");
  await page.waitForFunction(() => document.getElementById("now")?.textContent?.includes("Kitchen"));
  assert.ok(app.asked.some((a) => a.includes("/api/now-playing?zone=sonos")), app.asked.join("\n"));
});

test("choosing Whatever's playing is a choice, whatever room the server remembers", async () => {
  const remembered = (/** @type {string} */ _, /** @type {URL} */ u) => u.pathname === "/api/zones"
    ? { json: { selected: "sonos:k", zones: [onPhone.zone, inKitchen.zone] } } : undefined;
  const page = await app.open({ full: inKitchen, answer: remembered });
  await page.waitForSelector("#stage img");
  assert.equal(await page.inputValue("#zone"), "sonos:k", "a new page starts from it");
  await page.selectOption("#zone", "");
  await page.waitForSelector("#stage img");
  assert.equal(await page.inputValue("#zone"), "");
  const last = app.asked.filter((a) => a.includes("/api/now-playing")).pop();
  assert.ok(!last?.includes("zone="), last);
});

test("several rooms playing are a choice, and a tile is that room", async () => {
  const rooms = [
    { uid: "sonos:k", name: "Kitchen <b>", playing: true, source: "Sonos", album: "Spiderland", art: "/api/art?u=x" },
    { uid: "roon:s", name: "Study", playing: true, source: "Roon", album: "Goo" },
    { uid: "sonos:h", name: "Hall", playing: false, source: "Sonos" }
  ];
  const page = await app.open({
    full: { choose: true, rooms },
    answer: (_, u) => u.searchParams.get("zone") === "sonos:k" ? { json: inKitchen } : undefined
  });
  await page.waitForSelector(".room-grid");
  assert.equal(await page.locator(".room").count(), 2);
  assert.match(await page.textContent(".room-idle"), /Hall.*not playing.*Sonos/);
  assert.match(await page.textContent(".room-name"), /Kitchen <b>/, "a room's name is text, never markup");
  assert.deepEqual(await cutOff(page), []);
  await page.click(".room >> nth=0");
  await page.waitForSelector("#stage > img");
  assert.equal(await page.inputValue("#zone"), "sonos:k");
});

test("nothing found offers the reason why", async () => {
  const page = await app.open({ full: { playing: false }, answer: (_, u) =>
    u.pathname === "/api/debug" ? { json: { advice: "Try this.", app: ["1.0.99"] } } : undefined });
  await page.click("text=Find my speakers");
  await page.waitForSelector(".diag");
  assert.match(await page.textContent(".diag"), /Try this\./);
});

test("refused by Android, the steps are shown and work", async () => {
  const refused = { here: { playing: false, grant: true }, lan: 2500,
    full: { playing: false, reason: "Android is not letting…", grant: true } };
  const page = await app.open(refused);
  await page.waitForSelector(".grant", { timeout: 2200 });
  await page.click("#grant-open");
  await page.click("#grant-restricted");
  assert.deepEqual(await page.evaluate(() => /** @type {any} */ (window).calls), ["access", "info"]);

  const comeBack = () => page.evaluate(() => /** @type {any} */ (window).shareCardReturned());
  await comeBack();
  await pause(300);
  assert.ok(await page.isVisible(".grant"), "still refused, so the steps stay");
  await page.click("#grant-check");
  await page.waitForFunction(() => document.getElementById("err")?.textContent?.includes("Not on yet"));

  app.set({ here: onPhone });
  await comeBack();
  await page.waitForSelector("#stage img");
  assert.equal(await page.textContent("#err"), "");
  const drawn = await page.getAttribute("#stage img", "src");
  await comeBack();
  await pause(300);
  assert.equal(await page.getAttribute("#stage img", "src"), drawn, "a card is never redrawn by coming back");
  assert.deepEqual(page.faults, []);
});

test("refused while another room plays, the card stays with a way to the steps", async () => {
  const page = await app.open({ here: { playing: false, grant: true }, full: { ...inKitchen, grant: true },
    on: ["spotify"] });
  await page.waitForSelector("#stage img");
  await pause(1400);
  assert.ok(await page.isVisible("#stage img"));
  assert.deepEqual(await cutOff(page), []);
  await page.click(".hint-go");
  assert.ok(await page.isVisible(".grant"));
  assert.ok(!(await page.isVisible("#links")));
  await page.click("#grant-back");
  await page.waitForSelector("#stage img");
});

test("a server that fails says so, and the page still works", async () => {
  const page = await app.open({ answer: (_, u) => u.pathname === "/api/now-playing"
    ? { status: 500, json: { error: "it broke" } } : undefined });
  await page.waitForFunction(() => document.getElementById("err")?.textContent === "it broke");
  await page.waitForFunction(() => !(/** @type {HTMLButtonElement} */ (document.getElementById("refresh")).disabled));
  assert.equal(await page.textContent("#stage"), "Could not build the card.");
  assert.ok(app.asked.includes("POST /api/log"), "and it is written to the log");
});
