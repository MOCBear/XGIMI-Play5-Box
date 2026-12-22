package local.play5.adb;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 软件卸载：已安装应用列表与详情入口。 */
public class SoftwareUninstallActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());

    private ListView appList;
    private AppListAdapter adapter;
    private TextView infoView;
    private Button btnRefresh;
    private Button btnShowSystem;
    private boolean showSystemApps;
    private List<AppItem> allApps = new ArrayList<AppItem>();
    private volatile int loadGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_software_uninstall);

        appList = (ListView) findViewById(R.id.app_list);
        infoView = (TextView) findViewById(R.id.apps_info);
        btnRefresh = (Button) findViewById(R.id.btn_refresh_apps);
        btnShowSystem = (Button) findViewById(R.id.btn_show_system);
        Button btnBack = (Button) findViewById(R.id.btn_back);
        if (savedInstanceState != null) {
            showSystemApps = savedInstanceState.getBoolean("show_system_apps", false);
        }
        updateToggleText();

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadApps();
            }
        });
        btnShowSystem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSystemApps = !showSystemApps;
                applyFilter();
                AppLog.i("软件卸载：显示系统应用=" + (showSystemApps ? "开" : "关"), AppLog.CATEGORY_INSTALL);
            }
        });

        adapter = new AppListAdapter(this);
        appList.setAdapter(adapter);
        appList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppItem item = adapter.getItem(position);
                Intent i = new Intent(SoftwareUninstallActivity.this, AppDetailActivity.class);
                i.putExtra(AppDetailActivity.EXTRA_PACKAGE, item.packageName);
                startActivity(i);
            }
        });

        AppLog.i("打开软件卸载", AppLog.CATEGORY_INSTALL);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("show_system_apps", showSystemApps);
    }

    @Override
    protected void onDestroy() {
        loadGeneration++;
        adapter.setData(null);
        allApps.clear();
        AppIconCache.clear();
        super.onDestroy();
    }

    private void updateToggleText() {
        if (btnShowSystem != null) {
            btnShowSystem.setText(showSystemApps
                    ? R.string.software_show_system_on
                    : R.string.software_show_system_off);
        }
    }

    private void applyFilter() {
        updateToggleText();
        int user = 0;
        int system = 0;
        List<AppItem> shown = new ArrayList<AppItem>();
        for (AppItem item : allApps) {
            if (item.systemApp) {
                system++;
                if (showSystemApps) {
                    shown.add(item);
                }
            } else {
                user++;
                shown.add(item);
            }
        }
        adapter.setData(shown);
        if (showSystemApps) {
            infoView.setText(getString(R.string.software_count_all, allApps.size(), user));
        } else {
            infoView.setText(getString(R.string.software_count_user_only, user, system));
        }
        if (!appList.isFocused()) {
            appList.setSelectionFromTop(0, 0);
        }
    }

    private void loadApps() {
        final int generation = ++loadGeneration;
        btnRefresh.setEnabled(false);
        infoView.setText(R.string.software_loading);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppItem> list = new ArrayList<AppItem>();
                String error = null;
                try {
                    PackageManager pm = getPackageManager();
                    List<PackageInfo> packages = pm.getInstalledPackages(0);
                    for (PackageInfo pi : packages) {
                        if (pi == null || pi.applicationInfo == null) {
                            continue;
                        }
                        try {
                            ApplicationInfo ai = pi.applicationInfo;
                            CharSequence cs = ai.loadLabel(pm);
                            String label = cs == null ? pi.packageName : cs.toString();
                            int flags = ai.flags;
                            boolean system = (flags & ApplicationInfo.FLAG_SYSTEM) != 0
                                    || (flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                            list.add(new AppItem(pi.packageName, label, pi.versionName,
                                    system));
                        } catch (Exception ignored) {
                        }
                    }
                    Collections.sort(list, new Comparator<AppItem>() {
                        @Override
                        public int compare(AppItem a, AppItem b) {
                            if (a.systemApp != b.systemApp) {
                                return a.systemApp ? 1 : -1;
                            }
                            int c = a.label.compareToIgnoreCase(b.label);
                            return c != 0 ? c : a.packageName.compareToIgnoreCase(b.packageName);
                        }
                    });
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String err = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != loadGeneration || isFinishing() || isDestroyed()) {
                            return;
                        }
                        btnRefresh.setEnabled(true);
                        if (err != null) {
                            infoView.setText("读取应用列表失败：" + err);
                            AppLog.e("软件卸载读取应用失败：" + err, AppLog.CATEGORY_INSTALL);
                            return;
                        }
                        allApps = new ArrayList<AppItem>(list);
                        applyFilter();
                        AppLog.i("软件卸载：加载 " + list.size() + " 个应用", AppLog.CATEGORY_INSTALL);
                    }
                });
            }
        }, "software-load").start();
    }
}
