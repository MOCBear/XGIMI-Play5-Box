package local.play5.adb;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/**
 * 更新配置、版本信息与待安装状态的轻量入口。
 *
 * 主界面、设置页、开机调度只依赖本类，不加载网络、下载、补丁和安装等重模块。
 */
public final class UpdateConfig {

    public static final String PREFS = "play5adb";
    public static final String K_AUTO = "auto_update";

    private static final String K_PENDING_APK = "pending_apk";
    private static final String K_PENDING_VC = "pending_version_code";
    private static final String K_PENDING_VN = "pending_version_name";
    private static final String K_PENDING_SHA = "pending_sha256";
    private static final String K_LAST_CHECK = "last_update_check";

    private UpdateConfig() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean autoUpdateEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_AUTO, true);
    }

    public static void setAutoUpdate(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(K_AUTO, on).apply();
    }

    public static long lastCheck(Context ctx) {
        return prefs(ctx).getLong(K_LAST_CHECK, 0L);
    }

    static void markChecked(Context ctx) {
        prefs(ctx).edit().putLong(K_LAST_CHECK, System.currentTimeMillis()).apply();
    }

    public static String base() {
        String b = UpdateDefaults.BASE_URL;
        if (b == null) {
            return "";
        }
        b = b.trim();
        if (b.isEmpty()) {
            return "";
        }
        if (!b.startsWith("http://") && !b.startsWith("https://")) {
            return "";
        }
        if (!b.endsWith("/")) {
            b = b + "/";
        }
        return b;
    }

    public static boolean isConfigured() {
        return !base().isEmpty();
    }

    public static int installedVersionCode(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String installedVersionName(Context ctx) {
        try {
            String n = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            return n == null ? "?" : n;
        } catch (Exception e) {
            return "?";
        }
    }

    public static boolean hasPending(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String path = p.getString(K_PENDING_APK, "");
        if (path == null || path.isEmpty()) {
            return false;
        }
        int vc = p.getInt(K_PENDING_VC, 0);
        File f = new File(path);
        if (!f.exists() || vc <= installedVersionCode(ctx)) {
            clearPending(ctx);
            return false;
        }
        return true;
    }

    public static String pendingVersionName(Context ctx) {
        return prefs(ctx).getString(K_PENDING_VN, "");
    }

    public static void clearPending(Context ctx) {
        prefs(ctx).edit()
                .remove(K_PENDING_APK)
                .remove(K_PENDING_VC)
                .remove(K_PENDING_VN)
                .remove(K_PENDING_SHA)
                .apply();
    }

    public static void cleanupStale(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String path = p.getString(K_PENDING_APK, "");
        int vc = p.getInt(K_PENDING_VC, 0);
        if (vc > 0 && vc <= installedVersionCode(ctx)) {
            if (path != null && !path.isEmpty()) {
                try {
                    new File(path).delete();
                } catch (Exception ignored) {
                }
            }
            clearPending(ctx);
            AppLog.i("已清理旧版本的待安装更新", AppLog.CATEGORY_UPDATE);
        } else if (path != null && !path.isEmpty() && !new File(path).exists()) {
            clearPending(ctx);
        }
    }
}
