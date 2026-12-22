package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

/** 工具箱主界面：5 个圆角模块横向排列。 */
public class MainActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView statusView;
    private volatile boolean checking;

    private static final int[] TILE_IDS = {
            R.id.tile_monitor, R.id.tile_enhance, R.id.tile_apps,
            R.id.tile_settings, R.id.tile_about
    };

    private static final Class<?>[] TARGETS = {
            ActivityMonitorActivity.class, EnhanceActivity.class,
            SoftwareManagerActivity.class, SettingsActivity.class,
            AboutActivity.class
    };

    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            ui.postDelayed(this, 4000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_main);
        statusView = (TextView) findViewById(R.id.main_status);

        for (int i = 0; i < TILE_IDS.length; i++) {
            View tile = findViewById(TILE_IDS[i]);
            final Class<?> target = TARGETS[i];
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, target));
                }
            });
            tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    v.animate().scaleX(hasFocus ? 1.04f : 1f)
                            .scaleY(hasFocus ? 1.04f : 1f)
                            .setDuration(120L).start();
                }
            });
        }
        findViewById(R.id.tile_monitor).requestFocus();

        AppLog.i("打开工具箱主界面 v" + UpdateConfig.installedVersionName(this), AppLog.CATEGORY_OTHER);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.i("主界面显示", AppLog.CATEGORY_OTHER);
        ui.removeCallbacks(statusTicker);
        ui.post(statusTicker);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(statusTicker);
        AppLog.i("主界面隐藏", AppLog.CATEGORY_OTHER);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(statusTicker);
        super.onDestroy();
    }

    private void refreshStatus() {
        if (checking) {
            return;
        }
        checking = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Status st = AdbEngine.probeStatus();
                AdbMaintenance.observe(MainActivity.this, st);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        checking = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        java.util.List<String> ips = AdbEngine.lanIps();
                        String access = ips.isEmpty() ? null : ips.get(0) + ":" + st.port;
                        String adbState;
                        if (st.reachable) {
                            if (st.localReady) {
                                adbState = "ADB：运行中（"
                                        + (access == null ? "端口 " + st.port : access)
                                        + " 可连接）";
                            } else {
                                adbState = "ADB：已开启（"
                                        + (access == null ? "端口 " + st.port : access)
                                        + "，本机需授权）";
                            }
                        } else {
                            adbState = "ADB：未开启";
                        }
                        String upd = UpdateConfig.isConfigured() ? "更新已配置" : "更新未配置";
                        statusView.setText("v" + UpdateConfig.installedVersionName(MainActivity.this)
                                + " · " + upd + " · " + adbState);
                    }
                });
            }
        }, "dashboard-status").start();
    }
}
