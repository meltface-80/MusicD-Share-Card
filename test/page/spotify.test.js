// @ts-check
/* Connecting Spotify, choosing when a record is added, and adding one. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const APART = {
  connected: false, onDevice: true, returnTo: "http://127.0.0.1:8748/spotify",
  hasClientId: false, addWhen: "now", waiting: []
};
const CONNECTED = { ...APART, connected: true, hasClientId: true };

/** The Spotify screen, over a server that keeps what is posted. @param {any} account @param {any} [options] */
async function openSpotify(account, options) {
  /** @type {[string, any][]} */
  const posted = [];
  const held = { account };
  const page = await app.open({ full: onPhone, answer(method, u, body) {
    if (!u.pathname.startsWith("/api/spotify")) return undefined;
    if (method === "POST") posted.push([u.pathname, JSON.parse(body)]);
    if (u.pathname === "/api/spotify/sign-in") return { json: { url: "https://accounts.spotify.com/authorize?x=1" } };
    return { json: held.account };
  } }, options);
  await page.route("https://accounts.spotify.com/**", (/** @type {any} */ route) =>
    route.fulfill({ status: 204, body: "" }));
  await page.waitForSelector("#stage > img");
  await page.click("#settings");
  await page.click("#settings-spotify");
  return { page, posted, held };
}

test("the steps give the address to copy, and Connect opens Spotify's own page", async () => {
  const { page, posted, held } = await openSpotify(APART);
  assert.equal(await page.textContent(".pick"), "http://127.0.0.1:8748/spotify");
  assert.equal(await page.getAttribute(".steps a", "href"), "https://developer.spotify.com/dashboard");
  await page.fill("#sp-client", " 0123456789abcdef0123456789abcdef ");
  const opened = page.waitForRequest("https://accounts.spotify.com/**");
  await page.click("#sp-connect");
  await opened;
  assert.deepEqual(posted, [["/api/spotify/sign-in", { clientId: "0123456789abcdef0123456789abcdef" }]]);
  held.account = CONNECTED;
  await page.click("#sp-done");
  await page.waitForSelector("text=Connected.");
  assert.deepEqual(page.faults, []);
});

test("both ways can be chosen, one at a time, and what waits can be let go", async () => {
  const { page, posted, held } = await openSpotify(CONNECTED);
  await page.waitForSelector("[data-way]");
  const chosen = () => page.getAttribute('[aria-pressed="true"]', "data-way");
  assert.equal(await page.locator("[data-way]").count(), 2);
  assert.equal(await chosen(), "now");
  assert.equal(await page.locator("#sp-forget").count(), 0);

  held.account = { ...CONNECTED, addWhen: "last", waiting: [{ album: "Dirty <b>", artist: "Sonic Youth" }] };
  await page.click('[data-way="last"]');
  await page.waitForSelector("text=Waiting for the last song: Dirty <b> by Sonic Youth.");
  assert.equal(await chosen(), "last");
  held.account = { ...CONNECTED, addWhen: "last" };
  await page.click("#sp-forget");
  await page.waitForSelector("#sp-forget", { state: "detached" });
  held.account = { ...APART, hasClientId: true };
  await page.click("#sp-off");
  await page.waitForSelector("#sp-client");
  assert.deepEqual(posted.map(([, body]) => body), [{ addWhen: "last" }, { do: "forget" }, { do: "disconnect" }]);
  assert.match(await page.getAttribute("#sp-client", "placeholder"), /kept/);
});

test("on another device it says where to do it", async () => {
  const { page } = await openSpotify({ ...CONNECTED, onDevice: false });
  await page.waitForSelector("text=Open this screen on the phone");
  assert.equal(await page.locator("#sp-connect, #sp-off, [data-way]").count(), 0);
});

/** The page Spotify sends the browser back to. @param {string} search @param {(body: any) => any} answer */
async function comeBack(search, answer) {
  /** @type {any[]} */
  const sent = [];
  const page = await app.open({ answer(method, u, body) {
    if (u.pathname !== "/api/spotify/signed-in") return undefined;
    sent.push([method, JSON.parse(body)]);
    return answer(body);
  } }, { shell: false });
  await page.goto(new URL("/spotify.html" + search, page.url()).href);
  await page.waitForFunction(() => document.getElementById("says")?.textContent !== "Connecting Spotify…");
  return { page, sent, says: await page.textContent("#says") };
}

test("the way back hands the code on, and leaves none in the address", async () => {
  const { page, sent, says } = await comeBack("?code=abc&state=xyz", () => ({ json: CONNECTED }));
  assert.deepEqual(sent, [["POST", { code: "abc", state: "xyz" }]]);
  assert.match(says, /connected/);
  assert.equal(new URL(page.url()).search, "");
  const refused = await comeBack("?error=access_denied&state=xyz",
    () => ({ status: 400, json: { error: "Spotify was not connected: you did not allow it." } }));
  assert.equal(refused.says, "Spotify was not connected: you did not allow it.");
});

test("a suggestion says when it joins, and what went wrong with part of it", async () => {
  const zone = { uid: "android:this", name: "This device", source: "Android", canQueue: true };
  let answer = { queued: true, said: "Waits for the last song", detail: "", partly: /** @type {any} */ (null) };
  const page = await app.open({ full: { ...onPhone, service: "spotify", zone }, on: ["spotify"], answer(_, u) {
    return u.pathname === "/api/queue" ? { json: answer } : undefined;
  } });
  await page.click(".sim-queue");
  await page.waitForSelector(".sim-queued >> text=Waits for the last song");
  answer = { queued: true, said: "Added in part", detail: "", partly: "Only 2 of 3 songs were added." };
  await page.click("#refresh");
  await page.waitForSelector("text=Sonic Youth · Goo (1990)");
  await page.click(".sim-queue");
  await page.waitForSelector("text=Added in part");
  assert.equal(await page.textContent("#err"), "Only 2 of 3 songs were added.");
});

test("a suggestion is added to Spotify when a speaker is on the card, and to the room where it has a queue", async () => {
  /** @type {any[]} */
  const sent = [];
  const speaker = { ...onPhone, source: "UPnP", zone: { uid: "upnp:w", name: "WiiM", source: "UPnP", canQueue: false } };
  /** @type {import("./support.js").House["answer"]} */
  const answer = (_, u, body) => {
    if (u.pathname === "/api/similar") {
      return { json: { acts: [
        { name: "Slint", album: "Spiderland", url: "https://spotify.example/s", queue: "android:this" },
        { name: "Low", album: "Trust", url: "https://spotify.example/l" }
      ] } };
    }
    if (u.pathname !== "/api/queue") return undefined;
    sent.push(JSON.parse(body));
    return { json: { queued: true, said: "Added to the end" } };
  };
  const page = await app.open({ full: speaker, answer });
  await page.click("text=Slint · Spiderland");
  await page.waitForSelector("text=Added to the end");
  assert.equal(await page.locator(".sim-queue").count(), 1, "one without a queue is a link and nothing else");
  app.set({ full: { ...speaker, source: "Roon", zone: { ...speaker.zone, uid: "roon:s", canQueue: true } }, answer });
  await page.click("#refresh");
  await page.click("text=Slint · Spiderland");
  await page.waitForSelector("text=Added to the end");
  assert.deepEqual(sent.map((s) => s.zone), ["android:this", "roon:s"]);
});

test("a record in Discover is added to Spotify, and opened there when it cannot be", async () => {
  /** @type {any[]} */
  const sent = [];
  let queued = true;
  const preferred = [
    { service: "spotify", name: "Spotify", url: "https://spotify.example/search", queue: "android:this" },
    { service: "tidal", name: "TIDAL", url: "https://tidal.example/search" }
  ];
  const page = await app.open({ full: onPhone, extras: { preferred }, answer(_, u, body) {
    if (u.pathname !== "/api/queue") return undefined;
    sent.push(JSON.parse(body));
    return { json: queued ? { queued, said: "Added to the end" } : { queued, detail: "Spotify is paused." } };
  } }, { before: () => localStorage.setItem("sharecard.preferredService", "spotify,tidal") });
  await page.waitForSelector("#stage > img");
  await page.click("#tab-new");
  await page.click(".newtile >> nth=0");
  await page.waitForSelector("text=Add to Spotify");
  assert.equal(await page.textContent('[data-service="tidal"]'), "Find on TIDAL");
  await page.click("text=Add to Spotify");
  await page.waitForSelector("text=Added to the end");
  assert.equal(sent[0].zone, "android:this");
  assert.equal(sent[0].artist, "Ty Segall");

  queued = false;
  const popup = page.waitForEvent("popup");
  await page.click("text=Added to the end");
  await popup;
  assert.equal(await page.textContent("#err"), "Spotify is paused.");
});
