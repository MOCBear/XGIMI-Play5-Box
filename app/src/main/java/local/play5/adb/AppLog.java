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
        write("I", msg, CATEGORY_OTHER);
    }

    public static void i(String msg, int category) {
        write("I", msg, category);
    }

    public static void w(String msg) {
        write("W", msg, CATEGORY_OTHER);
    }

    public static void w(String msg, int category) {
        write("W", msg, category);
    }

    public static void e(String msg) {
        write("E", msg, CATEGORY_OTHER);
    }

    public static void e(String msg, int category) {
        write("E", msg, category);
    }

    private static void write(String level, String msg, int category) {
        if (msg == null) {
            return;
        }
        String text = msg.replace("\r\n", "\n").replace('\r', '\n');
        if (text.trim().isEmpty()) {
            return;
        }
        synchronized (AppLog.class) {
            String ts = FMT.format(new Date());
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
