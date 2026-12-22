package local.play5.adb;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** 关于页面：软件图标、名称、版本，以及每个开源项目一个独立显示容器。 */
public class AboutActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_about);

        Button btnBack = (Button) findViewById(R.id.btn_back);
        TextView nameView = (TextView) findViewById(R.id.about_name);
        TextView versionView = (TextView) findViewById(R.id.about_version);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        String versionName = "?";
        int versionCode = 0;
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            versionName = pi.versionName == null ? "?" : pi.versionName;
            versionCode = pi.versionCode;
        } catch (Exception ignored) {
        }

        nameView.setText(R.string.app_name);
        versionView.setText("版本 v" + versionName + "（versionCode " + versionCode + "）");

        setProject(R.id.project_1_title, R.id.project_1_desc,
                "Android Open Source Project（Apache-2.0）",
                "系统平台 API（PackageInstaller、JobScheduler、PackageManager 等）\n"
                        + "https://source.android.com");
        setProject(R.id.project_2_title, R.id.project_2_desc,
                "code-ant/z7x-adb（MIT）",
                "极米 ADB 开启器：ADB 属性开启方式参考\n"
                        + "https://github.com/code-ant/z7x-adb");
        setProject(R.id.project_3_title, R.id.project_3_desc,
                "Lpaipai/xgimi-adb-guide（MIT）",
                "极米 NEW Z6X ADB 方案：属性方案与框架重启授权参考\n"
                        + "https://github.com/Lpaipai/xgimi-adb-guide");
        setProject(R.id.project_4_title, R.id.project_4_desc,
                "nayuki/QR-Code-generator（MIT）",
                "二维码生成：扫码安装页面的局域网链接二维码\n"
                        + "https://github.com/nayuki/QR-Code-generator");

        AppLog.i("打开关于", AppLog.CATEGORY_OTHER);
    }

    private void setProject(int titleId, int descId, String title, String desc) {
        ((TextView) findViewById(titleId)).setText(title);
        ((TextView) findViewById(descId)).setText(desc);
    }
}
