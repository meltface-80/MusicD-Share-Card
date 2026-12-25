// @ts-check
/*
 * The real page in a real browser, against a stand-in for the app's server and
 * for the Android app around it. Each test says what the house is playing.
 */
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)("playwright");

const WEB = fileURLToPath(new URL("../../app/src/main/assets/web/", import.meta.url));
const TYPES = /** @type {Record<string, string>} */ ({
  ".js": "text/javascript", ".css": "text/css", ".html": "text/html",
  ".woff2": "font/woff2", ".png": "image/png", ".json": "application/json"
});

export const PHONE = { width: 390, height: 780 };

export const SERVICES = [
  ["qobuz", "Qobuz"], ["tidal", "TIDAL"], ["spotify", "Spotify"]
];

/** @param {string} album @param {string} artist @param {string} uid @param {string} room @param {string} source */
const playing = (album, artist, uid, room, source) => ({
  playing: true, settled: true, album, artist, source, art: "/api/art?u=x", notices: [], grant: false,
  zone: { uid, name: room, source }
});
export const onPhone = playing("Ensoulment", "The The", "android:this", "This device", "Android");
/** The same record, heard from a speaker: the phone says what it is, and then the speaker where. */
export const steered = { ...onPhone, settled: false, source: "", zone: { uid: "android:this", name: "", source: "" } };
export const inKitchen = playing("Spiderland", "Slint", "sonos:k", "Kitchen", "Sonos");

export const PICKS = Array.from({ length: 9 }, (_, i) => ({
  artist: "Ty Segall", album: `${["Possession", "Love Rudiments", "Three Bells"][i % 3]} ${i}`,
  released: "2026-12-1" + i, why: "Because you played Ty Segall", heard: true, art: "/api/art?u=x",
  readAt: i % 2 ? "https://www.nme.com/r" : undefined, readAtName: i % 2 ? "NME" : undefined
}));

/** @param {number} ms */
export const pause = (ms) => new Promise((resolve) => { setTimeout(resolve, ms); });

/** Something that is waited for until the test lets it go: a time would run out on a slow machine. */
export function held() {
  let letGo = () => {};
  const until = new Promise((resolve) => { letGo = () => resolve(null); });
  return { until, letGo: () => letGo() };
}

/**
 * @typedef {object} House what the stand-in server answers; every part has a default
 * @property {any} [here] what the phone itself is playing
 * @property {any} [full] what the whole house is playing
 * @property {number} [lan] how long the network takes to answer
 * @property {number} [slow] how long the lookups take
 * @property {string[]} [on] services switched on
 * @property {string[]} [apps] the music apps on the phone, all of them unless it says
 * @property {any} [extras] laid over the lookups' answer
 * @property {any} [setup] laid over /api/setup
 * @property {(method: string, url: URL, body: string) => any} [answer] first refusal on
 *   every request; undefined leaves it to the defaults, and `{status, json}` or `{text, type}` answers
 */

/** @param {House} house @param {URL} u */
function extras(house, u) {
  const fast = !!u.searchParams.get("fast");
  const links = SERVICES.map(([service, name]) =>
    ({ service, name, url: `https://${service}.example/search` }));
  return {
    release: "1991-09-23", bio: fast ? null : "An album.", bioSource: "Wikipedia",
    bioUrl: fast ? null : "https://en.wikipedia.org/x", genre: fast ? null : "Rock",
    links: links.filter((l) => (house.on || []).includes(l.service)),
    preferred: (u.searchParams.get("service") || "").split(",").flatMap((id) => links.filter((l) => l.service === id)),
    whole: !fast,
    ...house.extras
  };
}

export const GENRES = [
  { key: "alt", title: "Alt. & Indie", styles: ["Emo", "Post-Punk", "Shoegaze"] },
  { key: "jazz", title: "Jazz", styles: ["Bebop", "Hard Bop"] },
  { key: "metal", title: "Metal", styles: ["Black Metal", "Doom Metal"] }
];

/** @type {Record<string, (house: House, u: URL) => any>} */
const ANSWERS = {
  "/api/now-playing": (house, u) => u.searchParams.get("here")
    ? house.here || { playing: false, settled: false } : house.full || onPhone,
  "/api/zones": () => ({ selected: null, zones: [onPhone.zone, inKitchen.zone] }),
  "/api/setup": (house) =>
    ({ onDevice: true, mayConfigure: true, pin: "123456", version: "1.0.99", ...house.setup }),
  "/api/extras": extras,
  "/api/qobuz": () => ({ url: "https://open.qobuz.com/album/abc" }),
  "/api/similar": (_, u) => ({
    acts: [{ name: "Sonic Youth", album: "Goo", year: "1990",
      url: `https://${u.searchParams.get("service")}.example/goo` }]
  }),
  "/api/settings": (house) => ({
    zones: [], reviews: [{ id: "albums", name: "Wikipedia", enabled: true }],
    services: SERVICES.filter(([id]) => !house.apps || house.apps.includes(id)).map(([id, name]) => ({ id, name, enabled: (house.on || []).includes(id) }))
  }),
  "/api/new": () => ({ picks: PICKS }),
  "/api/spotify/player": () => ({ shown: false }),
  "/api/changes": () => ({ have: 0, follows: false }),
  "/api/genres": () => ({ genres: GENRES, decades: [1970, 1980, 1990, 2000, 2010, 2020] }),
  "/api/update/status": () => ({ onDevice: true, current: "1.0.99", available: false,
    latest: null, blocked: null, phase: { name: "idle", error: null } }),
  "/api/update/check": () => ({ onDevice: true, current: "1.0.99", available: false,
    latest: "1.0.99", blocked: null, phase: { name: "idle", error: null } }),
  "/api/log": () => ({ ok: true })
};
const LAN = ["/api/zones", "/api/now-playing"];

/** One browser and one server for a file of tests. */
export async function start() {
  /** @type {House} */
  let house = {};
  /** @type {string[]} every request since the last page was opened */
  const asked = [];

  const server = http.createServer(async (request, response) => {
    const u = new URL(request.url || "/", "http://page");
    const json = (/** @type {any} */ body, status = 200) => {
      response.writeHead(status, { "Content-Type": "application/json" });
      response.end(JSON.stringify(body));
    };
    let body = "";
    for await (const chunk of request) body += chunk;
    if (u.pathname.startsWith("/api/")) asked.push(`${request.method} ${request.url}`);

    const own = house.answer && await house.answer(request.method || "GET", u, body);
    if (own && own.text !== undefined) {
      response.setHeader("Content-Type", own.type || "text/plain");
      return response.end(own.text);
    }
    if (own) return json(own.json, own.status);
    if (u.pathname === "/api/art") {
      response.writeHead(200, { "Content-Type": "image/png" });
      return response.end(fs.readFileSync(WEB + "icons/icon-192.png"));
    }
    if (ANSWERS[u.pathname]) {
      if (LAN.includes(u.pathname) && !u.searchParams.get("here")) await pause(house.lan || 0);
      if (u.pathname === "/api/extras" && !u.searchParams.get("fast")) await pause(house.slow || 0);
      return json(ANSWERS[u.pathname](house, u));
    }
    const file = path.join(WEB, u.pathname === "/" ? "index.html" : u.pathname);
    if (!fs.existsSync(file)) return json({ error: "No such page." }, 404);
    response.writeHead(200, { "Content-Type": TYPES[path.extname(file)] || "text/plain" });
    response.end(fs.readFileSync(file));
  });
  await new Promise((resolve) => { server.listen(0, "127.0.0.1", () => resolve(null)); });
  const address = /** @type {import("node:net").AddressInfo} */ (server.address());
  const browser = await chromium.launch();

  return {
    asked,
    /** Change what the house answers, on a page already open. @param {House} next */
    set(next) { house = next; },
    /**
     * @param {House} next
     * @param {{ size?: { width: number, height: number }, shell?: boolean, context?: any,
     *   before?: () => void, clock?: Date }} [options] `shell: false` is an ordinary browser
     */
    async open(next, { size = PHONE, shell = true, context = {}, before, clock } = {}) {
      house = next;
      asked.length = 0;
      const page = await (await browser.newContext({ viewport: size, ...context })).newPage();
      page.setDefaultTimeout(15_000);
      page.faults = /** @type {string[]} */ ([]);
      page.on("pageerror", (/** @type {Error} */ e) => page.faults.push(String(e)));
      if (shell) await page.addInitScript(androidApp);
      if (before) await page.addInitScript(before);
      if (clock) await page.clock.setFixedTime(clock);
      await page.goto(`http://127.0.0.1:${address.port}/`);
      return page;
    },
    /** Close every page, so that none goes on asking in the next test. */
    async leave() {
      for (const context of browser.contexts()) await context.close();
    },
    async stop() {
      await browser.close();
      server.close();
    }
  };
}

/** The bridge the Android app gives the page, keeping what it was asked for in `window.calls`. */
function androidApp() {
  const w = /** @type {any} */ (window);
  w.calls = [];
  w.MusicDShare = {
    openNotificationAccess() { w.calls.push("access"); },
    openAppInfo() { w.calls.push("info"); },
    hasRoon: () => w.roonHere !== false,
    openRoon(/** @type {string} */ artist, /** @type {string} */ album) {
      w.calls.push(`roon ${artist}|${album}`);
      return w.roonThere !== false;
    },
    copyImage(/** @type {string} */ base64, /** @type {string} */ name) {
      w.copied = { base64, name };
      return w.copyWorks !== false;
    },
    saveText(/** @type {string} */ text, /** @type {string} */ name) {
      w.saved = { text, name };
      return w.saveProblem || "";
    }
  };
}

/** The buttons, links and lines on screen that something cuts off. @param {any} page @returns {Promise<string[]>} */
export function cutOff(page) {
  return page.evaluate(() => {
    const seen = /** @type {NodeListOf<HTMLElement>} */ (document.querySelectorAll(
      "button, a, select, .set-note, .set-title, .grant-title, .newone-name, .newone-act, .set-foot"));
    return [...seen].filter((e) => {
      const box = e.getBoundingClientRect();
      if (!e.offsetParent || !box.height) return false;
      if (box.right > innerWidth + 1 || box.left < -1) return true;
      for (let p = e.parentElement; p; p = p.parentElement) {
        // Without a list the page scrolls only as a last resort, and what it hides then counts as cut off.
        const isPage = p.classList.contains("wrap") && !p.classList.contains("long");
        const overflowY = isPage ? "hidden" : getComputedStyle(p).overflowY;
        if (overflowY === "auto") return false;
        const around = p.getBoundingClientRect();
        if (overflowY === "hidden" && (box.bottom > around.bottom + 1 || box.top < around.top - 1)) return true;
      }
      return box.bottom > innerHeight + 1;
    }).map((e) => (e.textContent || "").trim().slice(0, 40));
  });
}
