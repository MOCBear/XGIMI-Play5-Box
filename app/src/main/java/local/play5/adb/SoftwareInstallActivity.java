package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

/** 软件安装入口：左本地安装，右扫码安装。 */
public class SoftwareInstallActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_software_install);

        android.widget.Button back = (android.widget.Button) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View local = findViewById(R.id.tile_local_install);
        View scan = findViewById(R.id.tile_scan_install);
        View.OnFocusChangeListener focusScale = new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.04f : 1f)
                        .scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(120L).start();
            }
        };
        local.setOnFocusChangeListener(focusScale);
        scan.setOnFocusChangeListener(focusScale);
        local.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SoftwareInstallActivity.this, LocalInstallActivity.class));
            }
        });
        scan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SoftwareInstallActivity.this, ScanInstallActivity.class));
            }
        });
        local.requestFocus();
        AppLog.i("打开软件安装", AppLog.CATEGORY_INSTALL);
    }
}
