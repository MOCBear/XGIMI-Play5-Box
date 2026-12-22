package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

/** 增强功能入口：ADB 工具、软件更新、软件日志三个模块。 */
public class EnhanceActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_enhance);

        Button back = (Button) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View adb = findViewById(R.id.tile_adb_tool);
        View update = findViewById(R.id.tile_software_update);
        View log = findViewById(R.id.tile_software_log);
        View apkDisplay = findViewById(R.id.tile_apk_display);
        View.OnFocusChangeListener focusScale = new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.04f : 1f)
                        .scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(120L).start();
            }
        };
        adb.setOnFocusChangeListener(focusScale);
        update.setOnFocusChangeListener(focusScale);
        log.setOnFocusChangeListener(focusScale);
        apkDisplay.setOnFocusChangeListener(focusScale);

        adb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(EnhanceActivity.this, AdbToolActivity.class));
            }
        });
        update.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(EnhanceActivity.this, SoftwareUpdateActivity.class));
            }
        });
        log.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(EnhanceActivity.this, SoftwareLogActivity.class));
            }
        });
        apkDisplay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(EnhanceActivity.this, ApkDisplayPermissionActivity.class));
            }
        });
        adb.requestFocus();
        AppLog.i("打开增强功能", AppLog.CATEGORY_OTHER);
    }
}
