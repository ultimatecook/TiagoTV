package com.tiago.proyector;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The shell, as TiagoTV's TV app draws it: the room behind everything, the 71460 wordmark, a glass capsule of tabs
 * (moving along it shows each page) and glass circles on the right. Nothing loads from the internet.
 */
public class HomeActivity extends Activity {
    interface Page {
        View view();

        /** The page became visible, or the app came back to the front: refresh what may have changed. */
        void show();

        View firstFocus();
    }

    private final Handler handler = new Handler();
    private final Runnable tick = this::onTick;
    private final BroadcastReceiver packages = new PackageChanges(this);
    private final List<TextView> tabs = new ArrayList<>();
    private Page[] pages;
    private FrameLayout pagesBox;
    private View bar;
    private HomePage home;
    private int active = -1;

    // No inner or anonymous classes anywhere: javac 21 writes their constructors in a form d8 34 crashes on.
    static final class PackageChanges extends BroadcastReceiver {
        private final HomeActivity shell;

        PackageChanges(HomeActivity shell) {
            this.shell = shell;
        }

        @Override public void onReceive(Context c, Intent i) {
            shell.home.load(null);
        }
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Ui.init(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(0xFF4F5168));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new Shapes.Room());
        bar = buildBar();
        root.addView(bar, new LinearLayout.LayoutParams(Ui.MATCH, Ui.px(124)));
        pagesBox = new FrameLayout(this);
        root.addView(pagesBox, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        Ui.noClip(root, pagesBox);

        home = new HomePage(this);
        pages = new Page[] {home, new CleanupPage(this), new ToolsPage(this)};
        for (Page p : pages) {
            p.view().setVisibility(View.GONE);
            pagesBox.addView(p.view(), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        }
        setContentView(root);
        select(0);

        // Without a touchscreen the remote's first press lands on the bar; start on the apps instead.
        root.getViewTreeObserver().addOnTouchModeChangeListener(inTouch -> {
            if (!inTouch) pagesBox.post(() -> {
                if (getCurrentFocus() == null || !inside(getCurrentFocus(), pagesBox)) enterPage();
            });
        });

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
    }

    private static FrameLayout.LayoutParams at(int gravity, float top) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, gravity | Gravity.TOP);
        lp.topMargin = Ui.px(top);
        return lp;
    }

    private View buildBar() {
        FrameLayout b = new FrameLayout(this);
        b.setPadding(Ui.px(Ui.GUTTER), 0, Ui.px(Ui.GUTTER - 4), 0);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_71460);
        logo.setAdjustViewBounds(true);
        logo.setContentDescription("TiagoTV");
        FrameLayout.LayoutParams logoAt = at(Gravity.START, 39);
        logoAt.height = Ui.px(44);
        b.addView(logo, logoAt);

        LinearLayout capsule = new LinearLayout(this);
        capsule.setPadding(Ui.px(6), Ui.px(6), Ui.px(6), Ui.px(6));
        capsule.setBackground(new Shapes.Pill(Ui.GLASS_TOP, Ui.GLASS_BOTTOM, Ui.GLASS_EDGE, Ui.px(2), 0, 0, -1));
        String[] names = {"Inicio", "Quitar apps", "Herramientas"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView t = Ui.tab(this, names[i]);
            t.setOnFocusChangeListener((v, has) -> {
                if (has) select(index);
            });
            t.setOnClickListener(v -> enterPage());
            tabs.add(t);
            capsule.addView(t, Ui.lp(Ui.WRAP, Ui.WRAP, 2, 0, 2, 0));
        }
        b.addView(capsule, at(Gravity.CENTER_HORIZONTAL, 28));

        LinearLayout right = new LinearLayout(this);
        int size = Ui.px(66 + 8);
        right.addView(Ui.circle(this, R.drawable.ic_clean, "Limpiar RAM", v -> home.cleanRam()),
                new LinearLayout.LayoutParams(size, size));
        right.addView(Ui.circle(this, R.drawable.ic_input, "Menú ViewSonic", v -> openOriginal()),
                Ui.lp(size, size, 12, 0, 0, 0));
        b.addView(right, at(Gravity.END, 24));
        Ui.noClip(b, capsule, right);
        return b;
    }

    private void select(int index) {
        if (index == active) return;
        if (active >= 0) pages[active].view().setVisibility(View.GONE);
        active = index;
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).setSelected(i == index);
        pages[index].view().setVisibility(View.VISIBLE);
        pages[index].show();
    }

    private void backToTab() {
        tabs.get(active).requestFocus();
        if (active == 0) home.scrollUp();
    }

    void enterPage() {
        View f = pages[active].firstFocus();
        if (f != null) f.requestFocus();
    }

    private static boolean inside(View v, View parent) {
        for (ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        View f = getCurrentFocus();
        if (e.getAction() == KeyEvent.ACTION_DOWN && f != null) {
            int k = e.getKeyCode();
            // Up out of a page lands on its own tab, down from the bar enters the page, as on the TV.
            if (k == KeyEvent.KEYCODE_DPAD_UP && inside(f, pagesBox)) {
                View next = f.focusSearch(View.FOCUS_UP);
                if (next == null || !inside(next, pagesBox)) {
                    backToTab();
                    return true;
                }
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && inside(f, bar)) {
                enterPage();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        View f = getCurrentFocus();
        if (f != null && inside(f, pagesBox)) {
            backToTab();
        } else if (active != 0) {
            tabs.get(0).requestFocus();
        } else if (getIntent() == null || !getIntent().hasCategory(Intent.CATEGORY_HOME)) {
            super.onBackPressed(); // opened as an app: Back leaves; as the home screen there is nowhere to go
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: back to the top of Inicio.
        select(0);
        home.toTop();
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(tick);
        pages[active].show();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(packages);
        super.onDestroy();
    }

    private void onTick() {
        home.updateClock();
        handler.postDelayed(tick, 10_000);
    }

    void openOriginal() {
        Intent i = Apps.originalHome(this);
        if (i == null) Ui.toast(this, "No encuentro el inicio de ViewSonic");
        else Ui.start(this, i);
    }
}
