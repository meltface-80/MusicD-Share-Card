// @ts-check
/* The three screens of switches: services, reviews and rooms. */
import { state } from "../state.js";
import { claimStage, spinnerHtml } from "../stage.js";
import { backRow, loadSettings, refreshSetup, settingsPanel, toggleRow, wireToggles } from "./parts.js";

/** @param {string} text */
const say = (text) => `<p class="set-note">${text}</p>`;

/** @param {import("../state.js").Choice[]} choices */
const switches = (choices) => choices.map((c) => toggleRow(c.id, c.name, "", c.enabled)).join("");

export async function showServices() {
  const mine = claimStage();
  await refreshSetup();
  await loadSettings(false);
  if (mine !== state.token) return;
  settingsPanel(
    '<h2 class="set-title">Services</h2>',
    say("Switched off, a service is not linked under the card and is not looked up."),
    switches(state.settings.services || []),
    backRow()
  );
  wireToggles("services", showServices);
}

export async function showReviews() {
  const mine = claimStage();
  await refreshSetup();
  await loadSettings(false);
  if (mine !== state.token) return;
  settingsPanel(
    '<h2 class="set-title">Album reviews</h2>',
    say("A few lines about the album, on its card. Switched off, they are not looked up."),
    switches(state.settings.reviews || []),
    backRow()
  );
  wireToggles("reviews", showReviews);
}

export async function showZones() {
  // Finding rooms is a search of the network and takes seconds, so something is
  // on screen before it starts.
  claimStage();
  settingsPanel('<h2 class="set-title">Zones</h2>', spinnerHtml("Looking for rooms…"));
  const mine = state.token;
  await refreshSetup();
  await loadSettings(true);
  if (mine !== state.token) return;
  const zones = state.settings.zones || [];
  settingsPanel(
    '<h2 class="set-title">Zones</h2>',
    say(zones.length
      ? "Only the rooms switched on here appear in the picker. " +
        "Anything powered off joins this list when it answers, and a player with Spotify on it " +
        "when Spotify is open there and connected in Settings."
      : "No rooms have answered yet. Anything powered off " +
        "appears here once it does — press Refresh to look again."),
    zones.map((z) => toggleRow(z.uid, z.name, z.source || "", !!z.enabled)).join(""),
    backRow()
  );
  wireToggles("zones", showZones);
}
