// @ts-check
import * as S from "./sizes.js";
import { fitText, formatReleaseDate } from "./text.js";
import { measureGenres } from "./genres.js";

/**
 * Everything the card needs to know before it can be sized: the height is a
 * result of the words, so they are all wrapped first. Draws nothing.
 * @param {CanvasRenderingContext2D} ctx
 * @param {import("./render.js").CardData} data
 */
export function measure(ctx, data) {
  const release = formatReleaseDate(data.releaseRaw);
  const meta = release ? "RELEASED " + release.toUpperCase() : "";
  const title = fitText(ctx, data.title, S.TEXT_W, 4, 700, S.TITLE_SIZES, S.TITLE_LH);
  const artist = fitText(ctx, "by " + data.artist, S.TEXT_W, 4, 400, S.ARTIST_SIZES, S.ARTIST_LH);
  const genres = measureGenres(ctx, data.genres, S.TEXT_X, S.LOGO_X);

  const wordsH = (meta ? S.META_H + S.META_GAP : 0) +
    title.lines.length * title.lh + S.BLOCK_GAP +
    artist.lines.length * artist.lh + genres.h;
  const headerH = Math.max(S.ART, wordsH);

  const source = data.reviewSource.trim();
  const sourceH = source ? S.SOURCE_GAP + S.SOURCE_H : 0;
  const ruleH = S.RULE_GAP * 2 + 1;
  const room = S.MAX_CARD_H - S.PAD * 2 - headerH - ruleH - sourceH;
  const maxLines = Math.min(S.REVIEW_LINES, Math.floor(room / S.REVIEW_LH));
  // One line that stops mid-sentence reads as a fault, so under two there is none.
  const review = data.review && maxLines >= 2
    ? fitText(ctx, data.review, S.CONTENT_W, maxLines, 400, [S.REVIEW_SIZE],
      S.REVIEW_LH / S.REVIEW_SIZE)
    : null;

  const reviewH = review ? ruleH + review.lines.length * review.lh + sourceH : 0;
  const contentH = headerH + reviewH;
  const cardH = Math.max(S.MIN_CARD_H, Math.min(S.MAX_CARD_H, contentH + S.PAD * 2));
  const top = Math.max(S.PAD, Math.round((cardH - contentH) / 2));

  return {
    meta, title, artist, genres, review,
    // Only drawn with the words it credits.
    source: review ? source : "",
    cardH,
    // The cover and the words are each centred against the taller of the two.
    artY: top + Math.round((headerH - S.ART) / 2),
    textY: top + Math.round((headerH - wordsH) / 2),
    ruleY: top + headerH + S.RULE_GAP
  };
}

/** @typedef {ReturnType<typeof measure>} Layout */
