// @ts-check
/*
 * The share card, drawn in the browser as a PNG. Mandarin's card, line for
 * line: the cover blown up and softened as the ground, the sharp cover beside
 * the words, the review under a hairline across the whole width, the logo in
 * the bottom right corner. The card grows to hold the review.
 *
 *   +--------------------------------------------+
 *   | +---------+  RELEASED 23 SEP 1991          |
 *   | |  cover  |  Album title                   |
 *   | |         |  by Artist                     |
 *   | +---------+  [Rock] [Electronic]           |
 *   | ------------------------------------------ |
 *   | The review, as wide as the card.           |
 *   | Wikipedia                           [logo] |
 *   +--------------------------------------------+
 *
 * It is dark whatever the page is, because it is seen outside the page.
 */
import * as S from "./sizes.js";
import { measure } from "./measure.js";
import { drawGenre } from "./genre.js";
import { drawScore, drawServiceMark } from "./badges.js";
import { drawCover, drawSoftened, loadImage, roundRectPath } from "./shapes.js";

/**
 * @typedef {object} CardData
 * @property {string} coverUrl this server's own address: a canvas that has drawn
 *   another site's picture cannot be read back
 * @property {string} logoUrl
 * @property {string} title
 * @property {string} artist
 * @property {string} releaseRaw "1991-09-23", "1991-09" or "1991"
 * @property {string} review
 * @property {string} reviewSource
 * @property {string} genre
 * @property {number | null} score
 * @property {boolean} bestNewMusic
 * @property {string} service "qobuz", "tidal" or anything else for no mark
 */

/** @param {CardData} data @returns {Promise<Blob>} */
export async function renderCard(data) {
  const [cover, logo] = await Promise.all([loadImage(data.coverUrl), loadImage(data.logoUrl)]);
  const canvas = document.createElement("canvas");
  canvas.width = S.CARD_W;
  canvas.height = S.MIN_CARD_H;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("this browser cannot draw the card");

  const layout = measure(ctx, data);
  // Setting the height clears the canvas and its settings with it.
  canvas.height = layout.cardH;
  ctx.textBaseline = "top";
  ctx.textAlign = "left";

  drawGround(ctx, cover, layout.cardH);
  drawArt(ctx, cover, layout.artY);
  drawWords(ctx, layout);
  drawReview(ctx, layout);
  drawServiceMark(ctx, data.service, S.ART_X, layout.artY, S.ART);
  drawScore(ctx, data.score, data.bestNewMusic, S.ART_X, layout.artY);
  if (logo) drawLogo(ctx, logo, layout.cardH);

  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => blob ? resolve(blob) : reject(new Error("the card could not be saved")),
      "image/png");
  });
}

/**
 * The softened cover, darkened enough that words are readable over a white one.
 * @param {CanvasRenderingContext2D} ctx
 * @param {HTMLImageElement | null} cover
 * @param {number} h
 */
function drawGround(ctx, cover, h) {
  ctx.fillStyle = "#12151a";
  ctx.fillRect(0, 0, S.CARD_W, h);
  if (cover) {
    drawSoftened(ctx, cover, S.CARD_W, h);
    ctx.fillStyle = "rgba(12,14,18,.44)";
    ctx.fillRect(0, 0, S.CARD_W, h);
    const shade = ctx.createLinearGradient(0, h * 0.45, 0, h);
    shade.addColorStop(0, "rgba(8,10,13,0)");
    shade.addColorStop(1, "rgba(8,10,13,.55)");
    ctx.fillStyle = shade;
    ctx.fillRect(0, 0, S.CARD_W, h);
  }
  ctx.fillStyle = "rgba(18,21,26,.5)";
  ctx.fillRect(0, 0, S.CARD_W, h);
}

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {HTMLImageElement | null} cover
 * @param {number} y
 */
function drawArt(ctx, cover, y) {
  ctx.save();
  roundRectPath(ctx, S.ART_X, y, S.ART, S.ART, S.ART_R);
  ctx.clip();
  if (cover) {
    drawCover(ctx, cover, S.ART_X, y, S.ART, S.ART);
  } else {
    ctx.fillStyle = "rgba(255,255,255,.06)";
    ctx.fillRect(S.ART_X, y, S.ART, S.ART);
  }
  ctx.restore();
  // So a sleeve that is white to its edge does not run into the ground.
  ctx.save();
  roundRectPath(ctx, S.ART_X + 0.5, y + 0.5, S.ART - 1, S.ART - 1, S.ART_R);
  ctx.lineWidth = 1;
  ctx.strokeStyle = "rgba(0,0,0,.35)";
  ctx.stroke();
  ctx.restore();
}

/** @param {CanvasRenderingContext2D} ctx @param {import("./measure.js").Layout} layout */
function drawWords(ctx, layout) {
  let y = layout.textY;
  if (layout.meta) {
    ctx.fillStyle = S.INK_META;
    ctx.font = S.font(600, S.META_SIZE);
    ctx.fillText(layout.meta, S.TEXT_X, y);
    y += S.META_H + S.META_GAP;
  }
  y = drawLines(ctx, layout.title, 700, S.INK_TITLE, S.TEXT_X, y) + S.BLOCK_GAP;
  y = drawLines(ctx, layout.artist, 400, S.INK_ARTIST, S.TEXT_X, y);
  drawGenre(ctx, layout.genre, S.TEXT_X, y);
}

/** @param {CanvasRenderingContext2D} ctx @param {import("./measure.js").Layout} layout */
function drawReview(ctx, layout) {
  if (!layout.review) return;
  ctx.save();
  ctx.beginPath();
  ctx.moveTo(S.ART_X, layout.ruleY + 0.5);
  ctx.lineTo(S.ART_X + S.CONTENT_W, layout.ruleY + 0.5);
  ctx.lineWidth = 1;
  ctx.strokeStyle = "rgba(255,255,255,.16)";
  ctx.stroke();
  ctx.restore();

  const top = layout.ruleY + 1 + S.RULE_GAP;
  const end = drawLines(ctx, layout.review, 400, S.INK_REVIEW, S.ART_X, top);
  if (!layout.source) return;
  ctx.font = S.font(400, S.SOURCE_SIZE);
  ctx.fillText(layout.source, S.ART_X, end + S.SOURCE_GAP);
}

/**
 * @param {CanvasRenderingContext2D} ctx
 * @param {import("./text.js").Fitted} text
 * @param {number} weight @param {string} ink @param {number} x @param {number} y
 * @returns {number} where the last line ends
 */
function drawLines(ctx, text, weight, ink, x, y) {
  ctx.fillStyle = ink;
  ctx.font = S.font(weight, text.size);
  text.lines.forEach((line, i) => ctx.fillText(line, x, y + i * text.lh));
  return y + text.lines.length * text.lh;
}

/** @param {CanvasRenderingContext2D} ctx @param {HTMLImageElement} logo @param {number} h */
function drawLogo(ctx, logo, h) {
  const y = h - S.LOGO_PAD - S.LOGO;
  ctx.save();
  ctx.shadowColor = "rgba(0,0,0,.45)";
  ctx.shadowBlur = 14;
  ctx.shadowOffsetY = 4;
  roundRectPath(ctx, S.LOGO_X, y, S.LOGO, S.LOGO, S.LOGO * 0.2);
  ctx.fillStyle = "#17181b";
  ctx.fill();
  ctx.restore();
  ctx.drawImage(logo, S.LOGO_X, y, S.LOGO, S.LOGO);
}
