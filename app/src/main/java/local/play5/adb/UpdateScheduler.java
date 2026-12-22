package local.play5.adb;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

/** 安排自动更新任务：6 小时周期检查 + 到期时的一次性立即检查。 */
public final class UpdateScheduler {

    public static final long PERIOD_MS = 6L * 60L * 60L * 1000L;

    private UpdateScheduler() {
    }

    public static void ensureScheduled(Context ctx) {
        if (!UpdateConfig.isConfigured() || !UpdateConfig.autoUpdateEnabled(ctx)) {
            return;
        }
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) {
            return;
        }
        boolean exists = false;
        try {
            for (JobInfo ji : js.getAllPendingJobs()) {
                if (ji.getId() == UpdateJobService.JOB_PERIODIC) {
                    exists = true;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        if (!exists) {
            try {
                JobInfo job = new JobInfo.Builder(UpdateJobService.JOB_PERIODIC,
                        new ComponentName(ctx.getPackageName(),
                                "local.play5.adb.UpdateJobService"))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPeriodic(PERIOD_MS)
                        .setPersisted(true)
                        .build();
                js.schedule(job);
                AppLog.i("已安排自动更新：每 6 小时检查一次", AppLog.CATEGORY_UPDATE);
            } catch (Exception e) {
                AppLog.w("安排周期更新失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
            }
        }
        requestImmediateIfDue(ctx);
    }

    public static void requestImmediateIfDue(Context ctx) {
        if (!UpdateConfig.isConfigured() || !UpdateConfig.autoUpdateEnabled(ctx)) {
            return;
        }
        long last = UpdateConfig.lastCheck(ctx);
        if (last > 0 && System.currentTimeMillis() - last < PERIOD_MS) {
            return;
        }
        requestImmediate(ctx);
    }

    public static void requestImmediate(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) {
            return;
        }
        try {
            for (JobInfo ji : js.getAllPendingJobs()) {
                if (ji.getId() == UpdateJobService.JOB_ONCE) {
                    return;
                }
            }
        } catch (Exception ignored) {
        }
        try {
            JobInfo job = new JobInfo.Builder(UpdateJobService.JOB_ONCE,
                    new ComponentName(ctx.getPackageName(),
                            "local.play5.adb.UpdateJobService"))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                    .build();
            js.schedule(job);
        } catch (Exception e) {
            AppLog.w("安排立即更新检查失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
        }
    }

    public static void cancelAll(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) {
            return;
        }
        js.cancel(UpdateJobService.JOB_PERIODIC);
        js.cancel(UpdateJobService.JOB_ONCE);
    }

    public static void onAutoUpdateChanged(Context ctx, boolean enabled) {
        if (enabled) {
            ensureScheduled(ctx);
        } else {
            cancelAll(ctx);
        }
    }
}
