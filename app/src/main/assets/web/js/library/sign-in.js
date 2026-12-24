// @ts-check
import { button } from "../dom.js";
import { signInAgain } from "../settings/spotify.js";
import { says } from "../tiles.js";

/** For somebody who signed in before there was a library here: Spotify has to ask once more. */
export function askToSignIn() {
  const ask = button("primary", "Sign in to Spotify");
  ask.onclick = () => signInAgain();
  const why = says("Spotify has to ask you once more.",
    "It needs your permission to show this app what you have saved, and to save albums. It takes one tap.");
  why.append(ask);
  return why;
}
