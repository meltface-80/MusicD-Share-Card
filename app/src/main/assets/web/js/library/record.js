// @ts-check
/* One album or playlist chosen from the library. */
import { actions, link } from "../dom.js";
import { claimStage, clearCardRows, selectScreen, showNode } from "../stage.js";
import { listSongs } from "../songs.js";
import { sleeve } from "../tiles.js";
import { playButton, showRecord, tapped } from "../record.js";
import { showLibrary } from "./screen.js";

/** An album opens as Discover's records do. A playlist has nothing to be read about. @param {import("./screen.js").Kept} item @param {import("../record.js").From} [from] */
export function showKept(item, from) {
  if (!item.isPlaylist) {
    showRecord(item, from);
    return;
  }
  claimStage();
  clearCardRows();
  selectScreen(from?.screen || "library");
  showNode(sleeve(item));
  actions.replaceChildren(
    playButton(item),
    link("https://open.spotify.com/playlist/" + item.uri.split(":")[2], "Open in Spotify", "half"),
    tapped("", from?.back || "Back to Library", from?.show || (() => showLibrary(false)))
  );
  actions.firstElementChild?.classList.add("half");
  listSongs(item);
}
