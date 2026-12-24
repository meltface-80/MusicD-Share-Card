// @ts-check
/* The line above the card that says a newer version is ready. */
import { errEl, updateEl } from "./dom.js";
import { errorText } from "./net.js";
import { check, install, progressText, status } from "./update.js";

/**
 * Asked once, when the page opens. Not from another device: that would update
 * a phone nobody is holding.
 */
export async function checkForUpdate() {
  try {
    if ((await status()).onDevice) draw(await check());
  } catch {
    updateEl.classList.add("hidden");
  }
}

/** @param {import("./update.js").UpdateState} s */
function draw(s) {
  const working = progressText(s);
  const failed = s.phase.name === "error" && s.available ? s.phase.error : "";
  updateEl.replaceChildren();
  updateEl.classList.toggle("hidden", !s.available && !working);
  if (!s.available && !working) return;

  const text = document.createElement("span");
  text.className = "update-text";
  text.textContent = failed || working ||
    `Version ${s.latest} is available.${s.blocked ? " " + s.blocked : ""}`;
  updateEl.appendChild(text);
  if (working || s.blocked) return;
  const go = document.createElement("button");
  go.className = "update-go";
  go.textContent = failed ? "Try again" : "Update";
  go.onclick = () => run();
  updateEl.appendChild(go);
}

async function run() {
  try {
    await install((s) => {
      draw(s);
      return true;
    });
  } catch (e) {
    errEl.textContent = "Could not update: " + errorText(e);
  }
}
