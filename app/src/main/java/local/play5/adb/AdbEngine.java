package local.play5.adb;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 通过系统属性尝试开启网络 ADB。
 *
 * 极米固件（GMUI）在设置里通常没有开发者选项，连点版本号也无效。
 * 但普通应用身份可以写入 ADB 相关属性，再由 init 拉起 adbd：
 *
 *   persist.adb.tcp.port = 5555（也可能是其他自定义端口）
 *   service.adb.tcp.port = 5555
 *   persist.sys.usb.config = adb
 *   sys.usb.config = adb
 *   ctl.start adbd
 *
 * 本类不做 root 操作，不修改 SELinux，不修改 ADB 授权策略。
 * 网络 ADB 端口由 {@link AdbPortResolver} 自动发现；已经是模拟器/主机管理的可用连接时，
 * 不重复写属性也不重启 adbd。
 */
public final class AdbEngine {

    public static final int DEFAULT_PORT = AdbPortResolver.DEFAULT_PORT;
    /** 兼容旧代码的默认值；实际端口请使用 AdbPortResolver。 */
    public static final int PORT = DEFAULT_PORT;

    private static final String SETPROP = "/system/bin/setprop";
    private static final String GETPROP = "/system/bin/getprop";
    private static final Object OP_LOCK = new Object();
    private static final ThreadPoolExecutor READ_EXECUTOR = new ThreadPoolExecutor(
            0, 16, 30L, TimeUnit.SECONDS, new SynchronousQueue<Runnable>(),
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "adb-exec-reader");
                    t.setDaemon(true);
                    return t;
                }
            },
            new RejectedExecutionHandler() {
                @Override
                public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
                    Thread t = new Thread(r, "adb-exec-reader");
                    t.setDaemon(true);
                    t.start();
                }
            });

    public static final class Res {
        public final int code;
        public final String out;

        Res(int code, String out) {
            this.code = code;
            this.out = out == null ? "" : out;
        }
    }

    public static final class Report {
        public boolean ok;
        public String summary = "";
        public String log = "";
        public String connect = "";
        public int port = DEFAULT_PORT;
        public boolean emulator;
        public boolean reusedExisting;
        public boolean protectedByEmulator;
    }

    public static final class Status {
        public boolean emulator;
        public int port = DEFAULT_PORT;
        public boolean customPort;
        public boolean adbdRunning;
        public boolean portOpen;
        public LocalAdbClient.ProbeResult localProbe = LocalAdbClient.ProbeResult.UNAVAILABLE;
        public boolean localReady;
        public boolean localAuthRequired;
        public int clientCount = -1;
        public boolean clientsReadable;
        public final Set<String> clients = new LinkedHashSet<String>();
        public boolean connected;
        public boolean reachable;
    }

    private static Boolean emulatorCache;

    private AdbEngine() {
    }

    /* ------------------------------------------------------------------ */
    /* 进程执行                                                            */
    /* ------------------------------------------------------------------ */

    public static Res exec(String... cmd) {
        final Process p;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        } catch (Exception e) {
            return new Res(-1, e.getMessage() == null ? "命令启动失败" : e.getMessage());
        }

        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                try {
                    in = p.getInputStream();
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = in.read(b)) != -1) {
                        buf.write(b, 0, n);
                    }
                } catch (Exception ignored) {
                    // 进程被强杀时会走到这里，忽略即可
                } finally {
                    if (in != null) {
                        try {
                            in.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        });
        reader.setDaemon(true);
        READ_EXECUTOR.execute(reader);

        try {
            if (!p.waitFor(8, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new Res(-2, "命令超时");
            }
            reader.join(1200);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            return new Res(-3, "命令被中断");
        }

        String text;
        try {
            text = buf.toString("UTF-8");
        } catch (Exception e) {
            text = buf.toString();
        }
        return new Res(p.exitValue(), text.trim());
    }

    /* ------------------------------------------------------------------ */
    /* 属性读写                                                            */
    /* ------------------------------------------------------------------ */

    public static String prop(String key) {
        return exec(GETPROP, key).out;
    }

    private static String safe(String... cmd) {
        Res r = exec(cmd);
        return r.out.isEmpty() ? "(无输出)" : r.out;
    }

    private static void line(StringBuilder sb, String s) {
        sb.append(s).append('\n');
    }

    private static boolean setProp(String key, String value, StringBuilder log) {
        Res r = exec(SETPROP, key, value);
        String actual = prop(key);
        boolean ok = value.equals(actual);
        String shown = actual.isEmpty() ? "(空)" : actual;
        if (ok) {
            line(log, "\u2714 " + key + " = " + shown);
        } else {
            String why = r.out.isEmpty() ? "写入未生效" : r.out;
            line(log, "\u2718 " + key + " = " + shown + "   \u2190 " + why);
        }
        return ok;
    }

    /** 已等于目标值时不重复写入属性。 */
    private static boolean ensureProp(String key, String value, StringBuilder log) {
        String actual = prop(key);
        if (value.equals(actual)) {
            line(log, "\u2714 " + key + " = " + actual + "（已存在，未改动）");
            return true;
        }
        return setProp(key, value, log);
    }

    /* ------------------------------------------------------------------ */
    /* 模拟器识别                                                          */
    /* ------------------------------------------------------------------ */

    /** 进程内缓存的模拟器判断；覆盖属性伪装成真机的 QEMU 模拟器。 */
    public static boolean isEmulator() {
        Boolean cached = emulatorCache;
        if (cached != null) {
            return cached.booleanValue();
        }
        boolean emulator = detectEmulator();
        emulatorCache = Boolean.valueOf(emulator);
        return emulator;
    }

    private static boolean detectEmulator() {
        try {
            String fingerprint = lower(Build.FINGERPRINT);
            String model = lower(Build.MODEL);
            String hardware = lower(Build.HARDWARE);
            String product = lower(Build.PRODUCT);
            String device = lower(Build.DEVICE);
            if (containsAny(fingerprint, "generic", "emulator", "goldfish", "ranchu",
                    "sdk_gphone", "vbox86")
                    || containsAny(model, "sdk_gphone", "emulator", "android sdk built for",
                    "goldfish", "ranchu")
                    || containsAny(hardware, "goldfish", "ranchu")
                    || containsAny(product, "sdk_gphone", "emulator", "goldfish", "ranchu")
                    || containsAny(device, "generic", "goldfish", "ranchu")) {
                return true;
            }
            String[] props = {
                    "ro.kernel.qemu", "ro.boot.qemu", "ro.boot.qemu.avd_name",
                    "androidboot.hardware", "ro.hardware"
            };
            for (int i = 0; i < props.length; i++) {
                String v = lower(prop(props[i]));
                if (v.equals("1") || containsAny(v, "goldfish", "ranchu", "qemu")) {
                    return true;
                }
            }
            String cmdline = lower(readTextFile("/proc/cmdline"));
            if (containsAny(cmdline, "qemu", "goldfish", "ranchu", "androidboot.qemu")) {
                return true;
            }
            // 属性被伪装时，QEMU 用户态网络通常仍保留 10.0.2.15 / 52:54:00 网卡签名。
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface nif = ifs.nextElement();
                if (nif.isLoopback()) {
                    continue;
                }
                try {
                    byte[] mac = nif.getHardwareAddress();
                    if (mac != null && mac.length >= 3
                            && (mac[0] & 0xff) == 0x52
                            && (mac[1] & 0xff) == 0x54
                            && (mac[2] & 0xff) == 0x00) {
                        return true;
                    }
                    if (mac != null && mac.length >= 3
                            && (mac[0] & 0xff) == 0x08
                            && (mac[1] & 0xff) == 0x00
                            && (mac[2] & 0xff) == 0x27) {
                        return true;
                    }
                } catch (Exception ignored) {
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs != null && addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && "10.0.2.15".equals(a.getHostAddress())) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }

    private static boolean containsAny(String value, String... keys) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < keys.length; i++) {
            if (value.contains(keys[i])) {
                return true;
            }
        }
        return false;
    }

    private static String readTextFile(String path) {
        BufferedReader br = null;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) {
                return "";
            }
            br = new BufferedReader(new FileReader(f));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null && sb.length() < 4096) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* 网络与端口                                                          */
    /* ------------------------------------------------------------------ */

    public static boolean portOpen(int port) {
        String[] hosts = {"127.0.0.1", "::1"};
        for (int h = 0; h < hosts.length; h++) {
            Socket s = null;
            try {
                s = new Socket();
                s.connect(new InetSocketAddress(hosts[h], port), 700);
                return true;
            } catch (Exception e) {
                // 继续尝试另一个地址族
            } finally {
                if (s != null) {
                    try {
                        s.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return false;
    }

    /** 端口可连接且 ADB 协议有响应（CNXN 或 AUTH）。 */
    private static boolean isReachable(int port) {
        return portOpen(port)
                && LocalAdbClient.probe(port) != LocalAdbClient.ProbeResult.UNAVAILABLE;
    }

    /** 返回本机 IPv4 地址，优先 Wi-Fi / 有线。 */
    public static List<String> lanIps() {
        List<String> lan = new ArrayList<String>();
        List<String> other = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface nif = ifs.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                String name = nif.getName() == null ? "" : nif.getName();
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address)
                            || a.isLoopbackAddress()
                            || a.isLinkLocalAddress()
                            || a.isAnyLocalAddress()) {
                        continue;
                    }
                    String ip = a.getHostAddress();
                    if (ip == null || ip.isEmpty()) {
                        continue;
                    }
                    if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")) {
                        lan.add(ip);
                    } else {
                        other.add(ip);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (lan.isEmpty()) {
            lan.addAll(other);
        }
        Collections.sort(lan);
        return lan;
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(" / ");
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    public static String connectCommands() {
        return connectCommands(AdbPortResolver.targetPort());
    }

    public static String connectCommands(int port) {
        List<String> ips = lanIps();
        if (ips.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String ip : ips) {
            sb.append("adb connect ").append(ip).append(':').append(port).append('\n');
        }
        return sb.toString().trim();
    }

    private static String firstConnect(List<String> ips, int port) {
        return ips.isEmpty() ? "(未获取到 IP)" : "adb connect " + ips.get(0) + ':' + port;
    }

    /** ADB 工具页面状态框的固定四行摘要。 */
    public static String statusSummary(Status st) {
        StringBuilder sb = new StringBuilder();
        sb.append("ADB 状态：");
        if (st.reachable) {
            sb.append("运行中（端口 ").append(st.port).append("）");
            if (st.localAuthRequired) {
                sb.append("，本机需授权");
            }
        } else {
            sb.append("未开启");
        }
        sb.append('\n');

        sb.append("连接的设备：");
        if (!st.clientsReadable) {
            sb.append("读取受限");
        } else {
            StringBuilder clients = new StringBuilder();
            for (String client : st.clients) {
                if (isLoopbackClient(client)) {
                    continue;
                }
                if (clients.length() > 0) {
                    clients.append("、");
                }
                clients.append(client);
            }
            sb.append(clients.length() == 0 ? "无" : clients.toString());
        }
        sb.append('\n');

        List<String> ips = lanIps();
        sb.append("ADB 访问地址：");
        if (ips.isEmpty()) {
            sb.append("未获取");
        } else {
            for (int i = 0; i < ips.size(); i++) {
                if (i > 0) {
                    sb.append(" / ");
                }
                sb.append(ips.get(i)).append(':').append(st.port);
            }
        }
        sb.append('\n');

        sb.append("电脑连接命令：");
        if (ips.isEmpty()) {
            sb.append("未获取");
        } else {
            sb.append("adb connect ").append(ips.get(0)).append(':').append(st.port);
        }
        return sb.toString();
    }

    private static boolean isLoopbackClient(String address) {
        if (address == null) {
            return false;
        }
        return address.startsWith("127.")
                || address.startsWith("::1")
                || address.startsWith("0:0:0:0:0:0:0:1")
                || address.startsWith("::ffff:127.");
    }

    /* ------------------------------------------------------------------ */
    /* 状态探测                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * 只读探测当前网络 ADB 状态。使用实际端口与 ADB 握手，不依赖 init.svc.adbd 作为唯一依据。
     */
    public static Status probeStatus() {
        Status s = new Status();
        s.emulator = isEmulator();
        AdbPortResolver.Resolution res = AdbPortResolver.resolve();
        s.port = res.activePort > 0 ? res.activePort : res.targetPort;
        s.customPort = s.port != DEFAULT_PORT;
        s.adbdRunning = "running".equals(prop("init.svc.adbd"));
        s.portOpen = portOpen(s.port);
        if (res.activePort > 0) {
            s.localProbe = res.probe;
        } else if (s.portOpen) {
            s.localProbe = LocalAdbClient.probe(s.port);
        } else {
            s.localProbe = LocalAdbClient.ProbeResult.UNAVAILABLE;
        }
        s.localReady = s.localProbe == LocalAdbClient.ProbeResult.READY;
        s.localAuthRequired = s.localProbe == LocalAdbClient.ProbeResult.AUTH_REQUIRED;
        s.reachable = s.portOpen && s.localProbe != LocalAdbClient.ProbeResult.UNAVAILABLE;

        AdbConnections.Snapshot snapshot =
                AdbConnections.readSnapshot(Collections.singleton(s.port));
        if (snapshot.readable) {
            s.clientsReadable = true;
            s.clients.addAll(snapshot.clients);
            s.clientCount = s.clients.size();
        } else {
            s.clientsReadable = false;
            s.clientCount = -1;
        }
        s.connected = s.localReady || !s.clients.isEmpty();
        return s;
    }

    /* ------------------------------------------------------------------ */
    /* 等待服务就绪                                                        */
    /* ------------------------------------------------------------------ */

    private static boolean waitReady(int port, StringBuilder log, long ms) {
        long end = System.currentTimeMillis() + ms;
        boolean noted = false;
        while (System.currentTimeMillis() < end) {
            String adbd = prop("init.svc.adbd");
            boolean open = portOpen(port);
            boolean ready = open
                    && LocalAdbClient.probe(port) != LocalAdbClient.ProbeResult.UNAVAILABLE;
            if (ready) {
                return true;
            }
            if (!noted) {
                line(log, "  等待 adbd 就绪（端口 " + port + "，adbd="
                        + (adbd.isEmpty() ? "空" : adbd)
                        + "，端口=" + (open ? "开" : "关") + "）…");
                noted = true;
            }
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return false;
    }

    /* ------------------------------------------------------------------ */
    /* 对外操作                                                            */
    /* ------------------------------------------------------------------ */

    public static Report enable() {
        return enable(false);
    }

    /**
     * @param quick true 时用于开机广播等受时间限制的场景：缩短等待与重试。
     */
    public static Report enable(boolean quick) {
        synchronized (OP_LOCK) {
            return enableLocked(quick);
        }
    }

    private static Report enableLocked(boolean quick) {
        Report r = new Report();
        StringBuilder log = new StringBuilder();

        AdbPortResolver.invalidate();
        Status before = probeStatus();
        r.emulator = before.emulator;
        r.port = before.port;

        line(log, "机型：" + prop("ro.product.model")
                + "　Android " + prop("ro.build.version.release")
                + "（SDK " + prop("ro.build.version.sdk") + "）");
        line(log, "环境：" + (before.emulator ? "模拟器" : "设备")
                + "　网络 ADB 端口：" + before.port + (before.customPort ? "（自定义）" : ""));
        line(log, "SELinux：" + safe("/system/bin/getenforce")
                + "　ro.adb.secure=" + prop("ro.adb.secure"));
        line(log, "应用身份：" + safe("/system/bin/id"));
        line(log, "旧值：persist.adb.tcp.port=" + prop("persist.adb.tcp.port")
                + "　service.adb.tcp.port=" + prop("service.adb.tcp.port")
                + "　adbd=" + prop("init.svc.adbd"));
        line(log, "当前网络 ADB：" + (before.reachable
                ? (before.localReady ? "已连接，本机可直接使用" : "已连接，本机直连需要授权")
                : "不可达"));
        line(log, "");

        String secure = prop("ro.adb.secure");
        String authNote = "0".equals(secure)
                ? "授权：ro.adb.secure=0，无需确认"
                : ("1".equals(secure)
                ? "授权：ro.adb.secure=1，需要重启框架自动放行（点『自动授权』）"
                : "授权：ro.adb.secure 未设置");
        List<String> ips = lanIps();

        // 模拟器上已有可用连接时直接复用，绝不打断主机连接或覆盖端口配置。
        if (before.emulator && before.reachable) {
            int port = before.port;
            line(log, "【结果】检测到现有网络 ADB 连接，已复用，未修改属性/未重启 adbd");
            line(log, "  端口：" + port + (before.customPort ? "（自定义）" : ""));
            line(log, "  本机：" + (before.localReady ? "可直接使用" : "需要授权"));
            line(log, authNote);
            line(log, "请在电脑执行：\n" + connectCommands(port));
            r.ok = true;
            r.reusedExisting = true;
            r.port = port;
            r.connect = connectCommands(port);
            r.summary = statusSummary(before);
            r.log = log.toString();
            return r;
        }

        int target = before.reachable ? before.port : AdbPortResolver.targetPort();
        r.port = target;
        line(log, "目标网络 ADB 端口：" + target + (target != DEFAULT_PORT ? "（自定义）" : ""));

        if (before.emulator) {
            line(log, "【1】模拟器环境：仅维护 TCP 端口属性");
            boolean propOk = true;
            propOk &= ensureProp("persist.adb.tcp.port", String.valueOf(target), log);
            propOk &= ensureProp("service.adb.tcp.port", String.valueOf(target), log);
            line(log, "  模拟器环境跳过 persist.sys.usb.config/sys.usb.config/svc usb/重启 adbd");
            Res start = exec(SETPROP, "ctl.start", "adbd");
            line(log, "  请求启动 adbd（ctl.start）"
                    + (start.out.isEmpty() ? "" : "：" + start.out));
            boolean up = waitReady(target, log, quick ? 2500 : 4000);
            if (!up) {
                up = waitReady(target, log, 1500);
            }
            boolean open = portOpen(target);
            String adbd = prop("init.svc.adbd");
            line(log, "");
            line(log, "【结果】");
            line(log, "  init.svc.adbd = " + (adbd.isEmpty() ? "(空)" : adbd));
            line(log, "  网络 ADB 端口 = " + target);
            line(log, "  本机 " + target + " 端口：" + (up && open ? "可连接" : "不可连接"));
            line(log, "  persist.adb.tcp.port = " + prop("persist.adb.tcp.port"));
            line(log, "  service.adb.tcp.port = " + prop("service.adb.tcp.port"));

            r.connect = connectCommands(target);
            r.ok = up && open;
            if (r.ok) {
                AdbPortResolver.invalidate();
                r.summary = statusSummary(probeStatus());
                line(log, authNote);
                line(log, "请在电脑执行：\n" + r.connect);
            } else {
                r.summary = "ADB 未开启（模拟器，端口 " + target + "）\n"
                        + "服务 " + (adbd.isEmpty() ? "未知" : adbd) + "，端口不可连接\n"
                        + (propOk
                        ? "模拟器环境：已跳过 USB 配置与 adbd 重启，请确认模拟器网络 ADB 设置。"
                        : "模拟器未接受 TCP 端口属性写入，请检查模拟器网络 ADB 设置。");
            }
            AdbPortResolver.invalidate();
            r.log = log.toString();
            return r;
        }

        line(log, "【1】写入 ADB 属性");
        boolean propOk = true;
        propOk &= setProp("persist.adb.tcp.port", String.valueOf(target), log);
        propOk &= setProp("service.adb.tcp.port", String.valueOf(target), log);
        propOk &= setProp("persist.sys.usb.config", "adb", log);
        propOk &= setProp("sys.usb.config", "adb", log);

        Res start = exec(SETPROP, "ctl.start", "adbd");
        line(log, "  请求启动 adbd（ctl.start）"
                + (start.out.isEmpty() ? "" : "：" + start.out));

        boolean up = waitReady(target, log, quick ? 2500 : 5000);

        if (!up && !quick) {
            line(log, "【2】服务未就绪，尝试重启 adbd（ctl.restart）");
            exec(SETPROP, "ctl.restart", "adbd");
            up = waitReady(target, log, 5000);
        }

        if (!up) {
            line(log, "【3】尝试切换 USB 功能（svc usb setFunctions adb）");
            Res svc = exec("/system/bin/svc", "usb", "setFunctions", "adb");
            if (!svc.out.isEmpty()) {
                line(log, "  svc：" + svc.out);
            }
            up = waitReady(target, log, quick ? 1500 : 4000);
        }

        String adbd = prop("init.svc.adbd");
        boolean open = portOpen(target);

        line(log, "");
        line(log, "【结果】");
        line(log, "  init.svc.adbd = " + (adbd.isEmpty() ? "(空)" : adbd));
        line(log, "  persist.adb.tcp.port = " + prop("persist.adb.tcp.port"));
        line(log, "  service.adb.tcp.port = " + prop("service.adb.tcp.port"));
        line(log, "  persist.sys.usb.config = " + prop("persist.sys.usb.config"));
        line(log, "  sys.usb.config = " + prop("sys.usb.config"));
        line(log, "  本机 " + target + " 端口：" + (open ? "可连接" : "不可连接"));

        r.connect = connectCommands(target);
        if (up && open) {
            r.ok = true;
            AdbPortResolver.invalidate();
            r.summary = statusSummary(probeStatus());
            line(log, "");
            line(log, authNote);
            line(log, "请在电脑执行：\n" + r.connect);
        } else {
            r.ok = false;
            r.summary = "ADB 未开启（端口 " + target + "）\n"
                    + "服务 " + (adbd.isEmpty() ? "未知" : adbd) + "，端口不可连接\n"
                    + (propOk
                    ? "属性已写入但服务未就绪，请重启投影仪后再打开本应用。"
                    : "系统拒绝了属性写入，请点『打开开发者选项』手动开启 ADB 调试。");
        }

        AdbPortResolver.invalidate();
        r.log = log.toString();
        return r;
    }

    /**
     * 重启 Android 框架（zygote），让系统重新读取 ADB 配置。
     *
     * ro.adb.secure=1 的极米固件把授权交给 UsbDebuggingManager；框架在重新初始化时
     * 才会按 persist.sys.usb.config=adb 打开 ADB 状态，并自动放行有效的 ADB 密钥。
     * 普通 Android 固件此时会弹出『允许 USB 调试』对话框。
     * 注意：重启框架会关闭所有应用，调用后本进程可能被结束。
     */
    public static Report requestFrameworkRestart() {
        synchronized (OP_LOCK) {
            Report r = new Report();
            StringBuilder log = new StringBuilder();
            int port = AdbPortResolver.targetPort();
            r.port = port;
            r.emulator = isEmulator();
            line(log, "【重启 Android 框架以完成 ADB 授权】");

            String adbd = prop("init.svc.adbd");
            String usb = prop("persist.sys.usb.config");
            String secure = prop("ro.adb.secure");
            line(log, "init.svc.adbd = " + (adbd.isEmpty() ? "(空)" : adbd));
            line(log, "persist.sys.usb.config = " + (usb.isEmpty() ? "(空)" : usb));
            line(log, "ro.adb.secure = " + (secure.isEmpty() ? "(空)" : secure));
            line(log, "当前网络 ADB 端口 = " + port);
            line(log, "SELinux：" + safe("/system/bin/getenforce"));

            if ("0".equals(secure)) {
                r.ok = false;
                r.summary = "此固件 ro.adb.secure=0，没有授权确认环节\n直接执行 adb connect 投影仪IP:"
                        + port + " 即可";
                line(log, "无需授权，未重启框架。");
                r.log = log.toString();
                return r;
            }

            boolean ready = "running".equals(adbd) && usb.indexOf("adb") >= 0;
            if (!ready) {
                r.ok = false;
                r.summary = "ADB 服务或 USB 配置未就绪\n请先点『一键开启网络 ADB』并等待成功后再试";
                r.log = log.toString();
                return r;
            }

            if (!"running".equals(prop("init.svc.zygote"))) {
                r.ok = false;
                r.summary = "未确认 zygote 正在运行，已取消重启";
                r.log = log.toString();
                return r;
            }

            // 尽力同步框架的 ADB 状态设置；普通应用通常没有 WRITE_SECURE_SETTINGS，失败属正常。
            Res st = exec("/system/bin/settings", "put", "global", "adb_enabled", "1");
            line(log, "尝试 settings put global adb_enabled 1 → exit=" + st.code
                    + (st.out.isEmpty() ? "" : "：" + st.out));

            Res rr = exec(SETPROP, "ctl.restart", "zygote");
            line(log, "已提交重启请求（ctl.restart zygote）"
                    + (rr.out.isEmpty() ? "" : "：" + rr.out));

            if (rr.code != 0) {
                r.ok = false;
                r.summary = "重启请求失败，系统可能限制了 ctl.restart\n"
                        + (rr.out.isEmpty() ? "请查看上方日志" : rr.out);
                r.log = log.toString();
                return r;
            }

            r.ok = true;
            r.summary = "已请求重启 Android 框架\n"
                    + "所有应用会短暂关闭；等待回到桌面后重新打开本应用开启 ADB\n"
                    + "然后电脑重新 adb connect 投影仪IP:" + port
                    + "，确认变为 device（极米固件会自动放行，无需点允许）";
            r.log = log.toString();
            return r;
        }
    }

    public static Report check() {
        Report r = new Report();
        StringBuilder log = new StringBuilder();

        AdbPortResolver.invalidate();
        Status st = probeStatus();
        r.port = st.port;
        r.emulator = st.emulator;

        String adbd = prop("init.svc.adbd");
        List<String> ips = lanIps();
        r.ok = st.reachable;

        line(log, "机型：" + prop("ro.product.model")
                + "　Android " + prop("ro.build.version.release")
                + "（SDK " + prop("ro.build.version.sdk") + "）");
        line(log, "环境：" + (st.emulator ? "模拟器" : "设备"));
        line(log, "网络 ADB 端口：" + st.port + (st.customPort ? "（自定义）" : ""));
        line(log, "init.svc.adbd = " + (adbd.isEmpty() ? "(空)" : adbd));
        line(log, "persist.adb.tcp.port = " + prop("persist.adb.tcp.port"));
        line(log, "service.adb.tcp.port = " + prop("service.adb.tcp.port"));
        line(log, "persist.sys.usb.config = " + prop("persist.sys.usb.config"));
        line(log, "sys.usb.config = " + prop("sys.usb.config"));
        line(log, "SELinux：" + safe("/system/bin/getenforce"));
        line(log, "本机 " + st.port + " 端口：" + (st.portOpen ? "可连接" : "不可连接"));
        line(log, "本机 ADB 探测：" + (st.localReady ? "可直接使用"
                : (st.localAuthRequired ? "需要授权" : "不可用")));
        line(log, "已连接客户端：" + (st.clientsReadable
                ? String.valueOf(st.clientCount) : "读取受限"));
        line(log, "本机 IP：" + (ips.isEmpty() ? "未获取" : join(ips)));

        r.connect = connectCommands(st.port);

        if (st.reachable) {
            String authNote = "0".equals(prop("ro.adb.secure"))
                    ? "授权：ro.adb.secure=0，无需确认"
                    : ("1".equals(prop("ro.adb.secure"))
                    ? "授权：ro.adb.secure=1，需要重启框架自动放行（点『自动授权』）"
                    : "授权：ro.adb.secure 未设置");
            r.summary = statusSummary(st);
        } else {
            r.summary = statusSummary(st);
        }

        r.log = log.toString();
        return r;
    }

    public static void saveReport(Context context, Report r) {
        try {
            File dir = context.getExternalFilesDir(null);
            if (dir == null) {
                return;
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(new File(dir, "last-result.txt"));
                out.write((r.summary + "\n\n" + r.log).getBytes("UTF-8"));
            } finally {
                if (out != null) {
                    out.close();
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static Report disable() {
        synchronized (OP_LOCK) {
            Report r = new Report();
            StringBuilder log = new StringBuilder();

            AdbPortResolver.invalidate();
            Status st = probeStatus();
            r.port = st.port;
            r.emulator = st.emulator;

            line(log, "【关闭网络 ADB】");
            line(log, "环境：" + (st.emulator ? "模拟器" : "设备")
                    + "　端口：" + st.port + (st.customPort ? "（自定义）" : ""));

            if (st.emulator) {
                if (st.reachable) {
                    r.ok = false;
                    r.protectedByEmulator = true;
                    r.summary = "模拟器环境：检测到网络 ADB（端口 " + st.port
                            + "）可能由模拟器/主机管理\n已阻止关闭以免断开连接，请在模拟器自身设置中关闭";
                    line(log, "端口可达，未执行停止/属性修改。");
                } else {
                    r.ok = true;
                    r.summary = statusSummary(st);
                    line(log, "端口不可达，无需关闭。");
                }
                r.log = log.toString();
                return r;
            }

            line(log, "只关闭网络端口，不修改 USB 配置（避免影响 U 盘）。");
            setProp("persist.adb.tcp.port", "-1", log);
            setProp("service.adb.tcp.port", "-1", log);
            exec(SETPROP, "ctl.stop", "adbd");
            line(log, "已请求停止 adbd（ctl.stop）");

            try {
                Thread.sleep(900);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            boolean open = portOpen(st.port);
            String adbd = prop("init.svc.adbd");
            line(log, "init.svc.adbd = " + (adbd.isEmpty() ? "(空)" : adbd));
            line(log, "本机 " + st.port + " 端口：" + (open ? "仍可连接" : "已关闭"));

            r.ok = !open;
            if (r.ok) {
                AdbPortResolver.invalidate();
                r.summary = statusSummary(probeStatus());
            } else {
                r.summary = "已写入关闭配置，但端口 " + st.port
                        + " 仍可连接\n可能被系统服务重新拉起，请重启投影仪";
            }
            r.log = log.toString();
            AdbPortResolver.invalidate();
            return r;
        }
    }
}
