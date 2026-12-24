// @ts-check
/* One album or playlist chosen from the library. */
import { actions, link } from "../dom.js";
import { claimStage, clearCardRows, showNode } from "../stage.js";
import { sleeve } from "../tiles.js";
import { playButton, showRecord, tapped } from "../record.js";
import { showLibrary } from "./screen.js";

/** An album opens as Discover's records do. A playlist has nothing to be read about. @param {import("./screen.js").Kept} item */
export function showKept(item) {
  if (!item.isPlaylist) {
    showRecord(item);
    return;
  }
  claimStage();
  clearCardRows();
  showNode(sleeve(item));
  actions.replaceChildren(
    playButton(item),
    link("https://open.spotify.com/playlist/" + item.uri.split(":")[2], "Open in Spotify", "half"),
    tapped("", "Back to Library", () => showLibrary(false))
  );
  actions.firstElementChild?.classList.add("half");
}
