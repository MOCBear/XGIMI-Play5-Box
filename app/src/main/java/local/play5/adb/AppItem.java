package local.play5.adb;

import android.graphics.drawable.Drawable;

/** 软件管理列表项。 */
public final class AppItem {
    public final String packageName;
    public final String label;
    public final String versionName;
    public final boolean systemApp;
    public final Drawable icon;

    public AppItem(String packageName, String label, String versionName,
                   boolean systemApp, Drawable icon) {
        this.packageName = packageName;
        this.label = label;
        this.versionName = versionName == null ? "" : versionName;
        this.systemApp = systemApp;
        this.icon = icon;
    }
}
