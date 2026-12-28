package virtualscreens;

import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.struct.IntMap;

/**
 * Draws smooth rounded shapes. Sizes are in pixels.
 *
 * <p>Corners come from small textures made for their exact size, and no two parts of a shape overlap, so
 * see-through shapes have no visible seams.
 */
final class RoundDraw {
    static final int TOP_LEFT = 1, TOP_RIGHT = 2, BOTTOM_LEFT = 4, BOTTOM_RIGHT = 8;
    static final int NONE = 0, TOP = TOP_LEFT | TOP_RIGHT, BOTTOM = BOTTOM_LEFT | BOTTOM_RIGHT, ALL = TOP | BOTTOM;
    /** Solid pixels next to each corner, so straight parts can use the same texture. */
    private static final int SOLID = 2;

    /** Corner textures by size. There are only a few sizes, so they are kept until the game closes. */
    private static final IntMap<Texture> fills = new IntMap<>(), rings = new IntMap<>(), glows = new IntMap<>();
    private static final TextureRegion part = new TextureRegion();

    private interface Shape {
        /** How solid the pixel is, from 0 to 1. The corner's tip is at 0, 0. */
        float alpha(int x, int y);
    }

    private RoundDraw() {
    }

    static void fill(float x, float y, float w, float h, float radius, int corners, Color color, float alpha) {
        fill(x, y, w, h, radius, corners, color, color, alpha);
    }

    /** A rounded rectangle that fades from one color to another. */
    static void fill(float x, float y, float w, float h, float radius, int corners, Color top, Color bottom, float alpha) {
        float x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
        if (x1 <= x0 || y1 <= y0) return;
        int r = limitRadius(radius, x1 - x0, y1 - y0, corners);
        float topH = (corners & TOP) != 0 ? r : 0f, bottomH = (corners & BOTTOM) != 0 ? r : 0f;
        Texture texture = fillTexture(r);
        float yTop = y1 - topH, yBottom = y0 + bottomH;
        float c0 = mix(bottom, top, 0f, alpha), c1 = mix(bottom, top, bottomH / (y1 - y0), alpha);
        float c2 = mix(bottom, top, 1f - topH / (y1 - y0), alpha), c3 = mix(bottom, top, 1f, alpha);

        solid(texture, x0, yBottom, x1, yTop, c1, c2);
        if (topH > 0f) {
            solid(texture, x0 + r, yTop, x1 - r, y1, c2, c3);
            fillCorner(texture, x0, y1, x0 + r, yTop, c3, c2, (corners & TOP_LEFT) != 0);
            fillCorner(texture, x1, y1, x1 - r, yTop, c3, c2, (corners & TOP_RIGHT) != 0);
        }
        if (bottomH > 0f) {
            solid(texture, x0 + r, y0, x1 - r, yBottom, c0, c1);
            fillCorner(texture, x0, y0, x0 + r, yBottom, c0, c1, (corners & BOTTOM_LEFT) != 0);
            fillCorner(texture, x1, y0, x1 - r, yBottom, c0, c1, (corners & BOTTOM_RIGHT) != 0);
        }
    }

    /** An outline just inside the given bounds. */
    static void ring(float x, float y, float w, float h, float radius, float stroke, int corners, Color color, float alpha) {
        float x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
        int s = Math.max(1, Math.round(stroke));
        if (x1 - x0 < s * 2 || y1 - y0 < s * 2) return;
        int r = limitRadius(radius, x1 - x0, y1 - y0, corners);
        int size = Math.max(r, s);
        Texture texture = ringTexture(r, s);
        float c = mix(color, color, 0f, alpha);

        ringCorner(texture, x0, y1, 1, -1, size, s, c, (corners & TOP_LEFT) != 0);
        ringCorner(texture, x1, y1, -1, -1, size, s, c, (corners & TOP_RIGHT) != 0);
        ringCorner(texture, x0, y0, 1, 1, size, s, c, (corners & BOTTOM_LEFT) != 0);
        ringCorner(texture, x1, y0, -1, 1, size, s, c, (corners & BOTTOM_RIGHT) != 0);
        solid(texture, x0 + size, y0, x1 - size, y0 + s, c, c);
        solid(texture, x0 + size, y1 - s, x1 - size, y1, c, c);
        solid(texture, x0, y0 + size, x0 + s, y1 - size, c, c);
        solid(texture, x1 - s, y0 + size, x1, y1 - size, c, c);
    }

    /** A soft light or shadow around a rounded rectangle, but not under it. */
    static void glow(float x, float y, float w, float h, float radius, float blur, Color color, float alpha) {
        int b = Math.max(2, Math.round(blur));
        float x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
        int r = limitRadius(radius, x1 - x0, y1 - y0, ALL);
        int size = r + b;
        Texture texture = glowTexture(r, b);
        x0 -= b;
        y0 -= b;
        x1 += b;
        y1 += b;
        float c = mix(color, color, 0f, alpha);
        float in = 1f - 0.5f / size;
        quad(texture, x0, y0, x0 + size, y0 + size, c, c, 0f, 0f, 1f, 1f);
        quad(texture, x1, y0, x1 - size, y0 + size, c, c, 0f, 0f, 1f, 1f);
        quad(texture, x0, y1, x0 + size, y1 - size, c, c, 0f, 0f, 1f, 1f);
        quad(texture, x1, y1, x1 - size, y1 - size, c, c, 0f, 0f, 1f, 1f);
        // The straight sides stretch the last pixels of a corner.
        quad(texture, x0, y0 + size, x0 + size, y1 - size, c, c, 0f, in, 1f, in);
        quad(texture, x1, y0 + size, x1 - size, y1 - size, c, c, 0f, in, 1f, in);
        quad(texture, x0 + size, y0, x1 - size, y0 + size, c, c, in, 0f, in, 1f);
        quad(texture, x0 + size, y1, x1 - size, y1 - size, c, c, in, 0f, in, 1f);
    }

    /** A rectangle that fades from left to right. */
    static void fade(float x, float y, float w, float h, Color color, float alphaLeft, float alphaRight) {
        Texture texture = fillTexture(0);
        float left = mix(color, color, 0f, alphaLeft), right = mix(color, color, 0f, alphaRight);
        Fill.quad(texture, x, y, left, 0.5f, 0.5f, x, y + h, left, 0.5f, 0.5f,
                x + w, y + h, right, 0.5f, 0.5f, x + w, y, right, 0.5f, 0.5f);
    }

    static void circle(float centerX, float centerY, float radius, Color color, float alpha) {
        fill(centerX - radius, centerY - radius, radius * 2f, radius * 2f, radius, ALL, color, alpha);
    }

    /** Draws an image with rounded bottom corners. Pixels on the curve are drawn one by one, to keep it smooth. */
    static void image(TextureRegion region, float x, float y, float w, float h, float radius, int corners, float alpha) {
        int r = (corners & BOTTOM) == 0 ? 0 : limitRadius(radius, w, h, BOTTOM);
        if (r > 0) {
            float right = x + w, top = y + h;
            x = Math.round(x);
            y = Math.round(y);
            w = Math.round(right) - x;
            h = Math.round(top) - y;
        }
        boolean cutLeft = (corners & BOTTOM_LEFT) != 0, cutRight = (corners & BOTTOM_RIGHT) != 0;
        for (int row = 0; row < r; row++) {
            int full = 0;
            for (; full < r; full++) {
                float covered = disc(r, r, full, row);
                if (covered >= 1f) break;
                if (covered <= 0f) continue;
                Draw.color(Color.white, alpha * covered);
                if (cutLeft) imagePart(region, x, y, w, h, full, row, full + 1, row + 1);
                if (cutRight) imagePart(region, x, y, w, h, w - full - 1, row, w - full, row + 1);
            }
            Draw.color(Color.white, alpha);
            imagePart(region, x, y, w, h, cutLeft ? full : 0f, row, cutRight ? w - full : w, row + 1);
        }
        Draw.color(Color.white, alpha);
        imagePart(region, x, y, w, h, 0f, r, w, h);
    }

    private static void imagePart(TextureRegion region, float x, float y, float w, float h,
                                  float left, float bottom, float right, float top) {
        if (right <= left || top <= bottom) return;
        part.set(region);
        part.u = Mathf.lerp(region.u, region.u2, left / w);
        part.u2 = Mathf.lerp(region.u, region.u2, right / w);
        // The image's v2 is at the bottom.
        part.v2 = Mathf.lerp(region.v2, region.v, bottom / h);
        part.v = Mathf.lerp(region.v2, region.v, top / h);
        Draw.rect(part, x + (left + right) / 2f, y + (bottom + top) / 2f, right - left, top - bottom);
    }

    private static int limitRadius(float radius, float w, float h, int corners) {
        if (corners == NONE) return 0;
        boolean both = (corners & TOP) != 0 && (corners & BOTTOM) != 0;
        return Math.max(0, (int) Math.min(Math.round(radius), Math.min(w / 2f, both ? h / 2f : h)));
    }

    private static float mix(Color from, Color to, float amount, float alpha) {
        return Color.toFloatBits(Mathf.lerp(from.r, to.r, amount), Mathf.lerp(from.g, to.g, amount),
                Mathf.lerp(from.b, to.b, amount), Mathf.clamp(alpha));
    }

    private static void fillCorner(Texture texture, float tipX, float tipY, float inX, float inY,
                                   float tipColor, float inColor, boolean rounded) {
        if (!rounded) {
            solid(texture, tipX, tipY, inX, inY, tipColor, inColor);
            return;
        }
        float end = 1f - (float) SOLID / texture.width;
        quad(texture, tipX, tipY, inX, inY, tipColor, inColor, 0f, 0f, end, end);
    }

    private static void ringCorner(Texture texture, float tipX, float tipY, int dirX, int dirY, int size, int stroke,
                                   float c, boolean rounded) {
        if (rounded) {
            float end = 1f - (float) SOLID / texture.width;
            quad(texture, tipX, tipY, tipX + dirX * size, tipY + dirY * size, c, c, 0f, 0f, end, end);
        } else {
            solid(texture, tipX, tipY, tipX + dirX * size, tipY + dirY * stroke, c, c);
            solid(texture, tipX, tipY + dirY * stroke, tipX + dirX * stroke, tipY + dirY * size, c, c);
        }
    }

    private static void solid(Texture texture, float x0, float y0, float x1, float y1, float c0, float c1) {
        if (x0 == x1 || y0 == y1) return;
        float uv = 1f - 0.5f / texture.width;
        quad(texture, x0, y0, x1, y1, c0, c1, uv, uv, uv, uv);
    }

    /** The first color is used at y0, the second at y1. */
    private static void quad(Texture texture, float x0, float y0, float x1, float y1, float c0, float c1,
                             float u0, float v0, float u1, float v1) {
        Fill.quad(texture, x0, y0, c0, u0, v0, x0, y1, c1, u0, v1, x1, y1, c1, u1, v1, x1, y0, c0, u1, v0);
    }

    private static Texture fillTexture(int r) {
        Texture texture = fills.get(r);
        if (texture == null) {
            texture = create(r + SOLID, (x, y) -> x < r && y < r ? disc(r, r, x, y) : 1f);
            fills.put(r, texture);
        }
        return texture;
    }

    private static Texture ringTexture(int r, int stroke) {
        int key = r * 1000 + stroke, size = Math.max(r, stroke);
        Texture texture = rings.get(key);
        if (texture == null) {
            texture = create(size + SOLID, (x, y) -> {
                if (x >= size || y >= size) return 1f;
                float outer = x < r && y < r ? disc(r, r, x, y) : 1f;
                float hole = r > stroke ? disc(r, r - stroke, x, y) : x >= stroke && y >= stroke ? 1f : 0f;
                return outer - hole;
            });
            rings.put(key, texture);
        }
        return texture;
    }

    private static Texture glowTexture(int r, int blur) {
        int key = r * 1000 + blur, size = r + blur;
        Texture texture = glows.get(key);
        if (texture == null) {
            texture = create(size, (x, y) -> {
                float distance = Mathf.dst(size, size, x + 0.5f, y + 0.5f) - r;
                // Reaches slightly under the shape, so its smooth edge has no gap.
                if (distance < 0f) return distance < -1.5f ? 0f : 1f;
                float left = Math.max(0f, 1f - distance / blur);
                return left * left;
            });
            glows.put(key, texture);
        }
        return texture;
    }

    /** Part of a pixel covered by a circle around the point at center, center. */
    private static float disc(float center, float radius, int x, int y) {
        return Mathf.clamp(radius - Mathf.dst(center, center, x + 0.5f, y + 0.5f) + 0.5f);
    }

    private static Texture create(int size, Shape shape) {
        Pixmap pixmap = new Pixmap(size, size);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // White everywhere, so smoothing never mixes in black.
                pixmap.setRaw(x, y, 0xffffff00 | Math.round(Mathf.clamp(shape.alpha(x, y)) * 255f));
            }
        }
        Texture texture = new Texture(pixmap);
        texture.setFilter(Texture.TextureFilter.linear);
        pixmap.dispose();
        return texture;
    }
}
