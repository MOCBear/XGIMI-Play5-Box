package local.play5.adb;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.IOException;
import java.util.Locale;

/** 控制资源管理器是否在普通目录显示 APK 的运行时系统属性。 */
public final class SystemApkDisplay {

    public static final String PROP_OVERSEAS = "ro.vendor.xgimi.system.isatv";
    public static final String PROP_RANGE = "ro.vendor.xgimi.rangelist";
    public static final String FILE_MANAGER = "com.xgimi.filemanager";
    public static final String FILE_MANAGER_HOME =
            "com.xgimi.filemanager/com.xgimi.module.home.HomeActivity";

    public static final class State {
        public final String overseas;
        public final String range;
        public final boolean enabled;
        public final boolean fileManagerInstalled;

        State(String overseas, String range, boolean enabled, boolean fileManagerInstalled) {
            this.overseas = overseas;
            this.range = range;
            this.enabled = enabled;
            this.fileManagerInstalled = fileManagerInstalled;
        }
    }

    private SystemApkDisplay() {
    }

    public static State readState(Context context) {
        String overseas = clean(AdbEngine.prop(PROP_OVERSEAS));
        String range = clean(AdbEngine.prop(PROP_RANGE));
        boolean installed = false;
        try {
            context.getPackageManager().getPackageInfo(FILE_MANAGER, 0);
            installed = true;
        } catch (PackageManager.NameNotFoundException ignored) {
        } catch (Exception ignored) {
        }
        return new State(overseas, range, isEnabled(overseas, range), installed);
    }

    public static boolean isEnabled(String overseas, String range) {
        return "true".equalsIgnoreCase(clean(overseas))
                || clean(range).toLowerCase(Locale.US).contains("commercial");
    }

    /**
     * 设置两个运行时属性并回读验证。已经满足条件时不重复 setprop，
     * 因为部分 XGIMI 固件的 ro.* 属性在首次写入后不允许再次写入。
     */
    public static void enable() throws IOException {
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            String overseas = clean(client.exec("getprop " + PROP_OVERSEAS));
            if (!"true".equalsIgnoreCase(overseas)) {
                client.exec("setprop " + PROP_OVERSEAS + " true");
            }
            String range = clean(client.exec("getprop " + PROP_RANGE));
            if (!range.toLowerCase(Locale.US).contains("commercial")) {
                client.exec("setprop " + PROP_RANGE + " commercial");
            }
            overseas = clean(client.exec("getprop " + PROP_OVERSEAS));
            range = clean(client.exec("getprop " + PROP_RANGE));
            if (!isEnabled(overseas, range)) {
                throw new IOException("属性设置未生效（isatv=" + display(overseas)
                        + "，rangelist=" + display(range) + "）");
            }
        } finally {
            client.close();
        }
    }

    /**
     * 尝试恢复默认（清空两个属性）。ro.* 属性通常只允许在开机时初始化一次，
     * 若本次开机已经被设置，可能无法清除，此时提示重启设备恢复默认。
     */
    public static void restoreDefault() throws IOException {
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            String overseas = clean(client.exec("getprop " + PROP_OVERSEAS));
            String range = clean(client.exec("getprop " + PROP_RANGE));
            if (!isEnabled(overseas, range)) {
                return;
            }
            client.exec("setprop " + PROP_OVERSEAS + " \"\"");
            client.exec("setprop " + PROP_RANGE + " \"\"");
            overseas = clean(client.exec("getprop " + PROP_OVERSEAS));
            range = clean(client.exec("getprop " + PROP_RANGE));
            if (isEnabled(overseas, range)) {
                // 某些固件不接受空值；尝试安全值，使资源管理器的两个判断都为否。
                if ("true".equalsIgnoreCase(overseas)) {
                    client.exec("setprop " + PROP_OVERSEAS + " false");
                }
                if (range.toLowerCase(Locale.US).contains("commercial")) {
                    client.exec("setprop " + PROP_RANGE + " normal");
                }
                overseas = clean(client.exec("getprop " + PROP_OVERSEAS));
                range = clean(client.exec("getprop " + PROP_RANGE));
            }
            if (isEnabled(overseas, range)) {
                throw new IOException("运行时 ro.* 属性无法清除，请重启设备恢复默认");
            }
        } finally {
            client.close();
        }
    }

    /** 停止并重新打开资源管理器，让新的属性生效。 */
    public static void restartFileManager() throws IOException {
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            client.exec("am force-stop " + FILE_MANAGER, 8000);
            String start = client.exec("am start -n " + FILE_MANAGER_HOME, 12000);
            if (startFailed(start)) {
                start = client.exec("am start -a android.intent.action.MAIN"
                        + " -c android.intent.category.LAUNCHER -p " + FILE_MANAGER, 12000);
            }
            if (startFailed(start)) {
                throw new IOException("启动资源管理器失败：" + brief(start));
            }
        } finally {
            client.close();
        }
    }

    private static boolean startFailed(String output) {
        String s = output == null ? "" : output.toLowerCase(Locale.US);
        return s.contains("error") || s.contains("exception")
                || s.contains("does not exist") || s.contains("unable")
                || s.contains("not found");
    }

    private static String brief(String output) {
        String s = output == null ? "" : output.trim();
        if (s.isEmpty()) {
            return "命令无输出";
        }
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String display(String value) {
        return value == null || value.isEmpty() ? "(空)" : value;
    }
}
