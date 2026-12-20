package local.play5.adb;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.InetAddress;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 读取本机 TCP 连接表：ADB 监听端口与 ESTABLISHED 客户端。
 *
 * 优先 `/proc/net/tcp(6)`；普通应用读不到时回退 `netstat/ss`。所有解析都按端口集合工作，
 * 不假设网络 ADB 一定在 5555。
 */
public final class AdbConnections {

    public static final class Snapshot {
        public boolean readable;
        /** 本机监听端口 -> socket uid（-1 表示来自 netstat/ss 回退，无法取得 uid）。 */
        public final Map<Integer, Integer> listenPorts = new LinkedHashMap<Integer, Integer>();
        public final Set<String> clients = new LinkedHashSet<String>();
    }

    private AdbConnections() {
    }

    public static Snapshot readSnapshot(Set<Integer> clientPorts) {
        Snapshot snapshot = new Snapshot();
        boolean anyReadable = false;
        String[] paths = {"/proc/net/tcp", "/proc/net/tcp6"};
        for (String path : paths) {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) {
                continue;
            }
            BufferedReader br = null;
            try {
                br = new BufferedReader(new FileReader(f));
                String line;
                boolean header = true;
                while ((line = br.readLine()) != null) {
                    if (header) {
                        header = false;
                        continue;
                    }
                    String[] p = line.trim().split("\\s+");
                    if (p.length < 4) {
                        continue;
                    }
                    int localPort = portOfHex(p[1]);
                    if (localPort <= 0) {
                        continue;
                    }
                    int state = parseHex(p[3]);
                    int uid = p.length > 7 ? parseDec(p[7]) : -1;
                    if (state == 0x0A) { // LISTEN
                        snapshot.listenPorts.put(localPort, uid);
                    } else if (state == 0x01 && clientPorts != null
                            && clientPorts.contains(localPort)) {
                        // ESTABLISHED
                        String remote = remoteAddress(p[2]);
                        if (remote != null) {
                            snapshot.clients.add(remote);
                        }
                    }
                }
                anyReadable = true;
            } catch (Exception ignored) {
            } finally {
                if (br != null) {
                    try {
                        br.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        if (anyReadable) {
            snapshot.readable = true;
            return snapshot;
        }

        Set<Integer> ports = clientPorts == null
                ? Collections.<Integer>emptySet() : clientPorts;
        AdbEngine.Res ns = AdbEngine.exec("/system/bin/netstat", "-tn");
        if (ns.code == 0 && !ns.out.isEmpty()) {
            parseNetstat(ns.out, ports, snapshot);
            snapshot.readable = true;
            return snapshot;
        }
        AdbEngine.Res ss = AdbEngine.exec("/system/bin/ss", "-tn");
        if (ss.code == 0 && !ss.out.isEmpty()) {
            parseNetstat(ss.out, ports, snapshot);
            snapshot.readable = true;
            return snapshot;
        }
        return snapshot;
    }

    private static void parseNetstat(String out, Set<Integer> clientPorts,
                                     Snapshot snapshot) {
        for (String line : out.split("\n")) {
            String upper = line.toUpperCase();
            boolean listen = upper.contains("LISTEN");
            boolean established = upper.contains("ESTAB");
            if (!listen && !established) {
                continue;
            }
            String[] p = line.trim().split("\\s+");
            if (p.length < 4) {
                continue;
            }
            int localPort = -1;
            String remote = null;
            for (int i = 0; i < p.length; i++) {
                int port = portOfDec(p[i]);
                if (port <= 0) {
                    continue;
                }
                if (listen) {
                    localPort = port;
                    break;
                }
                if (established && clientPorts.contains(port)) {
                    localPort = port;
                    if (i + 1 < p.length) {
                        remote = p[i + 1];
                    }
                    break;
                }
            }
            if (localPort <= 0) {
                continue;
            }
            if (listen) {
                snapshot.listenPorts.put(localPort, -1);
            } else if (remote != null && !remote.isEmpty()
                    && !remote.startsWith("0.0.0.0") && !remote.startsWith(":::")) {
                snapshot.clients.add(remote);
            }
        }
    }

    private static int portOfHex(String address) {
        String port = portText(address);
        return port == null ? -1 : parseHex(port);
    }

    private static int portOfDec(String address) {
        String port = portText(address);
        if (port == null) {
            return -1;
        }
        try {
            int p = Integer.parseInt(port, 10);
            return (p > 0 && p <= 65535) ? p : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String portText(String address) {
        if (address == null) {
            return null;
        }
        String s = address.trim();
        int colon = s.lastIndexOf(':');
        if (colon < 0 || colon == s.length() - 1) {
            return null;
        }
        return s.substring(colon + 1);
    }

    private static String remoteAddress(String encoded) {
        int ri = encoded.lastIndexOf(':');
        if (ri <= 0 || ri == encoded.length() - 1) {
            return null;
        }
        String remoteHex = encoded.substring(0, ri);
        String ip = remoteHex.length() == 8
                ? decodeV4(remoteHex) : decodeV6(remoteHex);
        int rport = parseHex(encoded.substring(ri + 1));
        return (ip == null ? remoteHex : ip) + ":" + rport;
    }

    private static int parseHex(String s) {
        try {
            return Integer.parseInt(s, 16);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int parseDec(String s) {
        try {
            return Integer.parseInt(s, 10);
        } catch (Exception e) {
            return -1;
        }
    }

    private static String decodeV4(String hex) {
        if (hex.length() != 8) {
            return null;
        }
        try {
            long v = Long.parseLong(hex, 16);
            return ((v) & 0xFF) + "." + ((v >> 8) & 0xFF) + "."
                    + ((v >> 16) & 0xFF) + "." + ((v >> 24) & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }

    private static String decodeV6(String hex) {
        if (hex.length() != 32) {
            return null;
        }
        try {
            byte[] b = new byte[16];
            for (int w = 0; w < 4; w++) {
                for (int i = 0; i < 4; i++) {
                    int idx = w * 8 + (3 - i) * 2;
                    b[w * 4 + i] = (byte) Integer.parseInt(
                            hex.substring(idx, idx + 2), 16);
                }
            }
            return InetAddress.getByAddress(b).getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }
}
