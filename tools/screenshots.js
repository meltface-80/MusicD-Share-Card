#!/usr/bin/env node
// @ts-check
/*
 * The pictures of the app in the README and on the project page: the real page, in
 * a phone-sized browser, with records nobody made.
 *
 *   node tools/screenshots.js     rewrites docs/screenshots/
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { SERVICES, start } from "../test/page/support.js";

const OUT = fileURLToPath(new URL("../docs/screenshots/", import.meta.url));
const GENRE_TABLE = fileURLToPath(
  new URL("../core/src/main/kotlin/com/musicd/sharecard/genre/GenreTable.kt", import.meta.url));
const SIZE = { width: 412, height: 915 };
const EDGE = 12;

/** How many albums there are of each genre, style and decade in the picture of the library's focus. */
const COUNTS = { rock: 41, "rock:Hard Rock": 12, alt: 58, "alt:Shoegaze": 9, "alt:Post-Punk": 16, "alt:Dream Pop": 7, "alt:Grunge": 11, "alt:Indie Rock": 21, jazz: 17, electronic: 23, metal: 14, soul: 11, pop: 26,
  1970: 38, 1980: 47, 1990: 61, 2000: 29, 2010: 12 };

/** [album, artist, year, ground, ink, the shape on its sleeve] */
const RECORDS = /** @type {[string, string, string, string, string, string][]} */ ([
  ["Harbour Lights", "The Night Ferries", "1994", "#16324f", "#f2c14e", "moon"],
  ["Small Weather", "Ada Quill", "2011", "#e8dcc4", "#b5482f", "bars"],
  ["Glass Orchard", "Marrow Lane", "2003", "#2f4a3a", "#e9e4d0", "rings"],
  ["Long Way Down the Hall", "Tin Parade", "1987", "#c8553d", "#1d1a26", "steps"],
  ["Paper Satellites", "Osk", "2019", "#221d3a", "#ef8354", "moon"],
  ["Every Other Sunday", "The Low Roads", "1979", "#d9a441", "#3b2314", "rings"],
  ["Salt and Static", "Vera Nought", "2024", "#0f1f24", "#6fd3c7", "bars"],
  ["Slow Machines", "Kestrel Avenue", "1998", "#8d99ae", "#1b2431", "steps"],
  ["Nine Green Doors", "Hollis & Wren", "2008", "#3d5a3c", "#f4f1de", "moon"]
]);

/** What comes next: [song, which record it is on, seconds] */
const SONGS = /** @type {[string, number, number][]} */ ([
  ["Lamplighters", 0, 238], ["Pier Head, 5am", 0, 312], ["The Last Boat", 0, 400], ["Kettle Song", 1, 175],
  ["Barometer", 1, 241], ["Small Weather", 1, 200], ["Glasshouses", 2, 227], ["Orchard Wall", 2, 273], ["Windfall", 2, 194],
  ["The Same Clock", 7, 366], ["Idle Hands", 7, 281]
]);

/** @type {Record<string, (ink: string) => string>} */
const SHAPES = {
  moon: (ink) => `<circle cx="300" cy="210" r="120" fill="${ink}"/>` +
    [330, 372, 408, 438].map((y, i) => `<rect x="${110 + i * 34}" y="${y}" width="${380 - i * 68}" height="14" fill="${ink}" opacity="${0.8 - i * 0.18}"/>`).join(""),
  bars: (ink) => [90, 170, 250, 330, 410, 490].map((x, i) =>
    `<rect x="${x}" y="${120 + ((i * 97) % 190)}" width="34" height="${340 - ((i * 97) % 190)}" fill="${ink}" opacity="${1 - i * 0.12}"/>`).join(""),
  rings: (ink) => [230, 180, 130, 80, 34].map((r, i) =>
    `<circle cx="340" cy="330" r="${r}" fill="none" stroke="${ink}" stroke-width="${8 + i * 3}"/>`).join(""),
  steps: (ink) => [0, 1, 2, 3, 4].map((i) =>
    `<rect x="${80 + i * 88}" y="${430 - i * 78}" width="88" height="${90 + i * 78}" fill="${ink}" opacity="${0.35 + i * 0.16}"/>`).join("")
};

/** @param {number} n */
function sleeve(n) {
  const [, , , ground, ink, shape] = RECORDS[n];
  return '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="600" viewBox="0 0 600 600">' +
    `<rect width="600" height="600" fill="${ground}"/>${SHAPES[shape](ink)}</svg>`;
}

/** @param {number} n */
const art = (n) => `/api/art?u=${n}`;

/** @param {number} n @param {string} uid @param {string} name @param {string} source */
function room(n, uid, name, source) {
  const [album, artist] = RECORDS[n];
  return { uid, name, source, playing: true, album, artist, art: art(n) };
}

const FIIO = "spotify:FiiO R7";
const ROOMS = [
  room(0, FIIO, "FiiO R7", "Spotify"), room(5, "sonos:2", "Kitchen", "Sonos"),
  room(6, "roon:3", "Study", "Roon"), room(3, "lyrion:4", "Garden", "Lyrion"),
  { uid: "sonos:5", name: "Hall", source: "Sonos", playing: false }
];

/** @param {string} id @param {string} name @param {boolean} enabled @param {object} [more] */
const choice = (id, name, enabled, more) => ({ id, name, enabled, ...more });
const ON = ["qobuz", "tidal", "spotify"];
const SETTINGS = {
  services: SERVICES.map(([id, name]) => choice(id, name, ON.includes(id))),
  reviews: [choice("albums", "Wikipedia", true)],
  zones: [...ROOMS.map((r) => choice(r.uid, r.name, true, { source: r.source })),
    choice("sonos:1", "Living room", false, { source: "Sonos" }),
    choice("android:this", "This device", true, { source: "Android" })]
};

/** The app's own genres, read out of the table it keeps them in. */
function genres() {
  const table = fs.readFileSync(GENRE_TABLE, "utf8");
  const rows = table.matchAll(/Triple\(\s*"([^"]+)",\s*"([^"]+)",\s*((?:"[^"]*"[\s+]*)+)\)/g);
  return [...rows].map(([, key, title, styles]) => ({
    key, title, styles: [...styles.matchAll(/"([^"]*)"/g)].map((part) => part[1]).join("").split(", ")
  }));
}

const [album, artist] = RECORDS[0];
const TRACK = "Slow Tide Coming";
/** [why it is there, the day it came out where that is this month] */
const WHY = [
  ["Because you played The Night Ferries", "2026-12-11"], ["Similar to Tin Parade"], ["Dream Pop, 2003"],
  ["New in Slowcore", "2026-12-04"], ["New in Shoegaze", "2026-12-18"], ["Similar to Osk"],
  ["Slowcore, 2024"], ["New in Dream Pop", "2026-12-18"], ["Reviewed by NME", "2026-12-11"]
];
/** The words an album in the library has. @param {number} n */
const saved = (n) => ({ uri: "spotify:album:" + n, album: RECORDS[n][0], artist: RECORDS[n][1], released: RECORDS[n][2],
  isPlaylist: false, saved: true, art: art(n) });
/** What Spotify has under the words in the picture of Search: [album, whose sleeve it borrows, year, what it is]. */
const FOUND = /** @type {[string, number, string, string][]} */ ([
  ["Cold Slipway", 6, "1992", ""], ["Tidewrack", 4, "1996", ""], ["Lamplighters", 7, "1994", "Single"],
  ["Live at the Boathouse", 3, "1999", ""], ["Pilot Cutter", 8, "2001", "EP"], ["The Far Shore", 5, "2004", ""]
]);
/** @param {URLSearchParams} asked */
function inLibrary(asked) {
  const words = asked.get("find");
  const all = asked.get("shelf") === "playlists" && words ? [] : RECORDS.map((_, n) => saved(n));
  const items = all.filter((one) => !words || one.artist.toLowerCase().includes(words));
  return { items, matches: items.length, total: HOME.albums, note: "", more: false, have: 1 };
}
/** @param {number[]} some */
const sleeves = (...some) => some.map(art);
const HOME = { albums: 1248, playlists: 24, note: "", more: false, have: 1, random: saved(5), sleeves: {
  added: sleeves(1, 4, 7, 8), playlists: sleeves(8, 3, 1, 6), random: sleeves(6, 0, 5, 2), marked: sleeves(2, 5, 0, 7) } };

const house = {
  here: { playing: false },
  full: { choose: true, rooms: ROOMS },
  on: ON,
  setup: { version: "1.0.59" },
  extras: {
    release: "1994-10-17", genre: "Alt. & Indie", bioUrl: "https://en.wikipedia.org/x", bioSource: "Wikipedia",
    bio: "Harbour Lights is the second studio album by the Night Ferries. It was recorded over one winter " +
      "in a boathouse, with the tide audible under most of its songs, and is named after the last thing the " +
      "band saw on the way home each night."
  },
  /** @param {string} _ @param {URL} u */
  answer(_, u) {
    /** @type {Record<string, any>} */
    const own = {
      "/api/settings": { json: SETTINGS },
      "/api/zones": { json: { selected: null, zones: ROOMS } },
      "/api/spotify": { json: { connected: true, onDevice: true, library: true, hasClientId: true, addWhen: "now", waiting: [],
        returnTo: "http://127.0.0.1:8748/spotify" } },
      "/api/spotify/library": { json: inLibrary(u.searchParams) },
      "/api/spotify/search": { json: { next: null, items: FOUND.map(([name, n, released, kind]) =>
        ({ ...saved(n), uri: "spotify:album:" + name, album: name, artist: "The Night Ferries", released, kind, saved: false })) } },
      "/api/spotify/home": { json: HOME },
      "/api/spotify/played": { json: { items: [0, 3, 6, 2, 4, 1].map(saved) } },
      "/api/spotify/library/genres": { json: { counts: COUNTS, note: "", more: false, have: 1 } },
      "/api/spotify/queue": { json: { waiting: [], note: "", next: SONGS.map(([title, n, s]) =>
        ({ title, album: RECORDS[n][0], artist: RECORDS[n][1], lengthMs: s * 1000, art: art(n), can: true })) } },
      "/api/spotify/player": { json: { shown: true, playing: true, device: "FiiO R7", uri: "spotify:album:0", saved: true,
        track: TRACK, atMs: 112_000, lengthMs: 266_000, shuffle: false, repeat: "off", volume: 40,
        sets: ["seek", "volume", "shuffle", "repeat"],
        buttons: ["previous", "pause", "next"].map((what) => ({ do: what, can: true })) } },
      "/api/similar": { json: { acts: [1, 2, 7].map((n) =>
        ({ album: RECORDS[n][0], name: RECORDS[n][1], year: RECORDS[n][2], url: "https://x.example/" })) } },
      "/api/genres": { json: { genres: genres(), decades: [1950, 1960, 1970, 1980, 1990, 2000, 2010, 2020] } },
      "/api/new": { json: { picks: RECORDS.map((r, n) =>
        ({ album: r[0], artist: r[1], released: WHY[n][1] ?? r[2], why: WHY[n][0], art: art(n) })) } }
    };
    if (u.pathname === "/api/art") return { text: sleeve(Number(u.searchParams.get("u"))), type: "image/svg+xml" };
    if (u.searchParams.get("zone") !== FIIO) return own[u.pathname];
    return u.pathname !== "/api/now-playing" ? own[u.pathname] : { json: {
      playing: true, album, artist, track: TRACK, source: "Spotify", service: "spotify", art: art(0), notices: [], grant: false,
      zone: { uid: FIIO, name: "FiiO R7", source: "Spotify", canQueue: true, canPlay: true }
    } };
  }
};

const app = await start();
const page = await app.open(house, { size: SIZE, context: { deviceScaleFactor: 2 },
  before: () => {
    const view = (/** @type {string} */ genre) =>
      ({ focus: { with: [genre], without: [], from: 0, to: 0 }, sort: "added", down: true });
    localStorage.setItem("sharecard.library", "1");
    localStorage.setItem("sharecard.library.bookmarks",
      JSON.stringify([{ name: "Evenings", view: view("jazz") }, { name: "Old rock", view: view("rock") }]));
    localStorage.setItem("sharecard.discover.sleeves", JSON.stringify([4, 2, 8, 5].map((n) => "/api/art?u=" + n)));
  } });

/** A picture down to the last thing on the screen, and no further. @param {string} name @param {string} [last] */
async function shot(name, last = ".foot") {
  await page.waitForTimeout(400);
  const bottom = await page.locator(last).last().evaluate((/** @type {Element} */ e) => e.getBoundingClientRect().bottom);
  await page.screenshot({ path: path.join(OUT, name + ".jpg"), type: "jpeg", quality: 88,
    clip: { x: 0, y: 0, width: SIZE.width, height: Math.min(SIZE.height, Math.ceil(bottom) + EDGE) } });
}

/** @param {string} row @param {string} ready @param {string} [name] */
async function setting(row, ready, name = row) {
  await page.click("#settings-" + row);
  await page.waitForSelector(ready);
  await shot(name);
  await page.click("#set-back");
}

await page.click("#mini >> text=Tap to choose one");
await page.waitForSelector(".room-grid");
await shot("rooms");
await page.click(".room >> nth=0");
await page.waitForSelector(".np .pause");
await shot("playing");
await page.click('.np [aria-label="Back"]');
await page.waitForSelector(".home-chance");
await shot("home");
await page.click(".mini-open");
await page.click("text=Queue");
await page.waitForSelector(".queue-row >> nth=4");
await shot("queue");
await page.click(".queue-edit");
await page.waitForSelector(".grip");
await shot("change");
await page.click('[aria-label="Share card"]');
await page.waitForSelector("#similar a");
await page.waitForFunction(() => document.querySelectorAll("#links a").length > 3);
await shot("app");
const card = await page.$eval("#stage > img", async (/** @type {HTMLImageElement} */ img) => {
  const canvas = document.createElement("canvas");
  canvas.width = img.naturalWidth;
  canvas.height = img.naturalHeight;
  canvas.getContext("2d")?.drawImage(img, 0, 0);
  return canvas.toDataURL("image/jpeg", 0.9);
});
fs.writeFileSync(path.join(OUT, "card.jpg"), Buffer.from(card.split(",")[1], "base64"));

await page.click("#settings");
await page.waitForSelector("#settings-updates");
await shot("settings");
await setting("zones", ".set-toggle");
await setting("services", ".set-toggle");
await setting("reviews", ".set-toggle");
await setting("spotify", "[data-way]");

/** @param {string} name @param {string[]} chips tapped in this order, starting from nothing */
async function bookmark(name, chips) {
  await page.click("#focus-clear");
  for (const chip of chips) await page.click(`.focus-chip[data-genre=${chip}]:not([data-style])`);
  await page.click("#focus-mark");
  await page.fill("#focus-name", name);
  await page.click("#focus-keep");
}
await page.click("#tab-library");
await page.waitForSelector(".newtile");
await shot("library");
await page.click("#library-focus");
await page.click(".focus-chip[data-genre=jazz]:not([data-style])");
await page.waitForSelector(".focus-chip[data-count]");
await shot("library-focus");
await page.click("#focus-clear");
await page.click("#tab-search");
await page.fill(".search-field input", "ferries");
await page.waitForSelector("text=Tidewrack");
await shot("search");
await page.click("#tab-new");
await page.click("#focus-open");
await page.waitForSelector(".genre");
await bookmark("Evenings", ["jazz", "soul"]);
await bookmark("Loud", ["metal", "rock"]);
await page.click("#focus-clear");
await page.click("#focus-show");
await page.waitForSelector(".newtile");
await shot("discover");
await page.click("#focus-open");
await page.click(".focus-chip[data-genre=rock]");
await page.click(".focus-chip[data-genre=metal]");
await page.click(".focus-chip[data-genre=metal]");
await page.click("[data-open=alt]");
await page.click("[data-style=Shoegaze]");
await page.click("[data-style='Dream Pop']");
await page.selectOption("[data-end=from]", "1980");
await page.selectOption("[data-end=to]", "2010");
await shot("focus");

if (page.faults.length) throw new Error(page.faults.join("\n"));
await app.stop();
console.log(`wrote ${fs.readdirSync(OUT).length} pictures to docs/screenshots`);
