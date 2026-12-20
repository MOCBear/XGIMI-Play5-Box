package local.play5.adb;

import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 软件管理使用的本地 ADB shell 操作。
 * 抛出 IOException 表示本地 ADB 不可用或通信失败；命令自身的失败通过返回文本体现。
 */
public final class AdbSoftwareOps {

    private AdbSoftwareOps() {
    }

    public static String clearCache(String packageName) throws IOException {
        checkPackage(packageName);
        if (Build.VERSION.SDK_INT < 33) {
            // Android 11/12 的 pm 会忽略 --cache-only 并清空全部数据，绝不能执行。
            throw new IOException("当前 Android 版本不支持仅清除单个应用缓存");
        }
        return run("pm clear --cache-only " + packageName, 30000);
    }

    public static String clearData(String packageName) throws IOException {
        checkPackage(packageName);
        return run("pm clear " + packageName, 30000);
    }

    /** 返回 true 表示强制停止后进程仍在运行。 */
    public static boolean forceStop(String packageName) throws IOException {
        checkPackage(packageName);
        run("am force-stop " + packageName, 10000);
        return isRunning(packageName);
    }

    /** 通过本地 ADB 为指定包授予使用情况访问权限（StorageStatsManager 所需）。 */
    public static String grantUsageStats(String packageName) throws IOException {
        checkPackage(packageName);
        return run("appops set " + packageName + " GET_USAGE_STATS allow", 10000);
    }

    /** 判断包是否有进程在运行；需要本地 ADB。 */
    public static boolean isRunning(String packageName) throws IOException {
        checkPackage(packageName);
        String out = run("ps -A -o NAME", 5000);
        for (String line : out.split("\n")) {
            String name = line.trim();
            if (name.equals(packageName) || name.startsWith(packageName + ":")) {
                return true;
            }
        }
        return false;
    }


    /** 扫描内部存储与 U 盘中的 APK 文件。需要本地 ADB。 */
    public static List<LocalApkItem> scanLocalApks() throws IOException {
        String cmd = "find /storage -maxdepth 5 -type f -iname '*.apk' "
                + "-exec stat -c '%s|%Y|%n' {} + 2>/dev/null";
        String out = run(cmd, 20000);
        List<LocalApkItem> result = new ArrayList<LocalApkItem>();
        for (String line : out.split("\n")) {
            String[] parts = line.split("\\|", 3);
            if (parts.length < 3) {
                continue;
            }
            long size;
            long modified;
            try {
                size = Long.parseLong(parts[0].trim());
                modified = Long.parseLong(parts[1].trim());
            } catch (Exception e) {
                continue;
            }
            String path = parts[2];
            if (path == null || !path.startsWith("/storage/") || path.indexOf('\n') >= 0
                    || path.indexOf('\r') >= 0 || path.indexOf('\0') >= 0) {
                continue;
            }
            if (!isVisibleApkPath(path)) {
                continue;
            }
            String name = path.substring(path.lastIndexOf('/') + 1);
            result.add(new LocalApkItem(name, path, size, modified));
        }
        Collections.sort(result, new Comparator<LocalApkItem>() {
            @Override
            public int compare(LocalApkItem a, LocalApkItem b) {
                if (a.modifiedSeconds != b.modifiedSeconds) {
                    return a.modifiedSeconds > b.modifiedSeconds ? -1 : 1;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return result;
    }

    private static boolean isVisibleApkPath(String path) {
        String[] segs = path.split("/");
        for (String seg : segs) {
            if (seg.startsWith(".")) {
                return false;
            }
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        return !name.startsWith("._") && !name.startsWith(".");
    }

    /**
     * 通过本地 ADB 安装本地存储中的 APK：复制到 /data/local/tmp 后 pm install -r。
     * 返回安装输出；复制失败时返回以“复制失败”开头的消息。
     */
    public static String installLocalApk(String path) throws IOException {
        if (path == null || !path.startsWith("/storage/") || path.indexOf('\n') >= 0
                || path.indexOf('\r') >= 0 || path.indexOf('\0') >= 0) {
            throw new IOException("非法的本地 APK 路径");
        }
        String remote = "/data/local/tmp/play5_local_" + System.currentTimeMillis() + ".apk";
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            String cp = client.exec("cp " + shellQuote(path) + " " + remote
                    + " && echo __P5_CP_OK__", 120000);
            if (!cp.contains("__P5_CP_OK__")) {
                return "复制失败：" + cp.trim();
            }
            return client.exec("pm install -r " + remote, 180000);
        } finally {
            try {
                client.exec("rm -f " + remote, 10000);
            } catch (Exception ignored) {
            }
            client.close();
        }
    }

    /** 通过本地 ADB 删除本地存储中的 APK 安装包。失败时抛出 IOException。 */
    public static void deleteLocalApk(String path) throws IOException {
        if (path == null || !path.startsWith("/storage/") || path.indexOf('\n') >= 0
                || path.indexOf('\r') >= 0 || path.indexOf('\0') >= 0) {
            throw new IOException("非法的本地 APK 路径");
        }
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            String out = client.exec("rm -f " + shellQuote(path)
                    + " && echo __P5_RM_OK__", 10000);
            if (!out.contains("__P5_RM_OK__")) {
                throw new IOException("删除失败：" + out.trim());
            }
            String check = client.exec("test -e " + shellQuote(path)
                    + " && echo __P5_STILL__ || echo __P5_GONE__", 5000);
            if (!check.contains("__P5_GONE__")) {
                throw new IOException("安装包未能删除：" + path);
            }
        } finally {
            client.close();
        }
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    public static String uninstall(String packageName) throws IOException {
        checkPackage(packageName);
        return run("pm uninstall " + packageName, 60000);
    }

    /**
     * 把 APK 流式写入 /data/local/tmp 后执行 pm install -r。
     * 返回 pm install 的输出（以 Success 开头/包含 Success 视为成功）。
     */
    public static String install(File apk, String remoteName) throws IOException {
        if (apk == null || !apk.isFile()) {
            throw new IOException("APK 文件不存在");
        }
        String safe = remoteName == null ? "play5_upload.apk"
                : remoteName.replaceAll("[^A-Za-z0-9._-]", "_");
        String remote = "/data/local/tmp/" + safe;
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            client.execWithInput("cat > " + remote, apk, 120000);
            String out = client.exec("pm install -r " + remote, 180000);
            try {
                client.exec("rm -f " + remote, 10000);
            } catch (Exception ignored) {
            }
            return out;
        } finally {
            client.close();
        }
    }

    private static String run(String command, int timeoutMs) throws IOException {
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            return client.exec(command, timeoutMs);
        } finally {
            client.close();
        }
    }

    public static boolean success(String output) {
        return output != null && output.toLowerCase(Locale.US).contains("success");
    }

    private static void checkPackage(String pkg) {
        if (pkg == null || !pkg.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("非法包名");
        }
    }
}
