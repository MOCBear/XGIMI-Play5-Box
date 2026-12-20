package local.play5.adb;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.StatFs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 系统监控采样器。
 *
 * - RAM、内部存储、CPU 核心：直接读取 /proc/meminfo、/proc/stat、StatFs。
 * - 进程级 CPU/内存/PID：通过本地 ADB shell 执行固定只读命令
 *   （设备 /proc 挂载 hidepid=2，普通应用无法读取其他进程的 /proc/<pid>）。
 * - 能耗：读取 /sys/class/power_supply；无真实功耗传感器时只显示 CPU 相对能耗估算。
 */
public final class MonitorSampler {

    private static final String MARK_STAT = "__P5_STAT__";
    private static final String MARK_CPU = "__P5_CPU__";
    private static final String MARK_DISK = "__P5_DISK__";
    private static final String SAMPLE_CMD = "ps -A -o PID,UID,RSS,NAME; echo "
            + MARK_STAT + "; cat /proc/[0-9]*/stat 2>/dev/null; echo "
            + MARK_CPU + "; head -1 /proc/stat; echo " + MARK_DISK
            + "; dumpsys diskstats 2>/dev/null | grep -E '"
            + "^(App Size|App Data Size|Photos Size|Videos Size|Audio Size|Downloads Size|Other Size|Data-Free):'";

    private final Context app;
    private final PackageManager pm;
    private LocalAdbClient adb;

    private final Map<String, long[]> prevCpu = new HashMap<String, long[]>();
    private final Map<Integer, Long> prevProcTicks = new HashMap<Integer, Long>();
    private long prevTotalTicks = -1L;
    private final Map<String, String> labelCache = new HashMap<String, String>();

    private int adbState = -1; // -1 未知, 0 不可用, 1 需要授权, 2 已连接

    public MonitorSampler(Context context) {
        this.app = context.getApplicationContext();
        this.pm = app.getPackageManager();
    }

    public synchronized void reset() {
        prevCpu.clear();
        prevProcTicks.clear();
        prevTotalTicks = -1L;
    }

    public synchronized void close() {
        if (adb != null) {
            adb.close();
        }
    }

    public synchronized MonitorSample sample() {
        MonitorSample s = new MonitorSample();
        readMemory(s);
        readStorage(s);
        readCpu(s);
        readPower(s);
        readProcesses(s);
        s.cpuEnergyPercent = s.cpuPercent;
        if (!s.processes.isEmpty()) {
            s.topProcess = s.processes.get(0).label;
        }
        return s;
    }

    /* ------------------------------------------------------------------ */
    /* 内存 / 存储                                                         */
    /* ------------------------------------------------------------------ */

    private void readMemory(MonitorSample s) {
        try {
            String text = readFile(new File("/proc/meminfo"));
            if (text == null) {
                return;
            }
            Map<String, Long> map = new HashMap<String, Long>();
            for (String line : text.split("\n")) {
                int c = line.indexOf(':');
                if (c <= 0) {
                    continue;
                }
                String key = line.substring(0, c).trim();
                String[] parts = line.substring(c + 1).trim().split("\\s+");
                if (parts.length == 0) {
                    continue;
                }
                try {
                    map.put(key, Long.parseLong(parts[0]));
                } catch (Exception ignored) {
                }
            }
            s.memTotalKb = value(map, "MemTotal");
            s.memFreeKb = value(map, "MemFree");
            long avail = value(map, "MemAvailable");
            if (avail <= 0) {
                avail = s.memFreeKb + value(map, "Buffers") + value(map, "Cached");
            }
            s.memAvailableKb = avail;
            s.swapTotalKb = value(map, "SwapTotal");
            s.swapFreeKb = value(map, "SwapFree");
        } catch (Exception ignored) {
        }
    }

    private void readStorage(MonitorSample s) {
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            s.storageTotalBytes = sf.getTotalBytes();
            s.storageAvailableBytes = sf.getAvailableBytes();
        } catch (Exception ignored) {
        }
    }

    /* ------------------------------------------------------------------ */
    /* CPU 核心                                                            */
    /* ------------------------------------------------------------------ */

    private void readCpu(MonitorSample s) {
        try {
            String text = readFile(new File("/proc/stat"));
            if (text == null) {
                return;
            }
            Map<String, long[]> next = new HashMap<String, long[]>();
            List<MonitorSample.Core> cores = new ArrayList<MonitorSample.Core>();
            for (String line : text.split("\n")) {
                String t = line.trim();
                if (!t.startsWith("cpu")) {
                    continue;
                }
                String[] p = t.split("\\s+");
                if (p.length < 9) {
                    continue;
                }
                String key = p[0];
                if (!"cpu".equals(key) && !key.matches("cpu[0-9]+")) {
                    continue;
                }
                long user = parseLong(p[1]);
                long nice = parseLong(p[2]);
                long system = parseLong(p[3]);
                long idle = parseLong(p[4]);
                long iowait = parseLong(p[5]);
                long irq = parseLong(p[6]);
                long softirq = parseLong(p[7]);
                long steal = parseLong(p[8]);
                if (user < 0 || nice < 0 || system < 0 || idle < 0) {
                    continue;
                }
                long busy = user + nice + system + irq + softirq + steal;
                long idleAll = idle + iowait;
                long[] prev = prevCpu.get(key);
                double pct = -1.0;
                if (prev != null) {
                    long db = busy - prev[0];
                    long di = idleAll - prev[1];
                    long dt = db + di;
                    if (db >= 0 && di >= 0 && dt > 0) {
                        pct = clamp(db * 100.0 / dt);
                    }
                }
                next.put(key, new long[]{busy, idleAll});
                if ("cpu".equals(key)) {
                    s.cpuPercent = pct;
                } else {
                    try {
                        MonitorSample.Core core = new MonitorSample.Core();
                        core.index = Integer.parseInt(key.substring(3));
                        core.percent = pct;
                        core.freqMHz = readCpuFreq(core.index);
                        cores.add(core);
                    } catch (Exception ignored) {
                    }
                }
            }
            Collections.sort(cores, new Comparator<MonitorSample.Core>() {
                @Override
                public int compare(MonitorSample.Core a, MonitorSample.Core b) {
                    return Integer.compare(a.index, b.index);
                }
            });
            s.cores.addAll(cores);
            prevCpu.clear();
            prevCpu.putAll(next);
        } catch (Exception ignored) {
        }
    }

    private int readCpuFreq(int index) {
        String[] names = {"scaling_cur_freq", "cpuinfo_cur_freq"};
        for (String name : names) {
            try {
                String v = readText(new File("/sys/devices/system/cpu/cpu"
                        + index + "/cpufreq/" + name));
                if (v != null && !v.isEmpty()) {
                    long khz = Long.parseLong(v.trim());
                    if (khz > 0) {
                        return (int) (khz / 1000L);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return -1;
    }

    /* ------------------------------------------------------------------ */
    /* 电源 / 能耗                                                         */
    /* ------------------------------------------------------------------ */

    private void readPower(MonitorSample s) {
        try {
            boolean systemBattery = false;
            try {
                Intent bi = app.registerReceiver(null,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bi != null) {
                    systemBattery = bi.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false);
                }
            } catch (Exception ignored) {
            }
            File dir = new File("/sys/class/power_supply");
            File[] list = dir.listFiles();
            if (list == null) {
                return;
            }
            for (File ps : list) {
                String type = readText(new File(ps, "type"));
                if (type == null) {
                    continue;
                }
                type = type.trim();
                if ("Mains".equalsIgnoreCase(type)) {
                    if ("1".equals(readText(new File(ps, "online")))) {
                        s.acOnline = true;
                    }
                } else if (type.toUpperCase(Locale.US).contains("USB")) {
                    if ("1".equals(readText(new File(ps, "online")))) {
                        s.usbOnline = true;
                    }
                } else if ("Battery".equalsIgnoreCase(type)) {
                    if (!systemBattery) {
                        continue;
                    }
                    s.batteryPresent = true;
                    String cap = readText(new File(ps, "capacity"));
                    if (cap != null) {
                        try {
                            s.batteryCapacity = Integer.parseInt(cap.trim());
                        } catch (Exception ignored) {
                        }
                    }
                    double p = parseDouble(readText(new File(ps, "power_now")));
                    double cur = parseDouble(readText(new File(ps, "current_now")));
                    double volt = parseDouble(readText(new File(ps, "voltage_now")));
                    if (p > 0) {
                        s.powerMwAvailable = true;
                        s.powerMw = p / 1000.0;
                    } else if (cur != 0 && volt > 0) {
                        s.powerMwAvailable = true;
                        s.powerMw = Math.abs(cur) * volt / 1.0e9;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    /* ------------------------------------------------------------------ */
    /* 进程（本地 ADB）                                                    */
    /* ------------------------------------------------------------------ */

    private void readProcesses(MonitorSample s) {
        try {
            if (adb == null) {
                adb = new LocalAdbClient();
            }
            if (!adb.isConnected()) {
                adb.connect();
            }
            String out;
            try {
                out = adb.exec(SAMPLE_CMD);
            } catch (Exception e) {
                adb.close();
                throw e;
            }
            int statIdx = out.indexOf(MARK_STAT);
            int cpuIdx = out.indexOf(MARK_CPU);
            if (statIdx < 0 || cpuIdx < 0 || cpuIdx < statIdx) {
                throw new java.io.IOException("本地 ADB 返回不完整");
            }
            int diskIdx = out.indexOf(MARK_DISK);
            String psPart = out.substring(0, statIdx);
            String statPart = out.substring(statIdx + MARK_STAT.length(), cpuIdx);
            String cpuPart;
            String diskPart = "";
            if (diskIdx > cpuIdx) {
                cpuPart = out.substring(cpuIdx + MARK_CPU.length(), diskIdx);
                diskPart = out.substring(diskIdx + MARK_DISK.length());
            } else {
                cpuPart = out.substring(cpuIdx + MARK_CPU.length());
            }

            if (adbState != 2) {
                prevProcTicks.clear();
                prevTotalTicks = -1L;
                adbState = 2;
                AppLog.i("活动监视器：本地 ADB 已连接，进程级数据可用");
            }
            s.adbAvailable = true;
            s.adbAuthRequired = false;
            s.adbMessage = "本地 ADB 已连接";
            s.storageCategoriesAvailable = parseDiskstats(diskPart, s);
            parseProcesses(psPart, statPart, cpuPart, s);
        } catch (Exception e) {
            if (adb != null) {
                adb.close();
            }
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            boolean auth = msg.contains("授权") || msg.contains("AUTH");
            String shown;
            if (auth) {
                shown = "需要 ADB 授权（ro.adb.secure=1）";
            } else if (msg.toLowerCase(Locale.US).contains("refused")
                    || msg.toLowerCase(Locale.US).contains("connect")
                    || msg.toLowerCase(Locale.US).contains("unreachable")) {
                shown = "网络 ADB 未开启或本地端口不可达";
            } else if (msg.toLowerCase(Locale.US).contains("timeout")
                    || msg.toLowerCase(Locale.US).contains("timed out")) {
                shown = "本地 ADB 连接超时";
            } else {
                shown = msg;
            }
            s.adbAvailable = false;
            s.adbAuthRequired = auth;
            s.adbMessage = shown;
            int newState = auth ? 1 : 0;
            if (newState != adbState) {
                AppLog.w("活动监视器：" + shown);
            }
            adbState = newState;
            prevProcTicks.clear();
            prevTotalTicks = -1L;
        }
    }

    private boolean parseDiskstats(String part, MonitorSample s) {
        boolean any = false;
        for (String line : part.split("\n")) {
            int c = line.indexOf(':');
            if (c <= 0) {
                continue;
            }
            String key = line.substring(0, c).trim();
            String val = line.substring(c + 1).trim();
            int sp = val.indexOf(' ');
            if (sp > 0) {
                val = val.substring(0, sp);
            }
            long v;
            try {
                v = Long.parseLong(val.trim());
            } catch (Exception e) {
                continue;
            }
            if ("App Size".equals(key)) {
                s.storageAppsBytes = v;
                any = true;
            } else if ("App Data Size".equals(key)) {
                s.storageAppDataBytes = v;
                any = true;
            } else if ("Photos Size".equals(key)) {
                s.storageImagesBytes = v;
                any = true;
            } else if ("Videos Size".equals(key)) {
                s.storageVideosBytes = v;
                any = true;
            } else if ("Audio Size".equals(key)) {
                s.storageAudioBytes = v;
                any = true;
            } else if ("Downloads Size".equals(key)) {
                s.storageDownloadsBytes = v;
                any = true;
            }
        }
        return any;
    }

    private void parseProcesses(String psPart, String statPart, String cpuPart,
                                MonitorSample s) {
        Map<Integer, Long> procTicks = new HashMap<Integer, Long>();
        for (String line : statPart.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            int sp = t.indexOf(' ');
            int rp = t.lastIndexOf(')');
            if (sp <= 0 || rp < 0) {
                continue;
            }
            try {
                int pid = Integer.parseInt(t.substring(0, sp));
                String rest = t.substring(rp + 1).trim();
                String[] f = rest.split("\\s+");
                if (f.length < 13) {
                    continue;
                }
                long utime = parseLong(f[11]);
                long stime = parseLong(f[12]);
                if (utime >= 0 && stime >= 0) {
                    procTicks.put(pid, utime + stime);
                }
            } catch (Exception ignored) {
            }
        }

        long totalTicks = -1L;
        for (String line : cpuPart.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("cpu ")) {
                continue;
            }
            String[] p = t.split("\\s+");
            long sum = 0;
            for (int i = 1; i < p.length && i <= 8; i++) {
                long v = parseLong(p[i]);
                if (v < 0) {
                    sum = -1;
                    break;
                }
                sum += v;
            }
            totalTicks = sum;
            break;
        }

        long prevTotal = prevTotalTicks;
        long totalDelta = -1L;
        if (prevTotalTicks >= 0 && totalTicks > prevTotalTicks) {
            totalDelta = totalTicks - prevTotalTicks;
        }
        prevTotalTicks = totalTicks;

        List<ProcessInfo> procs = new ArrayList<ProcessInfo>();
        Map<Integer, Long> newPrev = new HashMap<Integer, Long>();

        for (String line : psPart.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("PID")) {
                continue;
            }
            String[] f = t.split("\\s+", 4);
            if (f.length < 4) {
                continue;
            }
            int pid;
            int uid;
            long rss;
            try {
                pid = Integer.parseInt(f[0]);
                uid = Integer.parseInt(f[1]);
                rss = Long.parseLong(f[2]);
            } catch (Exception e) {
                continue;
            }
            String name = f[3].trim();
            if (!isInteresting(name, uid)) {
                continue;
            }
            String pkg = resolvePackage(uid, name);
            String label;
            if (pkg != null) {
                label = labelForPackage(pkg);
            } else if (looksLikeApp(name)) {
                label = name;
            } else {
                continue;
            }
            Long ticks = procTicks.get(pid);
            if (ticks != null) {
                newPrev.put(pid, ticks);
            }
            double pct = -1.0;
            if (totalDelta > 0 && ticks != null) {
                Long prev = prevProcTicks.get(pid);
                if (prev != null) {
                    long d = ticks - prev;
                    if (d >= 0) {
                        pct = clamp(d * 100.0 / totalDelta);
                    } else {
                        pct = 0.0;
                    }
                }
            }
            procs.add(new ProcessInfo(pid, uid, rss, name, label, pct));
        }
        prevProcTicks.clear();
        prevProcTicks.putAll(newPrev);

        Collections.sort(procs, new Comparator<ProcessInfo>() {
            @Override
            public int compare(ProcessInfo a, ProcessInfo b) {
                double ca = a.cpuPercent < 0 ? 0 : a.cpuPercent;
                double cb = b.cpuPercent < 0 ? 0 : b.cpuPercent;
                int c = Double.compare(cb, ca);
                if (c != 0) {
                    return c;
                }
                c = Long.compare(b.rssKb, a.rssKb);
                if (c != 0) {
                    return c;
                }
                return Integer.compare(a.pid, b.pid);
            }
        });
        s.processes.addAll(procs);
    }

    private boolean isInteresting(String name, int uid) {
        if (uid <= 0 || name == null || name.isEmpty()) {
            return false;
        }
        if (name.startsWith("[")) {
            return false;
        }
        if (name.equals("sh") || name.equals("ps") || name.equals("cat")
                || name.equals("head") || name.equals("echo") || name.equals("top")) {
            return false;
        }
        return true;
    }

    private boolean looksLikeApp(String name) {
        return name.startsWith("com.") || name.startsWith("org.")
                || name.startsWith("net.") || name.startsWith("io.")
                || name.startsWith("local.") || name.startsWith("tv.");
    }

    /** 仅当进程名能对应到该 UID 下某个包时才返回包名，避免共享 UID 的系统应用被错标。 */
    private String resolvePackage(int uid, String processName) {
        try {
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null) {
                return null;
            }
            for (String p : pkgs) {
                if (processName.equals(p) || processName.startsWith(p + ":")) {
                    return p;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String labelForPackage(String pkg) {
        String cached = labelCache.get(pkg);
        if (cached != null) {
            return cached;
        }
        String label = pkg;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null) {
                label = cs.toString();
            }
        } catch (Exception ignored) {
        }
        labelCache.put(pkg, label);
        return label;
    }

    /* ------------------------------------------------------------------ */
    /* 文件读取工具                                                        */
    /* ------------------------------------------------------------------ */

    private static long value(Map<String, Long> map, String key) {
        Long v = map.get(key);
        return v == null ? 0L : v.longValue();
    }

    private static String readText(File f) {
        try {
            if (!f.exists() || !f.canRead()) {
                return null;
            }
            InputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    b.write(buf, 0, n);
                    if (b.size() > 64 * 1024) {
                        break;
                    }
                }
                return b.toString("UTF-8").trim();
            } finally {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String readFile(File f) {
        return readText(f);
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return -1L;
        }
    }

    private static double parseDouble(String s) {
        if (s == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private static double clamp(double v) {
        if (v < 0) {
            return 0;
        }
        if (v > 100) {
            return 100;
        }
        return v;
    }
}
