// @ts-check
/* The Playing tab: what is playing now, as a card, a choice of rooms or a reason. */
import { errEl, hintEl, stage, zoneSel, zoneWrap } from "./dom.js";
import { state } from "./state.js";
import { errorText, getJson, isAborted } from "./net.js";
import { busy, claimStage, clearCardRows, message, selectTab, spinner } from "./stage.js";
import { buildCard } from "./card-screen.js";
import { drawHint } from "./hint.js";
import { showChooser } from "./chooser.js";
import { showGrant } from "./grant.js";
import { offerDiagnostics } from "./settings/diagnostics.js";
import { note } from "./log.js";

/** How long the phone's own answer may take before its steps are shown meanwhile. */
const GRANT_WAIT_MS = 1200;

/** @param {boolean} force look for players again rather than trusting the last look */
export async function load(force) {
  const mine = claimStage();
  selectTab("card");
  // Refresh asks about the card on screen, which stays there until there is something to put in its place.
  if (!force || !state.card) {
    clearCardRows();
    spinner("Looking for what’s playing…");
  }
  state.notice = "";
  state.requests = new AbortController();
  busy(true);

  /** @type {ReturnType<typeof setTimeout> | undefined} */
  let grantTimer;
  try {
    await answers(force, { signal: state.requests.signal }, (playing) => {
      if (mine !== state.token) return null;
      clearTimeout(grantTimer);
      if (playing.settled === false && playing.grant && !isRecord(playing)) {
        grantTimer = setTimeout(() => { if (mine === state.token) showGrant(false); }, GRANT_WAIT_MS);
      }
      return showAnswer(mine, playing);
    });
  } catch (e) {
    if (mine !== state.token || isAborted(e)) return;
    clearCardRows();
    message("Could not build the card.");
    errEl.textContent = errorText(e);
    note("error", "the card could not be built: " + errorText(e));
  } finally {
    clearTimeout(grantTimer);
    if (mine === state.token) busy(false);
  }
}

/**
 * Asks what is playing until the server says that an answer is the last word: first this phone,
 * which needs no network, then the rooms known now, then all there are once the house has been
 * searched. Each answer is shown as it comes, and `show` says null when nobody is waiting any more.
 * @param {boolean} force @param {RequestInit} signal
 * @param {(playing: any) => Promise<void> | null} show
 */
async function answers(force, signal, show) {
  const here = zoneSel.value ? { settled: false } : await askHere(signal);
  let shown = show(here);
  const rooms = showRooms(force, signal);
  // A page that has just opened starts from the room the server remembers.
  if (!force) await rooms;
  let more = here.settled ? null : force ? "refresh" : "now";
  while (shown && more) {
    const params = new URLSearchParams();
    if (zoneSel.value) params.set("zone", zoneSel.value);
    if (more !== "now") params.set(more, "1");
    const playing = await getJson("/api/now-playing?" + params, signal);
    shown = show(playing);
    more = playing.settled === false && more !== "found" ? "found" : null;
  }
  await shown;
}

/** @param {any} playing */
const isRecord = (playing) => !!(playing.album || playing.artist);

/** @param {number} mine @param {any} playing */
async function showAnswer(mine, playing) {
  if (isRecord(playing)) {
    await buildCard(mine, playing);
    return;
  }
  // Nothing yet is not nothing: the next answer may have more to say.
  if (playing.settled === false) return;

  clearCardRows();
  const notices = (playing.notices || []).join(" ");
  // The server decides when there is a choice to make; the page never counts rooms.
  if (playing.choose) {
    showChooser(playing.rooms || [], (uid) => {
      zoneSel.value = uid;
      load(false);
    });
    state.grantNeeded = !!playing.grant;
    drawHint(notices || "Tap a room to make its card.");
    return;
  }
  if (playing.grant) {
    if (!stage.querySelector(".grant")) showGrant(false);
    hintEl.textContent = notices;
    return;
  }
  message(playing.reason || "Nothing is playing.");
  const noPlayers = !playing.reason || playing.reason.startsWith("No players");
  hintEl.textContent = notices || (noPlayers
    ? "The app cannot see any players. Run the check below to find out why."
    : "Start something playing, then press refresh.");
  if (noPlayers && !notices) offerDiagnostics();
}

/** What this phone is playing; an app too old to be asked answers with nothing. @param {RequestInit} signal */
async function askHere(signal) {
  try {
    return await getJson("/api/now-playing?here=1", signal);
  } catch (e) {
    if (isAborted(e)) throw e;
    return { settled: false };
  }
}

/** The rooms known now, and later those that a search still going finds. @param {boolean} force @param {RequestInit} signal */
async function showRooms(force, signal) {
  if ((await listRooms(force ? "?refresh=1" : "", signal))?.searching) listRooms("?found=1", signal);
}

/** @param {string} query @param {RequestInit} signal */
async function listRooms(query, signal) {
  let data;
  try {
    data = await getJson("/api/zones" + query, signal);
  } catch {
    return null;
  }
  fillPicker(data);
  return data;
}

/** @param {any} data */
function fillPicker(data) {
  /** @type {import("./state.js").Zone[]} */
  const zones = data.zones || [];
  zoneWrap.classList.toggle("hidden", zones.length < 2);
  if (zones.length < 2) return;
  // Changed only when the rooms are others, or it would close under somebody's finger.
  const names = JSON.stringify(zones);
  if (zoneSel.dataset.rooms === names) return;
  zoneSel.dataset.rooms = names;

  // The server's remembered room is only a start for a page nobody has touched:
  // an empty picker is also how "Whatever's playing" is chosen.
  const chosen = state.pickerUsed ? zoneSel.value : (zoneSel.value || data.selected || "");
  const manySources = new Set(zones.map((z) => z.source)).size > 1;
  zoneSel.replaceChildren(
    new Option("Whatever’s playing", ""),
    ...zones.map((z) => new Option(
      manySources && z.source ? `${z.name} (${z.source})` : z.name, z.uid)));
  zoneSel.value = zones.some((z) => z.uid === chosen) ? chosen : "";
}
