// @ts-check
/* Settings, Updates: which version this is, whether there is a newer one, and installing it. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText } from "../net.js";
import { claimStage, spinnerHtml } from "../stage.js";
import { check, install, progressText, status } from "../update.js";
import { showSettings } from "./menu.js";
import { settingsPanel } from "./parts.js";

const TITLE = '<h2 class="set-title">Updates</h2>';
const BACK = '<button id="set-back">Back</button>';

export async function showUpdates() {
  claimStage();
  settingsPanel(TITLE, spinnerHtml("Checking…"));
  const mine = state.token;
  try {
    const now = await status();
    const s = now.onDevice && now.supported !== false ? await check() : now;
    if (mine === state.token) draw(s);
  } catch (e) {
    if (mine !== state.token) return;
    settingsPanel(TITLE, `<div class="set-buttons">${BACK}</div>`);
    bind("set-back", () => showSettings());
    errEl.textContent = errorText(e);
  }
}

/** @param {import("../update.js").UpdateState} s */
function draw(s) {
  const working = progressText(s);
  const mayInstall = s.onDevice && s.available && !s.blocked && !working;
  settingsPanel(
    TITLE,
    `<div class="set-row"><span class="set-row-text"><b>Installed</b></span>` +
      `<span>${escapeHtml(s.current)}</span></div>`,
    `<div class="set-row"><span class="set-row-text"><b>Newest</b></span>` +
      `<span>${escapeHtml(s.latest || "Not known")}</span></div>`,
    `<p class="set-note" id="update-says" role="status">${escapeHtml(working || says(s))}</p>`,
    '<div class="set-buttons">' +
      (mayInstall ? `<button class="primary" id="update-install">Update to ${escapeHtml(s.latest)}</button>` : "") +
      (s.onDevice && !working ? '<button id="update-check">Check again</button>' : "") + BACK + "</div>"
  );
  bind("update-install", run);
  bind("update-check", showUpdates);
  bind("set-back", () => showSettings());
}

/** @param {import("../update.js").UpdateState} s */
function says(s) {
  if (!s.onDevice) return "Open Share Card on the phone it is installed on to update it.";
  if (s.supported === false) return "This build cannot update itself.";
  if (s.phase.name === "error") return s.phase.error || "The update failed.";
  // The answer is often the same and back at once, which looks like a button that did nothing.
  if (!s.available) return `This is the newest version. Checked at ${new Date().toLocaleTimeString()}.`;
  return s.blocked || "Your settings are kept. Android asks you to confirm before it installs.";
}

async function run() {
  const mine = state.token;
  let last = mine;
  try {
    await install((s) => {
      // Each step is drawn as a screen of its own, so another number than the
      // last one drawn means somebody has gone elsewhere.
      if (state.token !== last || !stage.querySelector("#update-says")) return false;
      draw(s);
      last = state.token;
      return true;
    });
  } catch (e) {
    if (state.token === last) errEl.textContent = "Could not update: " + errorText(e);
  }
}
