package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 软件日志：运行日志实时显示。 */
public class SoftwareLogActivity extends Activity {

    private static final int[] CATEGORY_BUTTON_IDS = {
            R.id.btn_cat_all, R.id.btn_cat_adb, R.id.btn_cat_install,
            R.id.btn_cat_update, R.id.btn_cat_permission, R.id.btn_cat_settings,
            R.id.btn_cat_other
    };

    private static final int[] CATEGORY_VALUES = {
            AppLog.CATEGORY_ALL, AppLog.CATEGORY_ADB, AppLog.CATEGORY_INSTALL,
            AppLog.CATEGORY_UPDATE, AppLog.CATEGORY_PERMISSION, AppLog.CATEGORY_SETTINGS,
            AppLog.CATEGORY_OTHER
    };

    private final Handler ui = new Handler(Looper.getMainLooper());

    private ScrollView logScroll;
    private TextView detailView;
    private TextView logSummary;
    private int selectedCategory = AppLog.CATEGORY_ALL;
    private String lastLog = "";

    private final Runnable logTicker = new Runnable() {
        @Override
        public void run() {
            refreshLog();
            ui.postDelayed(this, 1500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_software_log);

        logScroll = (ScrollView) findViewById(R.id.log_scroll);
        detailView = (TextView) findViewById(R.id.detail);
        logSummary = (TextView) findViewById(R.id.log_summary);
        Button btnBack = (Button) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        Button btnClearLog = (Button) findViewById(R.id.btn_clear_log);
        btnClearLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(SoftwareLogActivity.this)
                        .setTitle("清空日志？")
                        .setMessage("会清空内存中的日志显示和内部日志文件，不影响 ADB 配置与更新设置。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                AppLog.clear(SoftwareLogActivity.this);
                                AppLog.i("运行日志已清空", AppLog.CATEGORY_OTHER);
                                lastLog = "";
                                refreshLog();
                                Toast.makeText(SoftwareLogActivity.this,
                                        "日志已清空", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .show();
            }
        });
        for (int i = 0; i < CATEGORY_BUTTON_IDS.length; i++) {
            final int category = CATEGORY_VALUES[i];
            Button btn = (Button) findViewById(CATEGORY_BUTTON_IDS[i]);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedCategory = category;
                    updateCategoryButtons();
                    lastLog = "";
                    refreshLog();
                }
            });
        }
        updateCategoryButtons();
        findViewById(R.id.btn_cat_all).requestFocus();
        AppLog.i("打开软件日志", AppLog.CATEGORY_OTHER);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.i("软件日志界面显示", AppLog.CATEGORY_OTHER);
        ui.removeCallbacks(logTicker);
        ui.post(logTicker);
    }

    @Override
    protected void onPause() {
        AppLog.i("软件日志界面隐藏", AppLog.CATEGORY_OTHER);
        ui.removeCallbacks(logTicker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(logTicker);
        super.onDestroy();
    }

    private void refreshLog() {
        String text = AppLog.tail(400, selectedCategory);
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        String body = count == 0 ? getString(R.string.software_log_empty_category) : text;
        String key = selectedCategory + "|" + body;
        if (key.equals(lastLog)) {
            return;
        }
        lastLog = key;
        detailView.setText(body);
        logSummary.setText(getString(R.string.software_log_summary, count));
        logScroll.post(new Runnable() {
            @Override
            public void run() {
                // 直接滚动到底部，避免 fullScroll(FOCUS_DOWN) 把焦点从分类按钮移到日志文本。
                logScroll.scrollTo(0, detailView.getHeight());
            }
        });
    }

    private void updateCategoryButtons() {
        for (int i = 0; i < CATEGORY_BUTTON_IDS.length; i++) {
            Button btn = (Button) findViewById(CATEGORY_BUTTON_IDS[i]);
            boolean selected = CATEGORY_VALUES[i] == selectedCategory;
            btn.setBackgroundResource(selected
                    ? R.drawable.btn_primary : R.drawable.btn_secondary);
            btn.setTextColor(selected ? Color.WHITE
                    : getResources().getColor(R.color.btn_text));
            btn.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }
}
