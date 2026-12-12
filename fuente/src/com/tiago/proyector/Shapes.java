package com.tiago.proyector;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** TiagoTV's TV surfaces drawn by hand: the warm "room" behind everything and its glass pills, cards and rings. */
final class Shapes {
    private Shapes() {}

    /**
     * A rounded surface with a vertical gradient, a hairline edge and an optional focus ring. The ring's width is
     * always reserved, so a surface keeps its size when the ring appears (the TV's box-shadow ring, without layout).
     */
    static final class Pill extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF outer = new RectF(), inner = new RectF(), line = new RectF();
        private final int top, bottom, edgeColor, ringColor;
        private final float radius, edgeW, ringW;

        /** radius < 0 makes a full pill (half the height). */
        Pill(int top, int bottom, int edgeColor, float edgeW, int ringColor, float ringW, float radius) {
            this.top = top;
            this.bottom = bottom;
            this.edgeColor = edgeColor;
            this.edgeW = edgeW;
            this.ringColor = ringColor;
            this.ringW = ringW;
            this.radius = radius;
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(edgeW);
            edge.setColor(edgeColor);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ringW);
            ring.setColor(ringColor);
        }

        @Override protected void onBoundsChange(Rect b) {
            outer.set(b);
            inner.set(b.left + ringW, b.top + ringW, b.right - ringW, b.bottom - ringW);
            if (top == bottom) {
                fill.setShader(null);
                fill.setColor(top);
            } else {
                fill.setShader(new LinearGradient(0, inner.top, 0, inner.bottom, top, bottom, Shader.TileMode.CLAMP));
            }
        }

        @Override public void draw(Canvas c) {
            float r = radius < 0 ? inner.height() / 2f : radius;
            if (Color.alpha(top) > 0 || Color.alpha(bottom) > 0) c.drawRoundRect(inner, r, r, fill);
            if (edgeW > 0 && Color.alpha(edgeColor) > 0) {
                line.set(inner);
                line.inset(edgeW / 2f, edgeW / 2f);
                c.drawRoundRect(line, r - edgeW / 2f, r - edgeW / 2f, edge);
            }
            if (ringW > 0 && Color.alpha(ringColor) > 0) {
                line.set(outer);
                line.inset(ringW / 2f, ringW / 2f);
                float rr = radius < 0 ? line.height() / 2f : r + ringW / 2f;
                c.drawRoundRect(line, rr, rr, ring);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** The room the desktop's glass window floats in: slate blue, mauve, a warm lamp-lit floor (CSS 112deg). */
    static final class Room extends Drawable {
        private static final int[] COLORS = {0xFF3A4F61, 0xFF4F5168, 0xFF635369, 0xFF7C5C5F, 0xFF9A6B50};
        private static final float[] STOPS = {0f, 0.30f, 0.52f, 0.74f, 1f};
        private final Paint paint = new Paint();

        @Override protected void onBoundsChange(Rect b) {
            // CSS gradient line: through the centre at 112deg, long enough to reach the corners.
            double a = Math.toRadians(112);
            float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
            float half = (float) (Math.abs(b.width() * Math.sin(a)) + Math.abs(b.height() * Math.cos(a))) / 2f;
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            paint.setShader(new LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                    COLORS, STOPS, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            c.drawRect(getBounds(), paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
