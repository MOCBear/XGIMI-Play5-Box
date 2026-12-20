package local.play5.adb;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

import java.io.IOException;
import java.util.List;

/**
 * 系统开发者选项入口解析与开启。
 *
 * 部分极米固件根本没有开发者选项页面，此时调用方应隐藏入口；
 * 有页面但未开启时，通过本地 ADB shell 写 development_settings_enabled=1 后再跳转。
 */
public final class DeveloperOptions {

    private static final String[] ACTIONS = {
            "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
            "com.android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
    };

    private static final ComponentName[] COMPONENTS = {
            new ComponentName("com.android.settings",
                    "com.android.settings.Settings$DevelopmentSettingsActivity"),
            new ComponentName("com.android.settings",
                    "com.android.settings.Settings$DevelopmentSettingsDashboardActivity"),
            new ComponentName("com.android.settings",
                    "com.android.settings.development.DevelopmentSettingsDashboardActivity"),
            new ComponentName("com.android.tv.settings",
                    "com.android.tv.settings.development.DevelopmentActivity")
    };

    private DeveloperOptions() {
    }

    /** 返回可启动的开发者选项 Intent；固件没有该入口时返回 null。 */
    public static Intent resolve(Context context) {
        if (context == null) {
            return null;
        }
        PackageManager pm = context.getPackageManager();
        for (int i = 0; i < ACTIONS.length; i++) {
            try {
                List<ResolveInfo> list = pm.queryIntentActivities(new Intent(ACTIONS[i]), 0);
                if (list == null) {
                    continue;
                }
                for (ResolveInfo ri : list) {
                    ActivityInfo ai = ri == null ? null : ri.activityInfo;
                    if (ai != null && ai.enabled && ai.exported) {
                        return new Intent().setComponent(
                                new ComponentName(ai.packageName, ai.name));
                    }
                }
            } catch (Exception ignored) {
            }
        }
        for (int i = 0; i < COMPONENTS.length; i++) {
            try {
                ActivityInfo ai = pm.getActivityInfo(COMPONENTS[i], 0);
                if (ai != null && ai.enabled && ai.exported) {
                    return new Intent().setComponent(COMPONENTS[i]);
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public static boolean hasDeveloperOptions(Context context) {
        return resolve(context) != null;
    }

    /** 读取系统开发者选项总开关。 */
    public static boolean isDeveloperOptionsEnabled(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(),
                    Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 通过当前发现的本地网络 ADB shell 开启系统开发者选项。
     * 普通应用没有写系统设置的权限，因此这里必须走 ADB shell。
     */
    public static boolean enableByLocalAdb() throws IOException {
        LocalAdbClient client = new LocalAdbClient();
        client.connect();
        try {
            client.exec("/system/bin/settings put global development_settings_enabled 1", 10000);
            String out = client.exec("/system/bin/settings get global development_settings_enabled",
                    5000);
            return "1".equals(out == null ? "" : out.trim());
        } finally {
            client.close();
        }
    }
}
