package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

/** 软件管理入口：左软件安装，右软件卸载。 */
public class SoftwareManagerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_software_manager);

        Button back = (Button) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View install = findViewById(R.id.tile_software_install);
        View uninstall = findViewById(R.id.tile_software_uninstall);
        View.OnFocusChangeListener focusScale = new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.04f : 1f)
                        .scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(120L).start();
            }
        };
        install.setOnFocusChangeListener(focusScale);
        uninstall.setOnFocusChangeListener(focusScale);
        install.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SoftwareManagerActivity.this, SoftwareInstallActivity.class));
            }
        });
        uninstall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SoftwareManagerActivity.this, SoftwareUninstallActivity.class));
            }
        });
        install.requestFocus();
        AppLog.i("打开软件管理", AppLog.CATEGORY_INSTALL);
    }
}
