package local.play5.adb;

import android.app.Application;
import android.content.ComponentCallbacks2;

/** 应用入口：初始化日志并安排自动更新任务。 */
public class AdbApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.init(this);
        try {
            UpdateConfig.cleanupStale(this);
        } catch (Exception ignored) {
        }
        try {
            UpdateScheduler.ensureScheduled(this);
        } catch (Exception e) {
            AppLog.w("安排自动更新任务失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            AppIconCache.clear();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AppIconCache.clear();
    }
}
