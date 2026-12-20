package local.play5.adb;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 最小本地 ADB 客户端：连接本机实际网络 ADB 端口（由 AdbPortResolver 自动发现，默认 5555），
 * 以 shell 身份执行命令。
 * 支持普通命令、带超时的命令，以及向 shell 标准输入流式写入二进制数据（用于 pm install）。
 * 支持 ro.adb.secure=0 的固件；收到 AUTH 时明确报错，不做密钥认证。
 */
public final class LocalAdbClient {

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int VERSION = 0x01000000;
    private static final int MAX_DATA = 256 * 1024;
    private static final int MAX_OUTPUT = 2 * 1024 * 1024;

    public enum ProbeResult {
        READY, AUTH_REQUIRED, UNAVAILABLE
    }

    private final int fixedPort;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private int nextId = 1;
    private int remoteMaxData = 4096;

    public LocalAdbClient() {
        this(0);
    }

    public LocalAdbClient(int port) {
        this.fixedPort = (port > 0 && port <= 65535) ? port : 0;
    }

    public synchronized boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    /**
     * 只读探测端口上是否有 ADB 服务：不保留连接，不执行命令，不写日志。
     */
    public static ProbeResult probe(int port) {
        if (port <= 0 || port > 65535) {
            return ProbeResult.UNAVAILABLE;
        }
        ProbeResult first = probeHost("127.0.0.1", port);
        if (first != ProbeResult.UNAVAILABLE) {
            return first;
        }
        return probeHost("::1", port);
    }

    private static ProbeResult probeHost(String host, int port) {
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(host, port), 700);
            s.setSoTimeout(1000);
            s.setTcpNoDelay(true);
            InputStream i = new BufferedInputStream(s.getInputStream());
            OutputStream o = new BufferedOutputStream(s.getOutputStream());
            writePacket(o, A_CNXN, VERSION, MAX_DATA,
                    "host::\0".getBytes(StandardCharsets.UTF_8));
            o.flush();
            Packet p = readPacket(i);
            if (p.cmd == A_CNXN) {
                return ProbeResult.READY;
            }
            if (p.cmd == A_AUTH) {
                return ProbeResult.AUTH_REQUIRED;
            }
            return ProbeResult.UNAVAILABLE;
        } catch (Exception e) {
            return ProbeResult.UNAVAILABLE;
        } finally {
            closeQuiet(s);
        }
    }

    private int resolvePort() {
        if (fixedPort > 0) {
            return fixedPort;
        }
        int port = AdbPortResolver.activePort();
        if (port <= 0) {
            port = AdbPortResolver.targetPort();
        }
        return port;
    }

    public synchronized void connect() throws IOException {
        int port = resolvePort();
        IOException last = connectToPort(port);
        if (last != null && fixedPort == 0) {
            // 端口可能在运行期间被切换，缓存失效后按新端口再试一次。
            AdbPortResolver.invalidate();
            int next = resolvePort();
            if (next != port) {
                last = connectToPort(next);
            }
        }
        if (last != null) {
            close();
            throw last;
        }
    }

    private IOException connectToPort(int port) {
        close();
        IOException last = null;
        String[] hosts = {"127.0.0.1", "::1"};
        for (int h = 0; h < hosts.length; h++) {
            Socket s = null;
            try {
                s = new Socket();
                s.connect(new InetSocketAddress(hosts[h], port), 1500);
                s.setSoTimeout(4000);
                s.setTcpNoDelay(true);
                InputStream i = new BufferedInputStream(s.getInputStream());
                OutputStream o = new BufferedOutputStream(s.getOutputStream());
                writePacket(o, A_CNXN, VERSION, MAX_DATA,
                        "host::\0".getBytes(StandardCharsets.UTF_8));
                o.flush();
                while (true) {
                    Packet p = readPacket(i);
                    if (p.cmd == A_CNXN) {
                        socket = s;
                        in = i;
                        out = o;
                        nextId = 1;
                        remoteMaxData = (p.arg1 >= 1024 && p.arg1 <= 4 * 1024 * 1024)
                                ? p.arg1 : 4096;
                        return null;
                    }
                    if (p.cmd == A_AUTH) {
                        closeQuiet(s);
                        return new IOException("ADB 需要授权（ro.adb.secure=1）");
                    }
                }
            } catch (IOException e) {
                closeQuiet(s);
                last = e;
                if (e.getMessage() != null && e.getMessage().contains("授权")) {
                    return e;
                }
            }
        }
        close();
        return last == null ? new IOException("本地 ADB 连接失败") : last;
    }

    public synchronized String exec(String command) throws IOException {
        return exec(command, 4000);
    }

    public synchronized String exec(String command, int timeoutMs) throws IOException {
        if (!isConnected()) {
            throw new IOException("本地 ADB 未连接");
        }
        final int local = nextId++;
        final String service = "shell:" + command + "\0";
        int remote = 0;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int oldTimeout = socket.getSoTimeout();
        socket.setSoTimeout(Math.max(1000, timeoutMs));
        try {
            writePacket(out, A_OPEN, local, 0, service.getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (true) {
                Packet p = readPacket(in);
                if (p.cmd == A_AUTH) {
                    throw new IOException("ADB 需要授权");
                }
                if (p.cmd == A_OKAY) {
                    if (p.arg1 == local) {
                        remote = p.arg0;
                    }
                } else if (p.cmd == A_WRTE) {
                    if (p.arg1 == local) {
                        if (p.data != null && p.data.length > 0) {
                            if (data.size() + p.data.length > MAX_OUTPUT) {
                                throw new IOException("本地 ADB 输出过大");
                            }
                            data.write(p.data);
                        }
                        writePacket(out, A_OKAY, local, remote, null);
                        out.flush();
                    }
                } else if (p.cmd == A_CLSE) {
                    if (p.arg1 == local) {
                        writePacket(out, A_CLSE, local, remote, null);
                        out.flush();
                        break;
                    }
                }
            }
            return new String(data.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            close();
            throw e;
        } finally {
            if (socket != null) {
                try {
                    socket.setSoTimeout(oldTimeout);
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 向 shell 命令的标准输入流式写入 file 内容，然后等待命令结束并返回输出。
     * 用于把上传的 APK 写入 /data/local/tmp 后执行 pm install。
     */
    public synchronized String execWithInput(String command, File file, int timeoutMs)
            throws IOException {
        if (!isConnected()) {
            throw new IOException("本地 ADB 未连接");
        }
        final int local = nextId++;
        final String service = "shell:" + command + "\0";
        int remote = 0;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int oldTimeout = socket.getSoTimeout();
        socket.setSoTimeout(Math.max(1000, timeoutMs));
        try {
            writePacket(out, A_OPEN, local, 0, service.getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (true) {
                Packet p = readPacket(in);
                if (p.cmd == A_AUTH) {
                    throw new IOException("ADB 需要授权");
                }
                if (p.cmd == A_CLSE && p.arg1 == local) {
                    throw new IOException("ADB 无法打开 shell 流");
                }
                if (p.cmd == A_OKAY && p.arg1 == local) {
                    remote = p.arg0;
                    break;
                }
                if (p.cmd == A_WRTE && p.arg1 == local) {
                    appendOutput(data, p.data);
                    writePacket(out, A_OKAY, local, remote, null);
                    out.flush();
                }
            }

            int chunk = Math.min(Math.max(remoteMaxData, 1024), MAX_DATA);
            byte[] buf = new byte[chunk];
            FileInputStream fin = new FileInputStream(file);
            try {
                int n;
                while ((n = fin.read(buf)) != -1) {
                    if (n == 0) {
                        continue;
                    }
                    byte[] send = n == buf.length ? buf : Arrays.copyOf(buf, n);
                    writePacket(out, A_WRTE, local, remote, send);
                    out.flush();
                    while (true) {
                        Packet p = readPacket(in);
                        if (p.cmd == A_AUTH) {
                            throw new IOException("ADB 需要授权");
                        }
                        if (p.cmd == A_OKAY && p.arg1 == local) {
                            break;
                        }
                        if (p.cmd == A_WRTE && p.arg1 == local) {
                            appendOutput(data, p.data);
                            writePacket(out, A_OKAY, local, remote, null);
                            out.flush();
                        } else if (p.cmd == A_CLSE && p.arg1 == local) {
                            throw new IOException("ADB 流提前关闭");
                        }
                    }
                }
            } finally {
                try {
                    fin.close();
                } catch (Exception ignored) {
                }
            }

            writePacket(out, A_CLSE, local, remote, null);
            out.flush();
            while (true) {
                Packet p = readPacket(in);
                if (p.cmd == A_AUTH) {
                    throw new IOException("ADB 需要授权");
                }
                if (p.cmd == A_CLSE && p.arg1 == local) {
                    break;
                }
                if (p.cmd == A_WRTE && p.arg1 == local) {
                    appendOutput(data, p.data);
                    writePacket(out, A_OKAY, local, remote, null);
                    out.flush();
                }
            }
            return new String(data.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            close();
            throw e;
        } finally {
            if (socket != null) {
                try {
                    socket.setSoTimeout(oldTimeout);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void appendOutput(ByteArrayOutputStream data, byte[] chunk) throws IOException {
        if (chunk == null || chunk.length == 0) {
            return;
        }
        if (data.size() + chunk.length > MAX_OUTPUT) {
            throw new IOException("本地 ADB 输出过大");
        }
        data.write(chunk);
    }

    public synchronized void close() {
        closeQuiet(socket);
        socket = null;
        in = null;
        out = null;
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static final class Packet {
        int cmd;
        int arg0;
        int arg1;
        byte[] data;
    }

    private static Packet readPacket(InputStream in) throws IOException {
        byte[] header = new byte[24];
        readFully(in, header);
        Packet p = new Packet();
        p.cmd = readInt(header, 0);
        p.arg0 = readInt(header, 4);
        p.arg1 = readInt(header, 8);
        int len = readInt(header, 12);
        readInt(header, 16); // checksum (未强制校验)
        int magic = readInt(header, 20);
        if (magic != (p.cmd ^ 0xffffffff)) {
            throw new IOException("ADB 协议包格式错误");
        }
        if (len < 0 || len > 2 * 1024 * 1024) {
            throw new IOException("ADB 数据包过大");
        }
        p.data = new byte[len];
        readFully(in, p.data);
        return p;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) {
                throw new IOException("ADB 连接已关闭");
            }
            off += n;
        }
    }

    private static void writePacket(OutputStream out, int cmd, int arg0, int arg1,
                                    byte[] data) throws IOException {
        int len = data == null ? 0 : data.length;
        int check = 0;
        if (data != null) {
            for (int i = 0; i < data.length; i++) {
                check += (data[i] & 0xff);
            }
        }
        writeInt(out, cmd);
        writeInt(out, arg0);
        writeInt(out, arg1);
        writeInt(out, len);
        writeInt(out, check);
        writeInt(out, cmd ^ 0xffffffff);
        if (data != null && data.length > 0) {
            out.write(data);
        }
    }

    private static void writeInt(OutputStream out, int v) throws IOException {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
        out.write((v >>> 16) & 0xff);
        out.write((v >>> 24) & 0xff);
    }

    private static int readInt(byte[] b, int off) {
        return (b[off] & 0xff)
                | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16)
                | ((b[off + 3] & 0xff) << 24);
    }
}
