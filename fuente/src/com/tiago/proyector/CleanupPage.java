package com.tiago.proyector;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Quitar apps: every installed package with what it costs and how risky it is. Turning one off happens in Android's
 * own app page («Desactivar»), which works on system apps without root and is undone from the same page.
 */
final class CleanupPage implements HomeActivity.Page {
    private static final String[] FILTERS = {"En marcha", "Del sistema", "Instaladas por ti", "Desactivadas", "Todas"};

    static final class Pkg {
        String label, pkg;
        Drawable icon;
        boolean system, enabled;
        int risk, memKb = -1;
    }

    private final HomeActivity a;
    private final LinearLayout root, list;
    private final TextView summary;
    private final List<TextView> filterButtons = new ArrayList<>();
    private List<Pkg> all = new ArrayList<>();
    private int filter = 0, loadGeneration;
    private String lastOpened;

    CleanupPage(HomeActivity a) {
        this.a = a;
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(Ui.GUTTER), Ui.px(28), Ui.px(Ui.GUTTER), 0);

        root.addView(Ui.text(a, "Quitar apps", 52, Ui.SEMIBOLD, Ui.TEXT));
        TextView how = Ui.text(a, "Elige una app y se abre su ficha de Android: «Desactivar» para las del sistema, "
                + "«Desinstalar» para las tuyas. Todo se puede volver a activar desde «Desactivadas».",
                26, Ui.REGULAR, Ui.TEXT_2);
        root.addView(how, Ui.lp(Ui.px(1400), Ui.WRAP, 0, 10, 0, 0));

        LinearLayout filters = new LinearLayout(a);
        for (int i = 0; i < FILTERS.length; i++) {
            final int f = i;
            TextView b = Ui.option(a, FILTERS[i], v -> {
                filter = f;
                render();
            });
            filterButtons.add(b);
            filters.addView(b, Ui.lp(Ui.WRAP, Ui.WRAP, i == 0 ? -4 : 0, 0, 10, 0));
        }
        root.addView(filters, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 26, 0, 0));

        summary = Ui.text(a, "Cargando…", 24, Ui.REGULAR, Ui.META);
        root.addView(summary, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 18, 0, 8));

        Viewport scroll = new Viewport(a);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.px(10), 0, Ui.px(80));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        Ui.noClip(root, filters, list);
    }

    @Override public View view() {
        return root;
    }

    @Override public void show() {
        load(); // back from Android's app page: something may be off now
    }

    @Override public View firstFocus() {
        return filterButtons.get(filter);
    }

    private void load() {
        final int gen = ++loadGeneration;
        new Thread(() -> {
            PackageManager pm = a.getPackageManager();
            String home = Apps.originalHomePackage(a);
            Map<String, Integer> running = Apps.runningMemory(a);
            List<Pkg> out = new ArrayList<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(PackageManager.GET_DISABLED_COMPONENTS)) {
                if (ai.packageName.equals(a.getPackageName())) continue;
                Pkg p = new Pkg();
                p.pkg = ai.packageName;
                p.label = String.valueOf(ai.loadLabel(pm));
                p.icon = ai.loadIcon(pm);
                p.system = Apps.isSystem(ai);
                p.enabled = ai.enabled;
                p.risk = Apps.classify(p.pkg, home, p.system);
                Integer kb = running.get(p.pkg);
                if (kb != null) p.memKb = kb;
                out.add(p);
            }
            final Collator col = Collator.getInstance();
            Collections.sort(out, (x, y) -> x.memKb != y.memKb ? y.memKb - x.memKb : col.compare(x.label, y.label));
            a.runOnUiThread(() -> {
                if (gen != loadGeneration || a.isDestroyed()) return;
                all = out;
                render();
            });
        }).start();
    }

    private boolean matches(Pkg p) {
        switch (filter) {
            case 0: return p.memKb >= 0 && p.enabled;
            case 1: return p.system && p.enabled;
            case 2: return !p.system;
            case 3: return !p.enabled;
            default: return true;
        }
    }

    private void render() {
        for (int i = 0; i < filterButtons.size(); i++) filterButtons.get(i).setSelected(i == filter);
        list.removeAllViews();
        int count = 0, kb = 0;
        View restore = null;
        for (Pkg p : all) {
            if (!matches(p)) continue;
            View row = row(p);
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, -4, 0, -4, 10));
            count++;
            if (p.memKb > 0) kb += p.memKb;
            if (p.pkg.equals(lastOpened)) restore = row;
        }
        String s = count == 1 ? "1 app" : count + " apps";
        if (filter == 0) s += " en segundo plano, usando " + (kb / 1024) + " MB de memoria";
        if (count == 0 && filter == 0) s = "No veo apps en marcha (este proyector puede ocultarlo): mira «Del sistema»";
        summary.setText(s);
        if (restore != null) restore.requestFocus();
    }

    private View row(final Pkg p) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.px(26), Ui.px(18), Ui.px(26), Ui.px(18));
        r.setMinimumHeight(Ui.px(104));
        Ui.card(r, Ui.LIST, 18, 1.015f);

        ImageView icon = new ImageView(a);
        icon.setImageDrawable(p.icon);
        r.addView(icon, Ui.lp(Ui.px(60), Ui.px(60), 0, 0, 22, 0));

        LinearLayout names = new LinearLayout(a);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(Ui.oneLine(a, p.label, 28, Ui.SEMIBOLD, p.enabled ? Ui.TEXT : Ui.META));
        names.addView(Ui.oneLine(a, p.pkg, 22, Ui.REGULAR, Ui.META));
        r.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));

        if (p.memKb >= 0) {
            r.addView(Ui.dot(a, Ui.GREEN), Ui.lp(Ui.px(12), Ui.px(12), 18, 0, 10, 0));
            r.addView(Ui.text(a, p.memKb > 0 ? p.memKb / 1024 + " MB" : "en marcha", 24, Ui.SEMIBOLD, Ui.TEXT_2));
        }
        TextView tag = null;
        if (!p.enabled) tag = Ui.badge(a, "Desactivada", Ui.BADGE, Ui.TEXT_2);
        else if (p.risk == Apps.CORE) tag = Ui.badge(a, "No tocar", Ui.RED, Ui.WHITE);
        else if (p.risk == Apps.CAUTION) tag = Ui.badge(a, "Cuidado", Ui.AMBER, Ui.INK);
        else if (p.risk == Apps.SUGGEST) tag = Ui.badge(a, "Se puede quitar", Ui.GREEN, Ui.INK);
        else if (!p.system) tag = Ui.badge(a, "Tuya", Ui.BADGE, Ui.TEXT);
        if (tag != null) r.addView(tag, Ui.lp(Ui.WRAP, Ui.WRAP, 22, 0, 0, 0));

        r.setOnClickListener(v -> open(p));
        r.setOnLongClickListener(v -> {
            if (p.system) Ui.toast(a, "Las apps del sistema no se desinstalan: ábrela y pulsa «Desactivar»");
            else {
                lastOpened = p.pkg;
                Ui.start(a, new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", p.pkg, null)));
            }
            return true;
        });
        return r;
    }

    private void open(final Pkg p) {
        if (!p.enabled || (p.risk != Apps.CORE && p.risk != Apps.CAUTION)) {
            details(p);
            return;
        }
        String msg = p.risk == Apps.CORE
                ? "Es una pieza básica de Android. Si la desactivas, el proyector puede quedarse sin imagen, "
                        + "sonido, red o mando. Mejor no tocarla."
                : "Parece del fabricante (ViewSonic o el chip del proyector) y puede controlar el enfoque, el "
                        + "keystone, el HDMI o el mando. Desactívala solo si sabes qué hace; si algo deja de ir, "
                        + "vuelve aquí, a «Desactivadas», y actívala.";
        Ui.confirm(a, p.label, msg, "Cancelar", "Abrir igualmente", () -> details(p));
    }

    private void details(Pkg p) {
        lastOpened = p.pkg;
        Ui.start(a,
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", p.pkg, null)),
                Ui.component("com.android.settings", "com.android.settings.applications.InstalledAppDetails")
                        .putExtra("package", p.pkg),
                Ui.component("com.android.settings", "com.android.settings.InstalledAppDetails")
                        .putExtra("com.android.settings.ApplicationPkgName", p.pkg));
    }
}
