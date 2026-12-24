// @ts-check
/*
 * The steps for letting the app see what this phone is playing. Android gives
 * that only to an app with notification access, and refuses the switch at first
 * for an app installed outside the Play Store: the way past the refusal appears
 * on App info only once it has refused, which is why the steps come in this
 * order.
 */
import { bind, errEl, escapeHtml, stage } from "./dom.js";
import { claimStage, clearCardRows, show } from "./stage.js";
import { getJson } from "./net.js";
import { shell } from "./shell.js";
import { menuRow } from "./settings/parts.js";
import { load } from "./playing.js";

/** @param {boolean} withBack there is a card behind this to go back to */
export function showGrant(withBack) {
  const app = shell && shell.openNotificationAccess && shell.openAppInfo ? shell : null;
  const step = (/** @type {string} */ id, /** @type {string} */ name,
    /** @type {string} */ tapped, /** @type {string} */ byHand) => app
    ? menuRow(id, name, tapped)
    : `<div class="set-row"><span class="set-row-text"><b>${escapeHtml(name)}</b>` +
      `<span class="set-row-note">${escapeHtml(byHand)}</span></span></div>`;
  show('<div class="wh set grant">' +
    '<h3 class="grant-title">Android is hiding what this phone is playing</h3>' +
    '<p class="set-note">Share Card needs notification access to see what Spotify, ' +
    "Qobuz and your other music apps are playing. It never reads your notifications.</p>" +
    step("grant-open", "1. Turn on notification access",
      "Tap the switch for Share Card, even if it looks greyed out",
      "Settings → Apps → Special app access → Notification access → Share Card. " +
        "Tap the switch even if it looks greyed out") +
    step("grant-restricted", "2. If Android refused, allow it here",
      "Opens App info. Tap ⋮ at the top right, then Allow restricted settings, then do step 1 again",
      "Settings → Apps → Share Card → ⋮ → Allow restricted settings, then do step 1 again") +
    '<p class="set-note">No ⋮ on App info? Android adds it only after it has refused ' +
    "you in step 1, so go back and tap that switch first.</p>" +
    '<div class="set-buttons">' +
    (withBack ? '<button id="grant-back">Back</button>' : "") +
    '<button id="grant-check">Check again</button></div></div>');
  bind("grant-open", () => app?.openNotificationAccess?.());
  bind("grant-restricted", () => app?.openAppInfo?.());
  bind("grant-back", () => load(false));
  bind("grant-check", () => checkGrant(true));
}

export function openGrant() {
  claimStage();
  clearCardRows();
  showGrant(true);
}

/** @param {boolean} asked by a tap, which has to be answered even when nothing changed */
export async function checkGrant(asked) {
  errEl.textContent = "";
  let granted = false;
  try {
    granted = !(await getJson("/api/now-playing?here=1")).grant;
  } catch {
    // No answer is not a yes.
  }
  if (!stage.querySelector(".grant")) return;
  if (granted) {
    load(false);
  } else if (asked) {
    errEl.textContent = "Not on yet. Tap the switch in step 1. If Android refuses, " +
      "do step 2 and then step 1 again.";
  }
}
