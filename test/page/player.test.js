// @ts-check
/* Spotify's buttons under the card, the players it can go to, and a record played now. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { inKitchen, onPhone, pause, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const R7 = { uid: "spotify:FiiO R7", name: "FiiO R7", source: "Spotify", canQueue: true, canPlay: true };
const onR7 = { ...onPhone, source: "Spotify", service: "spotify", zone: R7 };
const nextUp = { ...onR7, album: "Dusk" };
const DEVICES = [
  { id: "r", name: "FiiO R7", active: true }, { id: "k", name: "Kitchen", active: false },
  { id: "p", name: "Phone", active: false }
];

/** What there is to press while music plays, or is paused. @param {boolean} playing @param {any} [more] */
const controls = (playing, more) => ({
  shown: true, playing, device: "FiiO R7", why: null, changed: false, card: null, selected: null,
  said: "Playing on FiiO R7",
  buttons: ["previous", playing ? "pause" : "play", "next"].map((what) => ({ do: what, can: true })), ...more
});
/** @type {any} */
const NOTHING_ON = { ...controls(false), device: "", buttons: [{ do: "play", can: true }] };

/**
 * The card of what plays on the FiiO, over a server that answers `at.first` to the first question
 * and `at.press` to every command.
 * @param {any} [at] @param {import("./support.js").House} [house] @param {any} [options]
 */
async function openCard(at = {}, house = {}, options = {}) {
  /** @type {[string, any][]} */
  const sent = [];
  const said = { first: controls(true), press: controls(false), ...at };
  const page = await app.open({ full: onR7, ...house, async answer(method, u, body) {
    if (u.pathname === "/api/spotify/devices" && method === "GET") return { json: { devices: DEVICES } };
    if (!u.pathname.startsWith("/api/spotify/")) return house.answer?.(method, u, body);
    if (method === "GET") return { json: said.first };
    const what = JSON.parse(body);
    sent.push([u.pathname.slice("/api/spotify/".length), what]);
    const answer = typeof said.press === "function" ? await said.press(what) : said.press;
    return answer.json ? answer : { json: answer };
  } }, options);
  await page.waitForSelector("#stage > img");
  return { page, sent, said };
}

/** @param {any} page */
const drawn = (page) => page.$$eval("#player button",
  (/** @type {HTMLElement[]} */ all) => all.map((b) => b.getAttribute("aria-label")?.split(".")[0] || b.textContent));

test("the buttons are those the server names, and none when it names none", async () => {
  const { page } = await openCard({ first: controls(true, {
    buttons: [{ do: "previous", can: false }, { do: "pause", can: true }, { do: "next", can: true }]
  }) });
  await page.waitForSelector("#player .pause");
  assert.deepEqual(await drawn(page), ["Previous song", "Pause", "Next song", "Playing on FiiO R7"]);
  assert.equal(await page.isDisabled("#player .previous"), true);
  assert.ok(app.asked.some((line) => /player\?album=Ensoulment&artist=The\+The&service=spotify/.test(line)), app.asked.join());

  const kept = await openCard({ first: controls(true, { buttons: [], why: "Spotify does not let other apps control FiiO R7." }) });
  await kept.page.waitForSelector("text=Spotify does not let other apps control FiiO R7.");
  assert.deepEqual(await drawn(kept.page), ["Playing on FiiO R7"]);

  const none = await openCard({ first: { shown: false } });
  await none.page.waitForSelector("#similar a");
  assert.equal(await none.page.locator("#player button").count(), 0);
});

test("a press is seen at once, and goes back with the reason when it is refused", async () => {
  const { page, sent, said } = await openCard({ press: async () => { await pause(400); return controls(false); } });
  await page.click("#player .pause");
  assert.equal(await page.locator("#player .play").count(), 1, "before the answer");
  await page.waitForSelector("text=Last played in FiiO R7");
  assert.deepEqual(sent, [["player", { do: "pause", album: "Ensoulment", artist: "The The" }]]);

  said.press = { status: 400, json: { error: "Spotify only does this with Premium." } };
  await page.click("#player .play");
  await page.waitForSelector("text=Spotify only does this with Premium.");
  assert.equal(await page.locator("#player .play").count(), 1, "it is still paused");
});

test("a skip to another album draws that card, from the answer and without asking the house", async () => {
  const { page, said } = await openCard({ press: controls(true) });
  await page.waitForSelector("#similar a");
  await page.click("#player .next");
  await page.waitForFunction(() => document.querySelector("#player .pause"));
  assert.match(await page.getAttribute("#stage > img", "alt"), /Ensoulment/, "a song of the same album");

  app.asked.length = 0;
  said.press = controls(true, { changed: true, card: nextUp });
  await page.click("#player .next");
  await page.waitForSelector('#stage > img[alt*="Dusk"]');
  assert.deepEqual(app.asked.filter((line) => line.includes("now-playing")), []);
  await page.waitForSelector("#player .next");
});

test("with several presses only the last answer is drawn", async () => {
  let n = 0;
  const { page } = await openCard({ press: async () => {
    const mine = ++n;
    await pause(mine === 1 ? 500 : 50);
    return mine === 1 ? controls(true, { changed: true, card: nextUp }) : controls(true, { device: "Second" });
  } });
  await page.click("#player .next");
  await page.click("#player .next");
  await page.waitForSelector("text=Second");
  await page.waitForTimeout(700);
  assert.match(await page.getAttribute("#stage > img", "alt"), /Ensoulment/);
});

test("the music goes to another player, and the room's name and the picker go with it", async () => {
  const zones = { json: { selected: R7.uid, zones: [R7, inKitchen.zone] } };
  const { page, sent, said } = await openCard({ press: controls(true, { device: "Kitchen" }) },
    { answer: (_, u) => u.pathname === "/api/zones" ? zones : undefined });
  assert.equal(await page.inputValue("#zone"), R7.uid);
  await page.click("#player .on-device");
  await page.waitForSelector("#where button");
  assert.deepEqual(await page.locator("#where button").allTextContents(), ["Kitchen", "Phone"]);
  await page.click("#player .on-device");
  assert.equal(await page.locator("#where button").count(), 0, "a second tap puts the list away");
  await page.click("#player .on-device");
  await page.click("#where >> text=Kitchen");
  await page.waitForSelector("#now >> text=Playing in Kitchen · via Spotify");
  assert.deepEqual(sent, [["devices", { device: "k", album: "Ensoulment", artist: "The The" }]]);
  assert.equal(await page.inputValue("#zone"), "", "that room is not one of those switched on");
  assert.equal(await page.locator("#where button").count(), 0);

  said.press = { status: 400, json: { error: "Spotify is no longer open there." } };
  await page.click("#player .on-device");
  await page.click("#where >> text=Phone");
  await page.waitForSelector("text=Spotify is no longer open there.");
  assert.match(await page.textContent("#now"), /Kitchen/);
});

test("with nothing active, play asks where and goes on there", async () => {
  const { page, sent } = await openCard({ first: NOTHING_ON, press: (/** @type {any} */ what) =>
    what.device ? controls(true, { device: "Kitchen" }) : { choose: DEVICES.map((d) => ({ ...d, active: false })) } });
  await page.waitForSelector("text=Choose where to play");
  await page.click("#player .play");
  await page.waitForSelector("text=Where should it play?");
  assert.equal(await page.locator("#player .play").count(), 1, "nothing plays yet");
  await page.click("#where >> text=Kitchen");
  await page.waitForSelector("#now >> text=Playing in Kitchen");
  assert.deepEqual(sent.map(([path, { do: what, device }]) => [path, what, device]),
    [["player", "play", undefined], ["player", "play", "k"]]);
});

test("with nothing active, choosing the player is enough to go on there", async () => {
  const { page, sent } = await openCard({ first: NOTHING_ON, press: controls(true, { device: "Kitchen" }) });
  await page.click("text=Choose where to play");
  await page.click("#where >> text=Kitchen");
  await page.waitForSelector("#now >> text=Playing in Kitchen");
  assert.deepEqual(sent.map(([path, { do: what, device }]) => [path, what, device]), [["player", "play", "k"]]);
});

test("a suggestion is played from its own button, and still queued from its name", async () => {
  const { page, sent } = await openCard({ press: controls(true, { changed: true, card: nextUp }) },
    { answer: (_, u) => u.pathname === "/api/queue" ? { json: { queued: true, said: "Added to the end" } } : undefined });
  await page.click(".sim-queue");
  await page.waitForSelector("text=Added to the end");
  assert.deepEqual(sent, []);
  await page.click('[aria-label="Play Goo now"]');
  await page.waitForSelector('#stage > img[alt*="Dusk"]');
  assert.deepEqual(sent, [["play", { album: "Goo", artist: "Sonic Youth" }]]);
});

test("only a room that Spotify plays in offers to play a suggestion now", async () => {
  const roon = { ...onPhone, source: "Roon", zone: { uid: "roon:s", name: "Study", source: "Roon", canQueue: true, canPlay: false } };
  const { page } = await openCard({ first: { shown: false } }, { full: roon });
  await page.waitForSelector(".sim-queue");
  assert.equal(await page.locator(".sim-row button").count(), 0);
});

test("a Discover record is played now, once it is known where, and Discover stays", async () => {
  const preferred = [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }];
  const { page, sent, said } = await openCard({
    press: (/** @type {any} */ what) => what.device ? controls(true, { said: "Playing on Kitchen", changed: true, card: nextUp })
      : { choose: DEVICES }
  }, { extras: { preferred } }, { before: () => localStorage.setItem("sharecard.preferredService", "spotify") });
  await page.click("#tab-new");
  await page.click(".newtile >> nth=0");
  await page.click("text=Play now");
  await page.click("#where >> text=Kitchen");
  await page.waitForSelector("text=Playing on Kitchen");
  assert.equal(sent[1][1].device, "k");
  assert.equal(await page.locator(".newone").count(), 1, "Discover was left");

  said.press = { status: 400, json: { error: "Spotify is not open anywhere." } };
  await page.click("text=Playing on Kitchen");
  await page.waitForSelector("text=Spotify is not open anywhere.");
  await page.waitForSelector("text=Play now");
  assert.deepEqual(page.faults, []);
});
