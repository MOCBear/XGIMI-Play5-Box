package local.play5.adb;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import java.security.SecureRandom;
import java.util.List;

import io.nayuki.qrcodegen.QrCode;

/** 扫码安装：局域网二维码，手机浏览器上传 APK 后自动安装。 */
public class ScanInstallActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();

    private ImageView qrView;
    private TextView urlView;
    private TextView statusView;
    private Button btnRefresh;
    private ImageView currentIcon;
    private TextView currentName;
    private TextView currentMeta;
    private TextView installState;

    private ApkUploadServer server;
    private volatile boolean active;
    private volatile boolean starting;
    private volatile int sessionSeq;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        setContentView(R.layout.activity_scan_install);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        qrView = (ImageView) findViewById(R.id.qr_image);
        urlView = (TextView) findViewById(R.id.scan_url);
        statusView = (TextView) findViewById(R.id.scan_status);
        btnRefresh = (Button) findViewById(R.id.btn_refresh_qr);
        currentIcon = (ImageView) findViewById(R.id.current_icon);
        currentName = (TextView) findViewById(R.id.current_name);
        currentMeta = (TextView) findViewById(R.id.current_meta);
        installState = (TextView) findViewById(R.id.install_state);
        Button btnBack = (Button) findViewById(R.id.btn_back);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startServer();
            }
        });
        AppLog.i("打开扫码安装", AppLog.CATEGORY_INSTALL);
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
        startServer();
    }

    @Override
    protected void onPause() {
        active = false;
        sessionSeq++;
        starting = false;
        stopServer();
        clearImages();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        sessionSeq++;
        stopServer();
        clearImages();
        super.onDestroy();
    }

    private void clearImages() {
        if (qrView != null) {
            qrView.setImageDrawable(null);
        }
        if (currentIcon != null) {
            currentIcon.setImageDrawable(null);
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    private void startServer() {
        if (starting) {
            return;
        }
        starting = true;
        stopServer();
        final int seq = ++sessionSeq;
        statusView.setText(R.string.scan_starting);
        statusView.setTextColor(getResources().getColor(R.color.text_dim));
        installState.setText(R.string.scan_starting);
        installState.setTextColor(getResources().getColor(R.color.text_dim));
        showApkInfo(null, null, 0L, null);
        urlView.setText("");
        qrView.setImageDrawable(null);
        final Context app = getApplicationContext();

        new Thread(new Runnable() {
            @Override
            public void run() {
                ApkUploadServer srv = null;
                try {
                    List<String> ips = AdbEngine.lanIps();
                    if (ips == null || ips.isEmpty()) {
                        throw new IllegalStateException("未获取到局域网 IP，请先连接 Wi-Fi");
                    }
                    final String ip = ips.get(0);
                    final String token = randomToken();
                    ApkUploadServer.Listener listener = new ApkUploadServer.Listener() {
                        @Override
                        public void onStatus(final String message) {
                            AppLog.i("扫码安装：" + message, AppLog.CATEGORY_INSTALL);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (seq != sessionSeq || isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    setStatusViews(message,
                                            R.color.text_dim);
                                }
                            });
                        }

                        @Override
                        public void onResult(final boolean ok, final String message) {
                            AppLog.i("扫码安装：" + message, AppLog.CATEGORY_INSTALL);
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (seq != sessionSeq || isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    setStatusViews(message,
                                            ok ? R.color.accent : R.color.chart_other);
                                }
                            });
                        }

                        @Override
                        public void onApkInfo(final String appName, final String versionName,
                                              final long sizeBytes, final Bitmap icon) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (seq != sessionSeq || isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    showApkInfo(appName, versionName, sizeBytes, icon);
                                }
                            });
                        }
                    };
                    srv = new ApkUploadServer(app, token, listener);
                    int port = srv.start();
                    final String url = "http://" + ip + ":" + port + "/?t=" + token;
                    final Bitmap qr = makeQr(url);
                    final ApkUploadServer started = srv;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (seq != sessionSeq || !active || isFinishing() || isDestroyed()) {
                                started.stop();
                                if (seq == sessionSeq) {
                                    starting = false;
                                }
                                return;
                            }
                            server = started;
                            urlView.setText(url);
                            qrView.setImageBitmap(qr);
                            setStatusViews(getString(R.string.scan_waiting),
                                    R.color.text_dim);
                            starting = false;
                            AppLog.i("扫码安装服务已启动：" + url, AppLog.CATEGORY_INSTALL);
                        }
                    });
                } catch (final Exception e) {
                    if (srv != null) {
                        srv.stop();
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (seq == sessionSeq) {
                                starting = false;
                                setStatusViews("启动上传服务失败：" + e.getMessage(),
                                        R.color.chart_other);
                                AppLog.e("扫码安装服务启动失败：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
                            }
                        }
                    });
                }
            }
        }, "scan-server-start").start();
    }

    private void setStatusViews(String message, int colorRes) {
        statusView.setText(message);
        statusView.setTextColor(getResources().getColor(colorRes));
        installState.setText(message);
        installState.setTextColor(getResources().getColor(colorRes));
    }

    private void showApkInfo(String appName, String versionName, long sizeBytes, Bitmap icon) {
        if (appName == null || appName.isEmpty()) {
            currentIcon.setImageResource(android.R.drawable.sym_def_app_icon);
            currentName.setText(R.string.scan_current_app_empty);
            currentMeta.setText(R.string.scan_current_app_meta_empty);
            return;
        }
        if (icon != null) {
            currentIcon.setImageBitmap(icon);
        } else {
            currentIcon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        currentName.setText(appName);
        String version = versionName == null || versionName.isEmpty()
                ? "—" : "v" + versionName;
        currentMeta.setText(getString(R.string.scan_current_app_meta,
                version, fmtBytes(sizeBytes)));
    }

    private static String fmtBytes(long bytes) {
        if (bytes <= 0) {
            return "—";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(java.util.Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(java.util.Locale.US, "%.1f MB", mb);
        }
        return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0);
    }

    private String randomToken() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static Bitmap makeQr(String text) throws Exception {
        QrCode qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int size = qr.size;
        int quiet = 4;
        int scale = 10;
        int pixels = (size + quiet * 2) * scale;
        Bitmap bmp = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint();
        paint.setColor(Color.BLACK);
        paint.setStyle(Paint.Style.FILL);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!qr.getModule(x, y)) {
                    continue;
                }
                int left = (x + quiet) * scale;
                int top = (y + quiet) * scale;
                canvas.drawRect(left, top, left + scale, top + scale, paint);
            }
        }
        return bmp;
    }
}
