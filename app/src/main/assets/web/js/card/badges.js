// @ts-check
/*
 * What is drawn on the cover itself: the service's own mark at its top right. A
 * sleeve can be any colour, so it brings its own ground.
 */
import { roundRectPath } from "./shapes.js";

/** Fractions of the cover's side. */
const MARK = { chip: 28 / 275, inset: 8 / 275, glyph: 16 / 275, round: 8 / 275 };
const TIDAL = "M7.6 5.4 L12 9.8 L7.6 14.2 L3.2 9.8 Z M16.4 5.4 L20.8 9.8 L16.4 14.2 L12 9.8 Z " +
  "M12 10.6 L16.4 15 L12 19.4 L7.6 15 Z";
const QOBUZ_RING = "M12 2.6 a9.4 9.4 0 1 0 0 18.8 a9.4 9.4 0 1 0 0 -18.8 Z " +
  "M12 6.6 a5.4 5.4 0 1 1 0 10.8 a5.4 5.4 0 1 1 0 -10.8 Z";

/**
 * Qobuz's or TIDAL's mark, when the music came from one of them; nothing for
 * anything else.
 * @param {CanvasRenderingContext2D} ctx
 * @param {string} service
 * @param {number} artX @param {number} artY @param {number} side
 */
export function drawServiceMark(ctx, service, artX, artY, side) {
  if (service !== "qobuz" && service !== "tidal") return;
  const chip = side * MARK.chip;
  const x = artX + side - side * MARK.inset - chip;
  const y = artY + side * MARK.inset;
  const glyph = side * MARK.glyph;
  ctx.save();
  roundRectPath(ctx, x, y, chip, chip, side * MARK.round);
  ctx.fillStyle = "rgba(10, 14, 20, .62)";
  ctx.fill();
  ctx.translate(x + (chip - glyph) / 2, y + (chip - glyph) / 2);
  ctx.scale(glyph / 24, glyph / 24);
  ctx.fillStyle = "rgba(255, 255, 255, .92)";
  if (service === "tidal") {
    ctx.fill(new Path2D(TIDAL), "evenodd");
  } else {
    ctx.fill(new Path2D(QOBUZ_RING), "evenodd");
    // The Q's tail: a bar turned about its middle.
    ctx.translate(14.4, 17.9);
    ctx.rotate(-42 * Math.PI / 180);
    roundRectPath(ctx, -1.8, -4.5, 3.6, 9, 1.4);
    ctx.fill();
  }
  ctx.restore();
}
