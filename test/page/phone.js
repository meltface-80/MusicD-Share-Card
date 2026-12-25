// @ts-check
/* A phone that tells when its music moves on, and somebody who goes to another app and comes back. */
import { onR7, openOn } from "./spotify-on.js";

/** A phone that tells when its music moves on, as the server passes it on. @param {any} rooms */
function phone(rooms) {
  let have = 4;
  /** @type {(() => void)[]} */
  let waiting = [];
  return {
    /** What it plays itself. @type {any} */
    here: null,
    /** What the rooms play, once that is not what the page was opened with. @type {any} */
    full: null,
    /** The buttons cannot be asked for. */
    fails: false,
    /** @param {boolean} [isNews] false where the wait was long enough, and nothing happened */
    tell(isNews = true) {
      if (isNews) have++;
      for (const go of waiting) go();
      waiting = [];
    },
    /** @param {URL} u */
    async answer(u) {
      if (u.pathname === "/api/now-playing" && u.searchParams.has("here") && this.here) return { json: this.here };
      if (u.pathname === "/api/now-playing" && !u.searchParams.has("here") && this.full) return { json: this.full };
      if (u.pathname === "/api/spotify/player" && this.fails) return { json: { error: "Gone." }, status: 500 };
      if (u.pathname === "/api/zones" && rooms) return { json: { selected: null, zones: rooms } };
      if (u.pathname !== "/api/changes") return undefined;
      if (u.searchParams.get("have") === String(have)) await new Promise((resolve) => { waiting.push(() => resolve(null)); });
      return { json: { have, follows: true } };
    }
  };
}

/** @param {any} app what start() gave @param {any} [at] @param {any} [house] `account.connected` says whether Spotify is @param {any} [rooms] */
export async function openWith(app, at, house = {}, rooms) {
  const its = phone(rooms);
  const isOff = house.account?.connected === false;
  const opened = await openOn(app, at, { ...house, answer: (_, u) => isOff && u.pathname === "/api/spotify"
    ? { json: house.account } : its.answer(u) }, isOff ? { before: undefined } : {});
  return { ...opened, its };
}

/** What was asked, without the waiting and what a new record is looked up for. */
export const askedOf = (/** @type {{ asked: string[] }} */ app) =>
  app.asked.filter((line) => /now-playing|player|zones/.test(line)).map((line) => line.replace("GET /api/", ""));

/** What this phone says when it plays by itself. */
export const own = { ...onR7, zone: { uid: "android:this", name: "", source: "" }, source: "" };

/** What Android's WebView and a browser say when somebody goes to another app, or comes back. @param {any} page @param {boolean} isHidden */
const turn = (page, isHidden) => page.evaluate((/** @type {boolean} */ hidden) => {
  Object.defineProperty(document, "hidden", { configurable: true, get: () => hidden });
  document.dispatchEvent(new Event("visibilitychange"));
  window.dispatchEvent(new Event(hidden ? "blur" : "focus"));
  window.dispatchEvent(new Event(hidden ? "pagehide" : "pageshow"));
}, isHidden);

/** @param {any} page */
export const goAway = (page) => turn(page, true);
/** @param {any} page */
export const comeBack = (page) => turn(page, false);
