package ch.plum.rustler;

import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Applies High / Medium / Low graphics presets to Rustler's Settings.json
 * (C/Users/Player/AppData/LocalLow/JutsuGames/Rustler/Settings.json), preserving
 * audio, language, controls, and other user preferences.
 */
final class QualityPreset {
    private static final String TAG = "Rustler";

    static File saveDir(File userDir) {
        return new File(userDir, "C/Users/Player/AppData/LocalLow/JutsuGames/Rustler");
    }

    static void applyPreset(File userDir, String preset) {
        try {
            File dir = saveDir(userDir);
            dir.mkdirs();
            File f = new File(dir, "Settings.json");
            JSONObject j = new JSONObject();
            if (f.isFile() && f.length() > 0 && f.length() < (1 << 20)) {
                try (FileInputStream fis = new FileInputStream(f)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                    j = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                    j = new JSONObject();
                }
            }
            if ("low".equals(preset)) {
                j.put("currentTextureQualityIndex", 1);
                j.put("currentShadowQualityIndex", 0);
                j.put("currentAntiAliasingIndex", 0);
                j.put("currentPostProcessIndex", 0);
                j.put("currentVSyncIndex", 0);
            } else if ("high".equals(preset)) {
                j.put("currentTextureQualityIndex", 3);
                j.put("currentShadowQualityIndex", 2);
                j.put("currentAntiAliasingIndex", 1);
                j.put("currentPostProcessIndex", 1);
                j.put("currentVSyncIndex", 1);
            } else { // medium (default balanced mobile)
                j.put("currentTextureQualityIndex", 2);
                j.put("currentShadowQualityIndex", 1);
                j.put("currentAntiAliasingIndex", 1);
                j.put("currentPostProcessIndex", 1);
                j.put("currentVSyncIndex", 0);
            }
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(j.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "applyPreset failed: " + e.getMessage());
        }
    }
}
