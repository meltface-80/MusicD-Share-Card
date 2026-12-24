// @ts-check
/* One record from Discover: its sleeve, the apps to open it in, and where to read about it. */
import { actions, button, errEl, escapeHtml, hintEl, link, relabel } from "./dom.js";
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
import { showNewMusic } from "./discover.js";
import { showServicePicker } from "./settings/music-app.js";

/**
 * @typedef {import("./extras.js").Extras} Extras
 * @typedef {import("./state.js").Pick} Pick
 */

/** @param {Pick} pick */
export async function showNewRecord(pick) {
  const mine = claimStage();
  clearCardRows();
  spinner("Looking it up…");
  const params = new URLSearchParams({ album: pick.album, artist: pick.artist });
  // Asked for by name, or a service switched off for the cards has no link here.
  params.set("service", musicApps().join(","));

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

/** @param {string} url */
async function lookUp(url) {
  try {
    return extrasOf(await getJson(url));
  } catch {
    return EMPTY;
  }
}

/** @param {Pick} pick */
function sleeve(pick) {
  const one = document.createElement("div");
  one.className = "newone";
  one.innerHTML = (pick.art
    ? `<img class="newone-art" src="${escapeHtml(pick.art)}" alt="">`
    : '<div class="newone-art blank">♪</div>') +
    `<p class="newone-name">${escapeHtml(pick.album)}</p>` +
    `<p class="newone-act">${escapeHtml(pick.artist)}` +
    `${pick.released ? " · " + escapeHtml(pick.released) : ""}</p>`;
  return one;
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
  const apps = musicApps();
  const openers = apps.map((app) => opener(app, pick, extras)).filter((b) => b !== null);
  if (extras.preferred.some((l) => l.queue)) openers.unshift(player(pick));
  const change = () => showServicePicker(() => showNewRecord(pick));

  actions.replaceChildren(
    ...openers,
    openers.length ? tapped("", "Change apps", change) : tapped("primary", "Choose your music app", change),
    tapped("", "Back to Discover", () => showNewMusic(false))
  );
  // Four in one row are too narrow for their names.
  for (const b of actions.children) b.classList.toggle("half", openers.length > 1);
  upgradeQobuz(state.token, pick.album, pick.artist, apps.includes("qobuz"));
}

/** Plays the record where Spotify is playing. @param {Pick} pick */
function player({ album, artist }) {
  const b = button("primary", "Play now");
  b.onclick = () => playNow({ album, artist }, (is, said) => {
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
  if (target.queue) queueOnTap(a, { zone: target.queue, album: pick.album, artist: pick.artist });
  return a;
}

/** @param {string} className @param {string} label @param {() => void} does */
function tapped(className, label, does) {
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
