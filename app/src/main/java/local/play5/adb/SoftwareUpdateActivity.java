package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/** 软件更新：检查更新、自动更新、下载并安装。 */
public class SoftwareUpdateActivity extends Activity {

    public static final String EXTRA_INSTALL_PENDING = "local.play5.adb.INSTALL_PENDING";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView statusView;
    private Button btnBack;
    private Button btnCheck;
    private Button btnInstall;
    private Button btnAuto;

    private volatile boolean updateBusy;
    private boolean installPromptShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_software_update);

        statusView = (TextView) findViewById(R.id.update_status);
        btnBack = (Button) findViewById(R.id.btn_back);
        btnCheck = (Button) findViewById(R.id.btn_check_update);
        btnInstall = (Button) findViewById(R.id.btn_install_update);
        btnAuto = (Button) findViewById(R.id.btn_auto_update);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnCheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onUpdateButtonClicked();
            }
        });
        btnInstall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (UpdateConfig.hasPending(SoftwareUpdateActivity.this)) {
                    installNow();
                } else {
                    toast("没有待安装的更新");
                }
            }
        });
        btnAuto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateBusy) {
                    toast("更新任务进行中…");
                    return;
                }
                boolean next = !UpdateConfig.autoUpdateEnabled(SoftwareUpdateActivity.this);
                UpdateConfig.setAutoUpdate(SoftwareUpdateActivity.this, next);
                UpdateScheduler.onAutoUpdateChanged(SoftwareUpdateActivity.this, next);
                AppLog.i("自动更新已" + (next ? "开启" : "关闭"), AppLog.CATEGORY_UPDATE);
                toast(next ? "已开启自动更新（每 6 小时检查）" : "已关闭自动更新");
                refreshUpdateUi();
            }
        });

        refreshUpdateUi();
        AppLog.i("打开软件更新", AppLog.CATEGORY_UPDATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.i("软件更新界面显示", AppLog.CATEGORY_UPDATE);
        refreshUpdateUi();
        if (!installPromptShown && UpdateConfig.hasPending(this)) {
            installPromptShown = true;
            promptInstall();
        }
    }

    @Override
    protected void onPause() {
        AppLog.i("软件更新界面隐藏", AppLog.CATEGORY_UPDATE);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null
                && intent.getBooleanExtra(EXTRA_INSTALL_PENDING, false)) {
            installPromptShown = false;
            if (UpdateConfig.hasPending(this)) {
                installPromptShown = true;
                promptInstall();
            }
        }
    }

    private void refreshUpdateUi() {
        StringBuilder sb = new StringBuilder();
        sb.append("当前版本：v").append(UpdateConfig.installedVersionName(this))
                .append("（").append(UpdateConfig.installedVersionCode(this)).append("）\n");
        if (UpdateConfig.isConfigured()) {
            sb.append("更新地址：").append(UpdateConfig.base()).append("\n");
        } else {
            sb.append("更新地址：未配置（请在构建时设置 UPDATE_BASE_URL）\n");
        }
        boolean auto = UpdateConfig.autoUpdateEnabled(this);
        sb.append("自动更新：").append(auto ? "开（每 6 小时检查）" : "关");
        boolean pending = UpdateConfig.hasPending(this);
        if (pending) {
            sb.append("\n待安装：v").append(UpdateConfig.pendingVersionName(this))
                    .append("（已下载并通过校验）");
        }
        statusView.setText(sb.toString());
        btnAuto.setText(auto ? getString(R.string.btn_update_auto_on)
                : getString(R.string.btn_update_auto_off));
        btnInstall.setEnabled(pending && !updateBusy);
        btnInstall.setText(pending
                ? "安装 v" + UpdateConfig.pendingVersionName(this)
                : getString(R.string.btn_install_update));
    }

    private void onUpdateButtonClicked() {
        if (updateBusy) {
            toast("更新任务进行中…");
            return;
        }
        if (UpdateConfig.hasPending(this)) {
            promptInstall();
            return;
        }
        if (!UpdateConfig.isConfigured()) {
            AppLog.w("未配置更新地址：请在构建时设置 UPDATE_BASE_URL", AppLog.CATEGORY_UPDATE);
            toast("未配置更新地址");
            return;
        }
        updateBusy = true;
        btnCheck.setEnabled(false);
        btnCheck.setText("检查更新中…");
        AppLog.i("手动检查更新", AppLog.CATEGORY_UPDATE);

        new Thread(new Runnable() {
            @Override
            public void run() {
                UpdateManifest found = null;
                String err = null;
                try {
                    found = UpdateManager.checkOnly(SoftwareUpdateActivity.this);
                } catch (Exception e) {
                    err = e.getMessage();
                    AppLog.e("检查更新失败：" + err, AppLog.CATEGORY_UPDATE);
                }
                final UpdateManifest mf = found;
                final String error = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateBusy = false;
                        btnCheck.setEnabled(true);
                        btnCheck.setText(getString(R.string.btn_update));
                        refreshUpdateUi();
                        if (error != null) {
                            toast("检查更新失败：" + error);
                        } else if (mf == null) {
                            toast("已是最新版本 v" + UpdateConfig.installedVersionName(SoftwareUpdateActivity.this));
                        } else {
                            showUpdateDialog(mf);
                        }
                    }
                });
            }
        }, "update-check").start();
    }

    private void showUpdateDialog(final UpdateManifest m) {
        StringBuilder msg = new StringBuilder();
        if (!m.changelog.isEmpty()) {
            msg.append(m.changelog).append("\n\n");
        }
        msg.append("新版本：v").append(m.versionName)
                .append("（").append(m.versionCode).append("）\n");
        msg.append("完整包：").append(UpdateManager.humanSize(m.apkSize));
        if (UpdateManager.patchAppliesToCurrent(this, m)) {
            msg.append("\n增量补丁：").append(UpdateManager.humanSize(m.patchSize));
        }
        msg.append("\n\n下载并校验签名后，会交给系统安装确认。");

        new AlertDialog.Builder(this)
                .setTitle("发现新版本 v" + m.versionName)
                .setMessage(msg.toString())
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载并更新", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startPrepareUpdate(m);
                    }
                })
                .show();
    }

    private void startPrepareUpdate(final UpdateManifest m) {
        if (updateBusy) {
            return;
        }
        updateBusy = true;
        btnCheck.setEnabled(false);
        btnCheck.setText("更新中…");
        btnInstall.setEnabled(false);
        AppLog.i("开始准备更新 v" + m.versionName, AppLog.CATEGORY_UPDATE);

        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    UpdateManager.prepareUpdate(SoftwareUpdateActivity.this, m, false);
                } catch (Exception e) {
                    err = e.getMessage();
                    AppLog.e("准备更新失败：" + err, AppLog.CATEGORY_UPDATE);
                }
                final String error = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateBusy = false;
                        btnCheck.setEnabled(true);
                        btnCheck.setText(getString(R.string.btn_update));
                        refreshUpdateUi();
                        if (error != null) {
                            toast("更新失败：" + error);
                            return;
                        }
                        installNow();
                    }
                });
            }
        }, "update-prepare").start();
    }

    private void promptInstall() {
        String v = UpdateConfig.pendingVersionName(this);
        new AlertDialog.Builder(this)
                .setTitle("安装已下载的更新")
                .setMessage("新版本 v" + v + " 已下载并通过校验，是否安装？\n安装时系统会弹出确认提示。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("安装", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        installNow();
                    }
                })
                .show();
    }

    private void installNow() {
        AppLog.i("开始安装更新，等待系统确认", AppLog.CATEGORY_UPDATE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = UpdateManager.installPending(SoftwareUpdateActivity.this);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshUpdateUi();
                        if (!ok) {
                            toast("请按系统提示允许安装后重试");
                        }
                    }
                });
            }
        }, "update-install").start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
