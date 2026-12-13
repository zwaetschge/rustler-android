package ch.plum.rustler;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.RelativeLayout;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.util.Locale;

/**
 * Runs Rustler on Android: SDL3 hosts the Vulkan surface, input, and audio; libmain.so hosts
 * the Win64 runtime, Clean-Room Cranelift ARM64 JIT (or AOT modules), native MonoBleedingEdge,
 * and D3D11 -> DXVK -> Vulkan.
 */
public class RustlerActivity extends SDLActivity {
    private static final float STICK_DEADZONE = 0.12f;

    private static volatile boolean sHwPadDetected;
    private int hwButtons, hwHatButtons;
    private int hwLt, hwRt;
    private boolean hwLtBtn, hwRtBtn;
    private int hwLx, hwLy, hwRx, hwRy;

    static boolean hasHwPad() { return sHwPadDetected; }

    @Override protected String[] getLibraries() {
        return new String[] { "SDL3", "main" };
    }

    @Override protected String[] getArguments() {
        File user = Launcher.userDir(this);
        SharedPreferences prefs = getSharedPreferences(Launcher.PREFS, MODE_PRIVATE);
        QualityPreset.applyPreset(user, prefs.getString(Launcher.PREF_PRESET, "medium"));
        return new String[] { Launcher.gameDir(this).getAbsolutePath(), user.getAbsolutePath() };
    }

    static native void nativeSetPad(int buttons, int lt, int rt, int lx, int ly, int rx, int ry);
    static native void nativeSetHwPad(int buttons, int lt, int rt, int lx, int ly, int rx, int ry);
    static native void nativeTap(float x, float y);
    static native void nativeLook(float dx, float dy);
    static native boolean nativeCursorShown();
    static native float nativeVCursorX();
    static native float nativeVCursorY();

    /** Filter out phantom virtual/sensor/stylus/fingerprint devices (Samsung S-Pen, Xiaomi uinput, etc.). */
    private static boolean isRealPhysicalGamepad(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        String name = d.getName() != null ? d.getName().toLowerCase(Locale.ROOT) : "";
        if (name.contains("sensor") || name.contains("fingerprint") || name.contains("fpc")
                || name.contains("uinput") || name.contains("stylus") || name.contains("s pen")
                || name.contains("touch") || name.contains("keyboard") || name.contains("mouse")) {
            return false;
        }
        int src = d.getSources();
        boolean hasGamepadSrc = (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
        boolean hasJoySrc = (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        if (!hasGamepadSrc && !hasJoySrc) return false;
        boolean[] hasKeys = d.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B);
        return hasKeys != null && hasKeys.length >= 2 && hasKeys[0] && hasKeys[1];
    }

    private static boolean detectPhysicalGamepad() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (isRealPhysicalGamepad(d)) {
                Log.i("Rustler", "physical gamepad detected: " + d.getName() + " (id=" + id + ")");
                return true;
            }
        }
        return false;
    }

    private static int mapGamepadKey(int keyCode) {
        switch (keyCode) {
        case KeyEvent.KEYCODE_BUTTON_A: return 0x1000;
        case KeyEvent.KEYCODE_BUTTON_B: return 0x2000;
        case KeyEvent.KEYCODE_BUTTON_X: return 0x4000;
        case KeyEvent.KEYCODE_BUTTON_Y: return 0x8000;
        case KeyEvent.KEYCODE_BUTTON_L1: return 0x0100;
        case KeyEvent.KEYCODE_BUTTON_R1: return 0x0200;
        case KeyEvent.KEYCODE_BUTTON_START: return 0x0010;
        case KeyEvent.KEYCODE_BUTTON_SELECT:
        case KeyEvent.KEYCODE_BUTTON_MODE: return 0x0020;
        case KeyEvent.KEYCODE_BUTTON_THUMBL: return 0x0040;
        case KeyEvent.KEYCODE_BUTTON_THUMBR: return 0x0080;
        case KeyEvent.KEYCODE_DPAD_UP: return 0x0001;
        case KeyEvent.KEYCODE_DPAD_DOWN: return 0x0002;
        case KeyEvent.KEYCODE_DPAD_LEFT: return 0x0004;
        case KeyEvent.KEYCODE_DPAD_RIGHT: return 0x0008;
        default: return 0;
        }
    }

    private static int scaleStick(float v) {
        float av = Math.abs(v);
        if (av < STICK_DEADZONE) return 0;
        float norm = (av - STICK_DEADZONE) / (1f - STICK_DEADZONE);
        if (norm > 1f) norm = 1f;
        int out = Math.round(Math.copySign(norm * 32767f, v));
        return Math.max(-32767, Math.min(32767, out));
    }

    private static int scaleTrigger(float v) {
        if (v < 0.05f) return 0;
        return Math.min(255, Math.max(0, Math.round(v * 255f)));
    }

    private void publishHwPad() {
        sHwPadDetected = true;
        int lt = hwLtBtn ? 255 : hwLt;
        int rt = hwRtBtn ? 255 : hwRt;
        try {
            nativeSetHwPad(hwButtons | hwHatButtons, lt, rt, hwLx, hwLy, hwRx, hwRy);
        } catch (UnsatisfiedLinkError ignored) { }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int kc = e.getKeyCode();
        boolean fromPad = isRealPhysicalGamepad(e.getDevice());
        if (KeyEvent.isGamepadButton(kc) || (fromPad && (kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN
                || kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT || kc == KeyEvent.KEYCODE_DPAD_CENTER))) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (down && e.getRepeatCount() > 0) return true;
            if (kc == KeyEvent.KEYCODE_BUTTON_L2) { hwLtBtn = down; publishHwPad(); return true; }
            if (kc == KeyEvent.KEYCODE_BUTTON_R2) { hwRtBtn = down; publishHwPad(); return true; }
            int bit = (kc == KeyEvent.KEYCODE_DPAD_CENTER) ? 0x1000 : mapGamepadKey(kc);
            if (bit != 0) {
                if (down) hwButtons |= bit; else hwButtons &= ~bit;
                publishHwPad();
                return true;
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE
                && (e.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) != 0
                && isRealPhysicalGamepad(e.getDevice())) {
            float lx = e.getAxisValue(MotionEvent.AXIS_X);
            float ly = -e.getAxisValue(MotionEvent.AXIS_Y);
            float z = e.getAxisValue(MotionEvent.AXIS_Z);
            float rxAlt = e.getAxisValue(MotionEvent.AXIS_RX);
            float rz = e.getAxisValue(MotionEvent.AXIS_RZ);
            float ryAlt = e.getAxisValue(MotionEvent.AXIS_RY);
            float rx = Math.abs(z) >= Math.abs(rxAlt) ? z : rxAlt;
            float ry = -(Math.abs(rz) >= Math.abs(ryAlt) ? rz : ryAlt);
            float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
            float rt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
            float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            hwLx = scaleStick(lx); hwLy = scaleStick(ly);
            hwRx = scaleStick(rx); hwRy = scaleStick(ry);
            hwLt = scaleTrigger(lt); hwRt = scaleTrigger(rt);
            int hat = 0;
            if (hy < -0.5f) hat |= 0x0001;
            if (hy > 0.5f) hat |= 0x0002;
            if (hx < -0.5f) hat |= 0x0004;
            if (hx > 0.5f) hat |= 0x0008;
            hwHatButtons = hat;
            publishHwPad();
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    @Override protected void onCreate(Bundle b) {
        sHwPadDetected = detectPhysicalGamepad();
        SharedPreferences prefs = getSharedPreferences(Launcher.PREFS, MODE_PRIVATE);

        // Resolution selector: native | 900p | 720p | 540p
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int w = Math.max(dm.widthPixels, dm.heightPixels);
        int h = Math.min(dm.widthPixels, dm.heightPixels);
        String res = prefs.getString(Launcher.PREF_RES, "720p");
        int targetH = "native".equals(res) ? h
                : "900p".equals(res) ? 900
                : "540p".equals(res) ? 540 : 720;
        try {
            if (!"native".equals(res) && h > targetH) {
                int rw = Math.max(640, (w * targetH / h) & ~15);
                int rh = Math.max(360, targetH & ~15);
                android.system.Os.setenv("W64_RENDER_SIZE", rw + "x" + rh, true);
            } else {
                android.system.Os.unsetenv("W64_RENDER_SIZE");
            }
            String fps = prefs.getString(Launcher.PREF_FPS, "60");
            android.system.Os.setenv("DXVK_FRAME_RATE", "30".equals(fps) ? "30" : "60", true);

            CustomDriverManager drv = new CustomDriverManager(this, prefs);
            String mode = drv.getMode();
            android.system.Os.setenv("HP_VK_DRIVER", mode, true);
            android.system.Os.setenv("HP_CACHE_DIR", getCacheDir().getAbsolutePath(), true);
            String dir = drv.activeDirForMode();
            String lib = drv.activeLibForMode();
            String nm = drv.activeNameForMode();
            int minApi = drv.activeMinApiForMode();
            if (!dir.isEmpty() && !lib.isEmpty()) {
                android.system.Os.setenv("HP_VK_DRIVER_DIR", dir, true);
                android.system.Os.setenv("HP_VK_DRIVER_LIB", lib, true);
                android.system.Os.setenv("HP_VK_DRIVER_NAME", nm, true);
                android.system.Os.setenv("HP_VK_DRIVER_MIN_API", String.valueOf(minApi), true);
            } else {
                android.system.Os.unsetenv("HP_VK_DRIVER_DIR");
                android.system.Os.unsetenv("HP_VK_DRIVER_LIB");
                android.system.Os.unsetenv("HP_VK_DRIVER_NAME");
                android.system.Os.unsetenv("HP_VK_DRIVER_MIN_API");
            }
        } catch (Exception ignored) { }

        super.onCreate(b);
        mLayout.addView(new PadView(this), new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        Process.killProcess(Process.myPid());
    }
}
