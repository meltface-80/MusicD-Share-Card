// @ts-check
import { bind, el } from "../dom.js";
import { state } from "../state.js";
import { panel } from "../stage.js";
import { load } from "../playing.js";
import { menuRow, refreshSetup } from "./parts.js";
import { showDiagnostics } from "./diagnostics.js";
import { showReviews, showServices, showZones } from "./switches.js";
import { showServicePicker } from "./music-app.js";
import { showSpotify } from "./spotify.js";
import { showUpdates } from "./updates.js";
import { showWebhookSettings } from "./webhooks.js";

const PROJECT_URL = "https://meltface-80.github.io/MusicD-Share-Card/";

export function showSettings() {
  panel(
    '<h2 class="set-title">Settings</h2>',
    menuRow("settings-services", "Services", "Which streaming links appear under the card"),
    menuRow("settings-app", "Music apps", "The one or two apps Discover opens a record in"),
    menuRow("settings-spotify", "Spotify", "Add records to the end of what it is playing"),
    menuRow("settings-reviews", "Reviews", "Album reviews and scores"),
    menuRow("settings-zones", "Zones", "Which rooms this app may show"),
    menuRow("settings-webhooks", "Webhooks", "Post the card to a Discord channel"),
    menuRow("settings-updates", "Updates", "Check for a new version and install it here"),
    menuRow("settings-diagnostics", "Diagnostics", "What this app found, and its log as a file"),
    '<div class="wh-buttons"><button id="set-back">Done</button></div>',
    '<p class="set-foot">MusicD Share Card <span id="set-version"></span> &middot; ' +
      `<a href="${PROJECT_URL}" rel="noreferrer">${new URL(PROJECT_URL).host}</a></p>`
  );
  bind("settings-services", showServices);
  bind("settings-app", () => showServicePicker(showSettings));
  bind("settings-spotify", () => showSpotify());
  bind("settings-reviews", showReviews);
  bind("settings-zones", showZones);
  bind("settings-webhooks", showWebhookSettings);
  bind("settings-updates", showUpdates);
  bind("settings-diagnostics", showDiagnostics);
  bind("set-back", () => load(false));
  showVersion();
}

/** Asked for here when the first card is still loading and nothing has asked yet. */
async function showVersion() {
  const place = el("set-version");
  if (!state.setup.version) await refreshSetup();
  place.textContent = state.setup.version;
}
