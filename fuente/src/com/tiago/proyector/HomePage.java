package com.tiago.proyector;

import android.app.ActivityManager;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Inicio: the time in Bebas like a TiagoTV hero, the memory, and every app as a card. */
final class HomePage implements HomeActivity.Page {
    private static final int COLUMNS = 5;
    private final HomeActivity a;
    private final Viewport scroll;
    private final TextView clock, date, ram, cleanButton;
    private final View ramDot;
    private final LinearLayout grid;
    private boolean focusedOnce;
    private int loadGeneration;

    HomePage(HomeActivity a) {
        this.a = a;
        scroll = new Viewport(a);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.px(Ui.GUTTER), Ui.px(36), Ui.px(Ui.GUTTER), Ui.px(120));
        scroll.addView(content);

        clock = Ui.text(a, "", 168, Ui.DISPLAY, Ui.TEXT_IMG);
        content.addView(clock);
        date = Ui.text(a, "", 30, Ui.SEMIBOLD, Ui.TEXT_2);
        content.addView(date, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));

        LinearLayout memory = new LinearLayout(a);
        memory.setGravity(Gravity.CENTER_VERTICAL);
        ramDot = Ui.dot(a, Ui.GREEN);
        memory.addView(ramDot, Ui.lp(Ui.px(12), Ui.px(12), 0, 0, 12, 0));
        ram = Ui.text(a, "", 24, Ui.REGULAR, Ui.TEXT_2);
        memory.addView(ram);
        content.addView(memory, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 14, 0, 0));

        LinearLayout actions = new LinearLayout(a);
        cleanButton = Ui.button(a, "Limpiar RAM", true, v -> cleanRam());
        actions.addView(cleanButton, Ui.lp(Ui.WRAP, Ui.WRAP, -4, 0, 14, 0));
        actions.addView(Ui.button(a, "Menú ViewSonic", false, v -> a.openOriginal()));
        content.addView(actions, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 34, 0, 0));

        LinearLayout heading = new LinearLayout(a);
        heading.setGravity(Gravity.BOTTOM);
        heading.addView(Ui.text(a, "Tus apps", 34, Ui.SEMIBOLD, Ui.TEXT));
        heading.addView(Ui.text(a, "Mantén OK (o pulsa Menú) para fijar una al principio", 24, Ui.REGULAR, Ui.META),
                Ui.lp(Ui.WRAP, Ui.WRAP, 18, 0, 0, 4));
        content.addView(heading, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 64, 0, 12));

        grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        content.addView(grid, Ui.lp(Ui.MATCH, Ui.WRAP, -12, 0, -12, 0));
        Ui.noClip(content, actions, grid);
    }

    @Override public View view() {
        return scroll;
    }

    @Override public void show() {
        updateClock();
        updateRam();
        load(null);
    }

    @Override public View firstFocus() {
        LinearLayout first = (LinearLayout) grid.getChildAt(0);
        return first != null && first.getChildCount() > 0 ? first.getChildAt(0) : cleanButton;
    }

    /** Back to the bar: show the clock again. */
    void scrollUp() {
        scroll.smoothScrollTo(0, 0);
    }

    void toTop() {
        scroll.scrollTo(0, 0);
        View f = firstFocus();
        if (f != null) f.requestFocus();
    }

    void updateClock() {
        Date now = new Date();
        clock.setText(DateFormat.getTimeFormat(a).format(now));
        String d = new SimpleDateFormat("EEEE, d 'de' MMMM", new Locale("es", "ES")).format(now);
        date.setText(d.substring(0, 1).toUpperCase(Locale.ROOT) + d.substring(1));
    }

    void updateRam() {
        ActivityManager.MemoryInfo mi = Apps.memory(a);
        boolean low = mi.availMem < mi.totalMem / 5;
        ram.setText("Memoria libre: " + Ui.mb(mi.availMem) + " de " + Ui.mb(mi.totalMem)
                + (low ? " · conviene limpiar" : ""));
        ramDot.setBackground(new Shapes.Pill(low ? Ui.AMBER : Ui.GREEN, low ? Ui.AMBER : Ui.GREEN, 0, 0, 0, 0, -1));
    }

    void cleanRam() {
        cleanButton.setEnabled(false);
        cleanButton.setText("Limpiando…");
        new Thread(() -> {
            long freed = Apps.cleanRam(a);
            a.runOnUiThread(() -> {
                cleanButton.setEnabled(true);
                cleanButton.setText("Limpiar RAM");
                updateRam();
                Ui.toast(a, freed > 0 ? "Liberados " + Ui.mb(freed) : "La memoria ya estaba limpia");
            });
        }).start();
    }

    /** Loads the apps off the UI thread; keepFocusOn re-focuses that package after a re-render. */
    void load(final String keepFocusOn) {
        final int gen = ++loadGeneration;
        new Thread(() -> {
            List<Apps.Entry> all = Apps.launchable(a);
            List<String> favs = Apps.favorites(a);
            List<Apps.Entry> ordered = new ArrayList<>();
            for (String p : favs) for (Apps.Entry e : all) if (e.pkg.equals(p)) ordered.add(e);
            for (Apps.Entry e : all) if (!favs.contains(e.pkg)) ordered.add(e);
            a.runOnUiThread(() -> {
                if (gen != loadGeneration || a.isDestroyed()) return;
                render(ordered, favs, keepFocusOn);
            });
        }).start();
    }

    private void render(List<Apps.Entry> apps, List<String> favs, String keepFocusOn) {
        View focused = a.getCurrentFocus();
        String focusedPkg = keepFocusOn;
        if (focusedPkg == null && focused != null && focused.getTag() instanceof String) {
            focusedPkg = (String) focused.getTag();
        }
        grid.removeAllViews();
        LinearLayout row = null;
        View restore = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(a);
                Ui.noClip(row);
                grid.addView(row, Ui.lp(Ui.MATCH, Ui.px(208), 0, 0, 0, 22));
            }
            Apps.Entry e = apps.get(i);
            View t = card(e, favs.contains(e.pkg));
            row.addView(t, cell());
            if (e.pkg.equals(focusedPkg)) restore = t;
        }
        for (int i = apps.size() % COLUMNS; row != null && i > 0 && i < COLUMNS; i++) row.addView(new View(a), cell());
        if (restore != null) restore.requestFocus();
        else if (!focusedOnce && !a.isFinishing()) {
            View f = firstFocus();
            if (f != null) f.requestFocus();
        }
        focusedOnce = true;
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.MATCH, 1);
        p.setMargins(Ui.px(12), 0, Ui.px(12), 0);
        return p;
    }

    /** An app as a TiagoTV card: faint glass, its icon, its name; a star when pinned. */
    private View card(final Apps.Entry e, boolean favorite) {
        FrameLayout card = new FrameLayout(a);
        card.setTag(e.pkg);
        Ui.card(card, Ui.CARD, 20, 1.05f);

        LinearLayout inside = new LinearLayout(a);
        inside.setOrientation(LinearLayout.VERTICAL);
        inside.setGravity(Gravity.CENTER);
        inside.setPadding(Ui.px(22), Ui.px(18), Ui.px(22), Ui.px(14));
        ImageView icon = new ImageView(a);
        icon.setImageDrawable(e.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        inside.addView(icon, new LinearLayout.LayoutParams(Ui.px(96), Ui.px(96)));
        TextView label = Ui.oneLine(a, e.label, 24, Ui.SEMIBOLD, Ui.TEXT);
        label.setGravity(Gravity.CENTER);
        inside.addView(label, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 16, 0, 0));
        card.addView(inside, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        if (favorite) {
            ImageView star = new ImageView(a);
            star.setImageResource(R.drawable.ic_star);
            star.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.AMBER));
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(Ui.px(28), Ui.px(28), Gravity.TOP | Gravity.END);
            sp.setMargins(0, Ui.px(16), Ui.px(16), 0);
            card.addView(star, sp);
        }

        card.setOnClickListener(v -> Ui.start(a, Apps.launchIntent(a, e)));
        card.setOnLongClickListener(v -> {
            togglePin(e);
            return true;
        });
        card.setOnKeyListener((v, code, ev) -> {
            if (code != KeyEvent.KEYCODE_MENU) return false;
            if (ev.getAction() == KeyEvent.ACTION_UP) togglePin(e);
            return true;
        });
        return card;
    }

    private void togglePin(Apps.Entry e) {
        boolean fav = Apps.toggleFavorite(a, e.pkg);
        Ui.toast(a, fav ? e.label + " fijada al principio" : e.label + " ya no está fijada");
        load(e.pkg);
    }
}
