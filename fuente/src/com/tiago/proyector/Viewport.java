package com.tiago.proyector;

import android.content.Context;
import android.graphics.Canvas;
import android.widget.ScrollView;

/**
 * A vertical scroll that cuts its content at its top and bottom edges only.
 * Focused cards grow past their bounds, so the pages turn off child clipping; without this,
 * scrolled content would also draw over the title or the top bar. Sideways it stays open
 * so a card at the gutter keeps its whole focus ring.
 */
final class Viewport extends ScrollView {
    Viewport(Context c) {
        super(c);
        setVerticalScrollBarEnabled(false);
        setVerticalFadingEdgeEnabled(true);
        setFadingEdgeLength(Ui.px(48));
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override public void draw(Canvas canvas) {
        int x = getScrollX(), y = getScrollY(), w = getWidth();
        int save = canvas.save();
        canvas.clipRect(x - w, y, x + 2 * w, y + getHeight());
        super.draw(canvas);
        canvas.restoreToCount(save);
    }
}
