// @ts-check
/* One record from Discover or the library: its sleeve, what can be done with it, and where to read about it. */
import { actions, button, errEl, hintEl, link, relabel } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { claimStage, clearCardRows, showNode, spinner } from "./stage.js";
import { EMPTY, extrasOf, merge } from "./extras.js";
import { buildLinks, upgradeQobuz } from "./links.js";
import { musicApps } from "./prefer.js";
import { queueOnTap } from "./queue.js";
import { playNow } from "./player/play-now.js";
import { pickRoom } from "./player/row.js";
import { shell } from "./shell.js";
import { sleeve } from "./tiles.js";
import { showNewMusic } from "./discover.js";
import { saveButton } from "./library/save.js";
import { showLibrary } from "./library/screen.js";
import { showServicePicker } from "./settings/music-app.js";

/**
 * @typedef {import("./extras.js").Extras} Extras
 * @typedef {import("./state.js").Pick} Pick
 */

/** @param {Pick} pick */
export async function showRecord(pick) {
  const mine = claimStage();
  clearCardRows();
  spinner("Looking it up…");
  const params = new URLSearchParams({ album: pick.album, artist: pick.artist });
  // Asked for by name, or a service switched off for the cards has no link here.
  params.set("service", appsFor(pick).join(","));

  // The links need no lookup, so the screen is drawn with those and the words
  // join it when they arrive.
  const known = await lookUp("/api/extras?fast=1&" + params);
  if (mine !== state.token) return;
  showNode(sleeve(pick));
  state.record = { pick, extras: withReview(pick, known) };
  buildLinks(state.record.extras);
  hintEl.textContent = pick.why || "";
  drawRecordActions();

  const full = await lookUp("/api/extras?" + params);
  if (mine !== state.token || !state.record) return;
  state.record.extras = withReview(pick, merge(known, full));
  buildLinks(state.record.extras);
  upgradeQobuz(mine, pick.album, pick.artist, musicApps().includes("qobuz"));
}

/** What is in the library is Spotify's, whichever apps are chosen. @param {Pick} pick */
const appsFor = (pick) => pick.uri ? [...new Set(["spotify", ...musicApps()])] : musicApps();

/** @param {string} url */
async function lookUp(url) {
  try {
    return extrasOf(await getJson(url));
  } catch {
    return EMPTY;
  }
}

/** With the review this record was found in. @param {Pick} pick @param {Extras} found @returns {Extras} */
function withReview(pick, found) {
  if (!pick.readAt || !pick.readAtName) return found;
  return { ...found, review: { url: pick.readAt, name: pick.readAtName + " review" } };
}

/** The buttons: play it now, open it in a chosen app, choose others, go back. */
export function drawRecordActions() {
  if (!state.record) return;
  const { pick, extras } = state.record;
  const apps = appsFor(pick);
  const openers = apps.map((app) => opener(app, pick, extras)).filter((b) => b !== null);
  const change = () => showServicePicker(() => showRecord(pick));
  const others = [];
  // Where a tap can add it, this phone may tell Spotify what to do.
  if (extras.preferred.some((l) => l.queue)) {
    openers.unshift(playButton(pick));
    others.push(saveButton(pick));
  }
  if (!pick.uri) {
    others.push(openers.length ? tapped("", "Change apps", change) : tapped("primary", "Choose your music app", change));
  }
  const back = pick.uri ? tapped("", "Back to Library", () => showLibrary(false))
    : tapped("", "Back to Discover", () => showNewMusic(false));
  actions.replaceChildren(...openers, ...others, back);
  // Four in one row are too narrow for their names.
  for (const b of actions.children) b.classList.toggle("half", openers.length > 1);
  upgradeQobuz(state.token, pick.album, pick.artist, apps.includes("qobuz"));
}

/** Plays it where Spotify is playing. @param {Pick} pick */
export function playButton({ album, artist, uri }) {
  const b = button("primary", "Play now");
  b.onclick = () => playNow({ album, artist, uri }, (is, said) => {
    b.disabled = is === "starting";
    relabel(b, said);
  }, pickRoom);
  return b;
}

/** What opens the record in one app, or null when there is no link to it. @param {string} app @param {Pick} pick @param {Extras} extras */
function opener(app, pick, extras) {
  if (app === "roon") return tapped("primary", "Open Roon", () => openRoon(pick));
  const target = [...extras.preferred, ...extras.links].find((l) => l.service === app);
  if (!target) return null;
  const a = link(target.url, (target.queue ? "Add to " : "Find on ") + target.name, "primary");
  a.dataset.service = app;
  if (target.queue) queueOnTap(a, { zone: target.queue, album: pick.album, artist: pick.artist, uri: pick.uri });
  return a;
}

/** @param {string} className @param {string} label @param {() => void} does */
export function tapped(className, label, does) {
  const b = button(className, label);
  b.onclick = () => does();
  return b;
}

/** Roon has no address for an album, so its app is opened with the name on the clipboard. @param {Pick} pick */
function openRoon(pick) {
  errEl.textContent = "";
  if (shell?.openRoon?.(pick.artist, pick.album)) {
    hintEl.textContent = "The name is copied. Paste it into Roon’s search.";
  } else {
    errEl.textContent = "Roon could not be opened. Is it installed on this phone?";
  }
}
