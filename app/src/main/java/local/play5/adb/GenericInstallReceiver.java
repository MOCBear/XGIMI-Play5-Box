package local.play5.adb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** 接收“软件管理”通过 PackageInstaller 提交的普通应用安装结果。 */
public class GenericInstallReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "local.play5.adb.GENERIC_INSTALL_RESULT";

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
            AppLog.i("等待用户确认安装 APK", AppLog.CATEGORY_INSTALL);
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirm);
                } catch (Exception e) {
                    AppLog.w("无法打开系统安装确认界面：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            AppLog.i("应用安装成功", AppLog.CATEGORY_INSTALL);
        } else {
            AppLog.e("应用安装未完成：" + (msg == null ? ("status=" + status) : msg), AppLog.CATEGORY_INSTALL);
        }
    }
}
