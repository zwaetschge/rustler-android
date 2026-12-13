package ch.plum.rustler;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Rustler Android Launcher:
 *  - Official Plum Productions transparent branding (clickable -> https://github.com/zwaetschge)
 *  - Game data detection (internal / SD card via getExternalFilesDirs / OBB / Plum Hub ZIP) & SAF import
 *  - Resolution (Native | 900p | 720p | 540p), Graphics Preset (High | Medium | Low), FPS Limit (60 | 30)
 *  - On-demand Droid-Deck/Drivers (DD-Turnip-Emu + SHA-256) downloader + Auto | Turnip | System | Custom driver selector
 *  - Boot crash-guard fallback notice, Save Export/Import (ZIP via SAF), Clear JIT Cache
 *  - 1-Tap Copy Log (100 lines) + Export Log for GitHub (SAF) with 6-line diagnostic header
 */
public class Launcher extends Activity {
    private static final int PICK_FOLDER = 1, PICK_PACK = 2, PICK_DRIVER = 3,
            PICK_EXPORT_LOG = 4, PICK_EXPORT_SAVES = 5, PICK_IMPORT_SAVES = 6;
    static final String PREFS = "rustler";
    static final String PREF_RES = "resolution";
    static final String PREF_PRESET = "gfx_preset";
    static final String PREF_FPS = "fps_cap";

    private TextView status, guardNotice;
    private ProgressBar bar;
    private Button play, importBtn, packBtn, resBtn, presetBtn, fpsBtn,
            driverBtn, ddTurnipBtn, importDrvBtn, removeDrvBtn,
            clearJitBtn, exportSavesBtn, importSavesBtn, copyLogBtn, exportLogBtn;
    private CustomDriverManager customDrivers;
    private ParcelFileDescriptor packFd;
    private GameImporter importer;
    private final Handler ui = new Handler(Looper.getMainLooper());

    static File importDir(Context c) { return new File(c.getExternalFilesDir(null), "game"); }
    static File userDir(Context c) { return new File(c.getExternalFilesDir(null), "user"); }

    static File gameDir(Context c) {
        // Check primary and all mounted external/SD-card app storage dirs
        File[] extDirs = c.getExternalFilesDirs(null);
        if (extDirs != null) {
            for (File d : extDirs) {
                if (d == null) continue;
                File g = new File(d, "game");
                if (GameImporter.installed(g)) return g;
                File g2 = new File(d, "Rustler");
                if (GameImporter.installed(g2)) return g2;
            }
        }
        File obb = c.getObbDir();
        if (obb != null && GameImporter.installed(obb)) return obb;
        return importDir(c);
    }

    private String installedSourceLabel() {
        File[] extDirs = getExternalFilesDirs(null);
        if (extDirs != null) {
            for (int i = 0; i < extDirs.length; i++) {
                File d = extDirs[i];
                if (d == null) continue;
                if (GameImporter.installed(new File(d, "game")) || GameImporter.installed(new File(d, "Rustler"))) {
                    return i == 0 ? getString(R.string.status_source_imported) : getString(R.string.status_source_sd);
                }
            }
        }
        File obb = getObbDir();
        if (obb != null && GameImporter.installed(obb)) return getString(R.string.status_source_hub);
        return null;
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] list = f.listFiles();
        if (list != null) for (File c : list) sum += dirSize(c);
        return sum;
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] list = f.listFiles();
        if (list != null) for (File c : list) deleteTree(c);
        f.delete();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private Button makeBtn(String text, int bgColor, int textColor, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(8));
        b.setBackground(gd);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setOnClickListener(click);
        return b;
    }

    private LinearLayout makeRow(View... views) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        row.setLayoutParams(rlp);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            views[i].setLayoutParams(lp);
            row.addView(views[i]);
        }
        return row;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        customDrivers = new CustomDriverManager(this, prefs);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(20, 22, 26));
        sv.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(24));
        sv.addView(root);

        // Top compact header: Title + Subtitle on left, official transparent Plum Productions logo on right
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleBox.setLayoutParams(tlp);

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(title);

        TextView sub = new TextView(this);
        sub.setText(getString(BuildConfig.LAZY_JIT ? R.string.subtitle_lazy : R.string.subtitle_aot, BuildConfig.VERSION_NAME));
        sub.setTextColor(Color.rgb(175, 185, 200));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        titleBox.addView(sub);
        hdr.addView(titleBox);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.plum_productions_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription(getString(R.string.logo_cd));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(170), dp(96));
        llp.leftMargin = dp(12);
        logo.setLayoutParams(llp);
        logo.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/zwaetschge"))); }
            catch (Exception ignored) { }
        });
        hdr.addView(logo);
        root.addView(hdr);

        // Boot crash-guard notice (shown if previous non-system Vulkan driver crashed before first Present)
        guardNotice = new TextView(this);
        guardNotice.setText(getString(R.string.drv_boot_guard_notice));
        guardNotice.setTextColor(Color.rgb(255, 214, 102));
        guardNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        guardNotice.setPadding(dp(10), dp(6), dp(10), dp(6));
        guardNotice.setBackgroundColor(Color.rgb(65, 48, 18));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(8);
        guardNotice.setLayoutParams(glp);
        guardNotice.setVisibility(View.GONE);
        root.addView(guardNotice);

        status = new TextView(this);
        status.setTextColor(Color.rgb(225, 230, 238));
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        status.setLayoutParams(slp);
        root.addView(status);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        bar.setLayoutParams(blp);
        root.addView(bar);

        // Primary action row: Play + Import Folder + Import ZIP (immediately reachable!)
        play = makeBtn(getString(R.string.btn_play), Color.rgb(46, 145, 76), Color.WHITE, v -> {
            startActivity(new Intent(this, RustlerActivity.class));
        });
        play.setTypeface(Typeface.DEFAULT_BOLD);
        importBtn = makeBtn(getString(R.string.btn_import_folder), Color.rgb(52, 62, 78), Color.WHITE, v -> pickFolder());
        packBtn = makeBtn(getString(R.string.btn_import_pack), Color.rgb(52, 62, 78), Color.WHITE, v -> pickPack());
        root.addView(makeRow(play, importBtn, packBtn));

        // Graphics row: Resolution + Preset + FPS
        resBtn = makeBtn("", Color.rgb(44, 50, 62), Color.WHITE, v -> cycleResolution());
        presetBtn = makeBtn("", Color.rgb(44, 50, 62), Color.WHITE, v -> cyclePreset());
        fpsBtn = makeBtn("", Color.rgb(44, 50, 62), Color.WHITE, v -> cycleFps());
        root.addView(makeRow(resBtn, presetBtn, fpsBtn));

        // Vulkan Driver row: Mode + 1-Tap DD-Turnip-Emu Download/Update + Import Custom + Remove
        driverBtn = makeBtn("", Color.rgb(44, 50, 62), Color.WHITE, v -> cycleDriverMode());
        ddTurnipBtn = makeBtn("", Color.rgb(45, 92, 138), Color.WHITE, v -> startDownloadDdTurnip());
        importDrvBtn = makeBtn(getString(R.string.btn_import_driver), Color.rgb(44, 50, 62), Color.WHITE, v -> pickCustomDriver());
        root.addView(makeRow(driverBtn, ddTurnipBtn, importDrvBtn));

        removeDrvBtn = makeBtn("", Color.rgb(110, 48, 48), Color.WHITE, v -> {
            customDrivers.removeAll();
            updateDriverControls();
            status.setText(getString(R.string.drv_removed));
        });
        LinearLayout.LayoutParams rdlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rdlp.topMargin = dp(6);
        removeDrvBtn.setLayoutParams(rdlp);
        root.addView(removeDrvBtn);

        // Maintenance & Saves row: Clear JIT Cache + Export Saves + Import Saves
        clearJitBtn = makeBtn("", Color.rgb(44, 50, 62), Color.WHITE, v -> {
            deleteTree(new File(userDir(this), "jit_cache"));
            updateJitCacheButton();
            status.setText(getString(R.string.status_jit_cache_cleared));
        });
        exportSavesBtn = makeBtn(getString(R.string.btn_export_saves), Color.rgb(44, 50, 62), Color.WHITE, v -> pickExportSaves());
        importSavesBtn = makeBtn(getString(R.string.btn_import_saves), Color.rgb(44, 50, 62), Color.WHITE, v -> pickImportSaves());
        root.addView(makeRow(clearJitBtn, exportSavesBtn, importSavesBtn));

        // Diagnostics row: Copy Log + Export Log for GitHub
        copyLogBtn = makeBtn(getString(R.string.btn_copy_log), Color.rgb(44, 50, 62), Color.WHITE, v -> copyLog());
        exportLogBtn = makeBtn(getString(R.string.btn_export_log), Color.rgb(44, 50, 62), Color.WHITE, v -> {
            try { startActivityForResult(LogExporter.createExportIntent("rustler"), PICK_EXPORT_LOG); }
            catch (Exception e) { status.setText(getString(R.string.status_log_export_failed, String.valueOf(e.getMessage()))); }
        });
        root.addView(makeRow(copyLogBtn, exportLogBtn));

        TextView help = new TextView(this);
        help.setText(getString(R.string.help_text,
                importDir(this).getAbsolutePath(),
                QualityPreset.saveDir(userDir(this)).getAbsolutePath()));
        help.setTextColor(Color.rgb(145, 155, 170));
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        help.setLayoutParams(hlp);
        root.addView(help);

        setContentView(sv);
        refreshUi();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshUi();
    }

    private void refreshUi() {
        File fbNotice = new File(userDir(this), ".vk_boot_fallback");
        if (fbNotice.isFile()) {
            guardNotice.setVisibility(View.VISIBLE);
            fbNotice.delete();
        }
        updateSettingsButtons();
        updateDriverControls();
        updateJitCacheButton();

        String src = installedSourceLabel();
        if (src != null) {
            play.setEnabled(true);
            play.setAlpha(1f);
            status.setText(getString(R.string.status_ready_to_play, getString(R.string.status_data_found, src)));
        } else {
            play.setEnabled(false);
            play.setAlpha(0.45f);
            File pack = GameImporter.findPack(getExternalFilesDir(null), getObbDir(), GameImporter.HUB_FALLBACK);
            if (pack != null && importer == null) {
                startExtractFile(pack);
            } else if (importer == null) {
                status.setText(getString(R.string.status_no_data));
            }
        }
    }

    private void updateSettingsButtons() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String res = p.getString(PREF_RES, "720p");
        int resStr = "native".equals(res) ? R.string.res_native
                : "900p".equals(res) ? R.string.res_900p
                : "540p".equals(res) ? R.string.res_540p : R.string.res_720p;
        resBtn.setText(getString(R.string.btn_resolution, getString(resStr)));

        String preset = p.getString(PREF_PRESET, "medium");
        int pStr = "high".equals(preset) ? R.string.preset_high
                : "low".equals(preset) ? R.string.preset_low : R.string.preset_medium;
        presetBtn.setText(getString(R.string.btn_preset, getString(pStr)));

        String fps = p.getString(PREF_FPS, "60");
        fpsBtn.setText(getString(R.string.btn_fps_cap, getString("30".equals(fps) ? R.string.fps_30 : R.string.fps_60)));
    }

    private void cycleResolution() {
        String[] opts = { "native", "900p", "720p", "540p" };
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String cur = p.getString(PREF_RES, "720p");
        int idx = 0;
        for (int i = 0; i < opts.length; i++) if (opts[i].equals(cur)) idx = i;
        p.edit().putString(PREF_RES, opts[(idx + 1) % opts.length]).apply();
        updateSettingsButtons();
    }

    private void cyclePreset() {
        String[] opts = { "high", "medium", "low" };
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String cur = p.getString(PREF_PRESET, "medium");
        int idx = 0;
        for (int i = 0; i < opts.length; i++) if (opts[i].equals(cur)) idx = i;
        String next = opts[(idx + 1) % opts.length];
        p.edit().putString(PREF_PRESET, next).apply();
        QualityPreset.applyPreset(userDir(this), next);
        updateSettingsButtons();
    }

    private void cycleFps() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String next = "30".equals(p.getString(PREF_FPS, "60")) ? "60" : "30";
        p.edit().putString(PREF_FPS, next).apply();
        updateSettingsButtons();
    }

    private void updateDriverControls() {
        String mode = customDrivers.getMode();
        String modeLabel;
        if ("system".equals(mode)) modeLabel = getString(R.string.drv_mode_system);
        else if ("turnip".equals(mode)) modeLabel = getString(R.string.drv_mode_turnip);
        else if ("custom".equals(mode)) {
            modeLabel = customDrivers.hasCustom()
                    ? getString(R.string.drv_mode_custom, customDrivers.getCustomName())
                    : getString(R.string.drv_mode_custom_none);
        } else modeLabel = getString(R.string.drv_mode_auto);
        driverBtn.setText(getString(R.string.btn_vulkan_driver, modeLabel));

        if (customDrivers.hasDdTurnip()) {
            ddTurnipBtn.setText(getString(R.string.btn_update_turnip, customDrivers.getDdVersion()));
        } else {
            ddTurnipBtn.setText(getString(R.string.btn_download_turnip));
        }

        boolean any = customDrivers.hasAnyInstalled();
        removeDrvBtn.setVisibility(any ? View.VISIBLE : View.GONE);
        if (any) {
            String nm = customDrivers.hasCustom() ? customDrivers.getCustomName() : customDrivers.getDdName();
            removeDrvBtn.setText(getString(R.string.btn_remove_driver, nm));
        }
    }

    private void cycleDriverMode() {
        String[] modes = { "auto", "turnip", "system", "custom" };
        String cur = customDrivers.getMode();
        int idx = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i].equals(cur)) idx = i;
        customDrivers.setMode(modes[(idx + 1) % modes.length]);
        updateDriverControls();
    }

    private void startDownloadDdTurnip() {
        ddTurnipBtn.setEnabled(false);
        status.setText(getString(R.string.drv_downloading));
        new Thread(() -> {
            CustomDriverManager.Result r = customDrivers.downloadDdTurnip();
            ui.post(() -> {
                ddTurnipBtn.setEnabled(true);
                updateDriverControls();
                status.setText(r.message);
            });
        }, "dd-turnip-dl").start();
    }

    private void updateJitCacheButton() {
        long bytes = dirSize(new File(userDir(this), "jit_cache"));
        String sz = bytes > 0
                ? String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
                : getString(R.string.status_jit_cache_empty);
        clearJitBtn.setText(getString(R.string.btn_clear_jit_cache, sz));
        clearJitBtn.setEnabled(bytes > 0);
    }

    private void pickFolder() {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER); }
        catch (Exception e) { status.setText(getString(R.string.imp_failed, String.valueOf(e.getMessage()))); }
    }

    private void pickPack() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, PICK_PACK); }
        catch (Exception e) { status.setText(getString(R.string.status_pack_unreadable_err, String.valueOf(e.getMessage()))); }
    }

    private void pickCustomDriver() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, PICK_DRIVER); }
        catch (Exception e) { status.setText(getString(R.string.drv_err_read, String.valueOf(e.getMessage()))); }
    }

    private void pickExportSaves() {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "rustler-saves-" + ts + ".zip");
        try { startActivityForResult(i, PICK_EXPORT_SAVES); }
        catch (Exception e) { status.setText(getString(R.string.status_saves_err, String.valueOf(e.getMessage()))); }
    }

    private void pickImportSaves() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        try { startActivityForResult(i, PICK_IMPORT_SAVES); }
        catch (Exception e) { status.setText(getString(R.string.status_saves_err, String.valueOf(e.getMessage()))); }
    }

    private String readFirstLine(File f, String fallback) {
        if (f == null || !f.isFile()) return fallback;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l = br.readLine();
            return (l != null && !l.trim().isEmpty()) ? l.trim() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private String buildDiagnosticHeader() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?";
        String activeVk = readFirstLine(new File(userDir(this), "vk_driver_last.txt"),
                "not launched yet (mode=" + customDrivers.getMode()
                + ", dd=" + (customDrivers.hasDdTurnip() ? customDrivers.getDdName() : "none") + ")");
        return "=== Rustler Android Diagnostic Report ===\n"
                + "App: v" + BuildConfig.VERSION_NAME + " (code " + BuildConfig.VERSION_CODE
                + ", " + (BuildConfig.LAZY_JIT ? "Lazy JIT rljit-v2" : "AOT") + ")\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE
                + ", API " + Build.VERSION.SDK_INT + ", " + abi + ")\n"
                + "Vulkan: " + activeVk + "\n"
                + "Settings: res=" + p.getString(PREF_RES, "720p")
                + ", preset=" + p.getString(PREF_PRESET, "medium")
                + ", fps=" + p.getString(PREF_FPS, "60")
                + ", driverMode=" + customDrivers.getMode() + "\n"
                + "GameDir: " + gameDir(this).getAbsolutePath() + "\n";
    }

    private void copyLog() {
        String text = buildDiagnosticHeader() + "\n"
                + LogExporter.readFilteredTail(new File(userDir(this), "runtime.log"), 100);
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Rustler Log", text));
        status.setText(getString(R.string.status_log_copied));
    }

    private void startExtractFile(File pack) {
        bar.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        importer = new GameImporter(this, importDir(this), (f, d, t, bps) -> ui.post(() -> {
            if (t > 0) bar.setProgress((int) (d * 1000 / t));
            String rate = bps > 0 ? String.format(Locale.ROOT, " (%.1f MB/s)", bps / 1e6) : "";
            status.setText(getString(R.string.progress_extracting, f, d / 1e9, t / 1e9, rate));
        }));
        new Thread(() -> {
            GameImporter.Result r = importer.extractPack(pack, null);
            ui.post(() -> {
                importer = null;
                bar.setVisibility(View.GONE);
                status.setText(r.message);
                if (r.ok) refreshUi();
            });
        }, "extract-pack").start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();

        if (req == PICK_FOLDER) {
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(0);
            importer = new GameImporter(this, importDir(this), (f, d, t, bps) -> ui.post(() -> {
                if (t > 0) bar.setProgress((int) (d * 1000 / t));
                String rate = bps > 0 ? String.format(Locale.ROOT, " (%.1f MB/s)", bps / 1e6) : "";
                status.setText(getString(R.string.progress_copying, f, d / 1e9, t / 1e9, rate));
            }));
            new Thread(() -> {
                GameImporter.Result r = importer.importTree(uri);
                ui.post(() -> {
                    importer = null;
                    bar.setVisibility(View.GONE);
                    status.setText(r.message);
                    if (r.ok) refreshUi();
                });
            }, "import-folder").start();
        } else if (req == PICK_PACK) {
            try {
                packFd = getContentResolver().openFileDescriptor(uri, "r");
                if (packFd == null) { status.setText(getString(R.string.status_pack_unreadable)); return; }
                bar.setVisibility(View.VISIBLE);
                bar.setProgress(0);
                importer = new GameImporter(this, importDir(this), (f, d, t, bps) -> ui.post(() -> {
                    if (t > 0) bar.setProgress((int) (d * 1000 / t));
                    String rate = bps > 0 ? String.format(Locale.ROOT, " (%.1f MB/s)", bps / 1e6) : "";
                    status.setText(getString(R.string.progress_extracting, f, d / 1e9, t / 1e9, rate));
                }));
                new Thread(() -> {
                    GameImporter.Result r;
                    try (FileInputStream fis = new FileInputStream(packFd.getFileDescriptor())) {
                        r = importer.extractPack(fis.getChannel(), null);
                    } catch (Exception e) {
                        r = new GameImporter.Result(false, getString(R.string.status_pack_unreadable_err, String.valueOf(e.getMessage())));
                    } finally {
                        try { packFd.close(); } catch (Exception ignored) { }
                        packFd = null;
                    }
                    final GameImporter.Result fr = r;
                    ui.post(() -> {
                        importer = null;
                        bar.setVisibility(View.GONE);
                        status.setText(fr.message);
                        if (fr.ok) refreshUi();
                    });
                }, "import-pack").start();
            } catch (Exception e) {
                status.setText(getString(R.string.status_pack_unreadable_err, String.valueOf(e.getMessage())));
            }
        } else if (req == PICK_DRIVER) {
            status.setText(getString(R.string.drv_importing));
            new Thread(() -> {
                CustomDriverManager.Result r = customDrivers.importUri(uri);
                ui.post(() -> {
                    updateDriverControls();
                    status.setText(r.message);
                });
            }, "import-driver").start();
        } else if (req == PICK_EXPORT_LOG) {
            status.setText(getString(R.string.status_log_exporting));
            new Thread(() -> {
                try {
                    String full = LogExporter.buildFullExport(buildDiagnosticHeader(), userDir(this), "runtime.log");
                    long n = LogExporter.writeToUri(getContentResolver(), uri, full);
                    ui.post(() -> status.setText(getString(R.string.status_log_exported, Math.max(1L, n / 1024L))));
                } catch (Exception e) {
                    ui.post(() -> status.setText(getString(R.string.status_log_export_failed, String.valueOf(e.getMessage()))));
                }
            }, "export-log").start();
        } else if (req == PICK_EXPORT_SAVES) {
            new Thread(() -> {
                try {
                    File dir = QualityPreset.saveDir(userDir(this));
                    int[] cnt = { 0 };
                    try (OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                         ZipOutputStream zos = new ZipOutputStream(os)) {
                        zipDir(dir, "", zos, cnt);
                    }
                    ui.post(() -> status.setText(cnt[0] > 0
                            ? getString(R.string.status_saves_exported, cnt[0])
                            : getString(R.string.status_saves_none)));
                } catch (Exception e) {
                    ui.post(() -> status.setText(getString(R.string.status_saves_err, String.valueOf(e.getMessage()))));
                }
            }, "export-saves").start();
        } else if (req == PICK_IMPORT_SAVES) {
            new Thread(() -> {
                try {
                    File dir = QualityPreset.saveDir(userDir(this));
                    dir.mkdirs();
                    String canon = dir.getCanonicalPath() + File.separator;
                    int cnt = 0;
                    try (InputStream is = getContentResolver().openInputStream(uri);
                         ZipInputStream zis = new ZipInputStream(is)) {
                        ZipEntry e;
                        byte[] buf = new byte[16384];
                        while ((e = zis.getNextEntry()) != null) {
                            if (e.isDirectory()) continue;
                            String name = e.getName().replace('\\', '/');
                            if (name.contains("..") || name.startsWith("/")) continue;
                            File out = new File(dir, name);
                            if (!out.getCanonicalPath().startsWith(canon)) continue;
                            if (out.getParentFile() != null) out.getParentFile().mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                int n;
                                while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                            }
                            cnt++;
                        }
                    }
                    final int fcnt = cnt;
                    ui.post(() -> status.setText(getString(R.string.status_saves_imported, fcnt)));
                } catch (Exception e) {
                    ui.post(() -> status.setText(getString(R.string.status_saves_err, String.valueOf(e.getMessage()))));
                }
            }, "import-saves").start();
        }
    }

    private static void zipDir(File dir, String prefix, ZipOutputStream zos, int[] cnt) throws Exception {
        if (dir == null || !dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        byte[] buf = new byte[16384];
        for (File f : list) {
            String rel = prefix + f.getName();
            if (f.isDirectory()) {
                zipDir(f, rel + "/", zos, cnt);
            } else if (f.isFile() && !f.getName().endsWith(".log")) {
                zos.putNextEntry(new ZipEntry(rel));
                try (FileInputStream fis = new FileInputStream(f)) {
                    int n;
                    while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
                cnt[0]++;
            }
        }
    }
}
