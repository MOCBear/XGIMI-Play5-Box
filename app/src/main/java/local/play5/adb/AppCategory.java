package local.play5.adb;

import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.util.Locale;

/** 活动监视器中的应用类型与筛选顺序。 */
public final class AppCategory {

    public static final int ALL = 0;
    public static final int SYSTEM = 1;
    public static final int TOOL = 2;
    public static final int ENTERTAINMENT = 3;
    public static final int GAME = 4;
    public static final int SOCIAL = 5;
    public static final int OTHER = 6;

    private static final int[] ORDER = {
            ALL, SYSTEM, TOOL, ENTERTAINMENT, GAME, SOCIAL, OTHER
    };

    private static final String[] GAME_KEYS = {
            "游戏", "game", "games", "棋牌", "斗地主", "麻将", "模拟器",
            "playstation", "xbox", "gba", "nes"
    };
    private static final String[] SOCIAL_KEYS = {
            "社交", "聊天", "交友", "community", "wechat", "微信",
            "微博", "weibo", "instagram", "facebook", "qq空间", "qqzone",
            "qqchat", "messenger", "message", "短信"
    };
    private static final String[] ENTERTAINMENT_KEYS = {
            "音乐", "music", "视频", "video", "影视", "电影", "movie", "film",
            "tv", "电视", "直播", "live", "播放", "player", "媒体", "media",
            "相册", "gallery", "photo", "图片", "资讯", "新闻", "news",
            "bilibili", "哔哩", "youtube", "iqiyi", "爱奇艺", "酷喵", "优酷",
            "芒果", "抖音", "douyin", "短视频", "电台", "radio", "播客",
            "podcast", "qqmusic", "酷狗", "kugou"
    };
    private static final String[] TOOL_KEYS = {
            "工具", "tool", "设置", "setting", "文件", "file", "管理", "manager",
            "清理", "clean", "加速", "boost", "输入法", "input", "keyboard",
            "浏览器", "browser", "store", "market", "商店", "备份", "backup",
            "投屏", "cast", "mirror", "adb", "安装", "install", "更新", "update",
            "桌面", "launcher", "home", "助手", "assistant", "导航", "地图", "map",
            "存储", "storage", "provider", "providers", "服务", "service",
            "日志", "log", "terminal", "终端", "tvinput"
    };

    private AppCategory() {
    }

    public static int count() {
        return ORDER.length;
    }

    public static int categoryAt(int index) {
        return ORDER[Math.max(0, Math.min(ORDER.length - 1, index))];
    }

    public static int indexOf(int category) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == category) {
                return i;
            }
        }
        return 0;
    }

    public static int labelRes(int category) {
        switch (category) {
            case SYSTEM:
                return R.string.monitor_app_type_system;
            case TOOL:
                return R.string.monitor_app_type_tool;
            case ENTERTAINMENT:
                return R.string.monitor_app_type_entertainment;
            case GAME:
                return R.string.monitor_app_type_game;
            case SOCIAL:
                return R.string.monitor_app_type_social;
            case ALL:
                return R.string.monitor_app_type_all;
            default:
                return R.string.monitor_app_type_other;
        }
    }

    /**
     * 先看系统声明的 category，再用名称/包名关键词兜底。
     * 分类只是界面筛选辅助，不用于权限、安装或卸载判断。
     */
    public static int classify(ApplicationInfo ai, String label, String packageName) {
        if (ai != null && Build.VERSION.SDK_INT >= 26) {
            int category = ai.category;
            if (category == ApplicationInfo.CATEGORY_GAME) {
                return GAME;
            }
            if (category == ApplicationInfo.CATEGORY_AUDIO
                    || category == ApplicationInfo.CATEGORY_VIDEO
                    || category == ApplicationInfo.CATEGORY_IMAGE
                    || category == ApplicationInfo.CATEGORY_NEWS) {
                return ENTERTAINMENT;
            }
            if (category == ApplicationInfo.CATEGORY_SOCIAL) {
                return SOCIAL;
            }
            if (category == ApplicationInfo.CATEGORY_PRODUCTIVITY
                    || category == ApplicationInfo.CATEGORY_MAPS) {
                return TOOL;
            }
        }
        String labelKey = (label == null ? "" : label).toLowerCase(Locale.ROOT);
        String pkgKey = (packageName == null ? "" : packageName).toLowerCase(Locale.ROOT);
        int type = classifyText(labelKey);
        if (type == OTHER) {
            type = classifyText(pkgKey);
        }
        return type;
    }

    private static int classifyText(String text) {
        if (text.isEmpty()) {
            return OTHER;
        }
        if (containsAny(text, GAME_KEYS)) {
            return GAME;
        }
        if (containsAny(text, TOOL_KEYS)) {
            return TOOL;
        }
        if (containsAny(text, SOCIAL_KEYS)) {
            return SOCIAL;
        }
        if (containsAny(text, ENTERTAINMENT_KEYS)) {
            return ENTERTAINMENT;
        }
        return OTHER;
    }

    public static boolean isSystem(ApplicationInfo ai) {
        return ai != null && (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    private static boolean containsAny(String text, String[] keys) {
        for (String key : keys) {
            if (containsKeyword(text, key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsKeyword(String text, String key) {
        if (!isAscii(key)) {
            return text.contains(key);
        }
        int from = 0;
        while (true) {
            int at = text.indexOf(key, from);
            if (at < 0) {
                return false;
            }
            int end = at + key.length();
            boolean leftOk = at == 0 || !isAsciiAlnum(text.charAt(at - 1));
            boolean rightOk = end == text.length()
                    || !isAsciiAlnum(text.charAt(end));
            if (leftOk && rightOk) {
                return true;
            }
            from = at + 1;
        }
    }

    private static boolean isAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) >= 128) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9');
    }
}
