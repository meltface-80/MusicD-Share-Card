// @ts-check
/* Connecting Spotify, and choosing when a record joins what it is playing. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, send } from "../net.js";
import { claimStage } from "../stage.js";
import { showTab } from "../library/tab.js";
import { showSettings } from "./menu.js";
import { settingsPanel } from "./parts.js";

const DASHBOARD = "https://developer.spotify.com/dashboard";

/**
 * @typedef {object} Account
 * @property {boolean} connected
 * @property {boolean} onDevice only the phone itself can sign in
 * @property {string} returnTo
 * @property {boolean} hasClientId
 * @property {boolean} library what the person allowed includes their library
 * @property {string} addWhen
 * @property {{ album: string, artist: string }[]} waiting
 */

/** The two ways, by the name the server gives them. */
const WAYS = [
  { id: "now", name: "Straight away", note: "The record is lined up at once. The sound stops for a moment." },
  { id: "last", name: "At the last song",
    note: "The sound does not stop. Share Card adds the record when the last song starts, " +
      "so leave it running until then. It can be in the background." }
];

export async function showSpotify() {
  const mine = claimStage();
  /** @type {Account} */
  let account;
  try {
    account = await getJson("/api/spotify");
  } catch (e) {
    if (mine === state.token) errEl.textContent = errorText(e);
    return;
  }
  if (mine === state.token) draw(account);
}

/** @param {Account} account */
function draw(account) {
  showTab(account);
  if (!account.onDevice) drawElsewhere();
  else if (account.connected) drawConnected(account);
  else drawSteps(account);
  bind("set-back", () => showSettings());
}

const TITLE = '<h2 class="set-title">Spotify</h2>';
const BACK = '<button id="set-back">Back</button>';

function drawElsewhere() {
  settingsPanel(TITLE, '<p class="set-note">Open this screen on the phone running Share Card.</p>',
    `<div class="set-buttons">${BACK}</div>`);
}

/** @param {Account} account */
function drawSteps(account) {
  settingsPanel(
    TITLE,
    '<p class="set-note">Pause, skip and choose the player from under the card, play a record at once, or ' +
      "add it to the end of the album that is on. It needs Spotify Premium and a free Client ID of your own:</p>",
    '<ol class="set-note steps">' +
      `<li>Open <a href="${DASHBOARD}" rel="noreferrer">Spotify’s dashboard</a> and press <b>Create app</b>.</li>` +
      "<li>Give it any name and description.</li>" +
      `<li>As the Redirect URI put <b class="pick">${escapeHtml(account.returnTo)}</b> (hold it to copy it).</li>` +
      "<li>Save, and copy the <b>Client ID</b> here. Leave the Client Secret where it is.</li></ol>",
    '<input class="set-input" id="sp-client" autocomplete="off" autocapitalize="off" spellcheck="false" ' +
      `placeholder="${account.hasClientId ? "Client ID (kept)" : "Client ID"}">`,
    `<div class="set-buttons"><button class="primary" id="sp-connect">Connect</button>${BACK}</div>`
  );
  bind("sp-connect", () => {
    const field = /** @type {HTMLInputElement} */ (document.getElementById("sp-client"));
    connect(field.value.trim());
  });
}

/** With the Client ID that is there, for what was not asked about the first time. */
export const signInAgain = () => connect("");

/** @param {string} clientId or none for the one the server keeps */
async function connect(clientId) {
  const mine = state.token;
  errEl.textContent = "";
  let url;
  try {
    url = (await send("/api/spotify/sign-in", { clientId })).url;
  } catch (e) {
    if (mine === state.token) errEl.textContent = errorText(e);
    return;
  }
  if (mine !== state.token) return;
  settingsPanel(TITLE, '<p class="set-note">Sign in on the page that opens, and then come back here.</p>',
    `<div class="set-buttons"><button class="primary" id="sp-done">I have signed in</button>${BACK}</div>`);
  bind("sp-done", showSpotify);
  bind("set-back", () => showSettings());
  window.location.assign(url);
}

/** @param {Account} account */
function drawConnected(account) {
  settingsPanel(
    TITLE,
    '<p class="set-note">Connected. A tap on a suggestion, or on <b>Add to Spotify</b> in Discover, adds that ' +
      "record to the end of the album that is playing. When should it join?</p>",
    ...(account.library ? [] : [MORE]),
    ...WAYS.map((way) => `<button class="set-row" data-way="${way.id}" aria-pressed="${way.id === account.addWhen}">` +
      `<span class="set-row-text"><b>${way.name}</b><span class="set-row-note">${way.note}</span></span>` +
      '<span class="set-tick" aria-hidden="true">✓</span></button>'),
    ...waitingRows(account),
    `<div class="set-buttons"><button id="sp-off">Disconnect</button>${BACK}</div>`
  );
  /** @type {NodeListOf<HTMLButtonElement>} */
  const ways = stage.querySelectorAll("[data-way]");
  for (const row of ways) row.onclick = () => change({ addWhen: row.dataset.way });
  bind("sp-more", signInAgain);
  bind("sp-off", () => change({ do: "disconnect" }));
  if (account.waiting.length) bind("sp-forget", () => change({ do: "forget" }));
}

const MORE = '<p class="set-note">Spotify has to ask you once more, so that this app may show your library ' +
  'and save albums to it.</p><div class="set-buttons"><button class="primary" id="sp-more">Sign in again</button></div>';

/** @param {Account} account */
function waitingRows(account) {
  if (!account.waiting.length) return [];
  const names = account.waiting.map((r) => `<b>${escapeHtml(r.album)}</b> by ${escapeHtml(r.artist)}`);
  return [`<p class="set-note">Waiting for the last song: ${names.join(", ")}.</p>`,
    '<div class="set-buttons"><button id="sp-forget">Do not add them</button></div>'];
}

/** @param {object} what */
async function change(what) {
  errEl.textContent = "";
  try {
    draw(await send("/api/spotify", what));
  } catch (e) {
    errEl.textContent = errorText(e);
  }
}
