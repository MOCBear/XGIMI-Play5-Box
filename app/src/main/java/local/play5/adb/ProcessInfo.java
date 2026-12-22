package local.play5.adb;

/** 单个运行中进程的监控数据。 */
public final class ProcessInfo {
    public final int pid;
    public final int uid;
    public final long rssKb;
    public final long pssKb;
    /** 能可靠对应到此 UID 下的包名时非空，用于打开应用详情。 */
    public final String packageName;
    public final String name;
    public final String label;
    /** 进程启动的本地时间；-1 表示未知。 */
    public final long startTimeMillis;
    /** 该 UID 开机以来累计发送/接收的字节数；-1 表示未知。 */
    public final long txBytes;
    public final long rxBytes;
    /** @see AppCategory */
    public final int appType;
    public final boolean systemApp;
    /** 相对总 CPU 容量的百分比（0–100）；-1 表示本次尚无对比样本。 */
    public final double cpuPercent;

    public ProcessInfo(int pid, int uid, long rssKb, long pssKb, String packageName,
                       String name, String label, long startTimeMillis,
                       long txBytes, long rxBytes, int appType, boolean systemApp,
                       double cpuPercent) {
        this.pid = pid;
        this.uid = uid;
        this.rssKb = rssKb;
        this.pssKb = pssKb;
        this.packageName = packageName;
        this.name = name == null ? "" : name;
        this.label = label == null || label.isEmpty() ? this.name : label;
        this.startTimeMillis = startTimeMillis;
        this.txBytes = txBytes;
        this.rxBytes = rxBytes;
        this.appType = appType;
        this.systemApp = systemApp;
        this.cpuPercent = cpuPercent;
    }
}
