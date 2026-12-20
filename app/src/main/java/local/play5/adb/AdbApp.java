package local.play5.adb;

import android.app.Application;

/** 应用入口：初始化日志并安排自动更新任务。 */
public class AdbApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.init(this);
        try {
            UpdateManager.cleanupStale(this);
        } catch (Exception ignored) {
        }
        try {
            UpdateScheduler.ensureScheduled(this);
        } catch (Exception e) {
            AppLog.w("安排自动更新任务失败：" + e.getMessage());
        }
    }
}
