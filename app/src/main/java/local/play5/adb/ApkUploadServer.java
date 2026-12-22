package local.play5.adb;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 局域网 APK 上传服务：仅在扫码安装页面显示期间启动。
 * 使用一次性 token 校验；手机通过浏览器 fetch 直接上传 APK 二进制。
 * 上传后优先通过本地 ADB 静默安装，ADB 不可用时回退到系统安装确认。
 */
public final class ApkUploadServer {

    public interface Listener {
        void onStatus(String message);

        void onResult(boolean ok, String message);

        void onApkInfo(String appName, String versionName, long sizeBytes, Bitmap icon);
    }

    private static final long MAX_UPLOAD = 2L * 1024 * 1024 * 1024;

    private final Context context;
    private final String token;
    private volatile Listener listener;

    private ServerSocket serverSocket;
    private volatile Socket activeSocket;
    private Thread thread;
    private volatile boolean running;
    private int port;

    public ApkUploadServer(Context context, String token, Listener listener) {
        this.context = context.getApplicationContext();
        this.token = token;
        this.listener = listener;
    }

    public int start() throws IOException {
        if (running) {
            return port;
        }
        cleanOldUploads();
        serverSocket = new ServerSocket(0);
        port = serverSocket.getLocalPort();
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "p5-apk-upload");
        thread.start();
        return port;
    }

    public int getPort() {
        return port;
    }

    public boolean isRunning() {
        return running;
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (Exception ignored) {
        }
        Socket active = activeSocket;
        if (active != null) {
            try {
                active.close();
            } catch (Exception ignored) {
            }
            activeSocket = null;
        }
        listener = null;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void cleanOldUploads() {
        try {
            File[] files = context.getCacheDir().listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.getName().startsWith("upload_") && f.getName().endsWith(".apk")) {
                        f.delete();
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void acceptLoop() {
        while (running) {
            Socket socket = null;
            try {
                socket = serverSocket.accept();
                activeSocket = socket;
                if (!running) {
                    return;
                }
                socket.setSoTimeout(120000);
                handle(socket);
            } catch (IOException e) {
                if (running) {
                    AppLog.w("上传服务异常：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
                }
            } catch (Exception e) {
                if (running) {
                    AppLog.e("上传处理异常：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
                }
            } finally {
                if (activeSocket == socket) {
                    activeSocket = null;
                }
                closeQuiet(socket);
            }
        }
    }

    private void handle(Socket socket) throws IOException {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        OutputStream out = new BufferedOutputStream(socket.getOutputStream());

        String requestLine = readLine(in);
        if (requestLine == null) {
            return;
        }
        Map<String, String> headers = new HashMap<String, String>();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int c = line.indexOf(':');
            if (c > 0) {
                headers.put(line.substring(0, c).trim().toLowerCase(Locale.US),
                        line.substring(c + 1).trim());
            }
        }

        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            respond(out, 400, "text/plain; charset=utf-8", "无效请求");
            return;
        }
        String method = parts[0];
        String target = parts[1];
        int q = target.indexOf('?');
        String path = q >= 0 ? target.substring(0, q) : target;
        String query = q >= 0 ? target.substring(q + 1) : "";
        if (!token.equals(queryParam(query, "t"))) {
            respond(out, 403, "text/plain; charset=utf-8", "链接无效或已过期，请在投影仪上重新扫码");
            return;
        }

        if ("GET".equals(method)) {
            if ("/".equals(path) || "/index.html".equals(path)) {
                respond(out, 200, "text/html; charset=utf-8", page());
            } else {
                respond(out, 404, "text/plain; charset=utf-8", "Not found");
            }
            return;
        }
        if ("POST".equals(method) && "/upload".equals(path)) {
            handleUpload(in, out, headers, query);
            return;
        }
        respond(out, 404, "text/plain; charset=utf-8", "Not found");
    }

    private void handleUpload(InputStream in, OutputStream out,
                              Map<String, String> headers, String query) throws IOException {
        String te = headers.get("transfer-encoding");
        long length = parseLong(headers.get("content-length"), -1);
        if (te != null && te.toLowerCase(Locale.US).contains("chunked")) {
            respond(out, 411, "text/plain; charset=utf-8",
                    "浏览器使用了分块上传，请更换浏览器后重试");
            return;
        }
        if (length <= 0 || length > MAX_UPLOAD) {
            respond(out, 413, "text/plain; charset=utf-8", "文件大小无效或超过 2 GB 限制");
            return;
        }
        String fileName = cleanName(queryParam(query, "name"));
        if (fileName.isEmpty()) {
            fileName = "upload.apk";
        }
        notifyApkInfo(null, null, 0L, null);
        if (!fileName.toLowerCase(Locale.US).endsWith(".apk")) {
            String msg = "只允许上传 APK 安装包文件（.apk）";
            notifyResult(false, msg);
            AppLog.w("扫码安装：拒绝非 APK 文件 " + fileName, AppLog.CATEGORY_INSTALL);
            respond(out, 415, "text/plain; charset=utf-8", msg);
            return;
        }
        notifyStatus("正在接收手机上传：" + fileName);
        AppLog.i("扫码安装：开始接收 " + fileName + "（" + length + " 字节）", AppLog.CATEGORY_INSTALL);

        File temp = new File(context.getCacheDir(),
                "upload_" + System.currentTimeMillis() + ".apk");
        try {
            FileOutputStream fos = new FileOutputStream(temp);
            try {
                byte[] buf = new byte[64 * 1024];
                long left = length;
                while (left > 0) {
                    int want = (int) Math.min(buf.length, left);
                    int n = in.read(buf, 0, want);
                    if (n < 0) {
                        throw new IOException("上传中断");
                    }
                    fos.write(buf, 0, n);
                    left -= n;
                }
            } finally {
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
            }

            PackageInfo pi = context.getPackageManager()
                    .getPackageArchiveInfo(temp.getAbsolutePath(), 0);
            if (pi == null || pi.applicationInfo == null || pi.packageName == null) {
                String msg = "不是有效的 APK 安装包，已拒绝上传";
                notifyResult(false, msg);
                respond(out, 200, "text/plain; charset=utf-8", msg);
                return;
            }
            if (context.getPackageName().equals(pi.packageName)) {
                String msg = "不能通过扫码安装工具箱自身，请在“增强功能”中更新";
                notifyResult(false, msg);
                respond(out, 200, "text/plain; charset=utf-8", msg);
                return;
            }

            String label = pi.packageName;
            Bitmap icon = null;
            try {
                ApplicationInfo ai = pi.applicationInfo;
                ai.sourceDir = temp.getAbsolutePath();
                ai.publicSourceDir = temp.getAbsolutePath();
                CharSequence cs = ai.loadLabel(context.getPackageManager());
                if (cs != null) {
                    label = cs.toString();
                }
                icon = drawableToBitmap(ai.loadIcon(context.getPackageManager()));
            } catch (Exception ignored) {
            }
            notifyApkInfo(label, pi.versionName, length, icon);
            String ver = pi.versionName == null ? "" : " v" + pi.versionName;
            String message;
            boolean ok;
            notifyStatus("APK 已接收：" + label + ver + "，正在安装…");
            AppLog.i("扫码安装：APK " + label + ver + "（" + pi.packageName + "）", AppLog.CATEGORY_INSTALL);

            String adbOut = null;
            boolean adbAttempted = false;
            try {
                adbAttempted = true;
                adbOut = AdbSoftwareOps.install(temp,
                        "play5_upload_" + System.currentTimeMillis() + ".apk");
            } catch (IOException e) {
                AppLog.w("扫码安装：本地 ADB 不可用，改用系统安装确认：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
            }

            if (adbAttempted && adbOut != null) {
                if (AdbSoftwareOps.success(adbOut)) {
                    message = "安装成功：" + label + ver;
                    ok = true;
                } else {
                    message = "自动安装失败：" + oneLine(adbOut);
                    ok = false;
                }
            } else {
                String fallback = ApkInstallFallback.submitForConfirmation(context, temp);
                if (fallback == null) {
                    message = "已提交系统安装确认，请在投影仪上确认安装：" + label + ver;
                    ok = true;
                } else {
                    message = "无法自动安装：" + fallback;
                    ok = false;
                }
            }
            notifyResult(ok, message);
            AppLog.i("扫码安装：" + message, AppLog.CATEGORY_INSTALL);
            respond(out, 200, "text/plain; charset=utf-8", message);
        } catch (IOException e) {
            String msg = "上传/安装失败：" + oneLine(e.getMessage());
            notifyResult(false, msg);
            AppLog.e("扫码安装失败：" + e.getMessage(), AppLog.CATEGORY_INSTALL);
            try {
                respond(out, 200, "text/plain; charset=utf-8", msg);
            } catch (Exception ignored) {
            }
        } finally {
            try {
                temp.delete();
            } catch (Exception ignored) {
            }
        }
    }

    private String page() {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>投影仪软件管理</title><style>"
                + "body{margin:0;background:#0e1116;color:#e6edf3;font-family:-apple-system,"
                + "BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:24px}"
                + "h1{font-size:22px;margin:0 0 8px}p{color:#8b949e;line-height:1.6;font-size:14px}"
                + ".box{background:#161b22;border:1px solid #2a323d;border-radius:14px;"
                + "padding:18px;margin-top:18px}"
                + "input[type=file]{width:100%;box-sizing:border-box;padding:14px;"
                + "background:#0e1116;color:#e6edf3;border:1px solid #3d444d;border-radius:10px;"
                + "font-size:15px}"
                + "button{width:100%;margin-top:14px;padding:14px;border:0;border-radius:10px;"
                + "background:#3fb950;color:#0b120d;font-size:16px;font-weight:700}"
                + "#status{margin-top:14px;min-height:24px;color:#3fb950;font-size:14px;"
                + "white-space:pre-wrap;word-break:break-all}"
                + "</style></head><body>"
                + "<h1>极米 Play5 工具箱 · 软件管理</h1>"
                + "<p>仅支持上传 .apk 安装包文件，其他类型会被拒绝；上传后投影仪会自动安装。</p>"
                + "<div class=\"box\">"
                + "<input id=\"file\" type=\"file\" accept=\".apk,application/vnd.android.package-archive\">"
                + "<button onclick=\"upload()\">上传并安装</button>"
                + "<div id=\"status\"></div></div>"
                + "<p style=\"margin-top:18px\">请保持投影仪上的扫码页面打开；链接含一次性令牌，页面关闭后失效。</p>"
                + "<script>var TOKEN='" + token + "';"
                + "function isApkName(n){n=(n||'').trim().toLowerCase();return n.length>4&&n.slice(-4)==='.apk';}"
                + "var fileInput=document.getElementById('file');"
                + "fileInput.addEventListener('change',function(){"
                + "var st=document.getElementById('status');"
                + "if(!fileInput.files.length){st.textContent='';return;}"
                + "var n=fileInput.files[0].name;"
                + "if(!isApkName(n)){st.textContent='只允许上传 APK 安装包文件（.apk）；已拒绝：'+n;fileInput.value='';return;}"
                + "st.textContent='已选择：'+n;"
                + "});"
                + "async function upload(){"
                + "var input=document.getElementById('file');"
                + "var status=document.getElementById('status');"
                + "if(!input.files.length){status.textContent='请选择 APK 文件';return;}"
                + "var f=input.files[0];"
                + "if(!isApkName(f.name)){status.textContent='只允许上传 APK 安装包文件（.apk）';input.value='';return;}"
                + "status.textContent='上传中…（'+(f.size/1048576).toFixed(1)+' MB）';"
                + "try{var r=await fetch('/upload?t='+TOKEN+'&name='+encodeURIComponent(f.name),"
                + "{method:'POST',body:f});"
                + "status.textContent=await r.text();"
                + "}catch(e){status.textContent='上传失败：'+e;}"
                + "}</script></body></html>";
    }

    private static String queryParam(String query, String key) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? pair.substring(0, eq) : pair;
            if (key.equals(k)) {
                String v = eq >= 0 ? pair.substring(eq + 1) : "";
                try {
                    return URLDecoder.decode(v, "UTF-8");
                } catch (Exception e) {
                    return v;
                }
            }
        }
        return "";
    }

    private static long parseLong(String value, long def) {
        if (value == null) {
            return def;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\r\\n\\t]", "").trim();
        if (name.length() > 100) {
            name = name.substring(name.length() - 100);
        }
        return name;
    }

    private static Bitmap drawableToBitmap(Drawable drawable) {
        if (drawable == null) {
            return null;
        }
        try {
            final int size = 128;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(canvas);
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "未知错误";
        }
        String s = text.trim().replace('\n', ' ').replace('\r', ' ');
        return s.length() > 240 ? s.substring(0, 240) + "…" : s;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                b.write(c);
                if (b.size() > 16384) {
                    throw new IOException("请求头过大");
                }
            }
        }
        if (c == -1 && b.size() == 0) {
            return null;
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void respond(OutputStream out, int code, String contentType, String body)
            throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        String status;
        if (code == 200) {
            status = "OK";
        } else if (code == 400) {
            status = "Bad Request";
        } else if (code == 403) {
            status = "Forbidden";
        } else if (code == 404) {
            status = "Not Found";
        } else if (code == 411) {
            status = "Length Required";
        } else if (code == 413) {
            status = "Payload Too Large";
        } else if (code == 415) {
            status = "Unsupported Media Type";
        } else {
            status = "Error";
        }
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(code).append(' ').append(status).append("\r\n");
        head.append("Content-Type: ").append(contentType).append("\r\n");
        head.append("Content-Length: ").append(data.length).append("\r\n");
        head.append("Cache-Control: no-store\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(data);
        out.flush();
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void notifyStatus(String message) {
        Listener l = listener;
        if (running && l != null) {
            l.onStatus(message);
        }
    }

    private void notifyResult(boolean ok, String message) {
        Listener l = listener;
        if (running && l != null) {
            l.onResult(ok, message);
        }
    }

    private void notifyApkInfo(String appName, String versionName, long sizeBytes,
                               Bitmap icon) {
        Listener l = listener;
        if (running && l != null) {
            l.onApkInfo(appName, versionName, sizeBytes, icon);
        }
    }
}
