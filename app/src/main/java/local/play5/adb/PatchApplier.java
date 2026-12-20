package local.play5.adb;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 应用 .p5patch 补丁：按 meta.json 中的 ops 顺序从旧 APK 复制区间或从 data.bin 追加字节，
 * 还原出完整的新 APK，并校验大小与 SHA-256。纯 Java，无 Android 依赖，便于主机侧测试。
 */
public final class PatchApplier {

    private PatchApplier() {
    }

    public static void apply(File patchFile, File baseFile, File outFile,
                             String expectedBaseSha, String expectedTargetSha) throws Exception {
        ZipFile zip = null;
        InputStream dataIn = null;
        RandomAccessFile base = null;
        FileOutputStream fos = null;
        try {
            zip = new ZipFile(patchFile);
            ZipEntry metaEntry = zip.getEntry("meta.json");
            if (metaEntry == null) {
                throw new IOException("补丁缺少 meta.json");
            }
            JSONObject meta = new JSONObject(readAll(zip.getInputStream(metaEntry)));
            if (meta.optInt("format", 0) != 1) {
                throw new IOException("不支持的补丁格式");
            }
            String targetSha = UpdateManifest.validSha(meta.getString("targetSha256"));
            if (expectedTargetSha != null && expectedTargetSha.length() > 0
                    && !expectedTargetSha.equalsIgnoreCase(targetSha)) {
                throw new IOException("补丁目标校验值不符");
            }
            String baseSha = UpdateManifest.validSha(meta.getString("baseSha256"));
            if (expectedBaseSha != null && expectedBaseSha.length() > 0
                    && !expectedBaseSha.equalsIgnoreCase(baseSha)) {
                throw new IOException("补丁基包校验值不符");
            }
            long targetSize = meta.getLong("targetSize");
            if (targetSize < 0) {
                throw new IOException("补丁目标大小非法");
            }
            JSONArray ops = meta.getJSONArray("ops");

            ZipEntry dataEntry = zip.getEntry("data.bin");
            if (dataEntry == null) {
                throw new IOException("补丁缺少 data.bin");
            }
            dataIn = zip.getInputStream(dataEntry);
            base = new RandomAccessFile(baseFile, "r");
            fos = new FileOutputStream(outFile);

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            long written = 0;

            for (int i = 0; i < ops.length(); i++) {
                JSONArray op = ops.getJSONArray(i);
                String type = op.getString(0);
                if ("copy".equals(type)) {
                    if (op.length() != 3) {
                        throw new IOException("copy 操作格式错误");
                    }
                    long off = op.getLong(1);
                    long len = op.getLong(2);
                    if (off < 0 || len < 0 || off > base.length()
                            || len > base.length() - off) {
                        throw new IOException("copy 越界");
                    }
                    base.seek(off);
                    long left = len;
                    while (left > 0) {
                        int n = base.read(buf, 0, (int) Math.min(buf.length, left));
                        if (n <= 0) {
                            throw new IOException("读取基包失败");
                        }
                        fos.write(buf, 0, n);
                        md.update(buf, 0, n);
                        left -= n;
                        written += n;
                    }
                } else if ("add".equals(type)) {
                    if (op.length() != 2) {
                        throw new IOException("add 操作格式错误");
                    }
                    long len = op.getLong(1);
                    if (len < 0) {
                        throw new IOException("add 长度非法");
                    }
                    long left = len;
                    while (left > 0) {
                        int n = dataIn.read(buf, 0, (int) Math.min(buf.length, left));
                        if (n <= 0) {
                            throw new IOException("补丁数据不足");
                        }
                        fos.write(buf, 0, n);
                        md.update(buf, 0, n);
                        left -= n;
                        written += n;
                    }
                } else {
                    throw new IOException("未知补丁操作：" + type);
                }
                if (written > targetSize) {
                    throw new IOException("补丁输出超过目标大小");
                }
            }
            fos.flush();
            if (written != targetSize) {
                throw new IOException("补丁输出大小不符：期望 " + targetSize
                        + "，实际 " + written);
            }
            String actual = hex(md.digest());
            if (!actual.equalsIgnoreCase(targetSha)) {
                throw new IOException("补丁输出 SHA-256 不符");
            }
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
            }
            if (dataIn != null) {
                try {
                    dataIn.close();
                } catch (Exception ignored) {
                }
            }
            if (base != null) {
                try {
                    base.close();
                } catch (Exception ignored) {
                }
            }
            if (zip != null) {
                try {
                    zip.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                b.write(buf, 0, n);
                if (b.size() > 4 * 1024 * 1024) {
                    throw new IOException("补丁元数据过大");
                }
            }
            return b.toString("UTF-8");
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
