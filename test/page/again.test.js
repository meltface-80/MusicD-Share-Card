// @ts-check
/* Looking without anybody having pressed anything: on coming back, and when the song is over. */
import assert from "node:assert/strict";
import { after, afterEach, before, test } from "node:test";
import { held, inKitchen, onPhone, pause, start } from "./support.js";
import { R7, controls, lookAgain, nextUp, onR7, plays, words } from "./spotify-on.js";
import { askedOf, comeBack, goAway, openWith as openAt, own } from "./phone.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());
afterEach(() => app.leave());

/** @param {[any?, any?, any?]} its */
const openWith = (...its) => openAt(app, ...its);
const asked = () => askedOf(app);
const ITSELF = "spotify/player?album=Ensoulment&artist=The+The&service=spotify&itself=1&uri=spotify%3Aalbum%3Ae";
const HERE = "now-playing?here=1";

/** Answers one question after the other, and the last one from then on. @param {any[]} all */
const inTurn = (...all) => () => all.length > 1 ? all.shift() : all[0];

/** Until it has. */
async function lookedItself() {
  for (let n = 0; n < 500 && !asked().includes(ITSELF); n++) await pause(10);
  assert.ok(asked().includes(ITSELF), "it did not look by itself");
}

/** With a song that is nearly over once its screen is there: a slow machine would come too late for it. @param {any[]} all */
async function openNearly(...all) {
  const opened = await openWith();
  await opened.page.waitForSelector(".np .pause");
  opened.said.first = inTurn(...all);
  app.asked.length = 0;
  await goAway(opened.page);
  await comeBack(opened.page);
  await lookedItself();
  app.asked.length = 0;
  return opened;
}

test("when the song is over the next one is asked for, once, and then when that is over", async () => {
  const { page } = await openNearly(
    controls(true, { nextMs: 700 }),
    controls(true, { track: "Life After Life", atMs: 1000, nextMs: 900, saved: undefined }),
    controls(false, { track: "Where Do We Go", nextMs: null })
  );
  await plays(page, "Life After Life");
  assert.deepEqual(asked(), [ITSELF]);
  assert.equal(await page.locator(".np .heart[aria-pressed=true]").count(), 1, "the heart is the album's, and stays");
  await plays(page, "Where Do We Go");
  await page.waitForSelector(".np .play");
  await pause(700);
  assert.deepEqual(asked(), [ITSELF, ITSELF], "paused, nothing is waited for");
  assert.deepEqual(page.faults, []);
});

test("another album comes with the one answer, and is on every part of the screen", async () => {
  const { page } = await openNearly(controls(true, { nextMs: 400 }),
    controls(true, { track: "True Happiness", card: nextUp, uri: "spotify:album:d", saved: false, nextMs: 60_000 }));
  await plays(page, "True Happiness");
  assert.match((await words(page))[2], /^Dusk/);
  await page.waitForSelector(".np .heart[aria-pressed=false]");
  assert.equal(asked().filter((line) => line.includes("itself")).length, 1);
  assert.equal(asked().filter((line) => line.startsWith("now-playing")).length, 0, "no room is asked");
});

test("behind another app nothing is asked, and on coming back it is asked once", async () => {
  const { page, said, its } = await openNearly(controls(true, { nextMs: 700 }));
  await goAway(page);
  app.asked.length = 0;
  await pause(900);
  its.tell();
  await pause(300);
  assert.deepEqual(asked(), [HERE], "this phone alone is asked, which is nobody else");
  app.asked.length = 0;
  said.first = controls(true, { track: "Kissing the Ring of Potus", nextMs: 60_000 });
  await comeBack(page);
  await plays(page, "Kissing the Ring of Potus");
  await pause(300);
  assert.deepEqual(asked(), [HERE, ITSELF]);
});

test("what this phone played meanwhile is there before Spotify is asked", async () => {
  const { page, said, its } = await openWith();
  await page.waitForSelector(".np .pause");
  await goAway(page);
  its.here = { ...own, track: "Zen and the Art of Dating" };
  its.tell();
  await plays(page, "Zen and the Art of Dating");
  app.asked.length = 0;
  const answer = held();
  said.first = async () => { await answer.until; return controls(true, { track: "Zen & The Art Of Dating" }); };
  await comeBack(page);
  await pause(200);
  assert.deepEqual(asked(), [HERE, "spotify/player?album=Ensoulment&artist=The+The&service=spotify" +
    "&heard=Zen+and+the+Art+of+Dating&playing=1&itself=1&uri=spotify%3Aalbum%3Ae"]);
  answer.letGo();
  await plays(page, "Zen & The Art Of Dating");
});

test("where the server did not look all stays as it is, and it is asked again when it says so", async () => {
  const { page, said, its } = await openNearly(controls(true, { nextMs: 300, saved: null }), { looked: false, nextMs: 1000 },
    controls(true, { track: "Life After Life" }));
  await pause(700);
  assert.equal(asked().filter((line) => line.includes("itself")).length, 1);
  assert.equal((await words(page))[0], "Cloud Cover");
  assert.equal(await page.locator(".np .pause").count(), 1);
  await plays(page, "Life After Life");

  its.fails = true;
  await goAway(page);
  await comeBack(page);
  await pause(400);
  assert.equal(await page.locator(".np .pause").count(), 1, "nor is anything lost when nobody answers");
  its.fails = false;

  said.first = { looked: false, nextMs: null };
  await goAway(page);
  app.asked.length = 0;
  await comeBack(page);
  await pause(400);
  assert.deepEqual(asked(), [HERE, ITSELF], "nor are the rooms asked, which would have Spotify asked too");
  assert.equal((await words(page))[0], "Life After Life");
});

test("Spotify that is paused stays, unless something plays elsewhere", async () => {
  const silence = { playing: false, settled: true, reason: "Nothing is playing." };
  const { page, its } = await openWith({ first: controls(false) });
  await page.waitForSelector(".np .play");
  its.full = silence;
  await goAway(page);
  await comeBack(page);
  await pause(400);
  assert.equal((await words(page))[0], "Cloud Cover", "it can still be played");
  assert.equal(await page.locator(".np .play").count(), 1);

  its.full = inKitchen;
  await goAway(page);
  await comeBack(page);
  await page.waitForSelector(".np-words >> text=Slint");
});

test("when Spotify has nothing more to say after a song, the rooms are looked at", async () => {
  const { page, its } = await openNearly(controls(true, { nextMs: 500 }), { shown: false });
  its.full = inKitchen;
  await page.waitForSelector("text=Playing in Kitchen");
});

test("music from elsewhere is looked at again too, and what this phone has paused is not taken for it", async () => {
  const { page, its } = await openWith({ first: { shown: false } }, { full: inKitchen });
  await page.waitForSelector("text=Playing in Kitchen");
  await goAway(page);
  its.here = { ...onPhone, playing: false, settled: false };
  its.full = { ...inKitchen, album: "Tweez", track: "Ron" };
  await comeBack(page);
  await page.waitForSelector(".np-words >> text=Tweez");
  assert.equal(await page.textContent(".np-why"), "Playing in Kitchen");
});

test("in a room somebody chose, that room is named and stays chosen", async () => {
  const { page } = await openWith({}, {}, [R7, { uid: "sonos:2", name: "Kitchen", source: "Sonos" }]);
  await page.click('[aria-label="Share card"]');
  await page.selectOption("#zone", R7.uid);
  await page.waitForSelector("#similar a");
  await page.click("#back");
  await page.waitForSelector(".np .pause");
  await goAway(page);
  app.asked.length = 0;
  await comeBack(page);
  await pause(300);
  assert.deepEqual(asked(), [HERE, ITSELF + "&zone=spotify%3AFiiO+R7"]);
});

test("a song that ran out meanwhile is not asked about twice", async () => {
  const { page, said } = await openNearly(controls(true, { nextMs: 300 }));
  await goAway(page);
  await pause(500);
  app.asked.length = 0;
  said.first = async () => { await pause(300); return controls(true, { track: "Life After Life" }); };
  await comeBack(page);
  await plays(page, "Life After Life");
  await pause(100);
  assert.deepEqual(asked(), [HERE, ITSELF]);
});

test("a card is a picture, and stays while the music goes on", async () => {
  const { page } = await openNearly(controls(true, { nextMs: 2500 }),
    controls(true, { track: "True Happiness", card: nextUp, uri: "spotify:album:d", saved: false }));
  await page.click('[aria-label="Share card"]');
  await page.waitForSelector("#similar a");
  const drawn = await page.getAttribute("#stage img", "src");
  await lookedItself();
  await pause(300);
  assert.equal(await page.getAttribute("#stage img", "src"), drawn);
  await page.click("#back");
  await plays(page, "True Happiness");
});

test("a press and an answer on its way are not disturbed", async () => {
  const answer = held();
  const { page, said } = await openWith({ press: async () => { await answer.until; return controls(false, { nextMs: null }); } });
  await page.click(".np .pause");
  app.asked.length = 0;
  await goAway(page);
  await comeBack(page);
  await pause(200);
  assert.deepEqual(asked(), []);
  answer.letGo();
  await page.waitForSelector(".np .play");

  const first = held();
  said.first = async () => { await first.until; return controls(true); };
  app.asked.length = 0;
  await lookAgain(page);
  // Home hears from this phone before it asks Spotify, and until then there is no answer to wait for.
  const isAsked = () => asked().some((line) => line.startsWith("spotify/player"));
  for (let n = 0; n < 500 && !isAsked(); n++) await pause(10);
  assert.ok(isAsked(), "Home did not ask");
  app.asked.length = 0;
  await goAway(page);
  await comeBack(page);
  await pause(200);
  assert.deepEqual(asked(), []);
  first.letGo();
  await page.waitForSelector(".np .pause");
});

test("the queue is not asked for behind another app, and goes on when somebody is back", async () => {
  const { page, its, said } = await openWith();
  await page.click("text=Queue");
  await page.waitForSelector("text=Spotify does not say what comes next.");
  await goAway(page);
  app.asked.length = 0;
  its.here = { ...own, track: "Life After Life" };
  its.tell();
  await page.waitForSelector(".queue-row.on >> text=Life After Life");
  await pause(200);
  assert.equal(app.asked.filter((line) => line.includes("queue")).length, 0);
  said.first = controls(true, { track: "Life After Life" });
  await comeBack(page);
  await page.waitForFunction(() => performance.getEntriesByName(location.origin + "/api/spotify/queue").length === 2);
  await pause(200);
  assert.equal(app.asked.filter((line) => line.includes("queue")).length, 1);
});

test("without Spotify the page of a tablet looks at the rooms when somebody comes back", async () => {
  const { page, its } = await openWith({ staysHome: true }, { full: onR7, account: { connected: false } });
  await page.waitForSelector("#similar a");
  its.full = { ...inKitchen };
  app.asked.length = 0;
  await goAway(page);
  await comeBack(page);
  await pause(400);
  assert.ok(asked().some((line) => line.startsWith("now-playing")));
  assert.equal(asked().filter((line) => line.includes("spotify")).length, 0);
  assert.match(await page.getAttribute("#stage img", "src") || "", /Ensoulment|data:/);
});
