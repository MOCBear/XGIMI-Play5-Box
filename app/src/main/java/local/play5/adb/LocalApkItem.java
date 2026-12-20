package local.play5.adb;

/** 本地存储中的 APK 文件。 */
public final class LocalApkItem {
    public final String name;
    public final String path;
    public final long sizeBytes;
    public final long modifiedSeconds;

    public LocalApkItem(String name, String path, long sizeBytes, long modifiedSeconds) {
        this.name = name;
        this.path = path;
        this.sizeBytes = sizeBytes;
        this.modifiedSeconds = modifiedSeconds;
    }
}
