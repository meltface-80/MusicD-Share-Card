// @ts-check
/* One record from Discover: its sleeve, the app to open it in, and where to read about it. */
import { actions, button, errEl, escapeHtml, hintEl, link } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { claimStage, clearCardRows, showNode, spinner } from "./stage.js";
import { EMPTY, extrasOf, merge } from "./extras.js";
import { buildLinks, upgradeQobuz } from "./links.js";
import { discoverApp } from "./prefer.js";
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
  const app = discoverApp();
  // Asked for by name, or a service switched off for the cards has no link here.
  if (app && app !== "roon") params.set("service", app);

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
  upgradeQobuz(mine, pick.album, pick.artist, discoverApp() === "qobuz");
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

/**
 * The review this record was found in takes the review link, and its publisher
 * is not offered a second time among the others.
 * @param {Pick} pick @param {Extras} found @returns {Extras}
 */
function withReview(pick, found) {
  if (!pick.readAt || !pick.readAtName) return found;
  return {
    ...found,
    reviewUrl: pick.readAt,
    reviewName: pick.readAtName + " review",
    reading: found.reading.filter((r) => r.name !== pick.readAtName)
  };
}

/** The buttons: open it in the chosen app, choose another, go back. */
export function drawRecordActions() {
  if (!state.record) return;
  const { pick, extras } = state.record;
  const app = discoverApp();
  const target = [extras.preferred, ...extras.links].find((l) => l && l.url && l.service === app);
  const change = () => showServicePicker(() => showNewRecord(pick));

  actions.replaceChildren();
  if (app === "roon") {
    addButton("primary", "Open Roon", () => openRoon(pick));
  } else if (target) {
    const a = link(target.url, "Find on " + target.name, "primary");
    a.dataset.service = target.service;
    actions.appendChild(a);
  }
  if (app === "roon" || target) addButton("", "Change app", change);
  else addButton("primary", "Choose your music app", change);
  addButton("", "Back to Discover", () => showNewMusic(false));
  upgradeQobuz(state.token, pick.album, pick.artist, app === "qobuz");
}

/** @param {string} className @param {string} label @param {() => void} tapped */
function addButton(className, label, tapped) {
  const b = button(className, label);
  b.onclick = () => tapped();
  actions.appendChild(b);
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
