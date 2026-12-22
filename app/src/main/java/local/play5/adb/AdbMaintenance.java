package local.play5.adb;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 网络 ADB 掉线后的有限次自动维护。
 *
 * 只处理“之前可达 -> 现在不可达”的掉线转换；用户主动关闭后通过持久标记抑制；
 * 需要授权的状态不反复重启 adbd。仅在界面可见时的状态轮询中调用。
 */
public final class AdbMaintenance {

    private static final String PREFS = "play5adb";
    private static final String KEY_USER_DISABLED = "adb_user_disabled";
    private static final int MAX_ATTEMPTS = 3;
    private static final long COOLDOWN_MS = 30000L;

    private static final Object LOCK = new Object();
    private static Boolean lastReachable;
    private static boolean episode;
    private static int attempts;
    private static long lastAttemptAt;
    private static boolean attemptRunning;
    private static boolean skipNoted;

    private AdbMaintenance() {
    }

    public static void setUserDisabled(Context context, boolean disabled) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_USER_DISABLED, disabled).apply();
        if (!disabled) {
            synchronized (LOCK) {
                skipNoted = false;
            }
        }
    }

    public static boolean isUserDisabled(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_USER_DISABLED, false);
    }

    public static void observe(Context context, AdbEngine.Status status) {
        if (status == null) {
            return;
        }
        boolean attempt = false;
        int attemptNumber = 0;
        int port = status.port;
        synchronized (LOCK) {
            if (status.reachable) {
                lastReachable = Boolean.TRUE;
                episode = false;
                attempts = 0;
                lastAttemptAt = 0L;
                skipNoted = false;
                return;
            }
            if (lastReachable == null) {
                lastReachable = Boolean.FALSE;
                return;
            }
            if (lastReachable.booleanValue()) {
                lastReachable = Boolean.FALSE;
                episode = true;
                attempts = 0;
                lastAttemptAt = 0L;
                skipNoted = false;
            }
            if (!episode || attemptRunning) {
                return;
            }
            if (isUserDisabled(context)) {
                if (!skipNoted) {
                    AppLog.i("自动维护：用户已主动关闭网络 ADB，跳过自动恢复", AppLog.CATEGORY_OTHER);
                    skipNoted = true;
                }
                return;
            }
            if (status.localAuthRequired) {
                if (!skipNoted) {
                    AppLog.i("自动维护：网络 ADB 需要授权，跳过自动重启 adbd", AppLog.CATEGORY_OTHER);
                    skipNoted = true;
                }
                return;
            }
            if (attempts >= MAX_ATTEMPTS) {
                if (!skipNoted) {
                    AppLog.w("自动维护：本次掉线已尝试 " + MAX_ATTEMPTS + " 次，暂不再恢复", AppLog.CATEGORY_OTHER);
                    skipNoted = true;
                }
                return;
            }
            long now = System.currentTimeMillis();
            if (lastAttemptAt > 0L && now - lastAttemptAt < COOLDOWN_MS) {
                return;
            }
            attempts++;
            lastAttemptAt = now;
            attempt = true;
            attemptNumber = attempts;
            attemptRunning = true;
        }
        if (!attempt) {
            return;
        }
        AppLog.i("自动维护：检测到网络 ADB 断开，尝试恢复（第 "
                + attemptNumber + " 次，端口 " + port + "）", AppLog.CATEGORY_OTHER);
        try {
            AdbEngine.Report r = AdbEngine.enable(true);
            if (!r.log.isEmpty()) {
                AppLog.i(r.log, AppLog.CATEGORY_OTHER);
            }
            if (r.ok) {
                AppLog.i("自动维护成功：网络 ADB 已恢复（端口 " + r.port + "）", AppLog.CATEGORY_OTHER);
            } else {
                AppLog.w("自动维护失败：" + r.summary.replace('\n', ' '), AppLog.CATEGORY_OTHER);
            }
        } catch (Exception e) {
            AppLog.w("自动维护异常：" + e, AppLog.CATEGORY_OTHER);
        } finally {
            AdbPortResolver.invalidate();
            synchronized (LOCK) {
                attemptRunning = false;
            }
        }
    }
}
