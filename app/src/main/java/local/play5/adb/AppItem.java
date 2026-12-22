package local.play5.adb;

/** 软件管理列表项。 */
public final class AppItem {
    public final String packageName;
    public final String label;
    public final String versionName;
    public final boolean systemApp;

    public AppItem(String packageName, String label, String versionName,
                   boolean systemApp) {
        this.packageName = packageName;
        this.label = label;
        this.versionName = versionName == null ? "" : versionName;
        this.systemApp = systemApp;
    }
}
