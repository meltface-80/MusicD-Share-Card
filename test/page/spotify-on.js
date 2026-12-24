// @ts-check
/* A page on a phone that Spotify is connected on, with a record playing on the FiiO in the living room. */
import { onPhone } from "./support.js";

export const ACCOUNT = { connected: true, onDevice: true, hasClientId: true, returnTo: "", addWhen: "now", waiting: [], library: true };
export const R7 = { uid: "spotify:FiiO R7", name: "FiiO R7", source: "Spotify", canQueue: true, canPlay: true };
export const onR7 = { ...onPhone, source: "Spotify", service: "spotify", track: "Cloud Cover", zone: R7 };
export const nextUp = { ...onR7, album: "Dusk", track: "True Happiness" };
export const DEVICES = [
  { id: "r", name: "FiiO R7", active: true }, { id: "k", name: "Kitchen", active: false },
  { id: "p", name: "Phone", active: false }
];

/** What there is to press while music plays, or is paused. @param {boolean} playing @param {any} [more] */
export const controls = (playing, more) => ({
  shown: true, playing, device: "FiiO R7", why: null, changed: false, card: null, selected: null,
  said: "Playing on FiiO R7", uri: "spotify:album:e", saved: true,
  track: "Cloud Cover", atMs: 60_000, lengthMs: 240_000, shuffle: false, repeat: "off", volume: 40,
  sets: ["seek", "volume", "shuffle", "repeat"],
  buttons: ["previous", playing ? "pause" : "play", "next"].map((what) => ({ do: what, can: true })), ...more
});

/** @param {string} title */
export const coming = (title) => ({ uri: "spotify:track:" + title, title, artist: "The The", album: "Ensoulment",
  lengthMs: 185_000, art: "/api/art?u=x" });

/**
 * Goes to Now playing, or stays on Home with `at.staysHome`, over a server that answers `at.first` to the question what there is to press,
 * `at.press` to every command, and `at.queue` to what comes next. All of them can be changed later.
 * @param {any} app what start() gave
 * @param {any} [at] @param {import("./support.js").House} [house] @param {any} [options]
 */
export async function openOn(app, at = {}, house = {}, options = {}) {
  /** @type {[string, any][]} */
  const sent = [];
  const said = { first: controls(true), press: controls(false), queue: { next: [], waiting: [] }, ...at };
  const page = await app.open({ full: onR7, ...house,
    async answer(/** @type {string} */ method, /** @type {URL} */ u, /** @type {string} */ body) {
      const what = u.pathname.replace("/api/", "");
      const own = await house.answer?.(method, u, body);
      if (own || !what.startsWith("spotify")) return own;
      if (what === "spotify/player" && method === "GET") {
        return { json: typeof said.first === "function" ? await said.first(u) : said.first };
      }
      if (method === "GET") {
        return { json: { spotify: ACCOUNT, "spotify/devices": { devices: DEVICES }, "spotify/queue": said.queue }[what] };
      }
      const asks = JSON.parse(body);
      sent.push([what.replace("spotify/", ""), asks]);
      const answer = typeof said.press === "function" ? await said.press(asks) : said.press;
      // An answer to a press says nothing about the library.
      return answer.json ? answer : { json: { ...answer, uri: undefined, saved: undefined } };
    } }, { before: () => {
    localStorage.setItem("sharecard.library", "1");
    localStorage.setItem("sharecard.preferredService", "spotify");
  }, ...options });
  if (!at.staysHome) await toNow(page);
  return { page, sent, said };
}

/** Has it asked what is on, and goes to Now playing by the bar. @param {any} page */
export async function lookAgain(page) {
  await page.click("#tab-home");
  await toNow(page);
}

/** From Home to Now playing, by the bar. @param {any} page */
export async function toNow(page) {
  await page.waitForSelector(".home");
  await page.waitForFunction(() => !document.querySelector(".mini-open")?.textContent?.startsWith("Looking"));
  await page.click(".mini-open");
}

/** The words of the screen that is up. @param {any} page */
export const words = (page) => page.$$eval(".np-words > *",
  (/** @type {HTMLElement[]} */ all) => all.map((one) => one.textContent));

/** @param {any} page @param {string} title */
export const plays = (page, title) => page.waitForFunction(
  (/** @type {string} */ said) => document.querySelector(".np-words h2")?.textContent === said, title);
