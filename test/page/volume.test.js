// @ts-check
/* The volume slider, which goes with the keys of the phone. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { held, pause, start } from "./support.js";
import { controls, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** A phone that tells how loud its Spotify is, or `null` where it does not know. @param {number | null} volume */
function keys(volume, follows = true) {
  let have = 7;
  /** @type {(() => void)[]} */
  const waiting = [];
  return {
    /** @param {number | null} to */
    turn(to) {
      volume = to;
      have++;
      for (const go of waiting.splice(0)) go();
    },
    isHeard: () => waiting.length > 0,
    /** @param {string} _ @param {URL} u */
    async answer(_, u) {
      if (u.pathname !== "/api/spotify/volume") return undefined;
      if (u.searchParams.get("have") === String(have)) await new Promise((resolve) => { waiting.push(() => resolve(null)); });
      return { json: { have, follows, volume } };
    }
  };
}

const loud = (/** @type {any} */ page, /** @type {number} */ to) => page.waitForFunction((/** @type {string} */ is) =>
  /** @type {HTMLInputElement} */ (document.querySelector(".loud input")).value === is &&
  document.querySelector(".loud span")?.textContent === is, String(to));
const asked = (/** @type {string} */ what) => app.asked.filter((line) => line.includes(what)).length;

/** The app has seen a key go down. @param {any} page */
const key = (page) => page.evaluate(() => /** @type {any} */ (window).shareCardTurned());

/** The volume, opened over a Spotify that says `first` then. @param {{ answer: any }} phone @param {any} [first] */
async function opened(phone, first = controls(true, { volume: 41 })) {
  const all = await openOn(app, {}, { answer: phone.answer });
  await all.page.waitForSelector(".np .volume");
  app.asked.length = 0;
  all.said.first = first;
  await all.page.click(".np .volume");
  return all;
}

for (const [where, button] of [["the bar", ".mini .volume"], ["Now playing", ".np .volume"]]) {
  test(`opened from ${where}, the slider goes with the keys of the phone`, async () => {
    const phone = keys(57);
    const { page, sent } = await openOn(app, { staysHome: where === "the bar" }, { answer: phone.answer });
    await page.waitForSelector(button);
    app.asked.length = 0;
    await page.click(button);
    await loud(page, 57);
    phone.turn(60);
    await loud(page, 60);
    phone.turn(0);
    await loud(page, 0);
    assert.equal(await page.getAttribute(button, "aria-label"), "Volume: 0");
    assert.equal(asked("spotify/player"), 0, "and Spotify is not asked");
    assert.deepEqual(sent, [], "nor told");
  });
}

test("a slider under a finger stays there, and what it is let go at is told", async () => {
  const phone = keys(40);
  const { page, sent } = await openOn(app, { press: (/** @type {any} */ { to }) => controls(true, { volume: Number(to) }) },
    { answer: phone.answer });
  await page.click(".np .volume");
  await loud(page, 40);
  const box = await page.locator(".loud input").boundingBox();
  const y = box.y + box.height / 2;
  await page.mouse.move(box.x + box.width * .4, y);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width * .8, y, { steps: 4 });
  const under = await page.inputValue(".loud input");
  assert.ok(Number(under) > 70);
  phone.turn(44);
  await pause(200);
  assert.equal(await page.inputValue(".loud input"), under);
  await page.mouse.up();
  await page.waitForSelector(`.np .volume[aria-label="Volume: ${under}"]`);
  assert.deepEqual(sent.map(([, { do: what, to }]) => [what, to]), [["volume", under]]);
  phone.turn(52);
  await loud(page, 52);
  await page.press(".loud input", "ArrowRight");
  phone.turn(47);
  await loud(page, 47);
});

test("where the phone does not know, Spotify is asked once how loud it is by now", async () => {
  for (const phone of [keys(null), keys(null, false)]) {
    const { page, said } = await openOn(app, {}, { answer: phone.answer });
    await page.waitForSelector(".np .volume");
    app.asked.length = 0;
    said.first = controls(true, { volume: 71 });
    await page.click(".np .volume");
    await loud(page, 71);
    phone.turn(null);
    await pause(200);
    assert.equal(asked("spotify/player"), 1);
  }
});

test("nothing is waited for once it is closed", async () => {
  const phone = keys(57);
  const { page } = await openOn(app, {}, { answer: phone.answer });
  await page.click(".np .volume");
  await loud(page, 57);
  while (!phone.isHeard()) await pause(10);
  const dropped = page.waitForEvent("requestfailed", (/** @type {any} */ r) => r.url().includes("/api/spotify/volume"));
  await page.keyboard.press("Escape");
  await dropped;
  app.asked.length = 0;
  phone.turn(70);
  await pause(200);
  assert.equal(asked("spotify/volume"), 0);
  await page.click(".np .volume");
  await loud(page, 70);
});

test("where the phone tells nothing of a key, Spotify is asked once the keys are left alone", async () => {
  for (const phone of [keys(null), keys(null, false), keys(41)]) {
    const { page, said } = await opened(phone);
    await loud(page, 41);
    const already = asked("spotify/player");
    for (const volume of [50, 57]) {
      said.first = controls(true, { volume });
      await key(page);
      await pause(100);
      await key(page);
      await loud(page, volume);
    }
    await pause(1500);
    assert.equal(asked("spotify/player") - already, 2, "once for the keys together, and then no more");
  }
});

test("where the phone tells, Spotify is not asked, unless the phone takes it back", async () => {
  const phone = keys(57);
  const { page, said } = await opened(phone);
  await loud(page, 57);
  await key(page);
  phone.turn(63);
  await loud(page, 63);
  await pause(2300);
  assert.equal(asked("spotify/player"), 0);
  for (const volume of [62, 75]) {
    said.first = controls(true, { volume });
    await key(page);
    phone.turn(69);
    await pause(1000);
    phone.turn(63);
    await loud(page, volume);
  }
});

test("Spotify is asked again where it has not heard of the key yet, and then no more", async () => {
  const { page, said } = await opened(keys(null));
  await loud(page, 41);
  let isLate = true;
  said.first = () => {
    const answer = controls(true, { volume: isLate ? 41 : 45 });
    isLate = false;
    return answer;
  };
  await key(page);
  await loud(page, 45);
  // As loud as it goes, a key changes nothing.
  app.asked.length = 0;
  await key(page);
  await pause(3500);
  assert.equal(asked("spotify/player"), 2);
});

test("a key pressed while Spotify answers has it asked again", async () => {
  const late = [held(), held(), held()];
  let times = 0;
  const { page } = await opened(keys(null), async () => {
    const mine = times++;
    await late[mine].until;
    return controls(true, { volume: 45 + 5 * mine });
  });
  /** @param {number} many */
  const isAsked = async (many) => {
    for (let left = 500; times < many && left; left--) await pause(10);
    assert.equal(times, many);
  };
  await isAsked(1);
  for (const volume of [45, 50]) {
    await key(page);
    late[times - 1].letGo();
    await loud(page, volume);
    await isAsked(times + 1);
  }
  late[2].letGo();
  await loud(page, 55);
});

test("a key is nothing to a page with the volume closed", async () => {
  const { page } = await opened(keys(null));
  while (!asked("spotify/player")) await pause(10);
  app.asked.length = 0;
  await key(page);
  await page.keyboard.press("Escape");
  await pause(1200);
  await key(page);
  await pause(1200);
  assert.equal(asked("spotify"), 0);
});

test("a slider that was only touched goes on by itself", async () => {
  const phone = keys(40);
  const { page, sent } = await openOn(app, {}, { answer: phone.answer }, { hasTouch: true });
  const touch = await page.context().newCDPSession(page);
  /** A finger in the middle, that goes away from there and back, or is called away. @param {string} which @param {string} end */
  const touched = async (which, end) => {
    const box = await page.locator(which).boundingBox();
    const [middle, y] = [box.x + box.width / 2, box.y + box.height / 2];
    /** @param {string} type @param {number[]} to */
    const finger = (type, ...to) => touch.send("Input.dispatchTouchEvent", { type, touchPoints: to.map((x) => ({ x, y })) });
    await finger("touchStart", middle);
    await finger("touchMove", middle + 40);
    if (end === "touchEnd") await finger("touchMove", middle);
    await finger(end);
  };
  await touched(".seek input", "touchCancel");
  await page.waitForFunction(() => /^1:0[1-9]/.test(document.querySelector(".seek-times")?.textContent || ""));
  await page.click(".np .volume");
  for (const [end, to] of [["touchEnd", 60], ["touchCancel", 40]]) {
    phone.turn(50);
    await loud(page, 50);
    await touched(".loud input", String(end));
    await loud(page, 50);
    phone.turn(Number(to));
    await loud(page, Number(to));
  }
  phone.turn(50);
  await loud(page, 50);
  const box = await page.locator(".loud input").boundingBox();
  const [middle, y] = [box.x + box.width / 2, box.y + box.height / 2];
  await page.mouse.move(middle, y);
  await page.mouse.down();
  await page.mouse.move(middle + 40, y);
  await page.mouse.move(middle, y);
  await page.mouse.up();
  phone.turn(70);
  await loud(page, 70);
  assert.deepEqual(sent, [], "and nothing was set");
});
