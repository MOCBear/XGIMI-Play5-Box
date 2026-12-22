package local.play5.adb;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 本地 ADB 不可用时，把上传的 APK 交给系统安装器确认。 */
public final class ApkInstallFallback {

    private ApkInstallFallback() {
    }

    /**
     * 返回 null 表示已提交系统安装确认；否则返回需要展示给用户的错误信息。
     */
    public static String submitForConfirmation(Context ctx, File apk) {
        AppLog.init(ctx);
        if (apk == null || !apk.isFile()) {
            return "APK 文件不存在";
        }
        try {
            if (Build.VERSION.SDK_INT >= 26
                    && !ctx.getPackageManager().canRequestPackageInstalls()) {
                AppLog.w("尚未允许安装未知应用，正在打开系统设置", AppLog.CATEGORY_INSTALL);
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return "需要在投影仪上允许安装未知应用后重试";
            }
        } catch (Exception e) {
            AppLog.w("检查安装权限失败：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
        }
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        int sessionId = -1;
        try {
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setSize(apk.length());
            sessionId = installer.createSession(sp);
            PackageInstaller.Session session = installer.openSession(sessionId);
            try {
                InputStream in = new FileInputStream(apk);
                OutputStream out = session.openWrite("base.apk", 0, apk.length());
                try {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    session.fsync(out);
                } finally {
                    try {
                        out.close();
                    } catch (Exception ignored) {
                    }
                    try {
                        in.close();
                    } catch (Exception ignored) {
                    }
                }
                Intent intent = new Intent(ctx, GenericInstallReceiver.class);
                intent.setAction(GenericInstallReceiver.ACTION_INSTALL_RESULT);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT);
                session.commit(pi.getIntentSender());
                AppLog.i("已提交普通 APK 到系统安装确认", AppLog.CATEGORY_INSTALL);
            } finally {
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
            return null;
        } catch (Exception e) {
            AppLog.e("提交系统安装失败：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
            if (sessionId >= 0) {
                try {
                    installer.abandonSession(sessionId);
                } catch (Exception ignored) {
                }
            }
            return "提交系统安装失败：" + e.getMessage();
        }
    }
}
