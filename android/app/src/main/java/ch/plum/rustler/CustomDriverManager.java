package ch.plum.rustler;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Manages on-demand Droid-Deck/Drivers (DD-Turnip-Emu + mandatory SHA-256 verification)
 * and user-supplied custom Vulkan drivers (.zip with meta.json or arm64-v8a .so) in
 * app-private storage (getFilesDir()/drivers/).
 */
final class CustomDriverManager {
    static final String PREF_DRIVER = "vk_driver";
    // On-demand DD-Turnip-Emu (installed under files/drivers/dd-turnip-<ver>/)
    static final String PREF_DD_VER = "vk_dd_ver";
    static final String PREF_DD_NAME = "vk_dd_name";
    static final String PREF_DD_DIR = "vk_dd_dir";
    static final String PREF_DD_LIB = "vk_dd_lib";
    static final String PREF_DD_MIN_API = "vk_dd_min_api";
    // User-imported custom driver (installed under files/drivers/custom/)
    static final String PREF_CUSTOM_NAME = "vk_custom_name";
    static final String PREF_CUSTOM_DIR = "vk_custom_dir";
    static final String PREF_CUSTOM_LIB = "vk_custom_lib";
    static final String PREF_CUSTOM_MIN_API = "vk_custom_min_api";

    private static final String DD_API_LATEST = "https://api.github.com/repos/Droid-Deck/Drivers/releases/latest";
    private static final String DD_FALLBACK_VER = "v1.5.0";
    private static final String DD_FALLBACK_ZIP =
            "https://github.com/Droid-Deck/Drivers/releases/download/v1.5.0/DD-Turnip-Emu-v1.5.0.zip";
    private static final String DD_FALLBACK_SHA =
            "https://github.com/Droid-Deck/Drivers/releases/download/v1.5.0/DD-Turnip-Emu-v1.5.0.zip.sha256";
    private static final long MAX_IMPORT_BYTES = 64L * 1024L * 1024L;

    static final class Result {
        final boolean ok;
        final String name;
        final String path;
        final String message;
        Result(boolean ok, String name, String path, String message) {
            this.ok = ok;
            this.name = name;
            this.path = path;
            this.message = message;
        }
    }

    private final Context ctx;
    private final SharedPreferences prefs;

    CustomDriverManager(Context ctx, SharedPreferences prefs) {
        this.ctx = ctx;
        this.prefs = prefs;
    }

    File driversRoot() {
        return new File(ctx.getFilesDir(), "drivers");
    }

    String getMode() {
        return prefs.getString(PREF_DRIVER, "auto");
    }

    void setMode(String mode) {
        prefs.edit().putString(PREF_DRIVER, mode).apply();
    }

    boolean hasDdTurnip() {
        String lib = prefs.getString(PREF_DD_LIB, "");
        String dir = prefs.getString(PREF_DD_DIR, "");
        return !lib.isEmpty() && !dir.isEmpty() && new File(dir, lib).isFile();
    }

    String getDdVersion() {
        return hasDdTurnip() ? prefs.getString(PREF_DD_VER, "") : "";
    }

    String getDdName() {
        if (!hasDdTurnip()) return "";
        String n = prefs.getString(PREF_DD_NAME, "");
        return !n.isEmpty() ? n : ("DD-Turnip-Emu " + getDdVersion());
    }

    String getDdDir() { return hasDdTurnip() ? prefs.getString(PREF_DD_DIR, "") : ""; }
    String getDdLib() { return hasDdTurnip() ? prefs.getString(PREF_DD_LIB, "") : ""; }
    int getDdMinApi() { return hasDdTurnip() ? prefs.getInt(PREF_DD_MIN_API, 30) : 30; }

    boolean hasCustom() {
        String lib = prefs.getString(PREF_CUSTOM_LIB, "");
        String dir = prefs.getString(PREF_CUSTOM_DIR, "");
        return !lib.isEmpty() && !dir.isEmpty() && new File(dir, lib).isFile();
    }

    String getCustomName() {
        if (!hasCustom()) return "";
        String n = prefs.getString(PREF_CUSTOM_NAME, "");
        return !n.isEmpty() ? n : prefs.getString(PREF_CUSTOM_LIB, "");
    }

    String getCustomDir() { return hasCustom() ? prefs.getString(PREF_CUSTOM_DIR, "") : ""; }
    String getCustomLib() { return hasCustom() ? prefs.getString(PREF_CUSTOM_LIB, "") : ""; }
    int getCustomMinApi() { return hasCustom() ? prefs.getInt(PREF_CUSTOM_MIN_API, 0) : 0; }

    boolean hasAnyInstalled() { return hasCustom() || hasDdTurnip(); }

    String activeDirForMode() {
        String m = getMode();
        if ("custom".equals(m)) return getCustomDir();
        if ("turnip".equals(m) || "auto".equals(m)) return getDdDir();
        return "";
    }

    String activeLibForMode() {
        String m = getMode();
        if ("custom".equals(m)) return getCustomLib();
        if ("turnip".equals(m) || "auto".equals(m)) return getDdLib();
        return "";
    }

    String activeNameForMode() {
        String m = getMode();
        if ("custom".equals(m)) return getCustomName();
        if ("turnip".equals(m) || "auto".equals(m)) return getDdName();
        return "";
    }

    int activeMinApiForMode() {
        String m = getMode();
        if ("custom".equals(m)) return getCustomMinApi();
        if ("turnip".equals(m) || "auto".equals(m)) return getDdMinApi();
        return 0;
    }

    void removeCustom() {
        deleteRecursive(new File(driversRoot(), "custom"));
        SharedPreferences.Editor ed = prefs.edit()
                .remove(PREF_CUSTOM_NAME)
                .remove(PREF_CUSTOM_LIB)
                .remove(PREF_CUSTOM_DIR)
                .remove(PREF_CUSTOM_MIN_API);
        if ("custom".equals(getMode())) ed.putString(PREF_DRIVER, "auto");
        ed.apply();
    }

    void removeAll() {
        deleteRecursive(driversRoot());
        prefs.edit()
                .remove(PREF_DD_VER).remove(PREF_DD_NAME).remove(PREF_DD_DIR).remove(PREF_DD_LIB).remove(PREF_DD_MIN_API)
                .remove(PREF_CUSTOM_NAME).remove(PREF_CUSTOM_DIR).remove(PREF_CUSTOM_LIB).remove(PREF_CUSTOM_MIN_API)
                .putString(PREF_DRIVER, "auto")
                .apply();
    }

    /** Downloads latest Droid-Deck/Drivers DD-Turnip-Emu .zip + .sha256, verifies SHA-256, and installs. */
    Result downloadDdTurnip() {
        File tmpZip = new File(ctx.getCacheDir(), "dd_turnip_download.zip");
        File stageDir = new File(ctx.getFilesDir(), "drivers_dd_staging");
        try {
            String ver = DD_FALLBACK_VER;
            String zipUrl = DD_FALLBACK_ZIP;
            String shaUrl = DD_FALLBACK_SHA;

            try {
                String json = httpGetText(DD_API_LATEST);
                JSONObject rel = new JSONObject(json);
                String tag = rel.optString("tag_name", "").trim();
                JSONArray assets = rel.optJSONArray("assets");
                String foundZip = null, foundSha = null;
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        String nm = a.optString("name", "");
                        String dl = a.optString("browser_download_url", "");
                        if (nm.startsWith("DD-Turnip-Emu-") && nm.endsWith(".zip") && !dl.isEmpty()) {
                            foundZip = dl;
                        } else if (nm.startsWith("DD-Turnip-Emu-") && nm.endsWith(".zip.sha256") && !dl.isEmpty()) {
                            foundSha = dl;
                        }
                    }
                }
                if (foundZip != null && foundSha != null) {
                    zipUrl = foundZip;
                    shaUrl = foundSha;
                    if (!tag.isEmpty()) ver = tag;
                }
            } catch (Exception ignored) {
                // Fall back to pinned known-good release URL if GitHub API is rate-limited
            }

            String shaText = httpGetText(shaUrl).trim();
            String expectedSha = extractHexSha256(shaText);
            if (expectedSha == null) {
                return new Result(false, "", "", ctx.getString(R.string.drv_err_sha256));
            }

            String actualSha = httpDownloadAndHash(zipUrl, tmpZip);
            if (!expectedSha.equalsIgnoreCase(actualSha)) {
                return new Result(false, "", "", ctx.getString(R.string.drv_err_sha256));
            }

            deleteRecursive(stageDir);
            if (!stageDir.mkdirs()) {
                return new Result(false, "", "", ctx.getString(R.string.drv_err_read, "mkdir staging"));
            }

            ExtractedZip ez = extractDriverZip(tmpZip, stageDir, true);
            if (ez.error != null) return new Result(false, "", "", ez.error);

            String safeVer = ver.replaceAll("[^A-Za-z0-9._\\-]", "_");
            if (safeVer.isEmpty()) safeVer = "latest";
            File root = driversRoot();
            root.mkdirs();
            // Remove older dd-turnip-* installs so only the latest stays on disk
            File[] existing = root.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.getName().startsWith("dd-turnip-")) deleteRecursive(f);
                }
            }
            File dstDir = new File(root, "dd-turnip-" + safeVer);
            if (!stageDir.renameTo(dstDir)) {
                copyDirRecursive(stageDir, dstDir);
                deleteRecursive(stageDir);
            }

            File finalTarget = new File(dstDir, ez.targetRelPath);
            String finalDir = finalTarget.getParentFile() != null
                    ? finalTarget.getParentFile().getAbsolutePath()
                    : dstDir.getAbsolutePath();
            String finalLib = finalTarget.getName();
            String name = (ez.metaName != null && !ez.metaName.isEmpty())
                    ? ez.metaName
                    : ("DD-Turnip-Emu " + ver);
            int minApi = ez.minApi > 0 ? ez.minApi : 30;

            prefs.edit()
                    .putString(PREF_DD_VER, ver)
                    .putString(PREF_DD_NAME, name)
                    .putString(PREF_DD_DIR, finalDir)
                    .putString(PREF_DD_LIB, finalLib)
                    .putInt(PREF_DD_MIN_API, minApi)
                    .apply();

            return new Result(true, name, finalTarget.getAbsolutePath(),
                    ctx.getString(R.string.drv_downloaded, name));
        } catch (Exception e) {
            return new Result(false, "", "", ctx.getString(R.string.drv_download_failed, String.valueOf(e.getMessage())));
        } finally {
            if (tmpZip.exists()) tmpZip.delete();
            if (stageDir.exists()) deleteRecursive(stageDir);
        }
    }

    Result importUri(Uri uri) {
        File tmpFile = new File(ctx.getCacheDir(), "vk_driver_import.tmp");
        File stageDir = new File(ctx.getFilesDir(), "drivers_custom_staging");
        try {
            String displayName = queryDisplayName(ctx.getContentResolver(), uri);
            if (displayName == null || displayName.trim().isEmpty()) displayName = "driver.so";
            displayName = sanitizeFileName(displayName);

            long copied = 0;
            byte[] head = new byte[4];
            int headLen = 0;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmpFile)) {
                if (in == null) return new Result(false, "", "", ctx.getString(R.string.drv_err_read, "null stream"));
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (headLen < 4) {
                        int take = Math.min(4 - headLen, n);
                        System.arraycopy(buf, 0, head, headLen, take);
                        headLen += take;
                    }
                    copied += n;
                    if (copied > MAX_IMPORT_BYTES) return new Result(false, "", "", ctx.getString(R.string.drv_err_too_large));
                    out.write(buf, 0, n);
                }
            }
            if (headLen < 4) return new Result(false, "", "", ctx.getString(R.string.drv_err_invalid));

            deleteRecursive(stageDir);
            if (!stageDir.mkdirs()) return new Result(false, "", "", ctx.getString(R.string.drv_err_read, "mkdir staging"));

            String driverName;
            String targetRelPath;
            int minApi = 0;

            boolean isZip = (head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4);
            boolean isElf = (head[0] == 0x7f && head[1] == 'E' && head[2] == 'L' && head[3] == 'F');

            if (isZip) {
                ExtractedZip ez = extractDriverZip(tmpFile, stageDir, true);
                if (ez.error != null) return new Result(false, "", "", ez.error);
                targetRelPath = ez.targetRelPath;
                driverName = (ez.metaName != null && !ez.metaName.isEmpty()) ? ez.metaName : stripExt(displayName);
                minApi = ez.minApi;
            } else if (isElf) {
                if (!isElf64Aarch64(tmpFile)) return new Result(false, "", "", ctx.getString(R.string.drv_err_not_arm64));
                String soName = displayName.toLowerCase(Locale.ROOT).endsWith(".so") ? displayName : (displayName + ".so");
                File outFile = new File(stageDir, soName);
                copyFile(tmpFile, outFile);
                outFile.setReadable(true, false);
                targetRelPath = soName;
                driverName = stripExt(soName);
            } else {
                return new Result(false, "", "", ctx.getString(R.string.drv_err_invalid));
            }

            File dstDir = new File(driversRoot(), "custom");
            deleteRecursive(dstDir);
            dstDir.getParentFile().mkdirs();
            if (!stageDir.renameTo(dstDir)) {
                copyDirRecursive(stageDir, dstDir);
                deleteRecursive(stageDir);
            }

            File finalTarget = new File(dstDir, targetRelPath);
            String finalDir = finalTarget.getParentFile() != null
                    ? finalTarget.getParentFile().getAbsolutePath()
                    : dstDir.getAbsolutePath();
            String finalLib = finalTarget.getName();

            prefs.edit()
                    .putString(PREF_CUSTOM_NAME, driverName)
                    .putString(PREF_CUSTOM_DIR, finalDir)
                    .putString(PREF_CUSTOM_LIB, finalLib)
                    .putInt(PREF_CUSTOM_MIN_API, minApi)
                    .putString(PREF_DRIVER, "custom")
                    .apply();

            return new Result(true, driverName, finalTarget.getAbsolutePath(),
                    ctx.getString(R.string.drv_imported, driverName));
        } catch (Exception e) {
            return new Result(false, "", "", ctx.getString(R.string.drv_err_read, String.valueOf(e.getMessage())));
        } finally {
            if (tmpFile.exists()) tmpFile.delete();
            if (stageDir.exists()) deleteRecursive(stageDir);
        }
    }

    private static final class ExtractedZip {
        String metaName, targetRelPath, error;
        int minApi;
    }

    private ExtractedZip extractDriverZip(File zipFile, File stageDir, boolean keepMetadataFiles) throws Exception {
        ExtractedZip res = new ExtractedZip();
        String metaLib = null;
        List<String> extractedSos = new ArrayList<>();
        String stageCanon = stageDir.getCanonicalPath() + File.separator;

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry e;
            byte[] buf = new byte[32768];
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String rawName = e.getName().replace('\\', '/');
                while (rawName.startsWith("/")) rawName = rawName.substring(1);
                if (rawName.isEmpty() || rawName.contains("..")) continue;
                String base = rawName.contains("/") ? rawName.substring(rawName.lastIndexOf('/') + 1) : rawName;
                String lower = rawName.toLowerCase(Locale.ROOT);

                if (base.equalsIgnoreCase("meta.json")) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    int n;
                    while ((n = zis.read(buf)) > 0 && baos.size() < 65536) baos.write(buf, 0, n);
                    byte[] rawMeta = baos.toByteArray();
                    if (keepMetadataFiles) {
                        File outMeta = new File(stageDir, rawName);
                        if (outMeta.getCanonicalPath().startsWith(stageCanon)) {
                            if (outMeta.getParentFile() != null) outMeta.getParentFile().mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(outMeta)) { fos.write(rawMeta); }
                        }
                    }
                    try {
                        JSONObject j = new JSONObject(new String(rawMeta, StandardCharsets.UTF_8));
                        if (j.has("name")) res.metaName = j.optString("name", "").trim();
                        if (j.has("libraryName")) metaLib = j.optString("libraryName", "").trim();
                        if (j.has("minApi")) res.minApi = j.optInt("minApi", 0);
                    } catch (Exception ignored) { }
                } else if (base.toLowerCase(Locale.ROOT).endsWith(".so")
                        || (keepMetadataFiles && (base.equalsIgnoreCase("NOTICE") || lower.startsWith("licenses/") || lower.contains("/licenses/")))) {
                    File outFile = new File(stageDir, rawName);
                    String outCanon = outFile.getCanonicalPath();
                    if (!outCanon.startsWith(stageCanon)) continue;
                    if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        long entryBytes = 0;
                        while ((n = zis.read(buf)) > 0) {
                            entryBytes += n;
                            if (entryBytes > MAX_IMPORT_BYTES) {
                                res.error = ctx.getString(R.string.drv_err_too_large);
                                return res;
                            }
                            fos.write(buf, 0, n);
                        }
                    }
                    outFile.setReadable(true, false);
                    if (base.toLowerCase(Locale.ROOT).endsWith(".so")) extractedSos.add(rawName);
                }
            }
        }

        if (extractedSos.isEmpty()) {
            res.error = ctx.getString(R.string.drv_err_no_so);
            return res;
        }
        String targetRel = pickTargetSo(extractedSos, metaLib);
        if (targetRel == null) {
            res.error = ctx.getString(R.string.drv_err_missing_lib, metaLib != null ? metaLib : "*.so");
            return res;
        }
        if (!isElf64Aarch64(new File(stageDir, targetRel))) {
            res.error = ctx.getString(R.string.drv_err_not_arm64);
            return res;
        }
        res.targetRelPath = targetRel;
        return res;
    }

    private static String httpGetText(String urlStr) throws Exception {
        HttpURLConnection conn = openWithRedirects(urlStr);
        try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && baos.size() < 262144) baos.write(buf, 0, n);
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private static String httpDownloadAndHash(String urlStr, File dst) throws Exception {
        HttpURLConnection conn = openWithRedirects(urlStr);
        try (InputStream in = new BufferedInputStream(conn.getInputStream());
             FileOutputStream out = new FileOutputStream(dst)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[32768];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_IMPORT_BYTES) throw new Exception("Archive exceeds 64 MB");
                md.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr) throws Exception {
        String cur = urlStr;
        for (int hops = 0; hops < 6; hops++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Rustler-Android/0.1.0");
            c.setRequestProperty("Accept", "application/vnd.github+json, */*");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new Exception("Redirect without Location");
                cur = loc;
                continue;
            }
            if (code < 200 || code >= 300) {
                c.disconnect();
                throw new Exception("HTTP " + code);
            }
            return c;
        }
        throw new Exception("Too many redirects");
    }

    private static String extractHexSha256(String text) {
        if (text == null) return null;
        String[] parts = text.trim().split("\\s+");
        for (String p : parts) {
            if (p.length() == 64 && p.matches("[0-9a-fA-F]{64}")) return p.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private static String pickTargetSo(List<String> extractedSos, String metaLib) {
        if (metaLib != null && !metaLib.isEmpty()) {
            String wanted = metaLib.replace('\\', '/');
            for (String s : extractedSos) if (s.equals(wanted)) return s;
            String wantedBase = wanted.contains("/") ? wanted.substring(wanted.lastIndexOf('/') + 1) : wanted;
            for (String s : extractedSos) {
                String base = s.contains("/") ? s.substring(s.lastIndexOf('/') + 1) : s;
                if (base.equals(wantedBase)) return s;
            }
            return null;
        }
        for (String s : extractedSos) {
            String base = (s.contains("/") ? s.substring(s.lastIndexOf('/') + 1) : s).toLowerCase(Locale.ROOT);
            if (base.startsWith("vulkan.") || base.startsWith("libvulkan")) return s;
        }
        return extractedSos.get(0);
    }

    private static boolean isElf64Aarch64(File f) {
        byte[] hdr = new byte[20];
        try (FileInputStream fis = new FileInputStream(f)) {
            if (fis.read(hdr) < 20) return false;
        } catch (Exception e) { return false; }
        if (hdr[0] != 0x7f || hdr[1] != 'E' || hdr[2] != 'L' || hdr[3] != 'F') return false;
        if (hdr[4] != 2 || hdr[5] != 1) return false;
        int machine = (hdr[18] & 0xff) | ((hdr[19] & 0xff) << 8);
        return machine == 183;
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) { }
        String seg = uri.getLastPathSegment();
        if (seg != null && seg.contains("/")) seg = seg.substring(seg.lastIndexOf('/') + 1);
        return seg;
    }

    private static String sanitizeFileName(String s) {
        String clean = s.replace('\\', '/');
        if (clean.contains("/")) clean = clean.substring(clean.lastIndexOf('/') + 1);
        clean = clean.replaceAll("[^A-Za-z0-9._\\- ]", "_").trim();
        return clean.isEmpty() ? "custom_vulkan.so" : clean;
    }

    private static String stripExt(String s) {
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }

    private static void copyFile(File src, File dst) throws Exception {
        try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static void copyDirRecursive(File src, File dst) throws Exception {
        if (src.isDirectory()) {
            dst.mkdirs();
            File[] children = src.listFiles();
            if (children != null) for (File c : children) copyDirRecursive(c, new File(dst, c.getName()));
        } else {
            copyFile(src, dst);
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRecursive(c);
        }
        f.delete();
    }
}
