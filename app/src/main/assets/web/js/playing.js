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
import { refreshSetup } from "./settings/parts.js";
import { loadWebhooks } from "./settings/webhooks.js";
import { note } from "./log.js";

/** How long the phone's own answer may take before its steps are shown meanwhile. */
const GRANT_WAIT_MS = 1200;

/** @param {boolean} force look for players again rather than trusting the last look */
export async function load(force) {
  const mine = claimStage();
  selectTab("card");
  clearCardRows();
  state.notice = "";
  state.requests = new AbortController();
  const signal = { signal: state.requests.signal };
  busy(true);
  spinner("Looking for what’s playing…");

  /** @type {ReturnType<typeof setTimeout> | undefined} */
  let grantTimer;
  try {
    if (!zoneSel.value) {
      // The phone itself is asked first: it answers without the network, so its
      // card does not wait for a search of the house.
      const here = await askHere(signal);
      if (mine !== state.token) return;
      if (here.album || here.artist) {
        loadZones(force, signal);
        await prepare(signal);
        if (mine === state.token) await buildCard(mine, here);
        return;
      }
      if (here.grant) {
        grantTimer = setTimeout(() => { if (mine === state.token) showGrant(false); }, GRANT_WAIT_MS);
      }
    }

    await loadZones(force, signal);
    await prepare(signal);
    if (mine !== state.token) return;
    const params = new URLSearchParams();
    if (zoneSel.value) params.set("zone", zoneSel.value);
    if (force) params.set("refresh", "1");
    const playing = await getJson("/api/now-playing?" + params, signal);
    if (mine !== state.token) return;
    clearTimeout(grantTimer);
    await showAnswer(mine, playing);
  } catch (e) {
    if (mine !== state.token || isAborted(e)) return;
    message("Could not build the card.");
    errEl.textContent = errorText(e);
    note("error", "the card could not be built: " + errorText(e));
  } finally {
    clearTimeout(grantTimer);
    if (mine === state.token) busy(false);
  }
}

/** @param {number} mine @param {any} playing */
async function showAnswer(mine, playing) {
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
  if (playing.album || playing.artist) {
    await buildCard(mine, playing);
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
    return {};
  }
}

/** What the row under the card needs before it can be drawn. @param {RequestInit} signal */
async function prepare(signal) {
  if (!state.setup.version) await refreshSetup();
  await loadWebhooks(signal);
}

/** @param {boolean} force @param {RequestInit} signal */
async function loadZones(force, signal) {
  let data;
  try {
    data = await getJson("/api/zones" + (force ? "?refresh=1" : ""), signal);
  } catch {
    return;
  }
  /** @type {import("./state.js").Zone[]} */
  const zones = data.zones || [];
  zoneWrap.classList.toggle("hidden", zones.length < 2);
  if (zones.length < 2) return;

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
