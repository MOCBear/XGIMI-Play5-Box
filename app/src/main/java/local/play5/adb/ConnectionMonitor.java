package local.play5.adb;

import android.content.Context;

import java.util.HashSet;
import java.util.Set;

/**
 * 在界面可见期间轮询 ADB 服务、实际端口与客户端连接状态，只在状态变化时写日志。
 *
 * 端口可能是 5555，也可能是自定义端口；连接与探测统一使用 AdbEngine/AdbPortResolver。
 * 检测到网络 ADB 掉线时交给 AdbMaintenance 做有限次恢复。
 */
public final class ConnectionMonitor {

    private static final Object LOCK = new Object();
    private static volatile boolean running;
    private static volatile int lastClientCount = -1;
    private static volatile Context appContext;
    private static Thread thread;

    private ConnectionMonitor() {
    }

    public static void start(Context context) {
        synchronized (LOCK) {
            if (context != null && appContext == null) {
                appContext = context.getApplicationContext();
            }
            if (running) {
                return;
            }
            running = true;
            thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "connection-monitor");
            thread.setDaemon(true);
            thread.start();
        }
    }

    public static void stop() {
        synchronized (LOCK) {
            running = false;
            if (thread != null) {
                thread.interrupt();
                thread = null;
            }
        }
    }

    private static void loop() {
        Set<String> prevClients = new HashSet<String>();
        Boolean prevUp = null;
        Boolean prevListen = null;
        Boolean prevReady = null;
        Boolean prevAuth = null;
        Integer prevPort = null;
        boolean limitationLogged = false;
        boolean emulatorLogged = false;

        while (running) {
            try {
                AdbEngine.Status st = AdbEngine.probeStatus();

                if (prevUp == null || prevUp.booleanValue() != st.adbdRunning) {
                    AppLog.i("ADB 服务状态：" + (st.adbdRunning ? "运行中" : "未运行或未上报"), AppLog.CATEGORY_ADB);
                    prevUp = Boolean.valueOf(st.adbdRunning);
                }

                if (st.emulator && !emulatorLogged) {
                    AppLog.i("检测到模拟器环境：网络 ADB 已连接时直接复用，不重复修改属性", AppLog.CATEGORY_ADB);
                    emulatorLogged = true;
                }

                if (prevPort == null || prevPort.intValue() != st.port
                        || prevListen == null || prevListen.booleanValue() != st.portOpen) {
                    AppLog.i("ADB 端口 " + st.port + (st.customPort ? "（自定义）" : "")
                            + "：" + (st.portOpen ? "监听中" : "未监听"), AppLog.CATEGORY_ADB);
                    prevPort = Integer.valueOf(st.port);
                    prevListen = Boolean.valueOf(st.portOpen);
                }

                boolean ready = st.localReady;
                boolean auth = st.localAuthRequired;
                if (prevReady == null || prevReady.booleanValue() != ready
                        || prevAuth == null || prevAuth.booleanValue() != auth) {
                    String text = ready ? "本机可直接使用"
                            : (auth ? "需要授权" : "不可用");
                    AppLog.i("本机 ADB（端口 " + st.port + "）：" + text, AppLog.CATEGORY_ADB);
                    prevReady = Boolean.valueOf(ready);
                    prevAuth = Boolean.valueOf(auth);
                }

                if (st.clientsReadable) {
                    lastClientCount = st.clients.size();
                    for (String c : st.clients) {
                        if (!prevClients.contains(c)) {
                            AppLog.i("检测到 ADB 客户端连接：" + c, AppLog.CATEGORY_ADB);
                        }
                    }
                    for (String c : prevClients) {
                        if (!st.clients.contains(c)) {
                            AppLog.i("ADB 客户端断开：" + c, AppLog.CATEGORY_ADB);
                        }
                    }
                    prevClients = new HashSet<String>(st.clients);
                } else {
                    lastClientCount = -1;
                    if (!limitationLogged) {
                        AppLog.w("系统限制：无法读取 TCP 连接表，仅监测 adbd 与端口状态", AppLog.CATEGORY_ADB);
                        limitationLogged = true;
                    }
                }

                Context context = appContext;
                if (context != null) {
                    AdbMaintenance.observe(context, st);
                }
            } catch (Throwable t) {
                AppLog.w("连接监测异常：" + t, AppLog.CATEGORY_ADB);
            }

            long end = System.currentTimeMillis() + 3000L;
            while (running && System.currentTimeMillis() < end) {
                try {
                    Thread.sleep(200L);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    /** 最近一次采样到的 ESTABLISHED 客户端数量；-1 表示连接表不可读。 */
    public static int lastClientCount() {
        return lastClientCount;
    }
}
