package com.tiago.proyector;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * TiagoTV's TV look (apps/webos-lite/src/styles/base.css), copied 1:1: its colours, DM Sans and Bebas Neue, dark
 * glass pills, a 4px white focus ring with a small lift. Sizes are the TV's 1920×1080 pixels, scaled to this screen.
 */
final class Ui {
    static final int TEXT = 0xFFF4F1EA, TEXT_IMG = 0xFFFBF8F2, TEXT_2 = 0xFFBDB9AD, META = 0xFFA39F93;
    static final int RED = 0xFFE8262B, GREEN = 0xFF46D369, AMBER = 0xFFFEBC2E, DANGER = 0xFFFF7B7F;
    static final int INK = 0xFF0B0B09, WHITE = 0xFFFFFFFF;
    static final int CARD = 0x0FFFFFFF, CARD_EDGE = 0x14FFFFFF, LIST = 0x0CFFFFFF, BADGE = 0x24FFFFFF;
    static final int GLASS_TOP = 0xE03A383E, GLASS_BOTTOM = 0xEB222125, GLASS_EDGE = 0x1FFFFFFF;
    static final int PILL_TOP = 0x29FFFFFF, PILL_BOTTOM = 0x12FFFFFF, PILL_EDGE = 0x2EFFFFFF;
    static final int GROUND = 0xF5161615;
    static final int GUTTER = 80;
    static final int REGULAR = 0, SEMIBOLD = 1, BOLD = 2, DISPLAY = 3;

    private static final float RING = 4;
    private static float scale = 1f;
    private static final Typeface[] FACES = new Typeface[4];

    private Ui() {}

    static void init(Activity a) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        scale = Math.max(dm.widthPixels, dm.heightPixels) / 1920f;
        if (FACES[0] != null) return;
        AssetManager as = a.getAssets();
        String[] files = {"dmsans-400", "dmsans-600", "dmsans-700", "bebasneue"};
        for (int i = 0; i < files.length; i++) {
            try {
                FACES[i] = Typeface.createFromAsset(as, "fonts/" + files[i] + ".ttf");
            } catch (RuntimeException e) {
                FACES[i] = i == BOLD || i == SEMIBOLD ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
            }
        }
    }

    /** A size in the TV design's pixels (1920 wide), on this screen. */
    static int px(float design) {
        return Math.round(design * scale);
    }

    static TextView text(Context c, CharSequence s, float size, int face, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        t.setTypeface(FACES[face]);
        t.setTextColor(color);
        if (face == DISPLAY) t.setIncludeFontPadding(false);
        return t;
    }

    static TextView oneLine(Context c, CharSequence s, float size, int face, int color) {
        TextView t = text(c, s, size, face, color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** A rounded surface; radius < 0 is a full pill. The ring's room is always kept, so focus never moves layout. */
    static Drawable shape(int top, int bottom, int edge, int ring, float radius) {
        return new Shapes.Pill(top, bottom, edge, px(2), ring, px(RING), radius < 0 ? -1 : px(radius));
    }

    static Drawable states(Drawable focusedSelected, Drawable focused, Drawable selected, Drawable normal) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_focused, android.R.attr.state_selected}, focusedSelected);
        s.addState(new int[] {android.R.attr.state_focused}, focused);
        s.addState(new int[] {android.R.attr.state_selected}, selected);
        s.addState(new int[] {}, normal);
        return s;
    }

    static ColorStateList colors(int focusedSelected, int focused, int selected, int normal) {
        return new ColorStateList(new int[][] {
                {android.R.attr.state_focused, android.R.attr.state_selected},
                {android.R.attr.state_focused}, {android.R.attr.state_selected}, {}},
                new int[] {focusedSelected, focused, selected, normal});
    }

    /** The TV's focus: the ring comes from the background's states; this adds the lift. */
    static void focusable(View v, final float lift) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnFocusChangeListener((view, has) -> view.animate()
                .scaleX(has ? lift : 1f).scaleY(has ? lift : 1f).setDuration(160).start());
    }

    /** Pills: white primary, dark glass secondary (.button, .button--primary). */
    static TextView button(Context c, String label, boolean primary, View.OnClickListener l) {
        TextView b = oneLine(c, label, 28, SEMIBOLD, primary ? INK : TEXT);
        b.setGravity(Gravity.CENTER);
        int ring = px(RING);
        b.setPadding(px(40) + ring, 0, px(40) + ring, 0);
        b.setMinHeight(px(76) + 2 * ring);
        Drawable normal = primary ? shape(WHITE, WHITE, 0, 0, -1) : shape(PILL_TOP, PILL_BOTTOM, PILL_EDGE, 0, -1);
        Drawable focused = primary ? shape(WHITE, WHITE, 0, 0x73FFFFFF, -1)
                : shape(PILL_TOP, PILL_BOTTOM, PILL_EDGE, WHITE, -1);
        b.setBackground(states(focused, focused, normal, normal));
        focusable(b, 1.04f);
        b.setOnClickListener(l);
        return b;
    }

    /** A filter pill (.button--small.button--option): white once chosen. */
    static TextView option(Context c, String label, View.OnClickListener l) {
        TextView b = oneLine(c, label, 26, SEMIBOLD, TEXT);
        b.setGravity(Gravity.CENTER);
        int ring = px(RING);
        b.setPadding(px(28) + ring, 0, px(28) + ring, 0);
        b.setMinHeight(px(60) + 2 * ring);
        b.setBackground(states(shape(WHITE, WHITE, 0, 0x73FFFFFF, -1),
                shape(PILL_TOP, PILL_BOTTOM, PILL_EDGE, WHITE, -1),
                shape(WHITE, WHITE, 0, 0, -1), shape(PILL_TOP, PILL_BOTTOM, PILL_EDGE, 0, -1)));
        b.setTextColor(colors(INK, TEXT, INK, TEXT));
        focusable(b, 1.04f);
        b.setOnClickListener(l);
        return b;
    }

    /** A tab in the bar's capsule: white when focused, lit when it is the page shown (.tab). */
    static TextView tab(Context c, String label) {
        TextView t = oneLine(c, label, 26, SEMIBOLD, TEXT_2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(26), 0, px(26), 0);
        t.setMinHeight(px(54));
        Drawable white = new Shapes.Pill(WHITE, WHITE, 0, 0, 0, 0, -1);
        t.setBackground(states(white, white, new Shapes.Pill(0x33FFFFFF, 0x33FFFFFF, 0, 0, 0, 0, -1),
                new ColorDrawable(0)));
        t.setTextColor(colors(INK, INK, WHITE, TEXT_2));
        t.setFocusable(true);
        t.setClickable(true);
        return t;
    }

    /** A glass circle with an icon (.circle): white with a dark icon when focused. */
    static ImageView circle(Context c, int icon, String label, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(icon);
        v.setContentDescription(label);
        v.setImageTintList(colors(INK, INK, WHITE, WHITE));
        int pad = px(19) + px(RING);
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(states(shape(WHITE, WHITE, 0, 0x66FFFFFF, -1), shape(WHITE, WHITE, 0, 0x66FFFFFF, -1),
                shape(0x4DFFFFFF, 0x4DFFFFFF, 0, 0, -1), shape(GLASS_TOP, GLASS_BOTTOM, GLASS_EDGE, 0, -1)));
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(l);
        return v;
    }

    /** Cards and list rows: a faint glass, the white ring and lift on focus. */
    static void card(View v, int fill, float radius, float lift) {
        Drawable normal = shape(fill, fill, CARD_EDGE, 0, radius);
        Drawable focused = shape(fill, fill, CARD_EDGE, WHITE, radius);
        v.setBackground(states(focused, focused, normal, normal));
        focusable(v, lift);
    }

    /** A small capital badge (.badge); live red, amber or glass. */
    static TextView badge(Context c, String s, int fill, int color) {
        TextView t = oneLine(c, s.toUpperCase(java.util.Locale.ROOT), 22, BOLD, color);
        t.setLetterSpacing(0.02f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(14), 0, px(14), 0);
        t.setMinHeight(px(36));
        t.setBackground(new Shapes.Pill(fill, fill, 0, 0, 0, 0, -1));
        return t;
    }

    static View dot(Context c, int color) {
        View d = new View(c);
        d.setBackground(new Shapes.Pill(color, color, 0, 0, 0, 0, -1));
        return d;
    }

    static LinearLayout.LayoutParams lp(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(px(l), px(t), px(r), px(b));
        return p;
    }

    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    /** A focused card grows: let it draw over its parents' edges and padding instead of being cut. */
    static void noClip(ViewGroup... groups) {
        for (ViewGroup g : groups) {
            g.setClipChildren(false);
            g.setClipToPadding(false);
        }
    }

    static Intent component(String pkg, String cls) {
        return new Intent().setComponent(new ComponentName(pkg, cls));
    }

    /** Starts the first intent this projector can open; ViewSonic hides or replaces some Android screens. */
    static boolean start(Activity a, Intent... intents) {
        for (Intent i : intents) {
            if (i == null) continue;
            try {
                a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (ActivityNotFoundException | SecurityException e) {
                // try the next one
            }
        }
        toast(a, "Esta pantalla no existe en este proyector");
        return false;
    }

    /** A dark glass toast, as the desktop's. */
    static void toast(Context c, String s) {
        TextView t = text(c, s, 26, SEMIBOLD, TEXT);
        t.setPadding(px(32), px(20), px(32), px(20));
        t.setBackground(new Shapes.Pill(GROUND, GROUND, GLASS_EDGE, px(2), 0, 0, px(14)));
        Toast toast = new Toast(c);
        toast.setView(t);
        toast.setDuration(Toast.LENGTH_LONG);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, px(72));
        toast.show();
    }

    /** The TV's dialog: dark glass, the safe choice white and focused. */
    static void confirm(Activity a, String title, String message, String safe, String risky, Runnable onRisky) {
        final Dialog d = new Dialog(a, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(52), px(44), px(52), px(44));
        box.setBackground(new Shapes.Pill(GROUND, GROUND, GLASS_EDGE, px(2), 0, 0, px(20)));
        box.addView(text(a, title, 34, SEMIBOLD, TEXT));
        box.addView(text(a, message, 26, REGULAR, TEXT_2), lp(MATCH, WRAP, 0, 16, 0, 0));
        LinearLayout row = new LinearLayout(a);
        TextView keep = button(a, safe, true, v -> d.dismiss());
        row.addView(keep, lp(WRAP, WRAP, 0, 0, 18, 0));
        row.addView(button(a, risky, false, v -> {
            d.dismiss();
            onRisky.run();
        }));
        noClip(box, row);
        box.addView(row, lp(WRAP, WRAP, 0, 36, 0, 0));
        d.setContentView(box, new ViewGroup.LayoutParams(px(980), WRAP));
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.getWindow().setLayout(px(980), WRAP);
        d.show();
        keep.requestFocus();
    }

    static String mb(long bytes) {
        return (bytes / (1024 * 1024)) + " MB";
    }
}
