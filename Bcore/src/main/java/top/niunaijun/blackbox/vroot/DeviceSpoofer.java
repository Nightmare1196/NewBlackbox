package top.niunaijun.blackbox.vroot;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.lang.reflect.Field;

/**
 * Device spoofing for the sandbox.
 *
 * - Overwrites android.os.Build fields inside the virtual process (model, brand,
 *   board, hardware, SoC name, ...).
 * - Builds a fake /proc/cpuinfo (processor name + core types) based on the real
 *   file, so core count and feature flags stay consistent with the real device.
 *
 * Settings are read from the host app's default preferences, the same file the
 * Settings screen writes to.
 */
public final class DeviceSpoofer {

    public static final String KEY_ENABLED = "spoof_enabled";
    public static final String KEY_PRESET = "spoof_preset";
    public static final String KEY_MODEL = "spoof_model";
    public static final String KEY_BRAND = "spoof_brand";
    public static final String KEY_MANUFACTURER = "spoof_manufacturer";
    public static final String KEY_CPU = "spoof_cpu";

    private DeviceSpoofer() {
    }

    private static final class Spec {
        final String manufacturer;
        final String brand;
        final String model;
        final String device;
        final String product;
        final String board;
        final String hardware;
        final String socModel;
        final String socManufacturer;
        final String cpuLabel;
        final String hardwareLine;
        final String[] cpuParts;

        Spec(String manufacturer, String brand, String model, String device, String product,
             String board, String hardware, String socModel, String socManufacturer,
             String cpuLabel, String hardwareLine, String[] cpuParts) {
            this.manufacturer = manufacturer;
            this.brand = brand;
            this.model = model;
            this.device = device;
            this.product = product;
            this.board = board;
            this.hardware = hardware;
            this.socModel = socModel;
            this.socManufacturer = socManufacturer;
            this.cpuLabel = cpuLabel;
            this.hardwareLine = hardwareLine;
            this.cpuParts = cpuParts;
        }
    }

    // ARM core ids: A520 0xd80, A720 0xd81, X4 0xd82, A510 0xd46, A710 0xd47, A715 0xd4d, X3 0xd4e
    private static Spec spec(String key) {
        if ("s24u".equals(key)) {
            return new Spec("samsung", "samsung", "SM-S928B", "e3q", "e3qxeea",
                    "pineapple", "qcom", "SM8650", "QTI",
                    "Snapdragon 8 Gen 3", "Qualcomm Technologies, Inc PINEAPPLE",
                    new String[]{"0xd80", "0xd80", "0xd81", "0xd81", "0xd81", "0xd81", "0xd81", "0xd82"});
        }
        if ("s23u".equals(key)) {
            return new Spec("samsung", "samsung", "SM-S918B", "dm3q", "dm3qxeea",
                    "kalama", "qcom", "SM8550", "QTI",
                    "Snapdragon 8 Gen 2", "Qualcomm Technologies, Inc KALAMA",
                    new String[]{"0xd46", "0xd46", "0xd46", "0xd47", "0xd47", "0xd4d", "0xd4d", "0xd4e"});
        }
        if ("pixel9pro".equals(key)) {
            return new Spec("Google", "google", "Pixel 9 Pro", "caiman", "caiman",
                    "caiman", "caiman", "Tensor G4", "Google",
                    "Google Tensor G4", "Google Tensor G4",
                    new String[]{"0xd80", "0xd80", "0xd80", "0xd80", "0xd81", "0xd81", "0xd81", "0xd82"});
        }
        if ("pixel8pro".equals(key)) {
            return new Spec("Google", "google", "Pixel 8 Pro", "husky", "husky",
                    "husky", "husky", "Tensor G3", "Google",
                    "Google Tensor G3", "Google Tensor G3",
                    new String[]{"0xd46", "0xd46", "0xd46", "0xd4d", "0xd4d", "0xd4d", "0xd4d", "0xd4e"});
        }
        return null;
    }

    /**
     * For the Settings screen: {manufacturer, brand, model, cpu} of a preset,
     * or null for "custom" / unknown keys.
     */
    public static String[] presetFields(String key) {
        Spec s = spec(key);
        if (s == null) {
            return null;
        }
        return new String[]{s.manufacturer, s.brand, s.model, s.cpuLabel};
    }

    /**
     * Call once when a virtual process starts, before any app code runs.
     * Returns the path of a fake /proc/cpuinfo to redirect to, or null.
     */
    public static String apply(Context context, File baseDir) {
        try {
            SharedPreferences sp = context.getSharedPreferences(
                    context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            if (!sp.getBoolean(KEY_ENABLED, false)) {
                return null;
            }
            Spec s = spec(sp.getString(KEY_PRESET, "s24u"));
            if (s == null) {
                return applyCustom(sp, baseDir);
            }
            set("MANUFACTURER", s.manufacturer);
            set("BRAND", s.brand);
            set("MODEL", s.model);
            set("DEVICE", s.device);
            set("PRODUCT", s.product);
            set("BOARD", s.board);
            set("HARDWARE", s.hardware);
            set("SOC_MODEL", s.socModel);
            set("SOC_MANUFACTURER", s.socManufacturer);
            return writeCpuInfo(baseDir, s.hardwareLine, s.cpuParts);
        } catch (Throwable e) {
            e.printStackTrace();
            return null;
        }
    }

    private static String applyCustom(SharedPreferences sp, File baseDir) {
        String manufacturer = clean(sp.getString(KEY_MANUFACTURER, null));
        String brand = clean(sp.getString(KEY_BRAND, null));
        String model = clean(sp.getString(KEY_MODEL, null));
        String cpu = clean(sp.getString(KEY_CPU, null));
        if (manufacturer != null) {
            set("MANUFACTURER", manufacturer);
        }
        if (brand != null) {
            set("BRAND", brand);
        }
        if (model != null) {
            set("MODEL", model);
        }
        if (cpu != null) {
            set("SOC_MODEL", cpu);
            return writeCpuInfo(baseDir, cpu, null);
        }
        return null;
    }

    /** Fake cpuinfo = real cpuinfo with the "CPU part" ids and the Hardware line replaced. */
    private static String writeCpuInfo(File baseDir, String hardwareLine, String[] parts) {
        try {
            String real = new String(VRootInstaller.readAll(new File("/proc/cpuinfo")), "UTF-8");
            StringBuilder out = new StringBuilder();
            int proc = -1;
            for (String line : real.split("\n")) {
                if (line.startsWith("Hardware") || line.startsWith("Revision")
                        || line.startsWith("Serial")) {
                    continue;
                }
                if (line.startsWith("processor")) {
                    proc++;
                }
                if (parts != null && proc >= 0 && line.startsWith("CPU part")) {
                    int idx = proc < parts.length ? proc : parts.length - 1;
                    out.append("CPU part\t: ").append(parts[idx]).append('\n');
                    continue;
                }
                out.append(line).append('\n');
            }
            String body = out.toString();
            while (body.endsWith("\n")) {
                body = body.substring(0, body.length() - 1);
            }
            body = body + "\n\nHardware\t: " + hardwareLine + "\n";

            File dir = new File(baseDir, "vroot");
            if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
                return null;
            }
            File f = new File(dir, "cpuinfo");
            VRootInstaller.writeIfChanged(f, body);
            return f.getAbsolutePath();
        } catch (Throwable e) {
            e.printStackTrace();
            return null;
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
        } catch (NoSuchFieldException e) {
            // field does not exist on this Android version (e.g. SOC_MODEL below API 31)
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }
}
