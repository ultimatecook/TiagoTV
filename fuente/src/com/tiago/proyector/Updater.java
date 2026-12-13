package com.tiago.proyector;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Herramientas → «Buscar actualizaciones»: reads the versions published on the download branch (versiones.txt),
 * downloads over Wi-Fi what is newer than what is installed, checks its SHA-256 and hands it to Android's own
 * installer. No pendrive. Android still asks before installing, and only installs over an app signed with the
 * same key.
 */
final class Updater {
    static final String LIST = "versiones.txt";
    /** The apps this projector gets from the branch, for the summary while nothing was fetched yet. */
    private static final String[][] KNOWN = {
            {"com.tiagotv.androidtv", "71460 TV"}, {"com.tiago.proyector", "TiagoTV Inicio"}};
    private static final int LIST_LIMIT = 64 * 1024, APK_LIMIT = 80 * 1024 * 1024;
    private static SSLSocketFactory sockets;

    interface Progress {
        void at(int percent);
    }

    static final class Item {
        final String pkg, versionName, file, sha256, label;
        final int versionCode;

        Item(String pkg, int versionCode, String versionName, String file, String sha256, String label) {
            this.pkg = pkg;
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.file = file;
            this.sha256 = sha256;
            this.label = label;
        }
    }

    private Updater() {}

    /** versiones.txt: one app per line, `package|versionCode|version|file.apk|sha256|name`; # starts a comment. */
    static List<Item> parse(String text) {
        List<Item> out = new ArrayList<>();
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\\|");
            if (f.length < 6) continue;
            for (int i = 0; i < f.length; i++) f[i] = f[i].trim();
            // Only a plain file of the branch, never a path or another address.
            if (!f[0].matches("[A-Za-z0-9_.]+") || !f[3].matches("[A-Za-z0-9._-]+\\.apk")
                    || !f[4].matches("[0-9a-fA-F]{64}")) continue;
            try {
                out.add(new Item(f[0], Integer.parseInt(f[1]), f[2], f[3], f[4], f[5]));
            } catch (NumberFormatException e) {
                // a line this version does not understand
            }
        }
        return out;
    }

    /** The installed version code of a package, or -1 when it is not installed. */
    static int installedCode(Context c, String pkg) {
        try {
            return c.getPackageManager().getPackageInfo(pkg, 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    /** What the branch has newer than this projector, in the list's order. */
    static List<Item> pending(Context c, List<Item> all) {
        List<Item> out = new ArrayList<>();
        for (Item i : all) if (i.versionCode > installedCode(c, i.pkg)) out.add(i);
        return out;
    }

    /** "71460 TV 0.1.3 · TiagoTV Inicio 1.3", from what is installed now. */
    static String installedSummary(Context c) {
        StringBuilder s = new StringBuilder();
        for (String[] app : KNOWN) {
            String version = "sin instalar";
            try {
                PackageInfo i = c.getPackageManager().getPackageInfo(app[0], 0);
                version = i.versionName;
            } catch (PackageManager.NameNotFoundException e) {
                // not installed
            }
            if (s.length() > 0) s.append(" · ");
            s.append(app[1]).append(' ').append(version);
        }
        return s.toString();
    }

    static String fetchList(Context c) throws IOException {
        HttpURLConnection conn = open(c, BuildInfo.UPDATE_BASE + LIST);
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out, null, LIST_LIMIT, -1, null);
            return out.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    /** Downloads the item's APK where Android's installer can read it, and checks it is the published file. */
    static File download(Context c, Item item, Progress progress) throws IOException {
        File dir = c.getExternalFilesDir(null);
        if (dir == null || !(dir.isDirectory() || dir.mkdirs())) dir = c.getFilesDir();
        File part = new File(dir, item.file + ".part"), apk = new File(dir, item.file);
        // Already here from a press before (the installer was closed, or is still reading it): not fetched again.
        if (apk.isFile() && item.sha256.equalsIgnoreCase(sha256(apk))) return apk;
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.getName().endsWith(".apk") || f.getName().endsWith(".part")) f.delete();
        HttpURLConnection conn = open(c, BuildInfo.UPDATE_BASE + item.file);
        MessageDigest digest = sha256();
        try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(part)) {
            copy(in, out, digest, APK_LIMIT, conn.getContentLength(), progress);
        } catch (IOException e) {
            part.delete();
            throw e;
        } finally {
            conn.disconnect();
        }
        if (!hex(digest.digest()).equalsIgnoreCase(item.sha256)) {
            part.delete();
            throw new IOException("el archivo llegó incompleto o cambiado; prueba otra vez");
        }
        if (!part.renameTo(apk)) throw new IOException("no se pudo guardar el archivo");
        apk.setReadable(true, false); // the installer is another app
        return apk;
    }

    static Intent installIntent(File apk) {
        return new Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
    }

    /** Why it failed, in words for the screen. */
    static String reason(IOException e) {
        if (e instanceof UnknownHostException) return "sin internet: revisa la Wi-Fi del proyector";
        if (e instanceof SocketTimeoutException) return "la conexión tardó demasiado; prueba otra vez";
        if (e instanceof SSLException) {
            Throwable root = e;
            for (int depth = 0; root.getCause() != null && depth < 8; depth++) {
                root = root.getCause();
                if (root instanceof CertificateNotYetValidException || root instanceof CertificateExpiredException) {
                    return "la fecha del proyector está mal: ponla en hora en Ajustes";
                }
            }
            return "conexión segura rechazada (" + root.getClass().getSimpleName() + ")";
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private static void copy(InputStream in, OutputStream out, MessageDigest digest, int limit, int length,
            Progress progress) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int total = 0, shown = -1, n;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > limit) throw new IOException("el archivo es más grande de lo esperado");
            out.write(buffer, 0, n);
            if (digest != null) digest.update(buffer, 0, n);
            int percent = length > 0 ? (int) (total * 100L / length) : -1;
            if (progress != null && percent != shown) progress.at(shown = percent);
        }
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException e) {
            throw new IOException("este Android no sabe comprobar el archivo");
        }
    }

    private static String sha256(File file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte b : bytes) s.append(String.format(Locale.ROOT, "%02x", b));
        return s.toString();
    }

    private static HttpURLConnection open(Context c, String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        if (conn instanceof HttpsURLConnection) {
            try {
                ((HttpsURLConnection) conn).setSSLSocketFactory(sockets(c));
            } catch (GeneralSecurityException | RuntimeException e) {
                // the system's own store, then
            }
        }
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept-Encoding", "identity"); // keeps Content-Length, for the percentage
        int status = conn.getResponseCode();
        if (status != 200) {
            conn.disconnect();
            throw new IOException("el servidor respondió " + status);
        }
        return conn;
    }

    /**
     * Android 6's certificate store is from 2015. The download host's certificate may chain to a root newer than
     * that, so the roots in assets/roots are trusted as well as the system's. Host names are verified as always.
     */
    private static synchronized SSLSocketFactory sockets(Context c) throws GeneralSecurityException, IOException {
        if (sockets != null) return sockets;
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        String[] names = c.getAssets().list("roots");
        int n = 0;
        if (names != null) {
            for (String name : names) {
                try (InputStream in = c.getAssets().open("roots/" + name)) {
                    store.setCertificateEntry("root" + n++, factory.generateCertificate(in));
                }
            }
        }
        X509TrustManager system = manager(null);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, new TrustManager[] {n == 0 ? system : new BothTrust(system, manager(store))}, null);
        sockets = ssl.getSocketFactory();
        return sockets;
    }

    private static X509TrustManager manager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(store);
        for (TrustManager m : f.getTrustManagers()) if (m instanceof X509TrustManager) return (X509TrustManager) m;
        throw new GeneralSecurityException("no X509TrustManager");
    }

    /** Both are the platform's own managers; the second is asked only when the first refuses. */
    static final class BothTrust implements X509TrustManager {
        private final X509TrustManager system, extra;

        BothTrust(X509TrustManager system, X509TrustManager extra) {
            this.system = system;
            this.extra = extra;
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            system.checkClientTrusted(chain, authType);
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                system.checkServerTrusted(chain, authType);
            } catch (CertificateException refused) {
                try {
                    extra.checkServerTrusted(chain, authType);
                } catch (CertificateException alsoRefused) {
                    throw refused;
                }
            }
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            X509Certificate[] a = system.getAcceptedIssuers(), b = extra.getAcceptedIssuers();
            X509Certificate[] all = new X509Certificate[a.length + b.length];
            System.arraycopy(a, 0, all, 0, a.length);
            System.arraycopy(b, 0, all, a.length, b.length);
            return all;
        }
    }
}
