// @ts-check
/* Finding something in the library by any part of its name or its act. */

/** Without accents and capitals, which nobody types. @param {string} text */
const plain = (text) => text.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();

/**
 * Every word has to be there, in any order: "youth goo" finds Goo by Sonic Youth.
 * @param {string} typed @returns {(item: { album: string, artist: string }) => boolean}
 */
export function matches(typed) {
  const words = plain(typed).split(/\s+/).filter(Boolean);
  return ({ album, artist }) => {
    const name = plain(`${album} ${artist}`);
    return words.every((word) => name.includes(word));
  };
}
