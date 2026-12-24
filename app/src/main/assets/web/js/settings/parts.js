// @ts-check
/* The rows, switches and saving that the settings screens share. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, send } from "../net.js";
import { panel, selectScreen } from "../stage.js";
import { showSettings } from "./menu.js";

/** A settings screen. @param {string[]} parts */
export function settingsPanel(...parts) {
  selectScreen("settings");
  panel(...parts);
}

/** @param {string} id @param {string} name @param {string} note */
export function menuRow(id, name, note) {
  return `<button class="set-row" id="${id}">` +
    `<span class="set-row-text"><b>${escapeHtml(name)}</b>` +
    `<span class="set-row-note">${escapeHtml(note)}</span></span>` +
    '<span class="set-chev" aria-hidden="true">›</span></button>';
}

/** @param {string} key @param {string} label @param {string} note @param {boolean} on */
export function toggleRow(key, label, note, on) {
  return `<label class="set-toggle"><span class="set-row-text"><b>${escapeHtml(label)}</b>` +
    (note ? `<span class="set-row-note">${escapeHtml(note)}</span>` : "") + "</span>" +
    `<input type="checkbox" data-key="${escapeHtml(key)}"${on ? " checked" : ""}>` +
    '<span class="set-switch" aria-hidden="true"></span></label>';
}

/** The PIN field, only where the server will ask for one. */
export function pinField() {
  return state.setup.mayConfigure ? "" :
    '<input class="set-input" id="set-pin" inputmode="numeric" placeholder="PIN from the device"' +
    ` value="${escapeHtml(state.pin)}">`;
}

/** The PIN itself, only on the device that owns it. */
export function pinLine() {
  return state.setup.onDevice && state.setup.pin
    ? `<p class="set-note">PIN for other devices: <b>${escapeHtml(state.setup.pin)}</b></p>`
    : "";
}

/** The foot of a screen of switches. */
export function backRow() {
  const field = pinField();
  return (field
    ? '<p class="set-note">Changes need the PIN from the device running Share Card.</p>' +
      `<div class="set-fields">${field}</div>`
    : "") +
    '<div class="set-buttons"><button id="set-back">Back</button></div>' + pinLine();
}

/**
 * Make a screen's switches save themselves, and its Back button work.
 * @param {"services" | "reviews" | "zones"} group @param {() => Promise<void>} redraw
 */
export function wireToggles(group, redraw) {
  bind("set-back", () => showSettings());
  /** @type {NodeListOf<HTMLInputElement>} */
  const boxes = stage.querySelectorAll(".set-toggle input[data-key]");
  for (const box of boxes) {
    box.onchange = () => write(group, box.getAttribute("data-key") || "", box.checked, redraw);
  }
}

/**
 * Save one switch and draw the screen from the server's answer, so a refused
 * change puts the switch back.
 * @param {string} group @param {string} key @param {boolean} value
 * @param {() => Promise<void>} redraw
 */
async function write(group, key, value, redraw) {
  let refused = "";
  try {
    state.settings = await send("/api/settings", { [group]: { [key]: value } });
  } catch (e) {
    refused = errorText(e);
  }
  await redraw();
  // Said after the screen is drawn, because drawing one clears this line.
  if (refused) errEl.textContent = refused;
}

export async function refreshSetup() {
  try {
    state.setup = await getJson("/api/setup");
  } catch {
    // Kept as it was: a server too old for this has no settings to change.
  }
}

/** @param {boolean} withZones rooms have to be searched for, so only their own screen asks */
export async function loadSettings(withZones) {
  try {
    state.settings = await getJson("/api/settings" + (withZones ? "?zones=1" : ""));
  } catch {
    state.settings = { services: [], reviews: [], zones: [] };
  }
}
