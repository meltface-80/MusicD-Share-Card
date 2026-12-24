// @ts-check
/* The Discord channels a card can be posted to. */
import { bind, errEl, escapeHtml, stage } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, send } from "../net.js";
import { claimStage, panel } from "../stage.js";
import { pinField, pinLine, refreshSetup } from "./parts.js";
import { showSettings } from "./menu.js";

const AVATAR_PX = 128;

/** The picture chosen on this form, as a data url; "" for none. */
let avatar = "";

/** @param {RequestInit} [signal] */
export async function loadWebhooks(signal) {
  try {
    const data = await getJson("/api/webhooks", signal);
    state.webhooks = data.webhooks || [];
    state.setup.mayConfigure = !!data.mayConfigure;
  } catch {
    // Posting is an extra: a card with no channel to go to is still a card.
    state.webhooks = [];
  }
}

export async function showWebhookSettings() {
  const mine = claimStage();
  await refreshSetup();
  await loadWebhooks();
  if (mine !== state.token) return;
  avatar = "";
  // The address itself never reaches the page, only enough of it to recognise.
  const rows = state.webhooks.map((h) => `<li><span class="wh-name">${escapeHtml(h.name)}</span>` +
    `<span class="wh-mask">${escapeHtml(h.username ? "as " + h.username : h.masked)}</span>` +
    `<button class="wh-del" data-id="${escapeHtml(h.id)}" aria-label="Remove">×</button></li>`);
  panel(
    '<h2 class="set-title">Webhooks</h2>',
    rows.length ? `<ul class="wh-list">${rows.join("")}</ul>` : "",
    '<div class="wh-row">' +
      '<input class="wh-input" id="wh-name" placeholder="Channel name">' +
      '<input class="wh-input" id="wh-username" placeholder="Post as (e.g. Menzies)"></div>',
    '<input class="wh-input" id="wh-url" placeholder="Discord webhook URL">',
    '<div class="wh-row">' +
      '<label class="wh-file" id="wh-pick"><span id="wh-pick-label">Choose a picture</span>' +
      `<input type="file" accept="image/*" id="wh-avatar"></label>${pinField()}</div>`,
    '<div class="wh-buttons"><button class="primary" id="wh-add">Save</button>' +
      '<button id="wh-back">Back</button></div>',
    '<p class="wh-note">Discord tags every webhook <b>APP</b>; that cannot be turned off. ' +
      "Edit Channel → Integrations → Webhooks → Copy Webhook URL.</p>",
    pinLine()
  );
  bind("wh-back", () => showSettings());
  bind("wh-add", add);
  field("wh-avatar").onchange = chooseAvatar;
  /** @type {NodeListOf<HTMLButtonElement>} */
  const removers = stage.querySelectorAll(".wh-del");
  for (const b of removers) b.onclick = () => remove(b.getAttribute("data-id") || "");
}

/** @param {string} id */
const field = (id) => /** @type {HTMLInputElement} */ (document.getElementById(id));

async function chooseAvatar() {
  const file = (field("wh-avatar").files || [])[0];
  const label = document.getElementById("wh-pick-label");
  avatar = "";
  errEl.textContent = "";
  try {
    if (file) avatar = await squareThumbnail(file);
  } catch {
    errEl.textContent = "Could not read that picture.";
  }
  if (label) label.textContent = avatar ? "Picture ready" : "Choose a picture";
}

/**
 * The photo's middle, square and small. Made here because the server cannot
 * decode a picture, and a camera's is thousands of pixels wide.
 * @param {File} file
 */
async function squareThumbnail(file) {
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.src = url;
    await img.decode();
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = AVATAR_PX;
    const side = Math.min(img.width, img.height);
    canvas.getContext("2d")?.drawImage(img, (img.width - side) / 2, (img.height - side) / 2,
      side, side, 0, 0, AVATAR_PX, AVATAR_PX);
    return canvas.toDataURL("image/png");
  } finally {
    URL.revokeObjectURL(url);
  }
}

async function add() {
  errEl.textContent = "";
  const [name, url, username] = ["wh-name", "wh-url", "wh-username"].map((id) => field(id).value.trim());
  if (!url) {
    errEl.textContent = "Paste the webhook URL from Discord.";
    return;
  }
  let pictureRefused = "";
  try {
    const saved = await send("/api/webhooks", "POST", { name, url, username });
    if (avatar && saved.id) {
      // A picture Discord will not take does not undo the channel just saved.
      await send(`/api/webhooks/${encodeURIComponent(saved.id)}/avatar`, "POST", avatar)
        .catch((e) => { pictureRefused = errorText(e); });
    }
  } catch (e) {
    errEl.textContent = errorText(e);
    return;
  }
  await showWebhookSettings();
  if (pictureRefused) errEl.textContent = "Saved, but the picture was refused: " + pictureRefused;
}

/** @param {string} id */
async function remove(id) {
  errEl.textContent = "";
  try {
    await send("/api/webhooks/" + encodeURIComponent(id), "DELETE");
  } catch (e) {
    errEl.textContent = errorText(e);
    return;
  }
  await showWebhookSettings();
}
