package local.play5.adb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** 接收 PackageInstaller 会话状态，打开系统安装确认界面或记录失败原因。 */
public class InstallResultReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "local.play5.adb.INSTALL_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        AppLog.init(context);
        if (intent == null) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            AppLog.i("等待用户确认安装更新", AppLog.CATEGORY_UPDATE);
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirm);
                } catch (Exception e) {
                    AppLog.w("无法直接打开安装确认，改为通知：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
                    UpdateManager.postInstallConfirmNotification(context, confirm);
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            AppLog.i("更新安装成功", AppLog.CATEGORY_UPDATE);
            UpdateConfig.clearPending(context);
        } else {
            AppLog.e("更新安装未完成：" + (msg == null ? ("status=" + status) : msg), AppLog.CATEGORY_UPDATE);
        }
    }
}
