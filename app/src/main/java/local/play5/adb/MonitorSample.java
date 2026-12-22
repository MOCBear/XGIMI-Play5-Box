package local.play5.adb;

import java.util.ArrayList;
import java.util.List;

/** 一次系统监控采样的结果。 */
public final class MonitorSample {

    public static final class Core {
        public int index;
        /** 0–100；-1 表示首次采样、暂无差值。 */
        public double percent = -1.0;
        /** MHz；-1 表示读不到。 */
        public int freqMHz = -1;
    }

    public long memTotalKb;
    public long memAvailableKb;
    public long memFreeKb;
    public long swapTotalKb;
    public long swapFreeKb;

    public long storageTotalBytes;
    public long storageAvailableBytes;
    public boolean storageCategoriesAvailable;
    public long storageAppsBytes;
    public long storageAppDataBytes;
    public long storageImagesBytes;
    public long storageVideosBytes;
    public long storageAudioBytes;
    public long storageDownloadsBytes;

    public double cpuPercent = -1.0;
    public final List<Core> cores = new ArrayList<Core>();

    public final List<ProcessInfo> processes = new ArrayList<ProcessInfo>();
    /** netstats 命令成功解析到过 UID 数据；无记录的 UID 显示 0 B，否则显示 —。 */
    public boolean networkStatsAvailable;

    public boolean adbAvailable;
    public boolean adbAuthRequired;
    public String adbMessage = "";

    public boolean acOnline;
    public boolean usbOnline;
    public boolean batteryPresent;
    public int batteryCapacity = -1;
    public boolean powerMwAvailable;
    public double powerMw;

    /** CPU 相对能耗（估算），等于总 CPU 使用率。 */
    public double cpuEnergyPercent = -1.0;
    public String topProcess = "";
}
