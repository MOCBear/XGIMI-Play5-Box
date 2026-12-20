package local.play5.adb;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * 轻量运行日志：内存环形缓冲 + 内部文件，供界面日志框与排障使用。
 * 不记录任何账号密码；写文件失败不影响主流程。
 */
public final class AppLog {

    public static final int CATEGORY_ALL = -1;
    public static final int CATEGORY_ADB = 0;
    public static final int CATEGORY_INSTALL = 1;
    public static final int CATEGORY_UPDATE = 2;
    public static final int CATEGORY_PERMISSION = 3;
    public static final int CATEGORY_SETTINGS = 4;
    public static final int CATEGORY_OTHER = 5;

    private static final int MAX_LINES = 500;
    private static final long MAX_FILE_BYTES = 256L * 1024L;

    private static final ArrayDeque<Entry> LINES = new ArrayDeque<Entry>();
    private static final SimpleDateFormat FMT =
            new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);

    private static File logFile;

    private AppLog() {
    }

    public static synchronized void init(Context ctx) {
        if (logFile != null || ctx == null) {
            return;
        }
        try {
            File dir = new File(ctx.getFilesDir(), "logs");
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            logFile = new File(dir, "app.log");
        } catch (Exception ignored) {
            logFile = null;
        }
    }

    public static void i(String msg) {
        write("I", msg);
    }

    public static void w(String msg) {
        write("W", msg);
    }

    public static void e(String msg) {
        write("E", msg);
    }

    private static void write(String level, String msg) {
        if (msg == null) {
            return;
        }
        String text = msg.replace("\r\n", "\n").replace('\r', '\n');
        if (text.trim().isEmpty()) {
            return;
        }
        synchronized (AppLog.class) {
            String ts = FMT.format(new Date());
            int category = categoryOfCaller();
            StringBuilder chunk = new StringBuilder();
            for (String part : text.split("\n")) {
                if (part.trim().isEmpty()) {
                    continue;
                }
                String line = "[" + ts + "] " + level + " " + part;
                LINES.addLast(new Entry(line, category));
                while (LINES.size() > MAX_LINES) {
                    LINES.removeFirst();
                }
                chunk.append(line).append('\n');
            }
            appendFile(chunk.toString());
        }
    }

    private static void appendFile(String text) {
        if (logFile == null || text.isEmpty()) {
            return;
        }
        try {
            if (logFile.exists() && logFile.length() > MAX_FILE_BYTES) {
                File old = new File(logFile.getParentFile(), "app.log.1");
                if (old.exists()) {
                    old.delete();
                }
                logFile.renameTo(old);
            }
            FileOutputStream out = new FileOutputStream(logFile, true);
            try {
                out.write(text.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Exception ignored) {
        }
    }

    /** 返回最近 maxLines 行日志（最多 MAX_LINES）。 */
    public static synchronized String tail(int maxLines) {
        return tail(maxLines, CATEGORY_ALL);
    }

    /** 返回指定分类最近 maxLines 行日志；CATEGORY_ALL 表示全部分类。 */
    public static synchronized String tail(int maxLines, int category) {
        int total = 0;
        for (Entry entry : LINES) {
            if (category == CATEGORY_ALL || entry.category == category) {
                total++;
            }
        }
        int want = Math.min(maxLines, total);
        int skip = total - want;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (Entry entry : LINES) {
            if (category != CATEGORY_ALL && entry.category != category) {
                continue;
            }
            if (i++ < skip) {
                continue;
            }
            sb.append(entry.line).append('\n');
        }
        return sb.toString();
    }

    public static String tail() {
        return tail(MAX_LINES);
    }

    private static int categoryOfCaller() {
        StackTraceElement[] frames = new Throwable().getStackTrace();
        for (StackTraceElement frame : frames) {
            String cls = frame.getClassName();
            if (cls == null || cls.startsWith("local.play5.adb.AppLog")) {
                continue;
            }
            int dot = cls.lastIndexOf('.');
            String simple = dot >= 0 ? cls.substring(dot + 1) : cls;
            int dollar = simple.indexOf('$');
            if (dollar >= 0) {
                simple = simple.substring(0, dollar);
            }
            return categoryOfClass(simple);
        }
        return CATEGORY_OTHER;
    }

    private static int categoryOfClass(String simple) {
        if ("AdbToolActivity".equals(simple) || "AdbEngine".equals(simple)
                || "BootReceiver".equals(simple) || "ConnectionMonitor".equals(simple)) {
            return CATEGORY_ADB;
        }
        if ("LocalInstallActivity".equals(simple) || "ScanInstallActivity".equals(simple)
                || "ApkUploadServer".equals(simple) || "SoftwareUninstallActivity".equals(simple)
                || "SoftwareInstallActivity".equals(simple)
                || "SoftwareManagerActivity".equals(simple)
                || "AppDetailActivity".equals(simple) || "ApkInstallFallback".equals(simple)
                || "GenericInstallReceiver".equals(simple)) {
            return CATEGORY_INSTALL;
        }
        if ("SoftwareUpdateActivity".equals(simple) || "UpdateManager".equals(simple)
                || "UpdateJobService".equals(simple) || "UpdateScheduler".equals(simple)
                || "InstallResultReceiver".equals(simple) || "AdbApp".equals(simple)) {
            return CATEGORY_UPDATE;
        }
        if ("ApkDisplayPermissionActivity".equals(simple)
                || "SystemApkDisplay".equals(simple)) {
            return CATEGORY_PERMISSION;
        }
        if ("SettingsActivity".equals(simple)) {
            return CATEGORY_SETTINGS;
        }
        return CATEGORY_OTHER;
    }

    /** 清空内存日志与内部日志文件。 */
    public static synchronized void clear(Context ctx) {
        LINES.clear();
        init(ctx);
        if (logFile != null) {
            try {
                FileOutputStream out = new FileOutputStream(logFile, false);
                out.close();
            } catch (Exception ignored) {
            }
            File old = new File(logFile.getParentFile(), "app.log.1");
            if (old.exists()) {
                old.delete();
            }
        }
    }

    private static final class Entry {
        final String line;
        final int category;

        Entry(String line, int category) {
            this.line = line;
            this.category = category;
        }
    }
}
