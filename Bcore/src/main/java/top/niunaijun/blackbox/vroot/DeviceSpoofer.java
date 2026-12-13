package top.niunaijun.blackbox.vroot;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.lang.reflect.Field;

/**
 * Device spoofing for the sandbox: overwrites android.os.Build fields inside the
 * virtual process. Settings are read from the host app's default preferences
 * (the same file the Settings screen writes to).
 */
public final class DeviceSpoofer {

    public static final String KEY_ENABLED = "spoof_enabled";
    public static final String KEY_PRESET = "spoof_preset";
    public static final String KEY_MODEL = "spoof_model";
    public static final String KEY_BRAND = "spoof_brand";
    public static final String KEY_MANUFACTURER = "spoof_manufacturer";

    private DeviceSpoofer() {
    }

    /** Returns {manufacturer, brand, model, device, product} or null for "custom". */
    private static String[] preset(String key) {
        if ("s24u".equals(key)) {
            return new String[]{"samsung", "samsung", "SM-S928B", "e3q", "e3qxeea"};
        }
        if ("s23u".equals(key)) {
            return new String[]{"samsung", "samsung", "SM-S918B", "dm3q", "dm3qxeea"};
        }
        if ("pixel9pro".equals(key)) {
            return new String[]{"Google", "google", "Pixel 9 Pro", "caiman", "caiman"};
        }
        if ("pixel8pro".equals(key)) {
            return new String[]{"Google", "google", "Pixel 8 Pro", "husky", "husky"};
        }
        return null;
    }

    /** Call once when a virtual process starts, before any app code runs. */
    public static void apply(Context context) {
        try {
            SharedPreferences sp = context.getSharedPreferences(
                    context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            if (!sp.getBoolean(KEY_ENABLED, false)) {
                return;
            }
            String[] v = preset(sp.getString(KEY_PRESET, "s24u"));
            if (v == null) {
                String manufacturer = clean(sp.getString(KEY_MANUFACTURER, null));
                String brand = clean(sp.getString(KEY_BRAND, null));
                String model = clean(sp.getString(KEY_MODEL, null));
                if (manufacturer != null) {
                    set("MANUFACTURER", manufacturer);
                }
                if (brand != null) {
                    set("BRAND", brand);
                }
                if (model != null) {
                    set("MODEL", model);
                }
                return;
            }
            set("MANUFACTURER", v[0]);
            set("BRAND", v[1]);
            set("MODEL", v[2]);
            set("DEVICE", v[3]);
            set("PRODUCT", v[4]);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    private static void set(String name, String value) {
        try {
            Field f = Build.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }
}
