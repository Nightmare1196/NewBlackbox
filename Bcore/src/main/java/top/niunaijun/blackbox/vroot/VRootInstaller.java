package top.niunaijun.blackbox.vroot;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * VRoot - virtual root for the BlackBox sandbox.
 *
 * Writes a fake "su" (plus "id" / "whoami" shims) into a private directory.
 * The commands run with the host app's normal uid. They only LOOK like root
 * to apps inside the sandbox (ZArchiver, GameGuardian, ...).
 */
public final class VRootInstaller {

    public static final String DEFAULT_SHEBANG = "#!/system/bin/sh";

    /** Every path that apps commonly probe to find "su". */
    private static final Set<String> SU_PATHS = new HashSet<String>(Arrays.asList(
            "/system/bin/su",
            "/system/xbin/su",
            "/system/sbin/su",
            "/system/su",
            "/system/bin/.ext/.su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/sbin/su",
            "/vendor/bin/su",
            "/su/bin/su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su",
            "/cache/su"
    ));

    private VRootInstaller() {
    }

    /** Installs the scripts under baseDir/vroot/bin and returns that directory. */
    public static File install(File baseDir) throws IOException {
        return install(baseDir, DEFAULT_SHEBANG);
    }

    public static File install(File baseDir, String shebang) throws IOException {
        File bin = new File(baseDir, "vroot/bin");
        if (!bin.isDirectory() && !bin.mkdirs() && !bin.isDirectory()) {
            throw new IOException("Cannot create " + bin);
        }
        String binPath = bin.getAbsolutePath();
        writeIfChanged(new File(bin, "su"), render(SU, shebang, binPath));
        writeIfChanged(new File(bin, "id"), render(ID, shebang, binPath));
        writeIfChanged(new File(bin, "whoami"), render(WHOAMI, shebang, binPath));
        return bin;
    }

    /** True if the path is one of the usual "su" locations. */
    public static boolean isSuPath(String path) {
        return path != null && SU_PATHS.contains(normalize(path));
    }

    /** Returns the sandbox "su" for a probed su path, or null if path is not a su path. */
    public static String redirect(String path, File binDir) {
        if (!isSuPath(path)) {
            return null;
        }
        return new File(binDir, "su").getAbsolutePath();
    }

    private static String normalize(String p) {
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }

    private static String render(String template, String shebang, String binPath) {
        return template.replace("%SHEBANG%", shebang).replace("%VROOT_BIN%", binPath);
    }

    private static void writeIfChanged(File f, String content) throws IOException {
        byte[] data = content.getBytes("UTF-8");
        if (f.isFile() && Arrays.equals(readAll(f), data)) {
            f.setReadable(true, false);
            f.setExecutable(true, false);
            return;
        }
        File tmp = new File(f.getParentFile(), f.getName() + "." + System.nanoTime() + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(data);
        } finally {
            out.close();
        }
        tmp.setReadable(true, false);
        tmp.setExecutable(true, false);
        if (!tmp.renameTo(f)) {
            // Another process may have written the same file first; accept that.
            tmp.delete();
            if (!f.isFile()) {
                throw new IOException("Cannot write " + f);
            }
        }
    }

    private static byte[] readAll(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String lines(String... l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            sb.append(s).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ scripts

    private static final String SU = lines(
            "%SHEBANG%",
            "# VRoot virtual su: runs commands inside the sandbox with the host uid.",
            "VROOT_BIN=\"%VROOT_BIN%\"",
            "CMD=\"\"",
            "SH=sh",
            "[ -x /system/bin/sh ] && SH=/system/bin/sh",
            "while [ $# -gt 0 ]; do",
            "  case \"$1\" in",
            "    -c|--command) shift; CMD=\"$*\"; break ;;",
            "    --command=*) CMD=\"${1#--command=}\" ;;",
            "    -v|--version) echo \"1.0:VROOT\"; exit 0 ;;",
            "    -V) echo 1000; exit 0 ;;",
            "    -h|--help) echo \"usage: su [-c command] [uid]\"; exit 0 ;;",
            "    -s|--shell) if [ $# -gt 1 ]; then shift; SH=\"$1\"; fi ;;",
            "    *) ;;",
            "  esac",
            "  shift",
            "done",
            "PATH=\"$VROOT_BIN:$PATH\"; export PATH",
            "VROOT=1; export VROOT",
            "if [ -n \"$CMD\" ]; then exec \"$SH\" -c \"$CMD\"; fi",
            "exec \"$SH\""
    );

    private static final String ID = lines(
            "%SHEBANG%",
            "REAL_ID=/system/bin/id",
            "[ -x \"$REAL_ID\" ] || REAL_ID=/usr/bin/id",
            "case \"$*\" in",
            "  \"\") echo \"uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0\" ;;",
            "  -u|-ru) echo 0 ;;",
            "  -g|-rg) echo 0 ;;",
            "  -un|-nu) echo root ;;",
            "  -gn|-ng) echo root ;;",
            "  *) exec \"$REAL_ID\" \"$@\" ;;",
            "esac"
    );

    private static final String WHOAMI = lines(
            "%SHEBANG%",
            "echo root"
    );
}
