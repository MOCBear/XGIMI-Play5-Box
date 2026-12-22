package local.play5.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 活动监视器：运行内存、系统内存、CPU 核心、能耗、正在运行的应用。 */
public class ActivityMonitorActivity extends Activity {

    private static final long SAMPLE_MS = 2000L;
    private static final int MODE_FULL = 0;
    private static final int MODE_COMPACT = 1;
    private static final int MODE_GRID = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable reclaimAfterDetail = new Runnable() {
        @Override
        public void run() {
            AppIconCache.clear();
            System.runFinalization();
            Runtime.getRuntime().gc();
        }
    };

    private MonitorSampler sampler;
    private volatile boolean sampling;
    private volatile int generation;
    private volatile boolean refreshNow;
    private Thread samplerThread;
    private boolean enableBusy;

    private Button btnBack;
    private Button btnRefresh;
    private Button btnEnableAdb;
    private DonutChartView ramRing;
    private LinearLayout ramLegend;
    private TextView ramSwap;
    private DonutChartView storageRing;
    private LinearLayout storageLegend;
    private TextView cpuTotal;
    private LinearLayout cpuCores;
    private LinearLayout cpuGrid;
    private TextView energyPercent;
    private TextView energyDetail;
    private ProgressBar energyBar;
    private TextView appsStatus;
    private TextView appsHint;
    private ListView processList;
    private View appsFallback;
    private ScrollView leftScroll;
    private View ramCard;
    private View storageCard;
    private View ramTitle;
    private View storageHeader;
    private View cpuCard;
    private View cpuHeader;
    private View energyCard;
    private LinearLayout leftContent;
    private LinearLayout memoryRow;
    private LinearLayout ramBody;
    private LinearLayout storageBody;
    private LayoutPlan appliedPlan;
    private ViewTreeObserver.OnGlobalLayoutListener layoutListener;
    private int fullCpuRowHeightPx;
    private int compactCpuRowHeightPx;
    private int gridCpuRowHeightPx;
    private int ramTitleHeightPx;
    private int storageHeaderHeightPx;
    private int ramLegendHeightPx;
    private int storageLegendHeightPx;

    private ProcessListAdapter adapter;
    private Button btnAppType;
    private TextView processEmpty;
    private boolean appsAvailable;
    private boolean detailOpened;
    private long lastPssReclaimAt;

    private static final long PSS_RECLAIM_THRESHOLD_KB = 34L * 1024L;
    private int selectedAppType = AppCategory.ALL;
    private final List<ProcessInfo> allProcesses = new ArrayList<ProcessInfo>();

    private static final String STATE_APP_TYPE = "monitor_app_type";

    private static final class CoreRow {
        View row;
        ProgressBar bar;
        TextView pct;
        TextView freq;
    }

    private static final class LegendRow {
        View row;
        View dot;
        TextView name;
        TextView size;
        TextView pct;
    }

    private static final class LayoutPlan {
        final int mode;
        final int ramCardHeight;
        final int storageCardHeight;
        final int ringSize;

        LayoutPlan(int mode, int ramCardHeight, int storageCardHeight, int ringSize) {
            this.mode = mode;
            this.ramCardHeight = ramCardHeight;
            this.storageCardHeight = storageCardHeight;
            this.ringSize = ringSize;
        }

        boolean sameAs(LayoutPlan other) {
            return other != null
                    && mode == other.mode
                    && ramCardHeight == other.ramCardHeight
                    && storageCardHeight == other.storageCardHeight
                    && ringSize == other.ringSize;
        }
    }

    private final List<CoreRow> coreRows = new ArrayList<CoreRow>();
    private final List<TextView> coreGridCells = new ArrayList<TextView>();
    private final List<LegendRow> ramRows = new ArrayList<LegendRow>();
    private final List<LegendRow> storageRows = new ArrayList<LegendRow>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_monitor);

        sampler = new MonitorSampler(getApplicationContext());
        bindViews();

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshNow = true;
            }
        });
        btnEnableAdb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                enableAdbAndRefresh();
            }
        });

        adapter = new ProcessListAdapter(this);
        processList.setAdapter(adapter);
        processList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                ProcessInfo info = adapter.getItem(position);
                if (info == null || info.packageName == null
                        || info.packageName.isEmpty()) {
                    Toast.makeText(ActivityMonitorActivity.this,
                            R.string.monitor_app_detail_unavailable,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent intent = new Intent(ActivityMonitorActivity.this,
                        AppDetailActivity.class);
                intent.putExtra(AppDetailActivity.EXTRA_PACKAGE, info.packageName);
                detailOpened = true;
                startActivity(intent);
            }
        });
        btnAppType.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAppTypeDialog();
            }
        });
        updateAppTypeButton();
        if (savedInstanceState != null) {
            int saved = savedInstanceState.getInt(STATE_APP_TYPE, AppCategory.ALL);
            if (saved >= AppCategory.ALL && saved <= AppCategory.OTHER) {
                selectedAppType = saved;
                updateAppTypeButton();
            }
        }

        initAdaptiveMetrics();
        setupLegends();
        buildCoreRows(Math.max(1, Runtime.getRuntime().availableProcessors()));
        layoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                updateAdaptiveLayout();
            }
        };
        leftContent.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        AppLog.i("打开活动监视器", AppLog.CATEGORY_OTHER);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_APP_TYPE, selectedAppType);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLog.i("活动监视器界面显示", AppLog.CATEGORY_OTHER);
        if (detailOpened) {
            detailOpened = false;
            AppIconCache.clear();
            Runtime.getRuntime().gc();
            ui.removeCallbacks(reclaimAfterDetail);
            ui.postDelayed(reclaimAfterDetail, 1500L);
        }
        ConnectionMonitor.start(this);
        sampler.reset();
        startSampler();
    }

    @Override
    protected void onPause() {
        AppLog.i("活动监视器界面隐藏", AppLog.CATEGORY_OTHER);
        stopSampler();
        ConnectionMonitor.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopSampler();
        ui.removeCallbacks(reclaimAfterDetail);
        if (layoutListener != null && leftContent != null) {
            ViewTreeObserver vto = leftContent.getViewTreeObserver();
            if (vto.isAlive()) {
                vto.removeOnGlobalLayoutListener(layoutListener);
            }
            layoutListener = null;
        }
        sampler.close();
        super.onDestroy();
    }

    private void bindViews() {
        btnBack = (Button) findViewById(R.id.btn_back);
        btnRefresh = (Button) findViewById(R.id.btn_refresh);
        btnEnableAdb = (Button) findViewById(R.id.btn_enable_adb);

        ramRing = (DonutChartView) findViewById(R.id.ram_ring);
        ramLegend = (LinearLayout) findViewById(R.id.ram_legend);
        storageRing = (DonutChartView) findViewById(R.id.storage_ring);
        storageLegend = (LinearLayout) findViewById(R.id.storage_legend);
        cpuTotal = (TextView) findViewById(R.id.cpu_total);
        cpuCores = (LinearLayout) findViewById(R.id.cpu_cores);
        cpuGrid = (LinearLayout) findViewById(R.id.cpu_grid);
        energyPercent = (TextView) findViewById(R.id.energy_percent);
        energyDetail = (TextView) findViewById(R.id.energy_detail);
        energyBar = (ProgressBar) findViewById(R.id.energy_bar);
        appsStatus = (TextView) findViewById(R.id.apps_status);
        appsHint = (TextView) findViewById(R.id.apps_hint);
        processList = (ListView) findViewById(R.id.process_list);
        processEmpty = (TextView) findViewById(R.id.process_empty);
        btnAppType = (Button) findViewById(R.id.btn_app_type);
        appsFallback = findViewById(R.id.apps_fallback);
        leftScroll = (ScrollView) findViewById(R.id.left_scroll);
        leftContent = (LinearLayout) findViewById(R.id.left_content);
        memoryRow = (LinearLayout) findViewById(R.id.memory_row);
        ramCard = findViewById(R.id.ram_card);
        storageCard = findViewById(R.id.storage_card);
        ramTitle = findViewById(R.id.ram_title);
        storageHeader = findViewById(R.id.storage_header);
        ramBody = (LinearLayout) findViewById(R.id.ram_body);
        storageBody = (LinearLayout) findViewById(R.id.storage_body);
        cpuCard = findViewById(R.id.cpu_card);
        cpuHeader = findViewById(R.id.cpu_header);
        energyCard = findViewById(R.id.energy_card);
    }

    private void updateAdaptiveLayout() {
        if (leftScroll == null || cpuCard == null || cpuHeader == null
                || energyCard == null || memoryRow == null) {
            return;
        }
        int available = leftScroll.getHeight();
        int headerHeight = cpuHeader.getHeight();
        int energyHeight = energyCard.getHeight();
        if (available <= 0 || headerHeight <= 0 || energyHeight <= 0 || coreRows.isEmpty()) {
            return;
        }
        int coreCount = coreRows.size();
        int cpuFixedHeight = cpuCard.getPaddingTop() + cpuCard.getPaddingBottom()
                + headerHeight + dp(2);
        int normalCpuHeight = cpuFixedHeight + coreCount * fullCpuRowHeightPx;
        int compactCpuHeight = cpuFixedHeight + coreCount * compactCpuRowHeightPx;
        int gridRows = (coreCount + 1) / 2;
        int gridCpuHeight = cpuFixedHeight + gridRows * gridCpuRowHeightPx
                + Math.max(0, gridRows - 1) * dp(4);
        int ramPadding = ramCard.getPaddingTop() + ramCard.getPaddingBottom();
        int storagePadding = storageCard.getPaddingTop() + storageCard.getPaddingBottom();
        int fullRamBase = Math.max(dp(170), ramPadding + ramTitleHeightPx
                + Math.max(dp(124), ramLegendHeightPx));
        int fullStorageBase = Math.max(dp(180), storagePadding + storageHeaderHeightPx
                + Math.max(dp(124), storageLegendHeightPx));
        int fullMemoryBase = fullRamBase + dp(8) + fullStorageBase;
        int compactMemoryBase = dp(150);
        int gap = dp(8) * 2;
        int fullRequired = fullMemoryBase + gap + normalCpuHeight + energyHeight;
        int compactRequired = compactMemoryBase + gap + compactCpuHeight + energyHeight;
        int mode;
        if (available >= fullRequired) {
            mode = MODE_FULL;
        } else if (available >= compactRequired) {
            mode = MODE_COMPACT;
        } else {
            mode = MODE_GRID;
        }
        int cpuHeight = mode == MODE_FULL ? normalCpuHeight
                : mode == MODE_COMPACT ? compactCpuHeight : gridCpuHeight;
        int memAvail = available - gap - cpuHeight - energyHeight;
        int rowWidth = memoryRow.getWidth();
        if (rowWidth <= 0) {
            rowWidth = leftContent.getWidth();
        }
        if (rowWidth <= 0) {
            rowWidth = leftScroll.getWidth();
        }
        int paddingH = ramCard.getPaddingLeft() + ramCard.getPaddingRight();
        int paddingV = ramCard.getPaddingTop() + ramCard.getPaddingBottom();
        int ramHeight;
        int storageHeight;
        int ringSize;
        if (mode == MODE_FULL) {
            int extra = Math.max(0, memAvail - fullMemoryBase);
            ramHeight = fullRamBase + extra / 2;
            storageHeight = fullStorageBase + extra - extra / 2;
            int baseRing = dp(124) + extra / 2;
            int innerWidth = rowWidth - paddingH;
            int ringByWidth = innerWidth > 0 ? innerWidth * 45 / 100 : baseRing;
            ringSize = Math.min(baseRing, ringByWidth);
        } else {
            int cardHeight = Math.max(compactMemoryBase, memAvail);
            ramHeight = cardHeight;
            storageHeight = cardHeight;
            int cardWidth = Math.max(0, (rowWidth - dp(8)) / 2);
            int innerWidth = cardWidth - paddingH;
            int innerHeight = cardHeight - paddingV;
            if (innerWidth > 0 && innerHeight > 0) {
                ringSize = Math.min(innerWidth, innerHeight);
            } else {
                ringSize = dp(124);
            }
        }
        LayoutPlan plan = new LayoutPlan(mode, ramHeight, storageHeight, ringSize);
        if (plan.sameAs(appliedPlan)) {
            updateLeftScrollFocus();
            return;
        }
        appliedPlan = plan;
        applyMemoryLayout(plan);
        applyCpuLayout(plan);
        leftScroll.post(new Runnable() {
            @Override
            public void run() {
                updateLeftScrollFocus();
            }
        });
    }

    private void initAdaptiveMetrics() {
        int cpuLineHeight = lineHeightOf(11f);
        fullCpuRowHeightPx = Math.max(dp(22), cpuLineHeight + dp(4));
        compactCpuRowHeightPx = Math.max(dp(20), cpuLineHeight + dp(4));
        gridCpuRowHeightPx = Math.max(dp(20), cpuLineHeight + dp(2));
        ramTitleHeightPx = lineHeightOf(12f) + dp(2);
        storageHeaderHeightPx = Math.max(lineHeightOf(12f), lineHeightOf(10f)) + dp(2);
    }

    private int lineHeightOf(float sp) {
        TextView sample = new TextView(this);
        sample.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return sample.getLineHeight();
    }

    private void updateLeftScrollFocus() {
        if (leftScroll == null || leftContent == null) {
            return;
        }
        boolean overflow = leftContent.getHeight() > leftScroll.getHeight();
        if (overflow == leftScroll.isFocusable()) {
            return;
        }
        leftScroll.setFocusable(overflow);
        if (!overflow && leftScroll.isFocused()) {
            View target = processList.getVisibility() == View.VISIBLE ? processList : btnRefresh;
            target.requestFocus();
        }
    }

    private void applyMemoryLayout(LayoutPlan plan) {
        boolean compact = plan.mode != MODE_FULL;
        memoryRow.setOrientation(compact ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        LinearLayout.LayoutParams ramLp =
                (LinearLayout.LayoutParams) ramCard.getLayoutParams();
        ramLp.width = compact ? 0 : ViewGroup.LayoutParams.MATCH_PARENT;
        ramLp.height = plan.ramCardHeight;
        ramLp.weight = compact ? 1f : 0f;
        ramLp.setMargins(0, 0, 0, 0);
        ramCard.setLayoutParams(ramLp);

        LinearLayout.LayoutParams storageLp =
                (LinearLayout.LayoutParams) storageCard.getLayoutParams();
        storageLp.width = compact ? 0 : ViewGroup.LayoutParams.MATCH_PARENT;
        storageLp.height = plan.storageCardHeight;
        storageLp.weight = compact ? 1f : 0f;
        storageLp.setMargins(compact ? dp(8) : 0, compact ? 0 : dp(8), 0, 0);
        storageCard.setLayoutParams(storageLp);

        int visibility = compact ? View.GONE : View.VISIBLE;
        ramTitle.setVisibility(visibility);
        storageHeader.setVisibility(visibility);
        ramLegend.setVisibility(visibility);
        storageLegend.setVisibility(visibility);
        ramBody.setGravity(compact ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        storageBody.setGravity(compact ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        setRingSize(ramRing, plan.ringSize);
        setRingSize(storageRing, plan.ringSize);
    }

    private void setRingSize(DonutChartView ring, int sizePx) {
        ViewGroup.LayoutParams lp = ring.getLayoutParams();
        if (lp != null && lp.width == sizePx && lp.height == sizePx) {
            return;
        }
        ring.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
    }

    private void applyCpuLayout(LayoutPlan plan) {
        boolean grid = plan.mode == MODE_GRID;
        boolean full = plan.mode == MODE_FULL;
        cpuCores.setVisibility(grid ? View.GONE : View.VISIBLE);
        cpuGrid.setVisibility(grid ? View.VISIBLE : View.GONE);
        for (int i = 0; i < coreRows.size(); i++) {
            CoreRow cr = coreRows.get(i);
            cr.row.setVisibility(View.VISIBLE);
            cr.bar.setVisibility(full ? View.VISIBLE : View.GONE);

            LinearLayout.LayoutParams rowLp =
                    (LinearLayout.LayoutParams) cr.row.getLayoutParams();
            rowLp.height = full ? fullCpuRowHeightPx : compactCpuRowHeightPx;
            cr.row.setLayoutParams(rowLp);

            LinearLayout.LayoutParams pctLp =
                    (LinearLayout.LayoutParams) cr.pct.getLayoutParams();
            pctLp.width = full ? dp(48) : 0;
            pctLp.weight = full ? 0f : 1f;
            cr.pct.setLayoutParams(pctLp);
        }
    }

    /* ------------------------------------------------------------------ */
    /* 采样线程                                                            */
    /* ------------------------------------------------------------------ */

    private void startSampler() {
        if (sampling) {
            return;
        }
        sampling = true;
        final int myGen = ++generation;
        refreshNow = true;
        samplerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (sampling && generation == myGen) {
                    MonitorSample sample = null;
                    try {
                        sample = sampler.sample();
                    } catch (Throwable t) {
                        AppLog.w("监控采样异常：" + t, AppLog.CATEGORY_OTHER);
                    }
                    final MonitorSample s = sample;
                    if (s != null) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (sampling && generation == myGen) {
                                    applySample(s);
                                }
                            }
                        });
                    }
                    long deadline = System.currentTimeMillis() + SAMPLE_MS;
                    while (sampling && generation == myGen && !refreshNow
                            && System.currentTimeMillis() < deadline) {
                        try {
                            Thread.sleep(100L);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    refreshNow = false;
                }
            }
        }, "monitor-sampler");
        samplerThread.start();
    }

    private void stopSampler() {
        sampling = false;
        generation++;
        refreshNow = true;
        Thread t = samplerThread;
        samplerThread = null;
        if (t != null) {
            t.interrupt();
            try {
                t.join(300L);
            } catch (InterruptedException ignored) {
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* UI 更新                                                             */
    /* ------------------------------------------------------------------ */

    private void applySample(MonitorSample s) {
        updateMemory(s);
        updateCpu(s);
        updateEnergy(s);
        updateApps(s);
        maybeReclaimMemory(s);
    }

    private void maybeReclaimMemory(MonitorSample s) {
        long myPid = android.os.Process.myPid();
        long selfPss = -1L;
        for (ProcessInfo p : s.processes) {
            if (p.pid == myPid) {
                selfPss = p.pssKb;
                break;
            }
        }
        if (selfPss < PSS_RECLAIM_THRESHOLD_KB) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastPssReclaimAt < 1500L) {
            return;
        }
        lastPssReclaimAt = now;
        AppIconCache.clear();
        Runtime.getRuntime().gc();
    }

    private void updateMemory(MonitorSample s) {
        int accent = getResources().getColor(R.color.accent);
        int freeColor = getResources().getColor(R.color.chart_free);

        long total = s.memTotalKb;
        if (total > 0) {
            long avail = Math.max(0, s.memAvailableKb);
            long used = Math.max(0, total - avail);
            double pct = used * 100.0 / total;
            List<DonutChartView.Segment> segs = new ArrayList<DonutChartView.Segment>();
            segs.add(new DonutChartView.Segment((float) used, accent));
            segs.add(new DonutChartView.Segment((float) avail, freeColor));
            ramRing.setData(segs, getString(R.string.monitor_cat_used),
                    fmtRingBytes(used * 1024L),
                    "/ 总共 " + fmtRingBytes(total * 1024L));
            setLegend(ramRows.get(0), accent, getString(R.string.monitor_cat_used),
                    used * 1024L, pct);
            setLegend(ramRows.get(1), freeColor, getString(R.string.monitor_cat_free),
                    avail * 1024L, 100.0 - pct);
            long swapTotal = s.swapTotalKb;
            if (swapTotal > 0) {
                long swapUsed = Math.max(0, swapTotal - s.swapFreeKb);
                ramSwap.setText("Swap " + fmtBytes(swapUsed * 1024L)
                        + " / " + fmtBytes(swapTotal * 1024L));
            } else {
                ramSwap.setText("");
            }
        } else {
            ramRing.setData(null, getString(R.string.monitor_cat_used), "—", "");
            setLegend(ramRows.get(0), accent, getString(R.string.monitor_cat_used), 0, 0);
            setLegend(ramRows.get(1), freeColor, getString(R.string.monitor_cat_free), 0, 0);
            hideLegend(ramRows.get(0));
            hideLegend(ramRows.get(1));
            ramSwap.setText("");
        }

        long stTotal = s.storageTotalBytes;
        if (stTotal > 0) {
            long avail = Math.max(0, s.storageAvailableBytes);
            long used = Math.max(0, stTotal - avail);
            double usedPct = used * 100.0 / stTotal;
            if (!s.storageCategoriesAvailable) {
                List<DonutChartView.Segment> segs = new ArrayList<DonutChartView.Segment>();
                segs.add(new DonutChartView.Segment((float) used, accent));
                segs.add(new DonutChartView.Segment((float) avail, freeColor));
                storageRing.setData(segs, getString(R.string.monitor_cat_used),
                        fmtRingBytes(used),
                        "/ 总共 " + fmtRingBytes(stTotal));
                setLegend(storageRows.get(0), accent, getString(R.string.monitor_cat_used),
                        used, usedPct);
                setLegend(storageRows.get(1), freeColor, getString(R.string.monitor_cat_free),
                        avail, 100.0 - usedPct);
                for (int i = 2; i < storageRows.size(); i++) {
                    hideLegend(storageRows.get(i));
                }
                return;
            }

            int[] colors = {
                    getResources().getColor(R.color.chart_app),
                    getResources().getColor(R.color.chart_app_data),
                    getResources().getColor(R.color.chart_images),
                    getResources().getColor(R.color.chart_videos),
                    getResources().getColor(R.color.chart_audio),
                    getResources().getColor(R.color.chart_downloads),
                    getResources().getColor(R.color.chart_other)
            };
            String[] names = {
                    getString(R.string.monitor_cat_apps),
                    getString(R.string.monitor_cat_app_data),
                    getString(R.string.monitor_cat_images),
                    getString(R.string.monitor_cat_videos),
                    getString(R.string.monitor_cat_audio),
                    getString(R.string.monitor_cat_downloads),
                    getString(R.string.monitor_cat_other)
            };
            long[] cats = {
                    s.storageAppsBytes, s.storageAppDataBytes, s.storageImagesBytes,
                    s.storageVideosBytes, s.storageAudioBytes, s.storageDownloadsBytes, 0
            };
            long known = 0;
            for (int i = 0; i < 6; i++) {
                if (cats[i] < 0) {
                    cats[i] = 0;
                }
                known += cats[i];
            }
            if (known > used && known > 0) {
                for (int i = 0; i < 6; i++) {
                    cats[i] = (long) (cats[i] * (double) used / known);
                }
                known = 0;
                for (int i = 0; i < 6; i++) {
                    known += cats[i];
                }
            }
            cats[6] = Math.max(0, used - known);

            List<DonutChartView.Segment> segs = new ArrayList<DonutChartView.Segment>();
            for (int i = 0; i < cats.length; i++) {
                if (cats[i] > 0) {
                    segs.add(new DonutChartView.Segment((float) cats[i], colors[i]));
                }
            }
            if (avail > 0) {
                segs.add(new DonutChartView.Segment((float) avail, freeColor));
            }
            storageRing.setData(segs, getString(R.string.monitor_cat_used),
                    fmtRingBytes(used),
                    "/ 总共 " + fmtRingBytes(stTotal));
            for (int i = 0; i < cats.length; i++) {
                setLegend(storageRows.get(i), colors[i], names[i], cats[i],
                        cats[i] * 100.0 / stTotal);
            }
            setLegend(storageRows.get(7), freeColor, getString(R.string.monitor_cat_free),
                    avail, avail * 100.0 / stTotal);
        } else {
            storageRing.setData(null, getString(R.string.monitor_cat_used), "—", "");
            for (LegendRow row : storageRows) {
                hideLegend(row);
            }
        }
    }

    private void setupLegends() {
        ramLegend.removeAllViews();
        ramRows.clear();
        ramRows.add(buildLegendRow(ramLegend, 24, 12f));
        ramRows.add(buildLegendRow(ramLegend, 24, 12f));
        ramSwap = new TextView(this);
        ramSwap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        ramSwap.setTextColor(getResources().getColor(R.color.text_dim));
        ramSwap.setSingleLine(true);
        int ramSwapHeight = Math.max(dp(14), ramSwap.getLineHeight() + dp(2));
        ramSwap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ramSwapHeight));
        ramLegend.addView(ramSwap);

        storageLegend.removeAllViews();
        storageRows.clear();
        for (int i = 0; i < 8; i++) {
            storageRows.add(buildLegendRow(storageLegend, 16, 10f));
        }
        ramLegendHeightPx = legendRowHeight(ramRows.get(0)) * ramRows.size() + ramSwapHeight;
        storageLegendHeightPx = legendRowHeight(storageRows.get(0)) * storageRows.size();
    }

    private int legendRowHeight(LegendRow row) {
        return row.row.getLayoutParams().height;
    }

    private LegendRow buildLegendRow(LinearLayout parent, int heightDp, float textSizeSp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(5);
        dot.setLayoutParams(dlp);

        TextView name = new TextView(this);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        name.setTextColor(getResources().getColor(R.color.text_dim));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f));

        TextView size = new TextView(this);
        size.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        size.setTextColor(getResources().getColor(R.color.text));
        size.setGravity(Gravity.END);
        size.setSingleLine(true);
        size.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

        TextView pct = new TextView(this);
        pct.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        pct.setTextColor(getResources().getColor(R.color.text_dim));
        pct.setGravity(Gravity.END);
        pct.setSingleLine(true);
        pct.setLayoutParams(new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT));

        int lineHeight = Math.max(name.getLineHeight(),
                Math.max(size.getLineHeight(), pct.getLineHeight()));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(dp(heightDp), lineHeight + dp(2))));
        row.addView(dot);
        row.addView(name);
        row.addView(size);
        row.addView(pct);
        parent.addView(row);

        LegendRow lr = new LegendRow();
        lr.row = row;
        lr.dot = dot;
        lr.name = name;
        lr.size = size;
        lr.pct = pct;
        return lr;
    }

    private void setLegend(LegendRow row, int color, String name, long bytes, double pct) {
        row.row.setVisibility(View.VISIBLE);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        row.dot.setBackground(gd);
        row.name.setText(name);
        row.size.setText(fmtBytes(bytes));
        row.pct.setText(pct < 0 ? "—" : String.format(Locale.US, "%.1f%%", pct));
    }

    private void hideLegend(LegendRow row) {
        row.row.setVisibility(View.GONE);
    }

    private void updateCpu(MonitorSample s) {
        cpuTotal.setText("总占用 " + fmtPct(s.cpuPercent));
        for (int i = 0; i < coreRows.size(); i++) {
            MonitorSample.Core core = null;
            for (MonitorSample.Core c : s.cores) {
                if (c.index == i) {
                    core = c;
                    break;
                }
            }
            CoreRow row = coreRows.get(i);
            String pctText = "—";
            if (core != null && core.percent >= 0) {
                row.bar.setProgress((int) Math.round(core.percent));
                pctText = fmtCpu(core.percent);
            } else {
                row.bar.setProgress(0);
            }
            row.pct.setText(pctText);
            if (i < coreGridCells.size()) {
                coreGridCells.get(i).setText("核心 " + i + "：" + pctText);
            }
            if (core != null && core.freqMHz > 0) {
                row.freq.setText(String.format(Locale.US, "%.1f GHz", core.freqMHz / 1000.0));
            } else {
                row.freq.setText("");
            }
        }
    }

    private void updateEnergy(MonitorSample s) {
        double pct = s.cpuPercent;
        energyBar.setProgress(pct < 0 ? 0 : (int) Math.round(pct));
        energyPercent.setText(pct < 0 ? "—"
                : "CPU 相对能耗（估算） " + fmtPercent(pct));

        StringBuilder sb = new StringBuilder();
        sb.append("供电：").append(s.acOnline ? "AC 已连接" : "AC 未连接")
                .append(" · ").append(s.usbOnline ? "USB 已连接" : "USB 未连接");
        if (s.batteryPresent) {
            sb.append("\n电池：")
                    .append(s.batteryCapacity >= 0 ? (s.batteryCapacity + "%") : "已检测到")
                    .append(" · 硬件功耗：");
            if (s.powerMwAvailable) {
                sb.append(String.format(Locale.US, "%.2f W", s.powerMw / 1000.0));
            } else {
                sb.append("不可用");
            }
        }
        if (s.topProcess != null && !s.topProcess.isEmpty()) {
            sb.append("\n最高占用：").append(s.topProcess);
        }
        energyDetail.setText(sb.toString());
    }

    private void updateApps(MonitorSample s) {
        if (s.adbAvailable) {
            appsAvailable = true;
            appsFallback.setVisibility(View.GONE);
            allProcesses.clear();
            allProcesses.addAll(s.processes);
            applyAppTypeFilter(false);
        } else {
            appsAvailable = false;
            processList.setVisibility(View.GONE);
            processEmpty.setVisibility(View.GONE);
            appsFallback.setVisibility(View.VISIBLE);
            allProcesses.clear();
            adapter.setData(null);
            appsStatus.setText(s.adbAuthRequired ? "需要 ADB 授权" : "本地 ADB 未连接");
            if (s.adbAuthRequired) {
                appsHint.setText(R.string.monitor_hint_auth);
                btnEnableAdb.setVisibility(View.GONE);
            } else {
                String hint = getString(R.string.monitor_hint_no_adb);
                if (s.adbMessage != null && !s.adbMessage.isEmpty()) {
                    hint = hint + "\n" + s.adbMessage;
                }
                appsHint.setText(hint);
                btnEnableAdb.setVisibility(View.VISIBLE);
                if (!enableBusy) {
                    btnEnableAdb.setEnabled(true);
                }
            }
        }
    }

    private void updateAppTypeButton() {
        if (btnAppType == null) {
            return;
        }
        btnAppType.setText(getString(R.string.monitor_app_type_button,
                getString(AppCategory.labelRes(selectedAppType))));
    }

    private void showAppTypeDialog() {
        int count = AppCategory.count();
        final CharSequence[] labels = new CharSequence[count];
        for (int i = 0; i < count; i++) {
            labels[i] = getString(AppCategory.labelRes(AppCategory.categoryAt(i)));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.monitor_app_type)
                .setSingleChoiceItems(labels, AppCategory.indexOf(selectedAppType),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                selectedAppType = AppCategory.categoryAt(which);
                                updateAppTypeButton();
                                if (appsAvailable) {
                                    applyAppTypeFilter(true);
                                }
                                dialog.dismiss();
                            }
                        })
                .setNegativeButton(R.string.app_cancel, null)
                .show();
    }

    private void applyAppTypeFilter(boolean resetScroll) {
        int keepPid = -1;
        if (!resetScroll && processList.isFocused()) {
            int position = processList.getSelectedItemPosition();
            if (position >= 0 && position < adapter.getCount()) {
                keepPid = adapter.getItem(position).pid;
            }
        }
        List<ProcessInfo> filtered = new ArrayList<ProcessInfo>();
        int total = allProcesses.size();
        for (ProcessInfo p : allProcesses) {
            boolean match;
            if (selectedAppType == AppCategory.ALL) {
                match = true;
            } else if (selectedAppType == AppCategory.SYSTEM) {
                match = p.systemApp;
            } else {
                match = p.appType == selectedAppType;
            }
            if (match) {
                filtered.add(p);
            }
        }
        adapter.setData(filtered);
        boolean empty = filtered.isEmpty();
        boolean listHadFocus = processList.isFocused();
        processList.setVisibility(empty ? View.GONE : View.VISIBLE);
        processEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!empty) {
            if (resetScroll) {
                processList.setSelectionFromTop(0, 0);
            } else if (keepPid >= 0) {
                for (int i = 0; i < filtered.size(); i++) {
                    if (filtered.get(i).pid == keepPid) {
                        processList.setSelection(i);
                        break;
                    }
                }
            } else if (!processList.isFocused()) {
                processList.setSelectionFromTop(0, 0);
            }
        }
        if (empty && listHadFocus) {
            btnAppType.requestFocus();
        }
        if (selectedAppType == AppCategory.ALL) {
            appsStatus.setText("本地 ADB 已连接 · " + total + " 个进程");
        } else {
            appsStatus.setText("本地 ADB 已连接 · "
                    + getString(AppCategory.labelRes(selectedAppType)) + " "
                    + filtered.size() + " / " + total + " 个进程");
        }
    }

    private void enableAdbAndRefresh() {
        if (enableBusy) {
            return;
        }
        AdbMaintenance.setUserDisabled(ActivityMonitorActivity.this, false);
        enableBusy = true;
        btnEnableAdb.setEnabled(false);
        btnEnableAdb.setText("正在开启…");
        appsHint.setText("正在尝试开启网络 ADB…");
        AppLog.i("活动监视器：尝试开启网络 ADB", AppLog.CATEGORY_OTHER);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AdbEngine.Report r = AdbEngine.enable();
                if (!r.log.isEmpty()) {
                    AppLog.i(r.log, AppLog.CATEGORY_OTHER);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        enableBusy = false;
                        btnEnableAdb.setText(R.string.monitor_enable_adb);
                        btnEnableAdb.setEnabled(true);
                        Toast.makeText(ActivityMonitorActivity.this,
                                r.reusedExisting
                                        ? "网络 ADB 已连接（端口 " + r.port + "），已直接复用"
                                        : (r.ok
                                        ? "已请求开启网络 ADB（端口 " + r.port + "），等待本地连接…"
                                        : "开启网络 ADB 失败：" + r.summary),
                                Toast.LENGTH_SHORT).show();
                        refreshNow = true;
                    }
                });
            }
        }, "monitor-enable-adb").start();
    }

    /* ------------------------------------------------------------------ */
    /* 行构建与格式化                                                      */
    /* ------------------------------------------------------------------ */

    private void buildCoreRows(int count) {
        cpuCores.removeAllViews();
        cpuGrid.removeAllViews();
        coreRows.clear();
        coreGridCells.clear();
        int accent = getResources().getColor(R.color.accent);
        int stroke = getResources().getColor(R.color.panel_stroke);
        for (int i = 0; i < count; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, fullCpuRowHeightPx));

            TextView name = new TextView(this);
            name.setText("核心 " + i);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            name.setTextColor(getResources().getColor(R.color.text_dim));
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));

            ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgressTintList(ColorStateList.valueOf(accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(stroke));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(8), 1f);
            blp.leftMargin = dp(4);
            blp.rightMargin = dp(4);
            bar.setLayoutParams(blp);

            TextView pct = new TextView(this);
            pct.setText("—");
            pct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            pct.setTextColor(getResources().getColor(R.color.text));
            pct.setGravity(Gravity.END);
            pct.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView freq = new TextView(this);
            freq.setText("");
            freq.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            freq.setTextColor(getResources().getColor(R.color.text_dim));
            freq.setGravity(Gravity.END);
            freq.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(62), ViewGroup.LayoutParams.WRAP_CONTENT));

            row.addView(name);
            row.addView(bar);
            row.addView(pct);
            row.addView(freq);
            cpuCores.addView(row);

            CoreRow cr = new CoreRow();
            cr.row = row;
            cr.bar = bar;
            cr.pct = pct;
            cr.freq = freq;
            coreRows.add(cr);
        }

        int gridRows = (count + 1) / 2;
        for (int r = 0; r < gridRows; r++) {
            LinearLayout gridRow = new LinearLayout(this);
            gridRow.setOrientation(LinearLayout.HORIZONTAL);
            gridRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) {
                gridLp.topMargin = dp(4);
            }
            gridRow.setLayoutParams(gridLp);
            for (int c = 0; c < 2; c++) {
                int index = r * 2 + c;
                if (index < count) {
                    TextView cell = new TextView(this);
                    cell.setText("核心 " + index + "：—");
                    cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    cell.setTextColor(getResources().getColor(R.color.text));
                    cell.setSingleLine(true);
                    cell.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                            0, gridCpuRowHeightPx, 1f);
                    if (c == 0) {
                        cellLp.rightMargin = dp(8);
                    }
                    cell.setLayoutParams(cellLp);
                    gridRow.addView(cell);
                    coreGridCells.add(cell);
                } else {
                    View placeholder = new View(this);
                    LinearLayout.LayoutParams placeholderLp =
                            new LinearLayout.LayoutParams(0, gridCpuRowHeightPx, 1f);
                    if (c == 0) {
                        placeholderLp.rightMargin = dp(8);
                    }
                    placeholder.setLayoutParams(placeholderLp);
                    gridRow.addView(placeholder);
                }
            }
            cpuGrid.addView(gridRow);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String fmtPercent(double p) {
        if (p < 0) {
            return "—";
        }
        return String.format(Locale.US, "%.0f%%", p);
    }

    private static String fmtRingBytes(long bytes) {
        if (bytes < 0) {
            return "—";
        }
        if (bytes == 0) {
            return "0 B";
        }
        double gb = bytes / 1073741824.0;
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f GB", gb);
        }
        double mb = bytes / 1048576.0;
        if (mb >= 1.0) {
            return String.format(Locale.US, "%.0f MB", mb);
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    private static String fmtPct(double p) {
        if (p < 0) {
            return "—";
        }
        return String.format(Locale.US, "%.1f%%", p);
    }

    private static String fmtCpu(double p) {
        if (p < 0) {
            return "—";
        }
        return String.format(Locale.US, "%.1f%%", p);
    }

    private static String fmtKb(long kb) {
        if (kb <= 0) {
            return "—";
        }
        return fmtBytes(kb * 1024L);
    }

    private static String fmtBytes(long bytes) {
        if (bytes < 0) {
            return "—";
        }
        if (bytes == 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double gb = bytes / 1073741824.0;
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f GB", gb);
        }
        double mb = bytes / 1048576.0;
        if (mb >= 1.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }
}
