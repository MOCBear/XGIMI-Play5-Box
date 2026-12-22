package local.play5.adb;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 应用图标按需加载与有界缓存。
 *
 * 不把所有已安装应用的 Drawable 常驻内存：列表只请求可见行的图标，
 * 后台单线程将图标缩小渲染为小 Bitmap 后放入 LruCache，缓存按字节数限制。
 */
public final class AppIconCache {

    public interface Callback {
        void onIconLoaded(String packageName, Bitmap bitmap);
    }

    private static final int MAX_CACHE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PENDING = 32;
    private static final int ICON_MIN_PX = 64;
    private static final int ICON_MAX_PX = 160;

    private static final Object LOCK = new Object();
    private static final Map<String, List<Callback>> WAITERS =
            new HashMap<String, List<Callback>>();
    private static final Set<String> PENDING =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(MAX_PENDING),
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "app-icon-loader");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                }
            },
            new ThreadPoolExecutor.DiscardPolicy());

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };

    private static volatile int generation;
    private static int loadsSinceGc;

    private AppIconCache() {
    }

    /** 只查询缓存，不触发加载；必须在主线程调用。 */
    public static Bitmap getCached(String packageName) {
        if (packageName == null) {
            return null;
        }
        synchronized (CACHE) {
            return CACHE.get(packageName);
        }
    }

    /**
     * 请求图标。缓存命中或加载完成时通过主线程回调返回；
     * 相同 package 的并发请求会合并，避免队列膨胀。
     */
    public static void request(final Context context, final String packageName,
                               final Callback callback) {
        if (context == null || packageName == null || packageName.isEmpty()) {
            postCallback(callback, packageName, null);
            return;
        }
        final Bitmap cached = getCached(packageName);
        if (cached != null) {
            postCallback(callback, packageName, cached);
            return;
        }
        final int gen;
        synchronized (LOCK) {
            gen = generation;
            List<Callback> list = WAITERS.get(packageName);
            if (list != null) {
                list.add(callback);
                return;
            }
            if (EXECUTOR.getQueue().remainingCapacity() == 0) {
                postCallback(callback, packageName, null);
                return;
            }
            list = new ArrayList<Callback>();
            list.add(callback);
            WAITERS.put(packageName, list);
            if (!PENDING.add(packageName)) {
                return;
            }
        }
        final Context app = context.getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                try {
                    result = load(app, packageName);
                } catch (OutOfMemoryError ignored) {
                    result = null;
                } catch (Exception ignored) {
                    result = null;
                }
                final Bitmap loaded = result;
                final List<Callback> callbacks;
                synchronized (LOCK) {
                    if (generation != gen) {
                        callbacks = null;
                    } else {
                        PENDING.remove(packageName);
                        if (loaded != null) {
                            synchronized (CACHE) {
                                CACHE.put(packageName, loaded);
                            }
                        }
                        callbacks = WAITERS.remove(packageName);
                    }
                }
                if (callbacks != null) {
                    final List<Callback> target = callbacks;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            for (Callback callback : target) {
                                if (callback != null) {
                                    callback.onIconLoaded(packageName, loaded);
                                }
                            }
                        }
                    });
                }
                boolean reclaim = false;
                synchronized (LOCK) {
                    if (generation == gen && ++loadsSinceGc >= 8) {
                        loadsSinceGc = 0;
                        reclaim = true;
                    }
                }
                if (reclaim) {
                    // 图标资源解码会产生大量短期 native 分配；分批提示 GC，
                    // 避免内存等到系统压力时才回收而造成瞬时 PSS 峰值。
                    Runtime.getRuntime().gc();
                }
            }
        });
    }

    private static void postCallback(final Callback callback, final String packageName,
                                     final Bitmap bitmap) {
        if (callback == null) {
            return;
        }
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onIconLoaded(packageName, bitmap);
            }
        });
    }

    private static Bitmap load(Context context, String packageName) {
        try {
            float density = context.getResources().getDisplayMetrics().density;
            int size = (int) (40f * density * 2f + 0.5f);
            if (size < ICON_MIN_PX) {
                size = ICON_MIN_PX;
            } else if (size > ICON_MAX_PX) {
                size = ICON_MAX_PX;
            }
            if (Build.VERSION.SDK_INT >= 28) {
                Bitmap decoded = decodeTarget(context, packageName, size);
                if (decoded != null) {
                    return decoded;
                }
            }
            Drawable drawable = context.getPackageManager().getApplicationIcon(packageName);
            if (drawable == null) {
                return null;
            }
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(canvas);
            return bitmap;
        } catch (OutOfMemoryError e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decodeTarget(Context context, String packageName, int size) {
        if (Build.VERSION.SDK_INT < 28) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(packageName, 0);
            if (ai.icon == 0) {
                return null;
            }
            Resources resources = pm.getResourcesForApplication(ai);
            ImageDecoder.Source source = ImageDecoder.createSource(resources, ai.icon);
            return ImageDecoder.decodeBitmap(source,
                    new ImageDecoder.OnHeaderDecodedListener() {
                        @Override
                        public void onHeaderDecoded(ImageDecoder decoder,
                                                    ImageDecoder.ImageInfo info,
                                                    ImageDecoder.Source source) {
                            decoder.setTargetSize(size, size);
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
                        }
                    });
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 清空缓存和待处理请求；用于低内存回调或页面销毁。 */
    public static void clear() {
        synchronized (LOCK) {
            generation++;
            loadsSinceGc = 0;
            WAITERS.clear();
            PENDING.clear();
        }
        EXECUTOR.getQueue().clear();
        synchronized (CACHE) {
            CACHE.evictAll();
        }
    }
}
