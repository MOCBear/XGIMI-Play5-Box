package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** ADB 工具页面：沿用原 ADB 开关工具的全部能力。 */
public class AdbToolActivity extends Activity {

    private static final String PREFS = "play5adb";
    private static final String KEY_BOOT = "boot_restore";
    private static final String KEY_AUTO_AUTH = "auto_authorize";
    private static final String KEY_PENDING = "framework_restart_ts";
    private static final long PENDING_WINDOW_MS = 15L * 60L * 1000L;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView statusView;
    private Button btnEnable;
    private Button btnCheck;
    private Button btnDisable;
    private Button btnDev;
    private Button btnBoot;
    private Button btnAuto;
    private Button btnBack;
    private Button btnHelp;
    private View rowDev;

    private SharedPreferences prefs;
    private volatile boolean busy;
    private volatile boolean devBusy;
    private Intent developerOptionsIntent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_adb);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        statusView = (TextView) findViewById(R.id.status);
        btnEnable = (Button) findViewById(R.id.btn_enable);
        btnCheck = (Button) findViewById(R.id.btn_check);
        btnDisable = (Button) findViewById(R.id.btn_disable);
        btnDev = (Button) findViewById(R.id.btn_dev);
        btnBoot = (Button) findViewById(R.id.btn_boot);
        btnAuto = (Button) findViewById(R.id.btn_auto);
        btnBack = (Button) findViewById(R.id.btn_back);
        btnHelp = (Button) findViewById(R.id.btn_help);
        rowDev = findViewById(R.id.row_dev);
        developerOptionsIntent = DeveloperOptions.resolve(this);
        if (developerOptionsIntent == null) {
            rowDev.setVisibility(View.GONE);
            AppLog.i("此固件未提供开发者选项，隐藏按钮", AppLog.CATEGORY_ADB);
        }

        btnEnable.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runEnable();
            }
        });
        btnCheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCheck();
            }
        });
        btnDisable.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runDisable();
            }
        });
        btnDev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeveloperSettings();
            }
        });
        btnBoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !prefs.getBoolean(KEY_BOOT, true);
                prefs.edit().putBoolean(KEY_BOOT, next).apply();
                refreshBootButton();
                AppLog.i("开机自动恢复 ADB：" + (next ? "开" : "关"), AppLog.CATEGORY_ADB);
                toast(next ? "已开启：开机后自动尝试恢复 ADB" : "已关闭：开机不再自动尝试");
            }
        });
        btnAuto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAutoAuthorizeDialog();
            }
        });
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnHelp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHelpDialog();
            }
        });

        refreshBootButton();
        refreshAutoButton();

        long pending = prefs.getLong(KEY_PENDING, 0L);
        if (pending > 0 && System.currentTimeMillis() - pending < PENDING_WINDOW_MS) {
            Toast.makeText(this, "上次已请求重启框架；若仍 unauthorized，请重新开启 ADB 后在电脑重连",
                    Toast.LENGTH_SHORT).show();
        }

        AppLog.i("打开 ADB 工具", AppLog.CATEGORY_ADB);

        btnEnable.requestFocus();
        prepareOnOpen();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.i("ADB 工具界面显示", AppLog.CATEGORY_ADB);
        refreshAutoButton();
        ConnectionMonitor.start(this);
    }

    @Override
    protected void onPause() {
        AppLog.i("ADB 工具界面隐藏", AppLog.CATEGORY_ADB);
        ConnectionMonitor.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ConnectionMonitor.stop();
        super.onDestroy();
    }

    private void refreshBootButton() {
        boolean on = prefs.getBoolean(KEY_BOOT, true);
        btnBoot.setText(on ? "开机自动恢复：开" : "开机自动恢复：关");
    }

    private void refreshAutoButton() {
        boolean on = prefs.getBoolean(KEY_AUTO_AUTH, true);
        btnAuto.setText(on ? "自动授权：开" : "自动授权：关");
    }

    /* ------------------------------------------------------------------ */
    /* ADB 操作                                                            */
    /* ------------------------------------------------------------------ */

    private void setBusy(boolean value) {
        busy = value;
        btnEnable.setEnabled(!value);
        btnCheck.setEnabled(!value);
        btnDisable.setEnabled(!value);
        btnDev.setEnabled(!value && !devBusy);
        btnBoot.setEnabled(!value);
        btnAuto.setEnabled(!value);
        btnBack.setEnabled(!value);
        btnEnable.setText(value ? "执行中…" : getString(R.string.btn_enable));
    }

    /**
     * 打开页面时先只读探测：已有网络 ADB 就直接显示，不重复写属性/重启 adbd；
     * 用户主动关闭过则等待显式点击开启；只有确实不可达才沿用自动开启。
     */
    private void prepareOnOpen() {
        setBusy(true);
        statusView.setText("正在检查网络 ADB…");
        AppLog.i("ADB 工具：检查网络 ADB 状态", AppLog.CATEGORY_ADB);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Status st = AdbEngine.probeStatus();
                final boolean suppressed = AdbMaintenance.isUserDisabled(AdbToolActivity.this);
                final AdbEngine.Report report = st.reachable ? AdbEngine.check() : null;
                final String secure = st.reachable ? AdbEngine.prop("ro.adb.secure") : "";
                if (report != null && !report.log.isEmpty()) {
                    AppLog.i(report.log, AppLog.CATEGORY_ADB);
                }
                if (st.reachable) {
                    AppLog.i("ADB 工具：检测到网络 ADB 已连接（端口 " + st.port
                            + "），跳过自动开启", AppLog.CATEGORY_ADB);
                } else if (suppressed) {
                    AppLog.i("ADB 工具：用户已主动关闭网络 ADB，跳过自动开启", AppLog.CATEGORY_ADB);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setBusy(false);
                        if (st.reachable && report != null) {
                            statusView.setText(report.summary);
                            maybePromptAutoAuthorize(secure);
                        } else if (suppressed) {
                            statusView.setText(AdbEngine.statusSummary(st));
                        } else {
                            runEnable();
                        }
                    }
                });
            }
        }, "adb-tool-probe").start();
    }

    private void runEnable() {
        if (busy) {
            return;
        }
        // 用户/界面显式请求开启后，解除“主动关闭”对自动维护的抑制。
        AdbMaintenance.setUserDisabled(AdbToolActivity.this, false);
        setBusy(true);
        statusView.setText("正在开启网络 ADB…");
        AppLog.i("操作：一键开启网络 ADB", AppLog.CATEGORY_ADB);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Report r = AdbEngine.enable();
                final String secure = AdbEngine.prop("ro.adb.secure");
                if (!r.log.isEmpty()) {
                    AppLog.i(r.log, AppLog.CATEGORY_ADB);
                }
                AdbEngine.saveReport(AdbToolActivity.this, r);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        show(r);
                        if (r.ok) {
                            maybePromptAutoAuthorize(secure);
                        }
                    }
                });
            }
        }, "adb-enable").start();
    }

    private void runCheck() {
        if (busy) {
            return;
        }
        setBusy(true);
        statusView.setText("正在检查…");
        AppLog.i("操作：检查状态", AppLog.CATEGORY_ADB);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Report r = AdbEngine.check();
                if (!r.log.isEmpty()) {
                    AppLog.i(r.log, AppLog.CATEGORY_ADB);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        show(r);
                    }
                });
            }
        }, "adb-check").start();
    }

    private void runDisable() {
        if (busy) {
            return;
        }
        // 先设置抑制标记，避免关闭过程中被连接监测当成掉线而自动恢复。
        AdbMaintenance.setUserDisabled(AdbToolActivity.this, true);
        setBusy(true);
        statusView.setText("正在关闭网络 ADB…");
        AppLog.i("操作：关闭网络 ADB", AppLog.CATEGORY_ADB);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Report r = AdbEngine.disable();
                if (!r.log.isEmpty()) {
                    AppLog.i(r.log, AppLog.CATEGORY_ADB);
                }
                AdbEngine.saveReport(AdbToolActivity.this, r);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        show(r);
                    }
                });
            }
        }, "adb-disable").start();
    }

    private void runAuthRestart() {
        if (busy) {
            return;
        }
        setBusy(true);
        statusView.setText("正在重启 Android 框架…");
        AppLog.i("操作：重启 Android 框架以自动授权", AppLog.CATEGORY_ADB);
        prefs.edit().putLong(KEY_PENDING, System.currentTimeMillis()).apply();

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Report r = AdbEngine.requestFrameworkRestart();
                if (!r.ok) {
                    prefs.edit().remove(KEY_PENDING).apply();
                }
                if (!r.log.isEmpty()) {
                    AppLog.i(r.log, AppLog.CATEGORY_ADB);
                }
                AdbEngine.saveReport(AdbToolActivity.this, r);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        show(r);
                    }
                });
            }
        }, "adb-auth-restart").start();
    }

    private void show(AdbEngine.Report r) {
        statusView.setText(r.summary);
        if (r.ok) {
            Toast.makeText(this, "成功", Toast.LENGTH_SHORT).show();
        }
    }

    /* ------------------------------------------------------------------ */
    /* 自动授权                                                            */
    /* ------------------------------------------------------------------ */

    private void showAutoAuthorizeDialog() {
        if (isFinishing()) {
            return;
        }
        View content = getLayoutInflater().inflate(R.layout.dialog_auto_authorize, null);
        final Switch sw = (Switch) content.findViewById(R.id.switch_auto_auth);
        sw.setChecked(prefs.getBoolean(KEY_AUTO_AUTH, true));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prefs.edit().putBoolean(KEY_AUTO_AUTH, isChecked).apply();
                refreshAutoButton();
                AppLog.i("自动授权提示：" + (isChecked ? "开" : "关"), AppLog.CATEGORY_ADB);
                toast(isChecked
                        ? "已开启：ro.adb.secure=1 时将提示重启框架自动放行 ADB"
                        : "已关闭：不会自动提示重启框架");
            }
        });
        new AlertDialog.Builder(this)
                .setTitle("自动授权")
                .setView(content)
                .setNegativeButton("关闭", null)
                .setPositiveButton("立即重启框架", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        confirmAuthRestart();
                    }
                })
                .show();
    }

    private void maybePromptAutoAuthorize(String secure) {
        if (!prefs.getBoolean(KEY_AUTO_AUTH, true)) {
            return;
        }
        if (!"1".equals(secure)) {
            return;
        }
        long pending = prefs.getLong(KEY_PENDING, 0L);
        if (pending > 0 && System.currentTimeMillis() - pending < PENDING_WINDOW_MS) {
            Toast.makeText(this, "框架已重启；请在电脑上重新 adb connect",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showAuthDialog();
    }

    private void confirmAuthRestart() {
        if (busy) {
            return;
        }
        setBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String secure = AdbEngine.prop("ro.adb.secure");
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        if ("0".equals(secure)) {
                            int port = AdbPortResolver.targetPort();
                            new AlertDialog.Builder(AdbToolActivity.this)
                                    .setTitle("不需要授权")
                                    .setMessage("此固件 ro.adb.secure=0，没有 ADB 授权确认环节。\n电脑直接执行 adb connect 投影仪IP:"
                                            + port
                                            + " 即可。\n如果仍显示 unauthorized，请先点『一键开启网络 ADB』并确认成功。")
                                    .setPositiveButton("知道了", null)
                                    .show();
                        } else {
                            showAuthDialog();
                        }
                    }
                });
            }
        }, "adb-secure-check").start();
    }

    private void showAuthDialog() {
        if (isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("自动授权：重启 Android 框架")
                .setMessage("此固件 ro.adb.secure=1，ADB 授权由系统框架负责。\n\n"
                        + "继续会执行 setprop ctl.restart zygote：\n"
                        + "· 所有应用会短暂关闭，画面可能闪烁几十秒后回到桌面；\n"
                        + "· 框架重新读取 ADB 配置后，极米固件会自动放行有效的 ADB 连接请求，无需在投影仪上点『允许』；\n"
                        + "· 重启完成后请重新打开本应用开启 ADB，再在电脑上重新 adb connect。\n\n"
                        + "是否立即重启？")
                .setNegativeButton("稍后", null)
                .setPositiveButton("立即重启", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        runAuthRestart();
                    }
                })
                .show();
    }

    /* ------------------------------------------------------------------ */
    /* 辅助功能                                                            */
    /* ------------------------------------------------------------------ */

    private void showHelpDialog() {
        if (isFinishing()) {
            return;
        }
        int port = AdbPortResolver.targetPort();
        new AlertDialog.Builder(this)
                .setTitle(R.string.btn_help)
                .setMessage(getString(R.string.tip, port))
                .setPositiveButton("知道了", null)
                .show();
    }

    private void openDeveloperSettings() {
        if (devBusy) {
            return;
        }
        final Intent intent = developerOptionsIntent != null
                ? developerOptionsIntent : DeveloperOptions.resolve(this);
        if (intent == null) {
            if (rowDev != null) {
                rowDev.setVisibility(View.GONE);
            }
            AppLog.w("此固件未提供开发者选项", AppLog.CATEGORY_ADB);
            toast("此固件未提供开发者选项");
            return;
        }
        if (DeveloperOptions.isDeveloperOptionsEnabled(this)) {
            launchDeveloperOptions(intent);
            return;
        }
        devBusy = true;
        btnDev.setEnabled(false);
        toast("正在开启系统开发者选项…");
        AppLog.i("开发者选项未开启，尝试通过本地 ADB 开启", AppLog.CATEGORY_ADB);
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String error = "";
                try {
                    ok = DeveloperOptions.enableByLocalAdb();
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                }
                final boolean success = ok;
                final String err = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        devBusy = false;
                        btnDev.setEnabled(!busy);
                        if (success) {
                            AppLog.i("开发者选项：已通过本地 ADB 开启", AppLog.CATEGORY_ADB);
                            toast("已开启系统开发者选项");
                        } else {
                            AppLog.w("开发者选项：开启失败"
                                    + (err.isEmpty() ? "" : ("：" + err)), AppLog.CATEGORY_ADB);
                            toast("未能开启系统开发者选项"
                                    + (err.isEmpty() ? "" : "：" + err)
                                    + "，仍尝试打开设置页面");
                        }
                        launchDeveloperOptions(intent);
                    }
                });
            }
        }, "dev-options").start();
    }

    private void launchDeveloperOptions(Intent intent) {
        try {
            Intent launch = new Intent(intent);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        } catch (Exception e) {
            AppLog.w("打开开发者选项失败：" + e.getMessage(), AppLog.CATEGORY_ADB);
            toast("无法打开开发者选项页面");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
