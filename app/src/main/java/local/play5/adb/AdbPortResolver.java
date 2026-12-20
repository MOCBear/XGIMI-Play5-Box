package local.play5.adb;

import android.os.Process;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 自动发现本机网络 ADB 端口。
 *
 * 端口优先级：service.adb.tcp.port / persist.adb.tcp.port -> 默认 5555 -> 本机监听端口
 * （优先 shell/root 身份）中通过 ADB 握手确认的端口。结果短时间缓存，避免频繁探测。
 */
public final class AdbPortResolver {

    public static final int DEFAULT_PORT = 5555;
    private static final long CACHE_MS = 2000L;

    public static final class Resolution {
        public final int activePort;
        public final int targetPort;
        public final int configuredPort;
        public final LocalAdbClient.ProbeResult probe;
        public final List<Integer> candidates;

        Resolution(int activePort, int targetPort, int configuredPort,
                   LocalAdbClient.ProbeResult probe, List<Integer> candidates) {
            this.activePort = activePort;
            this.targetPort = targetPort;
            this.configuredPort = configuredPort;
            this.probe = probe;
            this.candidates = candidates;
        }
    }

    private static final Object LOCK = new Object();
    private static Resolution cached;
    private static long cachedAt;

    private AdbPortResolver() {
    }

    public static Resolution resolve() {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            if (cached != null && now - cachedAt < CACHE_MS) {
                return cached;
            }
            Resolution r = compute();
            cached = r;
            cachedAt = now;
            return r;
        }
    }

    public static void invalidate() {
        synchronized (LOCK) {
            cached = null;
            cachedAt = 0L;
        }
    }

    public static int activePort() {
        return resolve().activePort;
    }

    public static int targetPort() {
        return resolve().targetPort;
    }

    public static int configuredPort() {
        return resolve().configuredPort;
    }

    private static Resolution compute() {
        int service = parsePort(AdbEngine.prop("service.adb.tcp.port"));
        int persist = parsePort(AdbEngine.prop("persist.adb.tcp.port"));
        int configured = service > 0 ? service : (persist > 0 ? persist : DEFAULT_PORT);

        LinkedHashSet<Integer> candidates = new LinkedHashSet<Integer>();
        if (service > 0) {
            candidates.add(service);
        }
        if (persist > 0) {
            candidates.add(persist);
        }
        candidates.add(DEFAULT_PORT);

        int active = -1;
        LocalAdbClient.ProbeResult probe = LocalAdbClient.ProbeResult.UNAVAILABLE;
        for (Integer port : candidates) {
            LocalAdbClient.ProbeResult r = LocalAdbClient.probe(port);
            if (r != LocalAdbClient.ProbeResult.UNAVAILABLE) {
                active = port;
                probe = r;
                break;
            }
        }

        if (active < 0) {
            // 属性没有给出真实端口时，扫描本机监听端口，靠 ADB 握手确认。
            AdbConnections.Snapshot snapshot =
                    AdbConnections.readSnapshot(Collections.<Integer>emptySet());
            if (snapshot.readable && !snapshot.listenPorts.isEmpty()) {
                int myUid = Process.myUid();
                List<Integer> preferred = new ArrayList<Integer>();
                List<Integer> others = new ArrayList<Integer>();
                for (Map.Entry<Integer, Integer> e : snapshot.listenPorts.entrySet()) {
                    int port = e.getKey();
                    int uid = e.getValue();
                    if (uid == myUid) {
                        continue;
                    }
                    if (candidates.contains(port)) {
                        continue;
                    }
                    if (uid == 0 || uid == 2000) {
                        preferred.add(port);
                    } else {
                        others.add(port);
                    }
                }
                Comparator<Integer> byPort = new Comparator<Integer>() {
                    @Override
                    public int compare(Integer a, Integer b) {
                        return Integer.compare(a, b);
                    }
                };
                Collections.sort(preferred, byPort);
                Collections.sort(others, byPort);
                List<Integer> scan = new ArrayList<Integer>(preferred);
                if (scan.isEmpty()) {
                    scan.addAll(others);
                }
                int limit = Math.min(scan.size(), 12);
                for (int i = 0; i < limit; i++) {
                    int port = scan.get(i);
                    candidates.add(port);
                    LocalAdbClient.ProbeResult r = LocalAdbClient.probe(port);
                    if (r != LocalAdbClient.ProbeResult.UNAVAILABLE) {
                        active = port;
                        probe = r;
                        break;
                    }
                }
            }
        }

        int target = active > 0 ? active : configured;
        return new Resolution(active, target, configured, probe,
                new ArrayList<Integer>(candidates));
    }

    private static int parsePort(String value) {
        if (value == null) {
            return -1;
        }
        try {
            int p = Integer.parseInt(value.trim());
            if (p > 0 && p <= 65535) {
                return p;
            }
        } catch (Exception ignored) {
        }
        return -1;
    }
}
