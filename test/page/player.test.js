// @ts-check
/* What is pressed on Now playing: Spotify's buttons and dials, the player it goes to, and a record played now. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { held, inKitchen, onPhone, pause, start } from "./support.js";
import { DEVICES, R7, controls, lookAgain, nextUp, openOn, plays, words } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** @type {any} */
const NOTHING_ON = { ...controls(false), device: "", track: "", lengthMs: 0, sets: [], volume: null, saved: null,
  buttons: [{ do: "play", can: true }] };

/** @param {any} page */
const drawn = (page) => page.$$eval(".np-press button, .np-foot button",
  (/** @type {HTMLElement[]} */ all) => all.map((b) => b.getAttribute("aria-label")?.split(".")[0]));

/** @param {any} page @param {string} name */
const choose = async (page, name) => {
  await page.click(`.sheet-row >> text=${name}`);
  assert.equal(await page.isVisible("#sheet"), false, "the list is put away");
};

test("the buttons are those the server names, and none when it names none", async () => {
  const { page } = await openOn(app, { first: controls(true, {
    buttons: [{ do: "previous", can: false }, { do: "pause", can: true }, { do: "next", can: true }]
  }) });
  await page.waitForSelector(".np .pause");
  assert.deepEqual(await drawn(page), ["Shuffle is off", "Previous song", "Pause", "Next song", "Repeat is off",
    "Playing on FiiO R7", "In your library", "Volume: 40"]);
  assert.equal(await page.isDisabled(".np .previous"), true);
  assert.ok(app.asked.some((line) => /player\?album=Ensoulment&artist=The\+The&service=spotify$/.test(line)), app.asked.join());

  const kept = await openOn(app, { first: controls(true, { buttons: [], sets: [], volume: null, saved: null,
    why: "Spotify does not let other apps control FiiO R7." }) });
  await kept.page.waitForSelector("text=Spotify does not let other apps control FiiO R7.");
  assert.deepEqual(await drawn(kept.page), ["Playing on FiiO R7"]);

  const none = await openOn(app, { first: { shown: false } }, { full: inKitchen });
  await none.page.waitForSelector("text=Playing in Kitchen");
  assert.equal(await none.page.isVisible(".np-press"), false);
  assert.equal(await none.page.isVisible("text=Queue"), false, "only Spotify has one");
});

test("a press is seen at once, and goes back with the reason when it is refused", async () => {
  const answer = held();
  const { page, sent, said } = await openOn(app, { press: async () => { await answer.until; return controls(false); } });
  await page.click(".np .pause");
  assert.equal(await page.locator(".np .play").count(), 1, "before the answer");
  app.asked.length = 0;
  await lookAgain(page);
  answer.letGo();
  await pause(500);
  assert.deepEqual(app.asked.filter((line) => line.includes("GET /api/spotify/player")), [], "the answer to the press says it");
  assert.equal(await page.locator(".np .play").count(), 1);
  assert.equal(await page.getAttribute(".np .heart", "aria-pressed"), "true", "the answer says nothing about it");
  assert.deepEqual(sent, [["player", { do: "pause", album: "Ensoulment", artist: "The The" }]]);

  said.press = { status: 400, json: { error: "Spotify only does this with Premium." } };
  await page.click(".np .play");
  await page.waitForSelector("text=Spotify only does this with Premium.");
  assert.equal(await page.locator(".np .play").count(), 1, "it is still paused");
});

test("a skip to another album shows that one, from the answer and without asking the house", async () => {
  const { page, said } = await openOn(app, { press: controls(true, { track: "Kissing the Ring of Potus" }) });
  await page.click(".np .next");
  await plays(page, "Kissing the Ring of Potus");
  assert.equal((await words(page))[2], "Ensoulment · 1991 · Rock");

  app.asked.length = 0;
  said.press = controls(true, { changed: true, card: nextUp, saved: undefined });
  said.first = controls(true, { track: "True Happiness", saved: false });
  await page.click(".np .next");
  await plays(page, "True Happiness");
  await page.waitForSelector('.np .heart[aria-pressed="false"]');
  assert.match((await words(page))[2], /^Dusk/);
  assert.deepEqual(app.asked.filter((line) => line.includes("now-playing")), []);
  assert.ok(app.asked.some((line) => line.includes("player?album=Dusk")));
});

test("with several presses only the last answer is drawn", async () => {
  let n = 0;
  const { page } = await openOn(app, { press: async () => {
    const mine = ++n;
    await pause(mine === 1 ? 500 : 50);
    return mine === 1 ? controls(true, { changed: true, card: nextUp }) : controls(true, { track: "Second" });
  } });
  await page.click(".np .next");
  await page.click(".np .next");
  await plays(page, "Second");
  await pause(700);
  assert.match((await words(page))[2], /Ensoulment/);
});

test("shuffle and repeat are set, seen at once, and go back when they are refused", async () => {
  let answer = () => {};
  const { page, sent, said } = await openOn(app, { press: async () => {
    await new Promise((resolve) => { answer = () => resolve(null); });
    return controls(true, { shuffle: true });
  } });
  await page.click(".np .shuffle");
  await page.waitForSelector('.np .shuffle.on[aria-label="Shuffle is on"]');
  for (const label of ["Repeats all of it", "Repeats this song", "Repeat is off"]) {
    await page.click(".np .repeat");
    await page.waitForSelector(`.np .repeat[aria-label="${label}"]`);
  }
  answer();
  assert.deepEqual(sent.map(([, { do: what, to }]) => [what, to]),
    [["shuffle", "true"], ["repeat", "context"], ["repeat", "track"], ["repeat", "off"]]);

  said.press = { status: 400, json: { error: "Not now." } };
  await page.click(".np .shuffle");
  await page.waitForSelector("text=Not now.");
  assert.equal(await page.locator(".np .shuffle.on").count(), 1);
});

test("the place in the song and the volume are set with a finger", async () => {
  const { page, sent, said } = await openOn(app, { press: (/** @type {any} */ { do: what, to }) =>
    controls(true, what === "volume" ? { volume: Number(to) } : { atMs: Number(to) }) });
  const seek = page.locator(".seek input");
  await page.waitForSelector(".np .pause");
  const box = await seek.boundingBox();
  await page.mouse.move(box.x + 5, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await pause(1200);
  assert.match(await page.textContent(".seek-times"), /^(1:5\d|2:0\d)4:00$/, "the time under the finger");
  assert.equal(sent.length, 0, "and nothing is told before it lets go");
  await page.mouse.up();
  await page.click(".np .volume");
  assert.equal(await page.textContent("#sheet-title"), "Volume on FiiO R7");
  assert.equal(await page.inputValue(".loud input"), "40");
  await page.fill(".loud input", "15");
  await page.waitForSelector('.np .volume[aria-label="Volume: 15"]');
  await page.keyboard.press("Escape");
  assert.equal(await page.isVisible("#sheet"), false);
  assert.deepEqual(sent.map(([, { do: what }]) => what), ["seek", "volume"]);
  assert.ok(Math.abs(Number(sent[0][1].to) - 120_000) < 8000, "sought " + sent[0][1].to);
  assert.equal(sent[1][1].to, "15");

  said.first = controls(true, { sets: ["shuffle"], volume: null });
  await lookAgain(page);
  await page.waitForFunction(() => !document.querySelector(".np .volume"));
  assert.equal(await seek.isDisabled(), true, "what this player does not take is not offered");
  assert.equal(await page.locator(".np .repeat").count(), 0);
});

test("the music goes to another player, and the picker over the card goes with it", async () => {
  const zones = { json: { selected: R7.uid, zones: [R7, inKitchen.zone] } };
  const { page, sent, said } = await openOn(app, { press: controls(true, { device: "Kitchen" }) },
    { answer: (_, u) => u.pathname === "/api/zones" ? zones : undefined });
  await page.click(".np-device");
  await page.waitForSelector(".sheet-row");
  assert.equal(await page.inputValue("#zone"), R7.uid);
  assert.deepEqual(await page.locator(".sheet-row").allTextContents(), ["FiiO R7", "Kitchen", "Phone"]);
  assert.equal(await page.isDisabled(".sheet-row.on >> text=FiiO R7"), true, "it is there already");
  await page.mouse.click(200, 60);
  assert.equal(await page.isVisible("#sheet"), false, "a tap beside the list puts it away");
  await page.click(".np-device");
  await choose(page, "Kitchen");
  await page.waitForSelector(".np-device >> text=Kitchen");
  assert.deepEqual(sent, [["devices", { device: "k", album: "Ensoulment", artist: "The The" }]]);
  assert.equal(await page.inputValue("#zone"), "", "that room is not one of those switched on");

  said.press = { status: 400, json: { error: "Spotify is no longer open there." } };
  await page.click(".np-device");
  await choose(page, "Phone");
  await page.waitForSelector("text=Spotify is no longer open there.");
  assert.equal(await page.textContent(".np-device"), "Kitchen");
});

test("with nothing active, play asks where and goes on there", async () => {
  const { page, sent } = await openOn(app, { first: NOTHING_ON, press: (/** @type {any} */ what) =>
    what.device ? controls(true, { device: "Kitchen" }) : { choose: DEVICES.map((d) => ({ ...d, active: false })) } });
  await page.waitForSelector("text=Choose where to play");
  await page.click(".np .play");
  await page.waitForSelector("text=Where should it play?");
  assert.equal(await page.locator(".np .play").count(), 1, "nothing plays yet");
  await choose(page, "Kitchen");
  await page.waitForSelector(".np-device >> text=Kitchen");
  assert.deepEqual(sent.map(([path, { do: what, device }]) => [path, what, device]),
    [["player", "play", undefined], ["player", "play", "k"]]);
});

test("with nothing active, choosing the player is enough to go on there", async () => {
  const { page, sent } = await openOn(app, { first: NOTHING_ON, press: controls(true, { device: "Kitchen" }) });
  await page.click("text=Choose where to play");
  await choose(page, "Kitchen");
  await page.waitForSelector(".np-device >> text=Kitchen");
  assert.deepEqual(sent.map(([path, { do: what, device }]) => [path, what, device]), [["player", "play", "k"]]);
});

test("a suggestion is played from its own button, and still queued from its name", async () => {
  const { page, sent } = await openOn(app, { press: controls(true, { changed: true, card: nextUp }) },
    { answer: (_, u) => u.pathname === "/api/queue" ? { json: { queued: true, said: "Added to the end" } } : undefined });
  await page.click('[aria-label="Share card"]');
  await page.click(".sim-queue");
  await page.waitForSelector("text=Added to the end");
  assert.deepEqual(sent, []);
  await page.click('[aria-label="Play Goo now"]');
  await page.waitForSelector(".np-album >> text=Dusk");
  assert.deepEqual(sent, [["play", { album: "Goo", artist: "Sonic Youth" }]]);
});

test("only a room that Spotify plays in offers to play a suggestion now", async () => {
  const roon = { ...onPhone, source: "Roon", zone: { uid: "roon:s", name: "Study", source: "Roon", canQueue: true, canPlay: false } };
  const { page } = await openOn(app, { first: { shown: false } }, { full: roon });
  await page.click('[aria-label="Share card"]');
  await page.waitForSelector(".sim-queue");
  assert.equal(await page.locator(".sim-row button").count(), 0);
});

test("a Discover record is played now, once it is known where, and Discover stays", async () => {
  const preferred = [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }];
  const { page, sent, said } = await openOn(app, {
    press: (/** @type {any} */ what) => what.device ? controls(true, { said: "Playing on Kitchen", changed: true, card: nextUp })
      : { choose: DEVICES.map((d) => ({ ...d, active: false })) }
  }, { extras: { preferred } });
  await page.click("#tab-new");
  await page.click(".newtile >> nth=0");
  await page.click("text=Play now");
  said.first = controls(true, { track: "True Happiness" });
  await choose(page, "Kitchen");
  await page.waitForSelector("#actions >> text=Playing on Kitchen");
  assert.equal(sent[1][1].device, "k");
  assert.equal(await page.locator(".newone").count(), 1, "Discover was left");
  await page.waitForSelector("#mini >> text=True Happiness");

  said.press = { status: 400, json: { error: "Spotify is not open anywhere." } };
  await page.click("text=Playing on Kitchen");
  await page.waitForSelector("text=Spotify is not open anywhere.");
  await page.waitForSelector("text=Play now");
  assert.deepEqual(page.faults, []);
});
