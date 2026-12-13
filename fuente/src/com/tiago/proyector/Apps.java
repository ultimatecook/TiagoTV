package com.tiago.proyector;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Debug;
import android.os.SystemClock;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** What is installed, what runs, and how risky each package is to turn off. */
final class Apps {
    static final int NORMAL = 0, SUGGEST = 1, CAUTION = 2, CORE = 3;

    /** Android pieces the projector can't work without: never offered for cleanup without a warning. */
    private static final List<String> CORE_EXACT = Arrays.asList(
            "android", "com.android.systemui", "com.android.settings", "com.android.packageinstaller",
            "com.android.shell", "com.android.keychain", "com.android.defcontainer", "com.android.bluetooth",
            "com.android.externalstorage", "com.android.documentsui", "com.android.location.fused",
            "com.android.server.telecom", "com.android.certinstaller", "com.android.captiveportallogin",
            "com.android.pacprocessor", "com.android.proxyhandler", "com.android.vpndialogs",
            "com.android.backupconfirm", "com.android.sharedstoragebackup", "com.android.wallpaperbackup",
            "com.android.statementservice", "com.android.managedprovisioning", "com.android.webview",
            "com.google.android.webview", "com.android.tv.settings", "com.android.wifi.resources",
            "com.android.phone", "com.android.nfc", "com.android.carrierconfig", "com.android.inputdevices");
    private static final List<String> CORE_PREFIX = Arrays.asList(
            "com.android.providers.", "com.android.inputmethod.", "com.android.networkstack");
    /** Vendor parts that may drive keystone, focus, HDMI, the remote or the projector menu. */
    private static final List<String> CAUTION_WORDS = Arrays.asList(
            "viewsonic", "mediatek", "mstar", "amlogic", "realtek", "rockchip", "allwinner", "hisilicon",
            "keystone", "focus", "projector", "hdmi", "source", "input", "remote", "factory", "setting",
            "launcher", "ota", "update", "tv", "media", "audio", "display", "picture", "bluetooth", "wifi");
    /** Names that are promo or demo material on almost every TV box. */
    private static final List<String> SUGGEST_WORDS = Arrays.asList(
            "demo", "tutorial", "guide", "feedback", "survey", "promo", "advert", "ads.", ".ads");

    static final class Entry {
        final String label, pkg;
        final ComponentName component;
        final Drawable icon;

        Entry(String label, String pkg, ComponentName component, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.component = component;
            this.icon = icon;
        }
    }

    private Apps() {}

    /** Apps with an icon to open, one per package, sorted by name. */
    static List<Entry> launchable(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, Entry> byPkg = new LinkedHashMap<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(c.getPackageName()) || byPkg.containsKey(p)) continue;
                byPkg.put(p, new Entry(String.valueOf(r.loadLabel(pm)), p,
                        new ComponentName(p, r.activityInfo.name), r.loadIcon(pm)));
            }
        }
        List<Entry> out = new ArrayList<>(byPkg.values());
        final Collator col = Collator.getInstance();
        Collections.sort(out, (a, b) -> col.compare(a.label, b.label));
        return out;
    }

    static Intent launchIntent(Context c, Entry e) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(e.pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(e.pkg);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).setComponent(e.component);
        return i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    // Favorites keep their order, so they live in one comma separated string.
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("inicio", Context.MODE_PRIVATE);
    }

    static List<String> favorites(Context c) {
        String s = prefs(c).getString("favs", "");
        List<String> out = new ArrayList<>();
        for (String p : s.split(",")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    /** Returns true when the package is now a favorite. */
    static boolean toggleFavorite(Context c, String pkg) {
        List<String> f = favorites(c);
        boolean added = !f.remove(pkg);
        if (added) f.add(pkg);
        prefs(c).edit().putString("favs", android.text.TextUtils.join(",", f)).apply();
        return added;
    }

    /** Who answers the remote's Home: a package, or "" while Android still asks which home to use. */
    static String defaultHomePackage(Context c) {
        ResolveInfo r = c.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        if (r == null || r.activityInfo == null || "android".equals(r.activityInfo.packageName)) return "";
        return r.activityInfo.packageName;
    }

    /** The projector's own home screen (ViewSonic's), to get back to its inputs and picture menus. */
    static Intent originalHome(Context c) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(home, 0)) {
            String p = r.activityInfo.packageName;
            if (p.equals(c.getPackageName()) || p.equals("com.android.settings") || isSetupWizard(r)) continue;
            return new Intent(home).setComponent(new ComponentName(p, r.activityInfo.name));
        }
        return null;
    }

    /**
     * First-run wizards answer Home too, and the M2e's (com.mstar.setupwizard) comes first: opening it would
     * start the projector's setup again instead of showing ViewSonic's menu.
     */
    private static boolean isSetupWizard(ResolveInfo r) {
        String s = (r.activityInfo.packageName + "/" + r.activityInfo.name).toLowerCase(Locale.ROOT);
        return s.contains("setupwizard") || s.contains("setup_wizard") || s.contains("provision")
                || s.contains("oobe");
    }

    static String originalHomePackage(Context c) {
        Intent i = originalHome(c);
        return i == null ? "" : i.getComponent().getPackageName();
    }

    static ActivityManager.MemoryInfo memory(Context c) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        return mi;
    }

    /** Stops the background processes of ordinary apps; vendor and system parts are left alone. Slow: not on the UI thread. */
    static long cleanRam(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        String home = originalHomePackage(c);
        long before = memory(c).availMem;
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0)) {
            String p = ai.packageName;
            if (p.equals(c.getPackageName()) || classify(p, home, isSystem(ai)) >= CAUTION) continue;
            am.killBackgroundProcesses(p);
        }
        SystemClock.sleep(1200);
        return Math.max(0, memory(c).availMem - before);
    }

    static boolean isSystem(ApplicationInfo ai) {
        return (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    static int classify(String pkg, String originalHome, boolean system) {
        if (pkg.equals(originalHome) || CORE_EXACT.contains(pkg)) return CORE;
        for (String p : CORE_PREFIX) if (pkg.startsWith(p)) return CORE;
        if (!system) return NORMAL; // apps you installed can't break the projector
        String low = pkg.toLowerCase(Locale.ROOT);
        for (String w : SUGGEST_WORDS) if (low.contains(w)) return SUGGEST;
        for (String w : CAUTION_WORDS) if (low.contains(w)) return CAUTION;
        return NORMAL;
    }

    /** Memory (KB of PSS) of every package with a running service. Android 6 still lets apps see this. */
    static Map<String, Integer> runningMemory(Context c) {
        Map<String, Integer> out = new HashMap<>();
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            Map<Integer, String> pidPkg = new HashMap<>();
            for (ActivityManager.RunningServiceInfo s : am.getRunningServices(500)) {
                if (s.pid > 0) pidPkg.put(s.pid, s.service.getPackageName());
                else if (!out.containsKey(s.service.getPackageName())) out.put(s.service.getPackageName(), 0);
            }
            int[] pids = new int[pidPkg.size()];
            int n = 0;
            for (int pid : pidPkg.keySet()) pids[n++] = pid;
            Debug.MemoryInfo[] mem = am.getProcessMemoryInfo(pids);
            for (int i = 0; i < pids.length; i++) {
                String p = pidPkg.get(pids[i]);
                int kb = mem != null && i < mem.length ? mem[i].getTotalPss() : 0;
                Integer prev = out.get(p);
                out.put(p, (prev == null ? 0 : prev) + kb);
            }
        } catch (RuntimeException e) {
            // Some firmware restricts this; the list just shows no "running" marks.
        }
        return out;
    }
}
