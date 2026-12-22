package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 本地安装：扫描本机与 U 盘中的 APK，通过本地 ADB 安装。 */
public class LocalInstallActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());

    private ListView localList;
    private LocalApkAdapter localAdapter;
    private TextView localStatus;
    private Button btnRefreshLocal;
    private volatile int localGeneration;
    private boolean localInstallBusy;
    private boolean localScanInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_local_install);

        Button btnBack = (Button) findViewById(R.id.btn_back);
        localList = (ListView) findViewById(R.id.local_apk_list);
        localStatus = (TextView) findViewById(R.id.local_status);
        btnRefreshLocal = (Button) findViewById(R.id.btn_refresh_local);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnRefreshLocal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadLocalApks();
            }
        });

        localAdapter = new LocalApkAdapter(this);
        localList.setAdapter(localAdapter);
        localList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (localInstallBusy) {
                    return;
                }
                confirmLocalInstall(localAdapter.getItem(position));
            }
        });
        AppLog.i("打开本地安装", AppLog.CATEGORY_INSTALL);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadLocalApks();
    }

    @Override
    protected void onPause() {
        localGeneration++;
        localScanInFlight = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        localGeneration++;
        super.onDestroy();
    }

    private void loadLocalApks() {
        if (localInstallBusy || localScanInFlight) {
            return;
        }
        localScanInFlight = true;
        final int generation = ++localGeneration;
        btnRefreshLocal.setEnabled(false);
        localStatus.setTextColor(getResources().getColor(R.color.text_dim));
        localStatus.setText(R.string.software_local_scanning);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<LocalApkItem> items = null;
                String error = null;
                try {
                    items = AdbSoftwareOps.scanLocalApks();
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final List<LocalApkItem> found = items;
                final String err = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        localScanInFlight = false;
                        if (generation != localGeneration || isFinishing() || isDestroyed()) {
                            return;
                        }
                        btnRefreshLocal.setEnabled(!localInstallBusy);
                        if (err != null) {
                            localAdapter.setData(null);
                            localStatus.setTextColor(getResources().getColor(R.color.chart_other));
                            localStatus.setText(getString(R.string.software_local_adb_unavailable)
                                    + oneLine(err) + "\n" + getString(R.string.software_local_adb_hint));
                            AppLog.w("扫描本地 APK 失败：" + err, AppLog.CATEGORY_INSTALL);
                            return;
                        }
                        localAdapter.setData(found);
                        if (found == null || found.isEmpty()) {
                            localStatus.setText(R.string.software_local_empty);
                            localStatus.setTextColor(getResources().getColor(R.color.text_dim));
                        } else {
                            localStatus.setText(getString(R.string.software_local_found, found.size()));
                            localStatus.setTextColor(getResources().getColor(R.color.text_dim));
                        }
                        if (!localList.isFocused()) {
                            localList.setSelectionFromTop(0, 0);
                        }
                        AppLog.i("本地安装：发现 " + (found == null ? 0 : found.size()) + " 个 APK", AppLog.CATEGORY_INSTALL);
                    }
                });
            }
        }, "local-apk-scan").start();
    }

    private void confirmLocalInstall(final LocalApkItem item) {
        if (item == null) {
            return;
        }
        String message = getString(R.string.software_local_confirm_prefix)
                + "\n" + item.name + "\n" + item.path + "\n\n"
                + getString(R.string.software_local_confirm_note) + "\n"
                + "需要本地 ADB；安装过程不会再次弹出系统确认。";
        new AlertDialog.Builder(this)
                .setTitle(R.string.software_local_confirm_title)
                .setMessage(message)
                .setNegativeButton(R.string.software_local_delete,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                confirmDelete(item);
                            }
                        })
                .setPositiveButton(R.string.software_local_install_confirm,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                doLocalInstall(item);
                            }
                        })
                .show();
    }

    private void confirmDelete(final LocalApkItem item) {
        if (localInstallBusy) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.software_local_delete_title)
                .setMessage(getString(R.string.software_local_delete_message, item.path))
                .setNegativeButton(R.string.app_cancel, null)
                .setPositiveButton(R.string.software_local_delete,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                doLocalDelete(item);
                            }
                        })
                .show();
    }

    private void doLocalDelete(final LocalApkItem item) {
        if (localInstallBusy) {
            return;
        }
        localInstallBusy = true;
        btnRefreshLocal.setEnabled(false);
        localStatus.setTextColor(getResources().getColor(R.color.text_dim));
        localStatus.setText(getString(R.string.software_local_deleting, item.name));
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                boolean ok = false;
                try {
                    AdbSoftwareOps.deleteLocalApk(item.path);
                    ok = true;
                    result = getString(R.string.software_local_deleted, item.name);
                    AppLog.i(result, AppLog.CATEGORY_INSTALL);
                } catch (Exception e) {
                    result = getString(R.string.software_local_delete_failed)
                            + oneLine(e.getMessage());
                    AppLog.w(result, AppLog.CATEGORY_INSTALL);
                }
                final String msg = result;
                final boolean success = ok;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        localInstallBusy = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        btnRefreshLocal.setEnabled(!localScanInFlight);
                        if (success) {
                            removeLocalItem(item.path);
                        }
                        localStatus.setTextColor(getResources().getColor(
                                success ? R.color.accent : R.color.chart_other));
                        localStatus.setText(msg);
                    }
                });
            }
        }, "local-apk-delete").start();
    }

    private void removeLocalItem(String path) {
        List<LocalApkItem> remaining = new ArrayList<LocalApkItem>();
        for (int i = 0; i < localAdapter.getCount(); i++) {
            LocalApkItem it = localAdapter.getItem(i);
            if (!path.equals(it.path)) {
                remaining.add(it);
            }
        }
        localAdapter.setData(remaining);
    }

    private void doLocalInstall(final LocalApkItem item) {
        if (localInstallBusy) {
            return;
        }
        localInstallBusy = true;
        btnRefreshLocal.setEnabled(false);
        localStatus.setTextColor(getResources().getColor(R.color.text_dim));
        localStatus.setText(getString(R.string.software_local_installing, item.name));
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                boolean ok = false;
                boolean deleted = false;
                try {
                    String out = AdbSoftwareOps.installLocalApk(item.path);
                    ok = AdbSoftwareOps.success(out);
                    if (ok) {
                        result = getString(R.string.software_local_installed) + item.name;
                        try {
                            AdbSoftwareOps.deleteLocalApk(item.path);
                            deleted = true;
                            result += "\n" + getString(R.string.software_local_deleted_after_install);
                        } catch (Exception de) {
                            result += "\n" + getString(R.string.software_local_delete_after_install_failed)
                                    + oneLine(de.getMessage());
                        }
                    } else {
                        result = getString(R.string.software_local_failed) + oneLine(out);
                    }
                } catch (Exception e) {
                    result = getString(R.string.software_local_adb_unavailable)
                            + oneLine(e.getMessage()) + "\n"
                            + getString(R.string.software_local_adb_hint);
                }
                final String msg = result;
                final boolean success = ok;
                final boolean removed = deleted;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        localInstallBusy = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        btnRefreshLocal.setEnabled(!localScanInFlight);
                        if (removed) {
                            removeLocalItem(item.path);
                        }
                        localStatus.setTextColor(getResources().getColor(
                                success ? R.color.accent : R.color.chart_other));
                        localStatus.setText(msg);
                        AppLog.i(msg.replace('\n', ' '), AppLog.CATEGORY_INSTALL);
                    }
                });
            }
        }, "local-apk-install").start();
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "未知错误";
        }
        String s = text.trim().replace('\n', ' ').replace('\r', ' ');
        return s.length() > 240 ? s.substring(0, 240) + "…" : s;
    }
}
