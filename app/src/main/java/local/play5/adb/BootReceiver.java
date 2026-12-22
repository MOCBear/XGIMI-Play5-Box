package local.play5.adb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * 开机后按用户设置尝试恢复网络 ADB，并安排自动更新任务。
 * 只做属性写入，不做任何破坏性操作。
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            return;
        }

        AppLog.init(context);
        // 每次开机重新按“开机自动恢复”设置决定，不继承上一开机周期的主动关闭标记。
        AdbMaintenance.setUserDisabled(context, false);
        try {
            UpdateScheduler.ensureScheduled(context);
        } catch (Exception e) {
            AppLog.w("开机安排更新任务失败：" + e.getMessage(), AppLog.CATEGORY_ADB);
        }

        SharedPreferences prefs = context.getSharedPreferences("play5adb", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("boot_restore", true)) {
            AppLog.i("开机广播：自动恢复 ADB 已关闭", AppLog.CATEGORY_ADB);
            return;
        }

        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        AppLog.i("开机广播：准备自动恢复 ADB", AppLog.CATEGORY_ADB);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 开机阶段属性服务可能尚未完全就绪，稍等再试；
                    // 快速模式避免超出广播后台执行时限。
                    Thread.sleep(3000);
                    AdbEngine.Status st = AdbEngine.probeStatus();
                    if (st.reachable) {
                        AppLog.i("开机广播：检测到网络 ADB 已存在（端口 " + st.port
                                + "），跳过恢复", AppLog.CATEGORY_ADB);
                        return;
                    }
                    AdbEngine.Report r = AdbEngine.enable(true);
                    if (!r.log.isEmpty()) {
                        AppLog.i(r.log, AppLog.CATEGORY_ADB);
                    }
                    AdbEngine.saveReport(app, r);
                } catch (Exception e) {
                    AppLog.w("开机自动恢复异常：" + e.getMessage(), AppLog.CATEGORY_ADB);
                } finally {
                    pending.finish();
                }
            }
        }, "adb-boot").start();
    }
}
