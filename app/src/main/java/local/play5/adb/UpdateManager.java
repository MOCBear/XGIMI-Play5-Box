package local.play5.adb;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 自动更新：检查清单、下载补丁/完整包、校验、准备安装。
 * 不执行静默安装；最终安装由系统 PackageInstaller 确认。
 */
public final class UpdateManager {

    public static final String PREFS = "play5adb";
    public static final String K_AUTO = "auto_update";

    private static final String K_PENDING_APK = "pending_apk";
    private static final String K_PENDING_VC = "pending_version_code";
    private static final String K_PENDING_VN = "pending_version_name";
    private static final String K_PENDING_SHA = "pending_sha256";
    private static final String K_LAST_CHECK = "last_update_check";
    private static final String CHANNEL_ID = "updates";

    private static final Object LOCK = new Object();
    private static final int MAX_MANIFEST = 512 * 1024;
    private static final long MAX_DOWNLOAD = 20L * 1024L * 1024L;
    private static final String NOTIFY_CHANNEL_NAME = "软件更新";

    private UpdateManager() {
    }

    /* ------------------------------------------------------------------ */
    /* 基础                                                                */
    /* ------------------------------------------------------------------ */

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean autoUpdateEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_AUTO, true);
    }

    public static void setAutoUpdate(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(K_AUTO, on).apply();
    }

    public static long lastCheck(Context ctx) {
        return prefs(ctx).getLong(K_LAST_CHECK, 0L);
    }

    static String base() {
        String b = UpdateDefaults.BASE_URL;
        if (b == null) {
            return "";
        }
        b = b.trim();
        if (b.isEmpty()) {
            return "";
        }
        if (!b.startsWith("http://") && !b.startsWith("https://")) {
            return "";
        }
        if (!b.endsWith("/")) {
            b = b + "/";
        }
        return b;
    }

    public static boolean isConfigured() {
        return !base().isEmpty();
    }

    public static int installedVersionCode(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String installedVersionName(Context ctx) {
        try {
            String n = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            return n == null ? "?" : n;
        } catch (Exception e) {
            return "?";
        }
    }

    /* ------------------------------------------------------------------ */
    /* 检查                                                                */
    /* ------------------------------------------------------------------ */

    /**
     * 检查服务器是否有更新。没有更新返回 null，有新版本返回清单。
     */
    public static UpdateManifest checkOnly(Context ctx) throws Exception {
        synchronized (LOCK) {
            prefs(ctx).edit().putLong(K_LAST_CHECK, System.currentTimeMillis()).apply();
            if (!isConfigured()) {
                throw new IOException("未配置更新地址（构建时未写入 UpdateDefaults）");
            }
            UpdateManifest m = fetchManifest(ctx);
            int cur = installedVersionCode(ctx);
            AppLog.i("检查更新：服务器 v" + m.versionName + "（" + m.versionCode
                    + "），当前 v" + installedVersionName(ctx) + "（" + cur + "）", AppLog.CATEGORY_UPDATE);
            if (m.versionCode <= cur) {
                AppLog.i("已是最新版本", AppLog.CATEGORY_UPDATE);
                return null;
            }
            AppLog.i("发现新版本 v" + m.versionName + "（" + m.versionCode + "）", AppLog.CATEGORY_UPDATE);
            return m;
        }
    }

    private static UpdateManifest fetchManifest(Context ctx) throws Exception {
        HttpURLConnection c = open(base() + "update.json?t=" + System.currentTimeMillis());
        try {
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("获取更新清单失败：HTTP " + code);
            }
            String body = readString(c.getInputStream(), MAX_MANIFEST);
            UpdateManifest m = UpdateManifest.parse(body);
            if (!ctx.getPackageName().equals(m.packageName)) {
                throw new IOException("更新清单属于其他应用：" + m.packageName);
            }
            return m;
        } finally {
            c.disconnect();
        }
    }

    /* ------------------------------------------------------------------ */
    /* 准备更新                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * 下载并校验新版本：优先使用增量补丁，失败或不适用时回退完整 APK。
     * 成功返回已校验的待安装 APK 文件。
     */
    public static File prepareUpdate(Context ctx, UpdateManifest m, boolean forceFull)
            throws Exception {
        synchronized (LOCK) {
            int installed = installedVersionCode(ctx);
            if (m.versionCode <= installed) {
                throw new IOException("服务器版本不高于当前版本");
            }
            File dir = updatesDir(ctx);
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("无法创建更新目录");
            }
            cleanOldFiles(dir, m.versionCode);

            File target = new File(dir, "update-" + m.versionCode + ".apk");
            if (target.exists() && target.length() == m.apkSize
                    && sha256File(target).equalsIgnoreCase(m.apkSha256)) {
                try {
                    verifyApk(ctx, target, m);
                    setPending(ctx, target, m);
                    AppLog.i("复用已下载的更新包 v" + m.versionName, AppLog.CATEGORY_UPDATE);
                    return target;
                } catch (Exception e) {
                    AppLog.w("已存在的更新包校验失败，重新下载：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
                    target.delete();
                }
            }

            File installedApk = new File(ctx.getPackageCodePath());
            boolean patched = false;
            if (!forceFull && m.hasPatch) {
                boolean baseMatch = false;
                try {
                    baseMatch = m.patchBaseVersionCode == installed
                            && sha256File(installedApk).equalsIgnoreCase(m.patchBaseSha256);
                } catch (Exception ignored) {
                }
                boolean smaller = m.patchSize <= 0 || m.apkSize <= 0
                        || m.patchSize < m.apkSize;
                if (baseMatch && smaller) {
                    AppLog.i("使用增量补丁：" + m.patchFile
                            + "（" + humanSize(m.patchSize) + "）", AppLog.CATEGORY_UPDATE);
                    File patchFile = new File(dir, "patch-"
                            + m.patchBaseVersionCode + "-" + m.versionCode + ".p5patch");
                    try {
                        download(base() + m.patchFile, patchFile, m.patchSha256, m.patchSize);
                        PatchApplier.apply(patchFile, installedApk, target,
                                m.patchBaseSha256, m.apkSha256);
                        verifyApk(ctx, target, m);
                        patched = true;
                        AppLog.i("补丁应用并校验通过", AppLog.CATEGORY_UPDATE);
                    } catch (Exception e) {
                        AppLog.w("补丁更新失败，回退完整包：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
                        try {
                            target.delete();
                        } catch (Exception ignored) {
                        }
                    } finally {
                        try {
                            patchFile.delete();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    AppLog.i(baseMatch
                            ? "补丁不比完整包小，使用完整包"
                            : "当前版本与补丁基包不匹配，使用完整包", AppLog.CATEGORY_UPDATE);
                }
            }

            if (!patched) {
                File full = new File(dir, "full-" + m.versionCode + ".apk");
                AppLog.i("下载完整包：" + m.apk + "（" + humanSize(m.apkSize) + "）", AppLog.CATEGORY_UPDATE);
                try {
                    download(base() + m.apk, full, m.apkSha256, m.apkSize);
                    verifyApk(ctx, full, m);
                    if (target.exists()) {
                        target.delete();
                    }
                    if (!full.renameTo(target)) {
                        copyFile(full, target);
                        full.delete();
                    }
                } catch (Exception e) {
                    try {
                        full.delete();
                    } catch (Exception ignored) {
                    }
                    throw e;
                }
            }

            verifyApk(ctx, target, m);
            setPending(ctx, target, m);
            AppLog.i("更新 v" + m.versionName + " 已下载并通过校验，待安装", AppLog.CATEGORY_UPDATE);
            return target;
        }
    }

    public static boolean patchAppliesToCurrent(Context ctx, UpdateManifest m) {
        if (m == null || !m.hasPatch) {
            return false;
        }
        try {
            return m.patchBaseVersionCode == installedVersionCode(ctx)
                    && sha256File(new File(ctx.getPackageCodePath()))
                    .equalsIgnoreCase(m.patchBaseSha256);
        } catch (Exception e) {
            return false;
        }
    }

    private static File updatesDir(Context ctx) {
        return new File(ctx.getFilesDir(), "updates");
    }

    private static void cleanOldFiles(File dir, int keepVersion) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        String keep = String.valueOf(keepVersion);
        for (File f : files) {
            String n = f.getName();
            if (n.indexOf(keep) >= 0) {
                continue;
            }
            if (n.endsWith(".part") || n.startsWith("patch-")
                    || n.startsWith("full-") || n.startsWith("update-")
                    || n.startsWith("patch.") ) {
                try {
                    f.delete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* 下载                                                                */
    /* ------------------------------------------------------------------ */

    private static void download(String urlStr, File out, String expectSha, long expectSize)
            throws Exception {
        if (expectSize > MAX_DOWNLOAD) {
            throw new IOException("更新文件过大");
        }
        HttpURLConnection c = open(urlStr);
        File tmp = new File(out.getParentFile(), out.getName() + ".part");
        try {
            c.setRequestProperty("Cache-Control", "no-cache");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("下载失败：HTTP " + code);
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = c.getInputStream();
            FileOutputStream fos = new FileOutputStream(tmp);
            long total = 0;
            byte[] buf = new byte[8192];
            try {
                int n;
                while ((n = in.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                    md.update(buf, 0, n);
                    total += n;
                    if (total > MAX_DOWNLOAD) {
                        throw new IOException("下载文件过大");
                    }
                }
            } finally {
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            if (expectSize > 0 && total != expectSize) {
                throw new IOException("下载大小不符：期望 " + expectSize + "，实际 " + total);
            }
            String sha = hex(md.digest());
            if (!sha.equalsIgnoreCase(expectSha)) {
                throw new IOException("下载内容 SHA-256 不符");
            }
            if (out.exists()) {
                out.delete();
            }
            if (!tmp.renameTo(out)) {
                copyFile(tmp, out);
                tmp.delete();
            }
            AppLog.i("下载完成：" + out.getName() + "（" + humanSize(total) + "）", AppLog.CATEGORY_UPDATE);
        } finally {
            try {
                if (tmp.exists()) {
                    tmp.delete();
                }
            } catch (Exception ignored) {
            }
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String urlStr) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Play5ADB/" + Build.VERSION.RELEASE);
        String user = UpdateDefaults.AUTH_USER;
        String pass = UpdateDefaults.AUTH_PASS;
        if (user != null && !user.isEmpty()) {
            String token = Base64.encodeToString(
                    (user + ":" + (pass == null ? "" : pass)).getBytes("UTF-8"),
                    Base64.NO_WRAP);
            c.setRequestProperty("Authorization", "Basic " + token);
        }
        return c;
    }

    /* ------------------------------------------------------------------ */
    /* 校验                                                                */
    /* ------------------------------------------------------------------ */

    private static void verifyApk(Context ctx, File apk, UpdateManifest m) throws Exception {
        if (!apk.exists()) {
            throw new IOException("更新包不存在");
        }
        if (m.apkSize > 0 && apk.length() != m.apkSize) {
            throw new IOException("更新包大小不符");
        }
        String sha = sha256File(apk);
        if (!sha.equalsIgnoreCase(m.apkSha256)) {
            throw new IOException("更新包 SHA-256 不符");
        }
        PackageManager pm = ctx.getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                PackageManager.GET_SIGNATURES);
        if (archive == null) {
            throw new IOException("无法解析更新包");
        }
        if (!ctx.getPackageName().equals(archive.packageName)) {
            throw new IOException("更新包包名不一致");
        }
        if (archive.versionCode != m.versionCode) {
            throw new IOException("更新包版本号与清单不一致");
        }
        Signature[] oldSigs = currentSignatures(pm, ctx.getPackageName());
        Signature[] newSigs = archive.signatures;
        if (!sameSigner(oldSigs, newSigs)) {
            throw new IOException("更新包签名与当前应用不一致，拒绝安装");
        }
    }

    private static Signature[] currentSignatures(PackageManager pm, String pkg)
            throws Exception {
        PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
        return pi.signatures;
    }

    private static boolean sameSigner(Signature[] oldSigs, Signature[] newSigs)
            throws Exception {
        if (oldSigs == null || newSigs == null || oldSigs.length == 0
                || newSigs.length == 0) {
            return false;
        }
        Set<String> oldSet = new HashSet<String>();
        for (Signature s : oldSigs) {
            oldSet.add(sha256Bytes(s.toByteArray()));
        }
        for (Signature s : newSigs) {
            if (!oldSet.contains(sha256Bytes(s.toByteArray()))) {
                return false;
            }
        }
        return true;
    }

    /* ------------------------------------------------------------------ */
    /* 待安装状态                                                          */
    /* ------------------------------------------------------------------ */

    private static void setPending(Context ctx, File apk, UpdateManifest m) {
        prefs(ctx).edit()
                .putString(K_PENDING_APK, apk.getAbsolutePath())
                .putInt(K_PENDING_VC, m.versionCode)
                .putString(K_PENDING_VN, m.versionName)
                .putString(K_PENDING_SHA, m.apkSha256)
                .apply();
    }

    public static boolean hasPending(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String path = p.getString(K_PENDING_APK, "");
        if (path == null || path.isEmpty()) {
            return false;
        }
        int vc = p.getInt(K_PENDING_VC, 0);
        File f = new File(path);
        if (!f.exists() || vc <= installedVersionCode(ctx)) {
            clearPending(ctx);
            return false;
        }
        return true;
    }

    public static String pendingVersionName(Context ctx) {
        return prefs(ctx).getString(K_PENDING_VN, "");
    }

    public static void clearPending(Context ctx) {
        prefs(ctx).edit()
                .remove(K_PENDING_APK)
                .remove(K_PENDING_VC)
                .remove(K_PENDING_VN)
                .remove(K_PENDING_SHA)
                .apply();
    }

    public static void cleanupStale(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String path = p.getString(K_PENDING_APK, "");
        int vc = p.getInt(K_PENDING_VC, 0);
        if (vc > 0 && vc <= installedVersionCode(ctx)) {
            if (path != null && !path.isEmpty()) {
                try {
                    new File(path).delete();
                } catch (Exception ignored) {
                }
            }
            clearPending(ctx);
            AppLog.i("已清理旧版本的待安装更新", AppLog.CATEGORY_UPDATE);
        } else if (path != null && !path.isEmpty() && !new File(path).exists()) {
            clearPending(ctx);
        }
    }

    /* ------------------------------------------------------------------ */
    /* 安装                                                                */
    /* ------------------------------------------------------------------ */

    /**
     * 创建安装会话并提交系统安装确认。返回 true 表示请求已提交。
     * 未授予「安装未知应用」时会尝试打开系统设置。
     */
    public static boolean installPending(Context ctx) {
        if (!hasPending(ctx)) {
            AppLog.w("没有待安装的更新", AppLog.CATEGORY_UPDATE);
            return false;
        }
        File apk = new File(prefs(ctx).getString(K_PENDING_APK, ""));
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                if (!ctx.getPackageManager().canRequestPackageInstalls()) {
                    AppLog.w("尚未允许安装未知应用，正在打开系统设置", AppLog.CATEGORY_UPDATE);
                    Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + ctx.getPackageName()));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    return false;
                }
            } catch (Exception e) {
                AppLog.w("检查安装权限失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
            }
        }
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        int sessionId = -1;
        try {
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(ctx.getPackageName());
            sp.setSize(apk.length());
            sessionId = installer.createSession(sp);
            PackageInstaller.Session session = installer.openSession(sessionId);
            try {
                InputStream in = new FileInputStream(apk);
                OutputStream out = session.openWrite("base.apk", 0, apk.length());
                try {
                    copy(in, out);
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
                Intent intent = new Intent(ctx, InstallResultReceiver.class);
                intent.setAction(InstallResultReceiver.ACTION_INSTALL_RESULT);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT);
                session.commit(pi.getIntentSender());
                AppLog.i("已提交安装会话，等待系统安装确认", AppLog.CATEGORY_UPDATE);
            } finally {
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
            return true;
        } catch (Exception e) {
            AppLog.e("提交安装会话失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
            if (sessionId >= 0) {
                try {
                    installer.abandonSession(sessionId);
                } catch (Exception ignored) {
                }
            }
            return false;
        }
    }

    /* ------------------------------------------------------------------ */
    /* 通知                                                                */
    /* ------------------------------------------------------------------ */

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    NOTIFY_CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("ADB 工具软件更新通知");
            nm.createNotificationChannel(ch);
        }
    }

    public static void postUpdateNotification(Context ctx, UpdateManifest m) {
        ensureChannel(ctx);
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        Intent i = new Intent(ctx, SoftwareUpdateActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(SoftwareUpdateActivity.EXTRA_INSTALL_PENDING, true);
        PendingIntent pi = PendingIntent.getActivity(ctx, 100, i,
                PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(ctx, CHANNEL_ID);
        } else {
            b = new Notification.Builder(ctx);
        }
        b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("发现新版本 v" + m.versionName)
                .setContentText("已下载并校验，点击安装")
                .setAutoCancel(true)
                .setContentIntent(pi);
        try {
            nm.notify(2001, b.build());
            AppLog.i("已发送更新通知", AppLog.CATEGORY_UPDATE);
        } catch (Exception e) {
            AppLog.w("发送更新通知失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
        }
    }

    public static void postInstallConfirmNotification(Context ctx, Intent installIntent) {
        ensureChannel(ctx);
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        PendingIntent pi = PendingIntent.getActivity(ctx, 200, installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(ctx, CHANNEL_ID);
        } else {
            b = new Notification.Builder(ctx);
        }
        b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("请确认安装更新")
                .setContentText("点击继续系统安装")
                .setAutoCancel(true)
                .setContentIntent(pi);
        try {
            nm.notify(2002, b.build());
            AppLog.i("已发送安装确认通知", AppLog.CATEGORY_UPDATE);
        } catch (Exception e) {
            AppLog.w("发送安装确认通知失败：" + e.getMessage(), AppLog.CATEGORY_UPDATE);
        }
    }

    /* ------------------------------------------------------------------ */
    /* 工具                                                                */
    /* ------------------------------------------------------------------ */

    public static String humanSize(long bytes) {
        if (bytes <= 0) {
            return "未知";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static String readString(InputStream in, int max) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                b.write(buf, 0, n);
                if (b.size() > max) {
                    throw new IOException("响应过大");
                }
            }
            return b.toString("UTF-8");
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }

    private static void copyFile(File from, File to) throws IOException {
        InputStream in = new FileInputStream(from);
        OutputStream out = new FileOutputStream(to);
        try {
            copy(in, out);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                out.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
        return hex(md.digest());
    }

    private static String sha256Bytes(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return hex(md.digest(data));
    }

    private static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
