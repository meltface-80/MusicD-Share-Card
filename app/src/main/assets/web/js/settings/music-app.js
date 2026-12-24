// @ts-check
/* Choosing the apps Discover opens a record in. Every service is offered, switched on or not. */
import { bind, el, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { claimStage, panel } from "../stage.js";
import { canOpenRoon } from "../shell.js";
import { musicApps, preferredService, toggleApp } from "../prefer.js";
import { loadSettings } from "./parts.js";

/** @typedef {{ id: string, name: string, note: string }} Choice */

/** @param {() => void} back where to go when the choosing is done */
export async function showServicePicker(back) {
  const mine = claimStage();
  if (!(state.settings.services || []).length) await loadSettings(false);
  if (mine !== state.token) return;
  const apps = (state.settings.services || []).map((s) => ({ id: s.id, name: s.name, note: "" }));
  if (canOpenRoon()) {
    apps.push({
      id: "roon", name: "Roon",
      note: "Opens the app with the name copied, to paste into its search"
    });
  }
  panel(
    '<h2 class="set-title">Music apps</h2>',
    '<p class="set-note">Choose one or two. Discover has a button for each. Kept on this device.</p>',
    '<p class="set-note" id="app-first"></p>',
    ...apps.map(appRow),
    '<div class="set-buttons"><button id="set-back">Done</button></div>'
  );
  mark(apps);
  if (!apps.length) errEl.textContent = "Could not reach the card server.";
  bind("set-back", back);
  for (const row of rows()) {
    row.onclick = () => {
      const room = toggleApp(row.dataset.app || "");
      errEl.textContent = room ? "" : "Two at most. Tap one of yours to take it off first.";
      mark(apps);
    };
  }
}

/** @param {Choice} choice */
function appRow(choice) {
  return `<button class="set-row" data-app="${escapeHtml(choice.id)}">` +
    `<span class="set-row-text"><b>${escapeHtml(choice.name)}</b>` +
    (choice.note ? `<span class="set-row-note">${escapeHtml(choice.note)}</span>` : "") +
    '</span><span class="set-tick" aria-hidden="true">✓</span></button>';
}

/** @returns {NodeListOf<HTMLButtonElement>} */
function rows() {
  return stage.querySelectorAll("[data-app]");
}

/** Show what is chosen, in place, so nothing moves under the next tap. @param {Choice[]} apps */
function mark(apps) {
  const chosen = musicApps();
  for (const row of rows()) row.setAttribute("aria-pressed", String(chosen.includes(row.dataset.app || "")));
  const first = apps.find((choice) => choice.id === preferredService());
  el("app-first").textContent = first ? `The suggestions under the card open in ${first.name}.` : "";
}
