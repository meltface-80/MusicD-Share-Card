// @ts-check
/*
 * The share card's measurements, in its own pixels: 1200 wide, as tall as its
 * words need between the two limits. The same numbers as Mandarin's card, so
 * the two apps draw one picture.
 */

export const CARD_W = 1200;
export const MIN_CARD_H = 600;
export const MAX_CARD_H = 2100;

/** From the card's edge to anything on it. */
export const PAD = 56;

export const ART = 464;
export const ART_R = 18;
export const ART_X = PAD;

/** The words beside the cover, and the column under it. */
export const TEXT_X = ART_X + ART + 44;
export const TEXT_W = CARD_W - PAD - TEXT_X;
export const CONTENT_W = CARD_W - PAD * 2;

/** The logo, in the bottom right corner. */
export const LOGO = 96;
export const LOGO_PAD = 32;
export const LOGO_X = CARD_W - LOGO_PAD - LOGO;

/** The release date's line. */
export const META_SIZE = 26;
export const META_H = META_SIZE + 4;
export const META_GAP = 24;

/** Between the title and the artist. */
export const BLOCK_GAP = 18;

/** Tried largest first until the words fit. */
export const TITLE_SIZES = [56, 48, 42, 36, 31, 27];
export const TITLE_LH = 68 / 56;
export const ARTIST_SIZES = [37, 32, 28, 24, 21];
export const ARTIST_LH = 48 / 37;

/** Above and below the hairline over the review. */
export const RULE_GAP = 30;

export const REVIEW_SIZE = 33;
export const REVIEW_LH = 49;
/** Room for the longest review fields.js lets through; the two go together. */
export const REVIEW_LINES = 27;

/** Whose words the review is. */
export const SOURCE_SIZE = 20;
export const SOURCE_H = SOURCE_SIZE + 4;
export const SOURCE_GAP = 26;

/** Text colours: readable over a white sleeve, checked by check-sharecard.js. */
export const INK_META = "#c2cad3";
export const INK_TITLE = "#ffffff";
export const INK_ARTIST = "#cdd3d9";
export const INK_REVIEW = "#c2cad3";

/** @param {number} weight @param {number} size */
export const font = (weight, size) => `${weight} ${size}px "Manrope", sans-serif`;
