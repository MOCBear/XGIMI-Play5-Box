package local.play5.adb;

import org.json.JSONObject;

import java.util.Locale;

/** update.json 的解析与基础校验。 */
public final class UpdateManifest {

    public String packageName;
    public int versionCode;
    public String versionName = "";
    public String apk;
    public String apkSha256 = "";
    public long apkSize;
    public String changelog = "";
    public String publishedAt = "";

    public boolean hasPatch;
    public int patchBaseVersionCode;
    public String patchBaseSha256 = "";
    public String patchFile;
    public String patchSha256 = "";
    public long patchSize;

    public static UpdateManifest parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        if (o.optInt("schema", 0) != 1) {
            throw new IllegalArgumentException("不支持的更新清单版本");
        }
        UpdateManifest m = new UpdateManifest();
        m.packageName = o.getString("package");
        m.versionCode = o.getInt("versionCode");
        if (m.versionCode <= 0) {
            throw new IllegalArgumentException("versionCode 非法");
        }
        m.versionName = o.optString("versionName", String.valueOf(m.versionCode));
        m.apk = safeName(o.getString("apk"));
        m.apkSha256 = validSha(o.getString("apkSha256"));
        m.apkSize = o.optLong("apkSize", -1L);
        m.changelog = o.optString("changelog", "");
        m.publishedAt = o.optString("publishedAt", "");

        JSONObject p = o.optJSONObject("patch");
        if (p != null) {
            m.hasPatch = true;
            m.patchBaseVersionCode = p.getInt("baseVersionCode");
            m.patchBaseSha256 = p.has("baseSha256")
                    ? validSha(p.getString("baseSha256")) : "";
            m.patchFile = safeName(p.getString("file"));
            m.patchSha256 = validSha(p.getString("sha256"));
            m.patchSize = p.optLong("size", -1L);
        }
        return m;
    }

    public static String safeName(String name) {
        if (name == null || name.length() == 0 || name.length() > 128) {
            throw new IllegalArgumentException("文件名非法");
        }
        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                || name.indexOf("..") >= 0 || name.startsWith(".")) {
            throw new IllegalArgumentException("文件名非法：" + name);
        }
        return name;
    }

    public static String validSha(String sha) {
        if (sha == null) {
            throw new IllegalArgumentException("校验值为空");
        }
        String s = sha.trim().toLowerCase(Locale.US);
        if (s.length() != 64) {
            throw new IllegalArgumentException("SHA-256 长度非法");
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                throw new IllegalArgumentException("SHA-256 字符非法");
            }
        }
        return s;
    }
}
