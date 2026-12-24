// @ts-check
/* Choosing the app Discover opens a record in. Every service is offered, switched on or not. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { claimStage, panel } from "../stage.js";
import { canOpenRoon } from "../shell.js";
import { discoverApp, preferRoon, preferService } from "../prefer.js";
import { loadSettings } from "./parts.js";

/** @param {() => void} back where to go when an app is chosen, or none is */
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
  const chosen = discoverApp();
  panel(
    '<h2 class="set-title">Music app</h2>',
    '<p class="wh-note">The app Discover opens a record in. Kept on this device.</p>',
    ...apps.map((a) => `<button class="set-row" data-app="${escapeHtml(a.id)}" ` +
      `aria-pressed="${a.id === chosen}"><span class="set-row-text"><b>${escapeHtml(a.name)}</b>` +
      (a.note ? `<span class="set-row-note">${escapeHtml(a.note)}</span>` : "") + "</span>" +
      (a.id === chosen ? '<span class="set-tick" aria-hidden="true">✓</span>' : "") + "</button>"),
    '<div class="wh-buttons"><button id="set-back">Back</button></div>'
  );
  if (!apps.length) errEl.textContent = "Could not reach the card server.";
  bind("set-back", back);
  /** @type {NodeListOf<HTMLButtonElement>} */
  const rows = stage.querySelectorAll("[data-app]");
  for (const row of rows) {
    row.onclick = () => {
      const id = row.getAttribute("data-app") || "";
      if (id === "roon") preferRoon();
      else preferService(id);
      back();
    };
  }
}
