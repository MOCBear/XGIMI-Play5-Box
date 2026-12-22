package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** 系统 APK 显示权限：控制资源管理器在普通目录显示 APK 的运行时属性。 */
public class ApkDisplayPermissionActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView stateView;
    private TextView hintView;
    private TextView propsView;
    private TextView statusView;
    private Button btnEnable;
    private Button btnRestore;
    private volatile boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_apk_display);

        stateView = (TextView) findViewById(R.id.apk_display_state);
        hintView = (TextView) findViewById(R.id.apk_display_hint);
        propsView = (TextView) findViewById(R.id.apk_display_props);
        statusView = (TextView) findViewById(R.id.apk_display_status);
        btnEnable = (Button) findViewById(R.id.btn_enable_apk_display);
        btnRestore = (Button) findViewById(R.id.btn_restore_apk_display);

        Button btnBack = (Button) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnEnable.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmEnable();
            }
        });
        btnRestore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRestore();
            }
        });

        statusView.setText("需要本地网络 ADB；操作后会自动重启资源管理器。");
        refreshState();
        btnEnable.requestFocus();
        AppLog.i("打开 APK 显示权限", AppLog.CATEGORY_PERMISSION);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            refreshState();
        }
    }

    private void refreshState() {
        SystemApkDisplay.State st = SystemApkDisplay.readState(this);
        stateView.setText(st.enabled ? "已开启" : "未开启");
        stateView.setTextColor(getResources().getColor(
                st.enabled ? R.color.accent : R.color.text_dim));
        if (!st.fileManagerInstalled) {
            hintView.setText("未检测到资源管理器（com.xgimi.filemanager）");
        } else {
            hintView.setText(st.enabled
                    ? "资源管理器将显示普通目录中的 APK"
                    : "默认仅显示 QNYK 目录中的 APK");
        }
        String overseas = st.overseas.isEmpty() ? "(空)" : st.overseas;
        String range = st.range.isEmpty() ? "(空)" : st.range;
        propsView.setText("ro.vendor.xgimi.system.isatv = " + overseas
                + "\nro.vendor.xgimi.rangelist = " + range);
    }

    private void confirmEnable() {
        new AlertDialog.Builder(this)
                .setTitle("开启 APK 显示")
                .setMessage("将设置资源管理器的 APK 显示属性，并重启资源管理器。\n\n"
                        + "会同时设置 isOverseas=true 和 isCommercial=true，"
                        + "可能让其他系统组件把设备识别为海外/ATV/商用模式。\n\n"
                        + "属性只在本次开机有效，重启设备后恢复默认。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开启", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startAction(true);
                    }
                })
                .show();
    }

    private void confirmRestore() {
        new AlertDialog.Builder(this)
                .setTitle("恢复默认")
                .setMessage("将尝试清除 APK 显示属性，并重启资源管理器。\n\n"
                        + "如果本次开机已经设置过 ro.* 属性，可能无法清除，"
                        + "需要重启设备才能恢复默认。")
                .setNegativeButton("取消", null)
                .setPositiveButton("尝试恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startAction(false);
                    }
                })
                .show();
    }

    private void startAction(final boolean enable) {
        if (busy) {
            return;
        }
        SystemApkDisplay.State before = SystemApkDisplay.readState(this);
        if (!before.fileManagerInstalled) {
            statusView.setTextColor(getResources().getColor(R.color.chart_other));
            statusView.setText("未检测到资源管理器（com.xgimi.filemanager）");
            return;
        }
        busy = true;
        btnEnable.setEnabled(false);
        btnRestore.setEnabled(false);
        statusView.setTextColor(getResources().getColor(R.color.text_dim));
        statusView.setText(enable ? "正在开启 APK 显示…" : "正在尝试恢复默认…");
        AppLog.i(enable ? "开启 APK 显示" : "尝试恢复 APK 显示默认属性", AppLog.CATEGORY_PERMISSION);

        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                boolean ok = true;
                try {
                    if (enable) {
                        SystemApkDisplay.enable();
                    } else {
                        SystemApkDisplay.restoreDefault();
                    }
                    try {
                        SystemApkDisplay.restartFileManager();
                        message = enable
                                ? "已开启 APK 显示并重启资源管理器"
                                : "已恢复默认并重启资源管理器";
                        AppLog.i("APK 显示权限：" + message, AppLog.CATEGORY_PERMISSION);
                    } catch (Exception re) {
                        ok = false;
                        message = "属性已更新，但重启资源管理器失败："
                                + (re.getMessage() == null ? "未知错误" : re.getMessage());
                        AppLog.w("APK 显示权限：" + message, AppLog.CATEGORY_PERMISSION);
                    }
                } catch (Exception e) {
                    ok = false;
                    message = e.getMessage() == null ? "操作失败" : e.getMessage();
                    if (message.contains("ADB")) {
                        message += "\n请先在「增强功能 → ADB 工具」开启网络 ADB。";
                    }
                    AppLog.w("APK 显示权限：" + message, AppLog.CATEGORY_PERMISSION);
                }

                final String result = message;
                final boolean success = ok;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        busy = false;
                        btnEnable.setEnabled(true);
                        btnRestore.setEnabled(true);
                        refreshState();
                        statusView.setTextColor(getResources().getColor(
                                success ? R.color.accent : R.color.chart_other));
                        statusView.setText(result);
                    }
                });
            }
        }, "apk-display").start();
    }
}
