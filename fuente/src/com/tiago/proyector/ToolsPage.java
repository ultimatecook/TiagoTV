package com.tiago.proyector;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.MediaDrm;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.Formatter;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Herramientas: the Android screens ViewSonic hides, and what this projector really is. */
final class ToolsPage implements HomeActivity.Page {
    private final HomeActivity a;
    private final LinearLayout root, buttons;
    private final TextView info, updateSub;
    private boolean updating;
    private static final UUID WIDEVINE = new UUID(0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL);
    private static String drmLevel; // fixed by the hardware: read once

    ToolsPage(HomeActivity a) {
        this.a = a;
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(Ui.GUTTER), Ui.px(28), Ui.px(Ui.GUTTER), 0);
        root.addView(Ui.text(a, "Herramientas", 52, Ui.SEMIBOLD, Ui.TEXT));

        LinearLayout cols = new LinearLayout(a);
        Viewport left = new Viewport(a);
        buttons = new LinearLayout(a);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setPadding(0, Ui.px(8), 0, Ui.px(80));
        left.addView(buttons);

        updateSub = card("Buscar actualizaciones", "", x -> update());
        card("Elegir pantalla de inicio", "TiagoTV Inicio o el de ViewSonic", x -> chooseHome());
        tool("Opciones de desarrollador", "Activa «Depuración USB» para limpiar a fondo desde un ordenador",
                new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                Ui.component("com.android.settings", "com.android.settings.DevelopmentSettings"),
                Ui.component("com.android.settings", "com.android.settings.Settings$DevelopmentSettingsActivity"));
        tool("Información del dispositivo", "Si no salen las opciones: pulsa 7 veces «Número de compilación»",
                new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
                Ui.component("com.android.settings", "com.android.settings.Settings$DeviceInfoSettingsActivity"));
        tool("Ajustes completos de Android", "Los que ViewSonic esconde",
                Ui.component("com.android.settings", "com.android.settings.Settings"),
                new Intent(Settings.ACTION_SETTINGS));
        tool("Todas las apps (Android)", "El gestor de apps original",
                new Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
                new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        tool("Almacenamiento", "Ver qué ocupa espacio", new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        tool("Seguridad", "«Orígenes desconocidos», para instalar APKs desde un USB",
                new Intent(Settings.ACTION_SECURITY_SETTINGS));
        cols.addView(left, Ui.lp(0, Ui.MATCH, -4, 0, 36, 0));
        ((LinearLayout.LayoutParams) left.getLayoutParams()).weight = 1;

        ScrollView right = new ScrollView(a);
        right.setVerticalScrollBarEnabled(false);
        info = Ui.text(a, "", 22, Ui.REGULAR, Ui.TEXT);
        info.setLineSpacing(0, 1.2f);
        info.setPadding(Ui.px(36), Ui.px(30), Ui.px(36), Ui.px(30));
        info.setBackground(new Shapes.Pill(Ui.CARD, Ui.CARD, Ui.CARD_EDGE, Ui.px(2), 0, 0, Ui.px(20)));
        right.addView(info);
        cols.addView(right, Ui.lp(0, Ui.MATCH, 0, 12, 0, 40));
        ((LinearLayout.LayoutParams) right.getLayoutParams()).weight = 1;

        root.addView(cols, Ui.lp(Ui.MATCH, 0, 0, 22, 0, 0));
        ((LinearLayout.LayoutParams) cols.getLayoutParams()).weight = 1;
        Ui.noClip(root, cols, buttons);
    }

    private void tool(String title, String sub, final Intent... intents) {
        card(title, sub, x -> Ui.start(a, intents));
    }

    /** Adds a card and returns its second line, for the ones that report progress. */
    private TextView card(String title, String sub, View.OnClickListener onClick) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.px(30), Ui.px(20), Ui.px(30), Ui.px(20));
        Ui.card(t, Ui.LIST, 18, 1.02f);
        t.addView(Ui.oneLine(a, title, 28, Ui.SEMIBOLD, Ui.TEXT));
        TextView second = Ui.text(a, sub, 22, Ui.REGULAR, Ui.META);
        t.addView(second, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
        t.setOnClickListener(onClick);
        buttons.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        return second;
    }

    /**
     * One press: looks for newer versions on the download branch, downloads the first one over Wi-Fi and opens
     * Android's installer. With more than one pending, the next press takes the next.
     */
    private void update() {
        if (updating) return;
        updating = true;
        updateSub.setText("Buscando versiones nuevas…");
        new Thread(() -> {
            try {
                List<Updater.Item> pending = Updater.pending(a, Updater.parse(Updater.fetchList(a)));
                if (pending.isEmpty()) {
                    say("Todo al día: " + Updater.installedSummary(a));
                    return;
                }
                Updater.Item item = pending.get(0);
                String name = item.label + " " + item.versionName;
                say("Bajando " + name + "…");
                File apk = Updater.download(a, item, percent -> say("Bajando " + name + "… "
                        + (percent < 0 ? "" : percent + " %")));
                String next = pending.size() > 1 ? " Después vuelve a pulsar aquí: queda otra." : "";
                a.runOnUiThread(() -> {
                    updateSub.setText("Pulsa «Instalar» en la ventana de Android." + next);
                    Ui.start(a, Updater.installIntent(apk));
                });
            } catch (IOException e) {
                say("No se pudo: " + Updater.reason(e));
            } catch (RuntimeException e) {
                say("No se pudo: " + e.getClass().getSimpleName());
            } finally {
                updating = false;
            }
        }, "actualizar").start();
    }

    private void say(String text) {
        a.runOnUiThread(() -> updateSub.setText(text));
    }

    /**
     * ViewSonic removed Android's Home settings. Without a default home yet, the plain Home intent makes Android
     * ask, with «Siempre»; with another home chosen, its app page clears that choice.
     */
    private void chooseHome() {
        String current = Apps.defaultHomePackage(a);
        if (current.equals(a.getPackageName())) {
            Ui.toast(a, "TiagoTV Inicio ya es tu pantalla de inicio");
            return;
        }
        Intent settings = new Intent(Settings.ACTION_HOME_SETTINGS);
        Intent page = Ui.component("com.android.settings", "com.android.settings.Settings$HomeSettingsActivity");
        for (Intent i : new Intent[] {settings, page}) {
            if (a.getPackageManager().resolveActivity(i, 0) != null && Ui.start(a, i)) return;
        }
        if (current.isEmpty()) {
            Ui.toast(a, "Elige «TiagoTV Inicio» y pulsa «Siempre»");
            Ui.start(a, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        } else {
            Ui.toast(a, "Pulsa «Borrar valores predeterminados» y luego Inicio en el mando");
            Ui.start(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + current)));
        }
    }

    @Override public View view() {
        return root;
    }

    @Override public void show() {
        info.setText(describe()); // the debugging switches may have changed
        if (!updating) updateSub.setText("Por Wi-Fi, sin pendrive · " + Updater.installedSummary(a));
    }

    @Override public View firstFocus() {
        return buttons.getChildAt(0);
    }

    private CharSequence describe() {
        ActivityManager.MemoryInfo mi = Apps.memory(a);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        boolean dev = Settings.Global.getInt(a.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        boolean adb = Settings.Global.getInt(a.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        String tcp = prop("service.adb.tcp.port");
        if (tcp.isEmpty()) tcp = prop("persist.adb.tcp.port");
        boolean network = !tcp.isEmpty() && !tcp.equals("-1") && !tcp.equals("0");

        SpannableStringBuilder s = new SpannableStringBuilder();
        heading(s, "ESTE PROYECTOR");
        line(s, "Modelo", Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")");
        line(s, "Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        line(s, "Chip", Build.HARDWARE + " / " + Build.BOARD + " / "
                + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?"));
        line(s, "Firmware", Build.DISPLAY);
        line(s, "Memoria", Ui.mb(mi.availMem) + " libres de " + Ui.mb(mi.totalMem));
        line(s, "Espacio", Ui.mb(fs.getAvailableBytes()) + " libres de " + Ui.mb(fs.getTotalBytes()));
        line(s, "Pantalla", dm.widthPixels + "×" + dm.heightPixels + " a " + dm.densityDpi + " dpi");
        line(s, "Motor web", webEngine());
        line(s, "Versiones", Updater.installedSummary(a));
        line(s, "Protección de vídeo", widevine());
        String original = Apps.originalHomePackage(a);
        line(s, "Inicio original", original.isEmpty() ? "no encontrado" : original);
        line(s, "Inicio por defecto", defaultHome());
        s.append('\n');
        heading(s, "LIMPIEZA A FONDO (CON ORDENADOR)");
        line(s, "Opciones de desarrollador", dev ? "activadas" : "ocultas");
        line(s, "Depuración USB", adb ? "activada" : "desactivada");
        String ip = wifiAddress();
        line(s, "ADB por red", !network ? "no" : ip.isEmpty() ? "sí, puerto " + tcp + " · sin Wi-Fi ahora"
                : "sí: adb connect " + ip + ":" + tcp);
        String verdict = adb && network && ip.isEmpty() ? "Conecta el proyector a la Wi-Fi para usarlo desde el ordenador."
                : adb && network ? "Se puede limpiar a fondo desde un ordenador en la misma Wi-Fi."
                : adb ? "Depuración activa, pero solo por cable USB."
                : "Por ahora, la limpieza se hace desde «Quitar apps».";
        int start = s.length();
        s.append(verdict).append("\n\n");
        s.setSpan(new ForegroundColorSpan(adb ? Ui.GREEN : Ui.TEXT_2), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        start = s.length();
        s.append("Hazle una foto a esta pantalla y mándasela a Claude.");
        s.setSpan(new ForegroundColorSpan(Ui.META), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private static void heading(SpannableStringBuilder s, String text) {
        int start = s.length();
        s.append(text).append('\n');
        s.setSpan(new ForegroundColorSpan(Ui.RED), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void line(SpannableStringBuilder s, String key, String value) {
        int start = s.length();
        s.append(key).append("   ");
        s.setSpan(new ForegroundColorSpan(Ui.META), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append(value).append('\n');
    }

    private String defaultHome() {
        String home = Apps.defaultHomePackage(a);
        if (home.isEmpty()) return "ninguno (pregunta al pulsar Inicio)";
        return home.equals(a.getPackageName()) ? "TiagoTV Inicio" : home;
    }

    /**
     * The WebView that apps built on web pages (71460 TV among them) get. On Android 6 it is fixed by the
     * firmware and Chrome cannot stand in for it. Read from the package so the launcher never loads WebView.
     */
    private String webEngine() {
        for (String pkg : new String[] {"com.google.android.webview", "com.android.webview"}) {
            try {
                PackageInfo i = a.getPackageManager().getPackageInfo(pkg, 0);
                if (i.applicationInfo != null && !i.applicationInfo.enabled) continue;
                String version = chromeVersion(pkg, i);
                Matcher major = Pattern.compile("^(\\d+)\\.").matcher(version);
                String verdict = !major.find() ? ""
                        : Integer.parseInt(major.group(1)) >= 53 ? " · suficiente para 71460 TV"
                        : " · 71460 TV usa su versión para motores antiguos";
                return "Chromium " + version + verdict;
            } catch (PackageManager.NameNotFoundException e) {
                // try the next provider
            }
        }
        return "no encontrado";
    }

    /**
     * Firmware builds of WebView may be named just "Chromium Developer Build" (the M2e's is), so the real
     * version comes from its user agent. Asking for it loads WebView into this process, so it is done once per
     * WebView build and remembered.
     */
    private String chromeVersion(String pkg, PackageInfo i) {
        String key = "webview:" + pkg + ":" + i.versionCode + ":" + i.lastUpdateTime;
        String known = Apps.prefs(a).getString(key, null);
        if (known != null) return known;
        String version = i.versionName;
        try {
            Matcher m = Pattern.compile("Chrome/([0-9.]+)").matcher(WebSettings.getDefaultUserAgent(a));
            if (m.find()) version = m.group(1);
        } catch (RuntimeException | LinkageError e) {
            return version; // WebView missing or broken: show the package's own name, try again next time
        }
        Apps.prefs(a).edit().putString(key, version).apply();
        return version;
    }

    /** The projector's address on the Wi-Fi, for "adb connect" from a computer. */
    private String wifiAddress() {
        try {
            WifiManager w = (WifiManager) a.getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
            int ip = w == null || w.getConnectionInfo() == null ? 0 : w.getConnectionInfo().getIpAddress();
            return ip == 0 ? "" : Formatter.formatIpAddress(ip);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Netflix, Prime and the like pick their quality from the Widevine level: L1 (keys in secure hardware) can
     * get HD if the service accepts the device, L3 (software only) is held to SD whatever the screen.
     */
    private static String widevine() {
        if (drmLevel != null) return drmLevel;
        MediaDrm drm = null;
        try {
            if (!MediaDrm.isCryptoSchemeSupported(WIDEVINE)) {
                drmLevel = "sin Widevine: Netflix y Prime no podrán reproducir";
            } else {
                drm = new MediaDrm(WIDEVINE);
                String level = drm.getPropertyString("securityLevel");
                drmLevel = "Widevine " + level + ("L1".equals(level)
                        ? ": HD posible si Netflix o Prime aceptan el proyector"
                        : ": Netflix y Prime, solo en calidad SD");
            }
        } catch (Exception e) {
            drmLevel = "no se pudo leer";
        } finally {
            if (drm != null) drm.release();
        }
        return drmLevel;
    }

    /** Reads a system property; android.os.SystemProperties is hidden but readable on Android 6. */
    private static String prop(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Object v = c.getMethod("get", String.class).invoke(null, key);
            return v == null ? "" : v.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }
}
