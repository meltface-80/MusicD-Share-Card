// @ts-check
/*
 * What the app found and what it did, on screen and as a text file. The file is
 * the way a fault is reported: the report first, then the log from the newest
 * line backwards, four megabytes at most.
 */
import { actions, button, errEl, escapeHtml, relabel } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, pinParam } from "../net.js";
import { claimStage, show, spinnerHtml } from "../stage.js";
import { shell } from "../shell.js";
import { showSettings } from "./menu.js";
import { pinField, refreshSetup, settingsPanel } from "./parts.js";

const TITLE = '<h2 class="set-title">Diagnostics</h2>';

export async function showDiagnostics() {
  claimStage();
  settingsPanel(TITLE, spinnerHtml("Asking every source…"));
  await drawReport(() => showSettings());
}

/** Under a page that found no players: why it could not. */
export function offerDiagnostics() {
  const b = button("primary", "Find my speakers");
  b.onclick = async () => {
    b.disabled = true;
    relabel(b, "Looking…");
    await showDiagnostics();
  };
  actions.replaceChildren(b);
}

/** @param {() => void} back */
async function drawReport(back) {
  const mine = state.token;
  try {
    const [report] = await Promise.all([getJson("/api/debug"), refreshSetup()]);
    if (mine !== state.token) return;
    show(`<div class="diag">${pinRow()}${reportHtml(report)}</div>`);
  } catch (e) {
    if (mine !== state.token) return;
    show(`<div class="diag">${pinRow()}</div>`);
    errEl.textContent = errorText(e);
  }
  // The log can still be saved when the report cannot be made; that is when it
  // is needed most.
  const save = button("primary", "Save diagnostics file");
  save.onclick = () => saveFile(save);
  const done = button("", "Back");
  done.onclick = () => back();
  actions.replaceChildren(save, done);
}

/** The log says what has been listened to, so another device needs the PIN to save it. */
function pinRow() {
  const field = pinField();
  return field && `<div class="set-fields">${field}</div>`;
}

/** @param {HTMLButtonElement} b */
async function saveFile(b) {
  errEl.textContent = "";
  b.disabled = true;
  relabel(b, "Building the file…");
  try {
    const response = await fetch("/api/log" + pinParam(), { cache: "no-store" });
    if (!response.ok) {
      const refusal = await response.json().catch(() => null);
      throw new Error(refusal?.error || `The card server answered ${response.status}.`);
    }
    const name = fileName(new Date());
    if (shell) saveThroughApp(await response.text(), name);
    else download(await response.blob(), name);
    relabel(b, shell ? "Saved to Downloads" : "Saved");
  } catch (e) {
    relabel(b, "Save diagnostics file");
    errEl.textContent = "Could not save the file: " + errorText(e);
  } finally {
    b.disabled = false;
  }
}

/** A WebView's own download link writes nothing, so the app writes the file. @param {string} text @param {string} name */
function saveThroughApp(text, name) {
  if (!shell?.saveText) throw new Error("this version of the app cannot save files");
  const problem = shell.saveText(text, name);
  if (problem) throw new Error(problem);
}

/** @param {Blob} blob @param {string} name */
function download(blob, name) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
}

/** @param {Date} now */
function fileName(now) {
  const two = (/** @type {number} */ n) => String(n).padStart(2, "0");
  return `share-card-diagnostics-${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}` +
    `-${two(now.getHours())}${two(now.getMinutes())}${two(now.getSeconds())}.txt`;
}

/**
 * Every key the server puts in the report is drawn here; PageContractTest fails
 * for one that is not.
 * @param {any} d
 */
function reportHtml(d) {
  const say = (/** @type {string} */ text) =>
    text ? `<p class="diag-advice">${escapeHtml(text)}</p>` : "";
  const section = (/** @type {string} */ title, /** @type {string[] | undefined} */ lines) =>
    lines && lines.length
      ? `<h3>${escapeHtml(title)}</h3><ul>${lines.map((l) => `<li>${escapeHtml(l)}</li>`).join("")}</ul>`
      : "";
  const rooms = (d.zones || []).map((/** @type {any} */ debugZone) =>
    `${debugZone.name} (${debugZone.source}) — ${debugZone.state}` +
    (debugZone.album ? `: ${debugZone.album}${debugZone.artist ? " by " + debugZone.artist : ""}` : ""));
  return say(d.advice) + say((d.notices || []).join(" ")) +
    section("The app", d.app) +
    section("Updates", d.update) +
    section("Playing on this device", d.device) +
    section("Rooms", rooms) +
    section("Sources", d.sources) +
    section("Album lookups", d.reviews) +
    section("Album art", d.art) +
    section("Similar artists", d.similar) +
    section("Queueing a suggestion", d.queue) +
    section("Discover", d.discover) +
    section("This device's networks", d.interfaces) +
    section("Multicast (SSDP)", d.ssdp && d.ssdp.notes) +
    section("Direct scan of this subnet", d.scan && d.scan.notes) +
    section("Addresses being tried", d.hosts) +
    section("What the players said", d.errors);
}
