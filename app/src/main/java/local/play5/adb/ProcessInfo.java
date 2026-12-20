package local.play5.adb;

/** 单个运行中进程的监控数据。 */
public final class ProcessInfo {
    public final int pid;
    public final int uid;
    public final long rssKb;
    public final String name;
    public final String label;
    /** 相对总 CPU 容量的百分比（0–100）；-1 表示本次尚无对比样本。 */
    public final double cpuPercent;

    public ProcessInfo(int pid, int uid, long rssKb, String name, String label,
                       double cpuPercent) {
        this.pid = pid;
        this.uid = uid;
        this.rssKb = rssKb;
        this.name = name == null ? "" : name;
        this.label = label == null || label.isEmpty() ? this.name : label;
        this.cpuPercent = cpuPercent;
    }
}
