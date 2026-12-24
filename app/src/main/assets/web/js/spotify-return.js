// @ts-check
/*
 * Where Spotify sends the browser back to after a sign-in. What it brought is in this page's
 * address, and is sent on to the app from here, because opening an address changes nothing.
 */
import { errorText, send } from "./net.js";

const says = /** @type {HTMLElement} */ (document.getElementById("says"));
const brought = Object.fromEntries(new URLSearchParams(window.location.search));

// Out of the address bar and the history: it is worth something until it is used.
window.history.replaceState(null, "", window.location.pathname);

try {
  await send("/api/spotify/signed-in", "POST", brought);
  says.textContent = "Spotify is connected. Close this page and go back to Share Card.";
} catch (e) {
  says.textContent = errorText(e);
}
