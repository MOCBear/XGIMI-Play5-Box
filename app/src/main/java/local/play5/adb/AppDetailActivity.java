package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 应用详情：按类目展示信息、存储大小，并支持清除缓存/数据、强行停止、卸载。 */
public class AppDetailActivity extends Activity {

    public static final String EXTRA_PACKAGE = "local.play5.adb.APP_PACKAGE";

    private static final int STATE_CHECKING = 0;
    private static final int STATE_RUNNING = 1;
    private static final int STATE_STOPPED = 2;
    private static final int STATE_UNKNOWN = 3;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private String packageName;
    private String label;
    private PackageInfo info;
    private boolean selfApp;
    private boolean systemApp;
    private boolean busy;
    private boolean firstResume = true;
    private boolean resumed;
    private boolean stateCheckInFlight;
    private int stateGeneration;
    private int storageGeneration;
    private int runningState = STATE_CHECKING;

    private TextView statusView;
    private TextView runningView;
    private TextView sizeNoteView;
    private TextView appSizeView;
    private TextView dataSizeView;
    private TextView cacheSizeView;
    private Button btnClear;
    private Button btnClearData;
    private Button btnForceStop;
    private Button btnUninstall;

    private static final class StorageValues {
        long appBytes;
        long dataBytes;
        long cacheBytes;
        boolean available;
    }

    private final Runnable stateTicker = new Runnable() {
        @Override
        public void run() {
            refreshRunningState();
            if (resumed) {
                ui.postDelayed(this, 2000L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_app_detail);

        packageName = getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_PACKAGE);
        if (packageName == null || !packageName.matches("[A-Za-z0-9._-]+")) {
            finish();
            return;
        }

        statusView = (TextView) findViewById(R.id.app_status);
        runningView = (TextView) findViewById(R.id.detail_running_value);
        sizeNoteView = (TextView) findViewById(R.id.detail_size_note);
        appSizeView = (TextView) findViewById(R.id.detail_app_size_value);
        dataSizeView = (TextView) findViewById(R.id.detail_data_size_value);
        cacheSizeView = (TextView) findViewById(R.id.detail_cache_size_value);
        btnClear = (Button) findViewById(R.id.btn_clear_cache);
        btnClearData = (Button) findViewById(R.id.btn_clear_data);
        btnForceStop = (Button) findViewById(R.id.btn_force_stop);
        btnUninstall = (Button) findViewById(R.id.btn_uninstall);
        Button btnBack = (Button) findViewById(R.id.btn_back);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearCache();
            }
        });
        btnClearData.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClearData();
            }
        });
        btnForceStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doForceStop();
            }
        });
        btnUninstall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmUninstall();
            }
        });

        try {
            info = getPackageManager().getPackageInfo(packageName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            Toast.makeText(this, "应用不存在或已卸载", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (info.applicationInfo == null) {
            finish();
            return;
        }

        label = packageName;
        selfApp = packageName.equals(getPackageName());
        int flags = info.applicationInfo.flags;
        systemApp = (flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;

        bindFields();
        runningView.setTextColor(getResources().getColor(R.color.text_dim));
        runningView.setText(R.string.app_detail_checking);
        appSizeView.setText(R.string.app_detail_loading_size);
        dataSizeView.setText(R.string.app_detail_loading_size);
        cacheSizeView.setText(R.string.app_detail_loading_size);
        sizeNoteView.setText(R.string.app_detail_size_note_loading);

        if (selfApp) {
            setStatus(getString(R.string.app_self_restriction), R.color.text_dim);
        } else if (systemApp) {
            setStatus(getString(R.string.app_system_restriction), R.color.text_dim);
        } else {
            setStatus("", R.color.text_dim);
        }
        updateButtons();
        btnBack.requestFocus();
        AppLog.i("打开应用详情：" + packageName, AppLog.CATEGORY_INSTALL);
    }

    private void bindFields() {
        ApplicationInfo ai = info.applicationInfo;
        try {
            label = ai.loadLabel(getPackageManager()).toString();
        } catch (Exception ignored) {
        }
        final ImageView detailIcon = (ImageView) findViewById(R.id.detail_icon);
        final String pkgName = packageName;
        detailIcon.setTag(pkgName);
        Bitmap cachedIcon = AppIconCache.getCached(pkgName);
        if (cachedIcon != null) {
            detailIcon.setImageBitmap(cachedIcon);
        } else {
            detailIcon.setImageResource(android.R.drawable.sym_def_app_icon);
            AppIconCache.request(this, pkgName, new AppIconCache.Callback() {
                @Override
                public void onIconLoaded(String name, Bitmap bitmap) {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (!pkgName.equals(detailIcon.getTag())) {
                        return;
                    }
                    if (bitmap != null) {
                        detailIcon.setImageBitmap(bitmap);
                    } else {
                        detailIcon.setImageResource(android.R.drawable.sym_def_app_icon);
                    }
                }
            });
        }
        ((TextView) findViewById(R.id.detail_label)).setText(label);
        ((TextView) findViewById(R.id.detail_identity_package)).setText(packageName);

        long versionCode = Build.VERSION.SDK_INT >= 28
                ? info.getLongVersionCode() : info.versionCode;
        ((TextView) findViewById(R.id.detail_version_value)).setText(
                "v" + (info.versionName == null ? "?" : info.versionName)
                        + "（versionCode " + versionCode + "）");

        String type;
        if (selfApp) {
            type = "本应用";
        } else if (systemApp) {
            type = "系统应用";
        } else {
            type = "用户应用";
        }
        ((TextView) findViewById(R.id.detail_identity_type)).setText(type);
        ((TextView) findViewById(R.id.detail_uid_value)).setText(String.valueOf(ai.uid));

        String sdk = "targetSdk " + ai.targetSdkVersion;
        if (Build.VERSION.SDK_INT >= 24) {
            sdk += " · minSdk " + ai.minSdkVersion;
        }
        ((TextView) findViewById(R.id.detail_sdk_value)).setText(sdk);

        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        ((TextView) findViewById(R.id.detail_installed_value)).setText(
                fmt.format(new Date(info.firstInstallTime)));
        ((TextView) findViewById(R.id.detail_updated_value)).setText(
                fmt.format(new Date(info.lastUpdateTime)));
        ((TextView) findViewById(R.id.detail_apk_path_value)).setText(ai.sourceDir);

        if (selfApp) {
            btnUninstall.setText(R.string.app_uninstall_self);
        } else if (systemApp) {
            btnUninstall.setText(R.string.app_uninstall_system);
        } else {
            btnUninstall.setText(R.string.app_uninstall);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (packageName == null || info == null) {
            return;
        }
        resumed = true;
        if (firstResume) {
            firstResume = false;
        } else if (!isInstalled()) {
            finish();
            return;
        }
        ui.removeCallbacks(stateTicker);
        ui.post(stateTicker);
        refreshStorageStats();
    }

    @Override
    protected void onPause() {
        resumed = false;
        stateGeneration++;
        storageGeneration++;
        ui.removeCallbacks(stateTicker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stateGeneration++;
        storageGeneration++;
        ui.removeCallbacks(stateTicker);
        super.onDestroy();
    }

    private boolean isInstalled() {
        try {
            getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void updateButtons() {
        boolean eligibleData = !selfApp && !systemApp;
        setButtonEnabled(btnClear, !busy);
        setButtonEnabled(btnClearData, !busy && eligibleData);
        setButtonEnabled(btnForceStop, !busy && !selfApp && runningState == STATE_RUNNING);
        setButtonEnabled(btnUninstall, !busy && eligibleData);
    }

    private static void setButtonEnabled(Button button, boolean enabled) {
        button.setEnabled(enabled);
        button.setFocusable(enabled);
        button.setFocusableInTouchMode(enabled);
        button.setAlpha(enabled ? 1f : 0.42f);
    }

    private void setBusy(boolean value) {
        busy = value;
        updateButtons();
    }

    private void setStatus(String text, int colorRes) {
        statusView.setText(text);
        statusView.setTextColor(getResources().getColor(colorRes));
    }

    /* ------------------------- 运行状态 ------------------------- */

    private void refreshRunningState() {
        if (busy || stateCheckInFlight || packageName == null) {
            return;
        }
        stateCheckInFlight = true;
        final int generation = ++stateGeneration;
        final String pkg = packageName;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int state;
                try {
                    state = AdbSoftwareOps.isRunning(pkg) ? STATE_RUNNING : STATE_STOPPED;
                } catch (Exception e) {
                    state = STATE_UNKNOWN;
                }
                final int result = state;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        stateCheckInFlight = false;
                        if (generation != stateGeneration || !resumed
                                || isFinishing() || isDestroyed()) {
                            return;
                        }
                        applyRunningState(result);
                    }
                });
            }
        }, "app-running-check").start();
    }

    private void applyRunningState(int state) {
        runningState = state;
        if (state == STATE_RUNNING) {
            runningView.setText(R.string.app_detail_state_running);
            runningView.setTextColor(getResources().getColor(R.color.accent));
        } else if (state == STATE_STOPPED) {
            runningView.setText(R.string.app_detail_state_stopped);
            runningView.setTextColor(getResources().getColor(R.color.text_dim));
        } else if (state == STATE_UNKNOWN) {
            runningView.setText(R.string.app_detail_state_unknown);
            runningView.setTextColor(getResources().getColor(R.color.text_dim));
        } else {
            runningView.setText(R.string.app_detail_checking);
            runningView.setTextColor(getResources().getColor(R.color.text_dim));
        }
        updateButtons();
    }

    /* ------------------------- 存储大小 ------------------------- */

    private void refreshStorageStats() {
        if (info == null || info.applicationInfo == null) {
            return;
        }
        final int generation = ++storageGeneration;
        final String pkg = packageName;
        final int uid = info.applicationInfo.uid;
        final String sourceDir = info.applicationInfo.sourceDir;
        appSizeView.setText(R.string.app_detail_loading_size);
        dataSizeView.setText(R.string.app_detail_loading_size);
        cacheSizeView.setText(R.string.app_detail_loading_size);
        sizeNoteView.setText(R.string.app_detail_size_note_loading);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StorageValues values = loadStorageStats(pkg, uid, sourceDir);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != storageGeneration || !resumed
                                || isFinishing() || isDestroyed()) {
                            return;
                        }
                        updateStorageUi(values);
                    }
                });
            }
        }, "app-storage-stats").start();
    }

    private StorageValues loadStorageStats(String pkg, int uid, String sourceDir) {
        StorageValues values = new StorageValues();
        long fallbackApp = 0;
        try {
            if (sourceDir != null) {
                fallbackApp = new File(sourceDir).length();
            }
        } catch (Exception ignored) {
        }
        if (Build.VERSION.SDK_INT >= 26) {
            StorageStats stats = queryStorageStats(pkg, uid);
            if (stats == null) {
                try {
                    String out = AdbSoftwareOps.grantUsageStats(getPackageName());
                    AppLog.i("使用情况访问授权请求：" + oneLine(out), AppLog.CATEGORY_INSTALL);
                } catch (Exception e) {
                    AppLog.w("授予使用情况访问权限失败：" + oneLine(e.getMessage()), AppLog.CATEGORY_INSTALL);
                }
                stats = queryStorageStats(pkg, uid);
            }
            if (stats != null) {
                values.appBytes = stats.getAppBytes();
                values.dataBytes = stats.getDataBytes();
                values.cacheBytes = stats.getCacheBytes();
                values.available = true;
                return values;
            }
        }
        values.appBytes = fallbackApp;
        values.available = false;
        return values;
    }

    private StorageStats queryStorageStats(String pkg, int uid) {
        if (Build.VERSION.SDK_INT < 26) {
            return null;
        }
        try {
            StorageStatsManager manager = (StorageStatsManager)
                    getSystemService(Context.STORAGE_STATS_SERVICE);
            if (manager == null) {
                return null;
            }
            return manager.queryStatsForPackage(StorageManager.UUID_DEFAULT,
                    pkg, UserHandle.getUserHandleForUid(uid));
        } catch (Exception e) {
            return null;
        }
    }

    private void updateStorageUi(StorageValues values) {
        if (values.available) {
            appSizeView.setText(fmtBytes(values.appBytes));
            dataSizeView.setText(fmtBytes(values.dataBytes));
            cacheSizeView.setText(fmtBytes(values.cacheBytes));
            sizeNoteView.setText(R.string.app_detail_size_note_ok);
        } else {
            appSizeView.setText(values.appBytes > 0 ? fmtBytes(values.appBytes) : "—");
            dataSizeView.setText("—");
            cacheSizeView.setText("—");
            sizeNoteView.setText(values.appBytes > 0
                    ? R.string.app_detail_size_note_fallback
                    : R.string.app_detail_size_note_unavailable);
            AppLog.w("应用存储统计不可用：" + packageName, AppLog.CATEGORY_INSTALL);
        }
    }

    /* ------------------------- 操作 ------------------------- */

    private void clearCache() {
        if (busy) {
            return;
        }
        setBusy(true);
        setStatus(getString(R.string.app_detail_clearing_cache), R.color.text_dim);
        if (selfApp) {
            final boolean ok = clearDirectory(getCacheDir());
            ui.post(new Runnable() {
                @Override
                public void run() {
                    setBusy(false);
                    if (ok) {
                        setStatus(getString(R.string.app_detail_self_cache_done), R.color.accent);
                        refreshStorageStats();
                    } else {
                        setStatus(getString(R.string.app_detail_self_cache_failed), R.color.chart_other);
                    }
                    AppLog.i(ok ? "本应用缓存已清除" : "本应用缓存清除失败", AppLog.CATEGORY_INSTALL);
                }
            });
            return;
        }
        if (Build.VERSION.SDK_INT < 33) {
            setBusy(false);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.app_clear_cache)
                    .setMessage(R.string.app_detail_cache_unsupported_message)
                    .setNegativeButton(R.string.app_cancel, null)
                    .setPositiveButton(R.string.app_detail_open_app_info,
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    Intent i = new Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:" + packageName));
                                    try {
                                        startActivity(i);
                                        setStatus(getString(R.string.app_detail_cache_open_info),
                                                R.color.text_dim);
                                    } catch (Exception ex) {
                                        setStatus(getString(R.string.app_detail_adb_unavailable)
                                                + ex.getMessage(), R.color.chart_other);
                                    }
                                }
                            })
                    .show();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                boolean ok = false;
                try {
                    String out = AdbSoftwareOps.clearCache(packageName);
                    ok = AdbSoftwareOps.success(out);
                    result = ok ? getString(R.string.app_detail_cache_cleared)
                            : getString(R.string.app_detail_cache_clear_failed) + oneLine(out);
                } catch (IOException e) {
                    result = getString(R.string.app_detail_adb_unavailable) + oneLine(e.getMessage())
                            + "\n" + getString(R.string.app_detail_adb_hint);
                } catch (Exception e) {
                    result = getString(R.string.app_detail_cache_clear_failed) + oneLine(e.getMessage());
                }
                final String msg = result;
                final boolean success = ok;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        setStatus(msg, success ? R.color.accent : R.color.chart_other);
                        if (success) {
                            refreshStorageStats();
                        }
                        AppLog.i(msg.replace('\n', ' '), AppLog.CATEGORY_INSTALL);
                    }
                });
            }
        }, "app-clear-cache").start();
    }

    private void confirmClearData() {
        if (busy || selfApp || systemApp) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_clear_data) + " " + label)
                .setMessage(R.string.app_clear_data_message)
                .setNegativeButton(R.string.app_cancel, null)
                .setPositiveButton(R.string.app_clear_data_confirm,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                doClearData();
                            }
                        })
                .show();
    }

    private void doClearData() {
        if (busy || selfApp || systemApp) {
            return;
        }
        setBusy(true);
        setStatus(getString(R.string.app_detail_clearing_data), R.color.text_dim);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                boolean ok = false;
                boolean adbError = false;
                try {
                    String out = AdbSoftwareOps.clearData(packageName);
                    ok = AdbSoftwareOps.success(out);
                    result = ok ? getString(R.string.app_detail_clear_data_done)
                            : getString(R.string.app_detail_clear_data_failed) + oneLine(out);
                } catch (IOException e) {
                    adbError = true;
                    result = getString(R.string.app_detail_adb_unavailable) + oneLine(e.getMessage())
                            + "\n" + getString(R.string.app_detail_adb_hint);
                } catch (Exception e) {
                    result = getString(R.string.app_detail_clear_data_failed) + oneLine(e.getMessage());
                }
                final String msg = result;
                final boolean success = ok;
                final boolean adb = adbError;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        setStatus(msg, success ? R.color.accent : R.color.chart_other);
                        if (success) {
                            applyRunningState(STATE_STOPPED);
                            refreshStorageStats();
                        }
                        AppLog.i(msg.replace('\n', ' '), AppLog.CATEGORY_INSTALL);
                        if (adb) {
                            AppLog.w("清除数据需要本地 ADB：" + packageName, AppLog.CATEGORY_INSTALL);
                        }
                    }
                });
            }
        }, "app-clear-data").start();
    }

    private void doForceStop() {
        if (busy || selfApp || runningState != STATE_RUNNING) {
            return;
        }
        setBusy(true);
        setStatus(getString(R.string.app_detail_stopping), R.color.text_dim);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                boolean stopped = false;
                boolean adbError = false;
                try {
                    boolean stillRunning = AdbSoftwareOps.forceStop(packageName);
                    stopped = !stillRunning;
                    result = stopped ? getString(R.string.app_detail_force_stopped)
                            : getString(R.string.app_detail_force_stop_failed);
                } catch (IOException e) {
                    adbError = true;
                    result = getString(R.string.app_detail_adb_unavailable) + oneLine(e.getMessage())
                            + "\n" + getString(R.string.app_detail_adb_hint);
                } catch (Exception e) {
                    result = getString(R.string.app_detail_force_stop_failed) + "：" + oneLine(e.getMessage());
                }
                final String msg = result;
                final boolean success = stopped;
                final boolean adb = adbError;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        setStatus(msg, success ? R.color.accent : R.color.chart_other);
                        if (success) {
                            applyRunningState(STATE_STOPPED);
                        }
                        AppLog.i(msg.replace('\n', ' '), AppLog.CATEGORY_INSTALL);
                        if (adb) {
                            AppLog.w("强行停止需要本地 ADB：" + packageName, AppLog.CATEGORY_INSTALL);
                        }
                    }
                });
            }
        }, "app-force-stop").start();
    }

    private void confirmUninstall() {
        if (busy || selfApp || systemApp) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("卸载 " + label)
                .setMessage("将通过本地 ADB 卸载该应用；若本地 ADB 不可用，会打开系统卸载确认。")
                .setNegativeButton(R.string.app_cancel, null)
                .setPositiveButton("卸载", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doUninstall();
                    }
                })
                .show();
    }

    private void doUninstall() {
        if (busy || selfApp || systemApp) {
            return;
        }
        setBusy(true);
        setStatus(getString(R.string.app_detail_uninstalling), R.color.text_dim);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String out = AdbSoftwareOps.uninstall(packageName);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (AdbSoftwareOps.success(out)) {
                                setStatus("卸载成功", R.color.accent);
                                Toast.makeText(AppDetailActivity.this, "已卸载 " + label,
                                        Toast.LENGTH_SHORT).show();
                                AppLog.i("已卸载应用：" + packageName, AppLog.CATEGORY_INSTALL);
                                ui.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        finish();
                                    }
                                }, 700L);
                            } else {
                                setBusy(false);
                                String msg = getString(R.string.app_detail_uninstall_failed) + oneLine(out);
                                setStatus(msg, R.color.chart_other);
                                Toast.makeText(AppDetailActivity.this, msg,
                                        Toast.LENGTH_SHORT).show();
                                AppLog.w(msg, AppLog.CATEGORY_INSTALL);
                            }
                        }
                    });
                } catch (final IOException e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            setStatus(getString(R.string.app_detail_uninstall_fallback), R.color.text_dim);
                            Intent i = new Intent(Intent.ACTION_DELETE,
                                    Uri.parse("package:" + packageName));
                            try {
                                startActivity(i);
                            } catch (Exception ex) {
                                setStatus(getString(R.string.app_detail_uninstall_launch_failed)
                                        + ex.getMessage(), R.color.chart_other);
                                AppLog.e("无法打开系统卸载确认：" + ex.getMessage(), AppLog.CATEGORY_INSTALL);
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            setStatus(getString(R.string.app_detail_uninstall_failed) + oneLine(e.getMessage()),
                                    R.color.chart_other);
                            AppLog.e("卸载异常：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
                        }
                    });
                }
            }
        }, "app-uninstall").start();
    }

    /* ------------------------- 工具 ------------------------- */

    private static boolean clearDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return true;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return false;
        }
        boolean ok = true;
        for (File f : files) {
            if (f.isDirectory()) {
                ok &= clearDirectory(f);
            }
            if (!f.delete()) {
                ok = false;
            }
        }
        return ok;
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "未知错误";
        }
        String s = text.trim().replace('\n', ' ').replace('\r', ' ');
        return s.length() > 240 ? s.substring(0, 240) + "…" : s;
    }

    private static String fmtBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
