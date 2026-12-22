package local.play5.adb;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;

import java.io.File;

/** 后台自动更新：检查、下载、校验；完成后发出可点击安装的通知。 */
public class UpdateJobService extends JobService {

    public static final int JOB_PERIODIC = 7001;
    public static final int JOB_ONCE = 7002;

    private volatile Thread worker;

    @Override
    public boolean onStartJob(final JobParameters params) {
        AppLog.init(getApplicationContext());
        AppLog.i("自动更新任务开始（job=" + params.getJobId() + "）", AppLog.CATEGORY_UPDATE);
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean retry = false;
                try {
                    Context ctx = getApplicationContext();
                    if (!UpdateConfig.isConfigured()) {
                        AppLog.w("未配置更新地址，跳过自动更新", AppLog.CATEGORY_UPDATE);
                    } else if (!UpdateConfig.autoUpdateEnabled(ctx)) {
                        AppLog.i("自动更新已关闭，跳过", AppLog.CATEGORY_UPDATE);
                    } else {
                        UpdateManifest m = UpdateManager.checkOnly(ctx);
                        if (m != null) {
                            File apk = UpdateManager.prepareUpdate(ctx, m, false);
                            if (apk != null) {
                                UpdateManager.postUpdateNotification(ctx, m);
                            }
                        }
                    }
                } catch (Exception e) {
                    AppLog.e("自动更新失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
                    retry = params.getJobId() == JOB_ONCE;
                } finally {
                    jobFinished(params, retry);
                }
            }
        }, "update-job");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        AppLog.i("自动更新任务被停止", AppLog.CATEGORY_UPDATE);
        Thread t = worker;
        if (t != null) {
            t.interrupt();
        }
        return true;
    }
}
