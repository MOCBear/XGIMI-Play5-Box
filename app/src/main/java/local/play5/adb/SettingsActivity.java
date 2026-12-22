package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/** 设置页面：偏好开关与日志清理。 */
public class SettingsActivity extends Activity {

    private static final String PREFS = "play5adb";

    private SharedPreferences prefs;
    private Button btnBack;
    private Button btnBoot;
    private Button btnAutoAuth;
    private Button btnAutoUpdate;
    private Button btnViewLog;
    private TextView infoView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_settings);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        btnBack = (Button) findViewById(R.id.btn_back);
        btnBoot = (Button) findViewById(R.id.btn_set_boot);
        btnAutoAuth = (Button) findViewById(R.id.btn_set_auto_auth);
        btnAutoUpdate = (Button) findViewById(R.id.btn_set_auto_update);
        btnViewLog = (Button) findViewById(R.id.btn_view_log);
        infoView = (TextView) findViewById(R.id.settings_info);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnBoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !prefs.getBoolean("boot_restore", true);
                prefs.edit().putBoolean("boot_restore", next).apply();
                AppLog.i("设置：开机自动恢复 ADB=" + (next ? "开" : "关"), AppLog.CATEGORY_SETTINGS);
                refresh();
                toast(next ? "已开启：开机后自动尝试恢复 ADB" : "已关闭：开机不再自动尝试");
            }
        });
        btnAutoAuth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !prefs.getBoolean("auto_authorize", true);
                prefs.edit().putBoolean("auto_authorize", next).apply();
                AppLog.i("设置：自动授权提示=" + (next ? "开" : "关"), AppLog.CATEGORY_SETTINGS);
                refresh();
                toast(next ? "已开启：ro.adb.secure=1 时提示重启框架"
                        : "已关闭：不再自动提示重启框架");
            }
        });
        btnAutoUpdate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !UpdateConfig.autoUpdateEnabled(SettingsActivity.this);
                UpdateConfig.setAutoUpdate(SettingsActivity.this, next);
                UpdateScheduler.onAutoUpdateChanged(SettingsActivity.this, next);
                AppLog.i("设置：自动更新=" + (next ? "开" : "关"), AppLog.CATEGORY_SETTINGS);
                refresh();
                toast(next ? "已开启自动更新（每 6 小时检查）" : "已关闭自动更新");
            }
        });
        btnViewLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, SoftwareLogActivity.class));
            }
        });
        AppLog.i("打开设置", AppLog.CATEGORY_SETTINGS);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        btnBoot.setText(prefs.getBoolean("boot_restore", true)
                ? "开机自动恢复：开" : "开机自动恢复：关");
        btnAutoAuth.setText(prefs.getBoolean("auto_authorize", true)
                ? "自动授权提示：开" : "自动授权提示：关");
        btnAutoUpdate.setText(UpdateConfig.autoUpdateEnabled(this)
                ? "自动更新：开" : "自动更新：关");
        StringBuilder sb = new StringBuilder();
        sb.append("版本：v").append(UpdateConfig.installedVersionName(this))
                .append("（").append(UpdateConfig.installedVersionCode(this)).append("）\n");
        sb.append("更新地址：").append(UpdateConfig.isConfigured()
                ? UpdateConfig.base() : "未配置").append("\n");
        sb.append("运行日志：App 内部 files/logs/app.log\n");
        sb.append("（最多 500 行；文件超过 256KB 轮转 app.log.1）\n");
        sb.append("软件日志：按来源分类查看（ADB / 安装 / 更新 / APK 权限 / 设置 / 其他）\n");
        sb.append("ADB 连接监测仅在界面可见时运行");
        infoView.setText(sb.toString());
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
