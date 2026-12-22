# 极米 Play5 工具箱

**XGIMI Play5 Box** · 极米 Play5（GMUI 6.0 / Android 11）本机 ADB 与系统工具箱

![Android](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)
![Version](https://img.shields.io/badge/version-v1.9.4-blue)
![License](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-orange)
![Language](https://img.shields.io/badge/language-Java-ED8B00)

一个**无需 root**、可直接安装到极米 Play5 的本地工具箱。它利用系统属性在缺少「开发者选项」入口的固件上开启网络 ADB，并提供活动监视器、软件/APK 管理、系统 APK 显示权限、自动更新与运行日志。

> [!IMPORTANT]
> 本项目采用 **PolyForm Noncommercial License 1.0.0**（非商业授权），仅可用于非商业目的。商业使用需另行取得作者授权，详见 [许可证](#许可证)。

> [!WARNING]
> 本工具会写入系统属性、重启 Android 框架入口，并通过本地 ADB 执行部分应用管理操作。使用前请阅读 [适用范围与风险](#适用范围与风险)，只在可信设备和可信网络中运行。

## 软件截图

| 主界面 | 活动监视器（完整布局） |
| :---: | :---: |
| ![](screenshots/20-main.png) | ![](screenshots/22-monitor-full.png) |
| **活动监视器（紧凑布局）** | **活动监视器（小窗口 2×2 网格）** |
| ![](screenshots/21-monitor-compact.png) | ![](screenshots/23-monitor-grid.png) |
| **增强功能** | **ADB 工具** |
| ![](screenshots/24-enhance.png) | ![](screenshots/25-adb-tool.png) |
| **软件管理** | **APK 显示权限** |
| ![](screenshots/27-software.png) | ![](screenshots/26-apk-display.png) |
| **软件更新** | **设置** |
| ![](screenshots/29-software-update.png) | ![](screenshots/28-settings.png) |

## 主要功能

| 模块 | 能力 |
| --- | --- |
| **活动监视器** | 运行内存与内部存储圆环、CPU 核心/频率、能耗估算、正在运行的应用；随窗口高度自动切换完整布局、紧凑布局和 2×2 核心网格。 |
| **增强功能** | ADB 工具（开启/关闭、状态检查、自动授权）、软件更新、软件日志、APK 显示权限。 |
| **软件管理** | 本地 APK 安装、扫码上传安装、应用详情、清缓存/数据、强行停止、卸载、显示系统应用。 |
| **设置** | 开机自动恢复、自动授权提示、自动更新、查看软件日志。 |
| **关于** | 软件版本与使用的开源项目。 |

## 下载与安装

当前版本 **v1.9.4**（versionCode 24），已签名安装包：

[⬇️ 下载 Play5-Toolbox-v1.9.4.apk](dist/Play5-Toolbox-v1.9.4.apk)

最新 Release：[github.com/MOCBear/XGIMI-Play5-Box/releases/latest](https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest)

1. 把 APK 拷贝到 U 盘，建议放在 U 盘根目录，插到极米 Play5。
2. 用投影仪自带的「资源管理器 / 文件管理器」打开 U 盘，选中 APK 安装。
   - 部分固件只显示特定目录中的 APK：如果 `文件管理器` 中看不到安装包，可把 APK 放进名为 `QNYK` 的目录；旧固件也可以将后缀临时改成 `.apk1` 后用资源管理器选择系统安装器打开。
   - 提示「未知来源」时，按提示允许当前文件管理器安装即可。
3. 安装完成后点击「打开」。第一次使用建议先进入「增强功能 → 软件更新」确认版本，再进入「增强功能 → ADB 工具」开启网络 ADB。
4. 如果设备已经开启了网络 ADB，也可以直接：

```sh
adb connect <投影仪IP>:5555
adb install -r dist/Play5-Toolbox-v1.9.4.apk
```

安装包使用 Android 标准 v1 + v2 + v3 签名，`minSdk 21 / targetSdk 30`，适用于 Play5 的 Android 11。

> 安装包已内置 GitHub Releases 更新源；安装后在「增强功能 → 软件更新」中即可检查后续版本。更新源：`https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest/download/`

## 仓库内容

- `app/src/main/`：Android 源码（Java，无 Gradle 依赖）
- `dist/Play5-Toolbox-v1.9.4.apk`：最新已签名安装包
- `screenshots/`：软件截图与验证截图
- `build.sh`、`tools/`、`verify-connection.sh`：离线构建、GitHub Releases/自建源发布和连接检查脚本
- `tools/publish-github.sh`：生成 `update.json` 并创建/更新 GitHub Release
- `third_party/`：第三方组件许可证
- `LICENSE`、`CHANGELOG.md`：非商业许可证与版本记录

仓库不包含签名私钥 `keystore/`、发布凭据 `publish.env`、构建中间目录 `build/`，以及 `releases/`、`server/` 和除最新版本外的历史 APK。

## 目录

- [使用说明](#使用说明)
- [遥控器操作](#遥控器操作)
- [适用范围与风险](#适用范围与风险)
- [工作原理](#工作原理)
- [活动监视器数据来源](#活动监视器数据来源)
- [软件管理](#软件管理)
- [APK 显示权限](#apk-显示权限)
- [ADB 授权](#adb-授权)
- [自动更新](#自动更新)
- [运行日志](#运行日志)
- [连接排错](#连接排错)
- [从源码重新构建](#从源码重新构建)
- [许可证](#许可证)
- [开源项目与致谢](#开源项目与致谢)
- [更新日志](#更新日志)

## 使用说明

打开应用进入工具箱主界面：5 个圆角模块横向排列（活动监视器、增强功能、软件管理、设置、关于），遥控器方向键选择、OK 进入。

| 模块 | 内容 |
| --- | --- |
| 活动监视器 | 运行内存与系统内存圆环、CPU 核心、能耗、正在运行的应用；支持完整、紧凑和两列网格自适应布局，每 2 秒刷新。 |
| 增强功能 | 四个模块卡片：ADB 工具、软件更新、软件日志、APK 显示权限；包含网络 ADB 开关/状态/自动授权、更新检查、运行日志和 APK 显示权限设置。 |
| 软件管理 | 软件安装（本地安装、扫码安装）与软件卸载；支持应用详情、缓存/数据清理、强行停止、显示系统应用。 |
| 设置 | 开机自动恢复、自动授权提示、自动更新、查看软件日志。 |
| 关于 | 软件图标、名称、版本、使用的开源项目。 |

进入「增强功能 → ADB 工具」会自动尝试开启网络 ADB；若固件 `ro.adb.secure=1`，会提示确认是否重启 Android 框架以自动放行 ADB 授权。

ADB 工具按钮（「增强功能 → ADB 工具」）与软件更新页按钮如下：

| 按钮 | 作用 |
| --- | --- |
| 一键开启网络 ADB | 自动发现已有网络 ADB 端口（`service.adb.tcp.port` / `persist.adb.tcp.port`、默认 5555，或本机实际监听端口），已连接时直接复用；否则写入当前目标端口（已有自定义端口不覆盖为 5555），写入 `persist.sys.usb.config` / `sys.usb.config` = `adb`，并 `ctl.start adbd`，随后轮询实际端口确认就绪。模拟器上只做最小端口动作，跳过 USB 配置、`svc usb` 和 adbd 重启。 |
| 检查状态 | 只读检查实际网络 ADB 端口、ADB 握手、连接客户端、adbd 状态、属性与 IP，不修改任何东西；不依赖 `init.svc.adbd` 作为唯一成功条件。 |
| 关闭网络 ADB | 真机/投影仪上把两个端口属性写回 `-1` 并 `ctl.stop adbd`，**只关网络端口，不改 USB 配置**（避免影响 U 盘识别）；模拟器上检测到网络 ADB 已可达时保护性阻止关闭，避免断开模拟器/主机连接，需在模拟器自身设置中关闭。主动关闭会记录标记，抑制自动维护重新开启，直到再次显式开启或重启。 |
| 开发者选项 | 自动探测系统开发者选项入口；该固件/设备没有入口时隐藏按钮。入口存在但系统开发者选项未开启时，点击后先用本地 ADB 执行 `settings put global development_settings_enabled 1`（失败会提示并仍尝试打开），再跳转到开发者选项页面。 |
| 自动授权：开/关 | 点击弹出设置窗口，可切换自动授权开关（默认开，状态显示在按钮上），并可在窗口内点『立即重启框架』手动执行。`ro.adb.secure=1` 时执行 `setprop ctl.restart zygote`，重启 Android 框架让系统重新读取 ADB 配置；极米固件重启后会免弹窗自动放行有效 ADB 密钥。所有应用会短暂关闭，画面可能闪烁几十秒。 |
| 检查更新 | 从服务器 `update.json` 检查新版本；有更新时弹出确认，下载（优先增量补丁）→校验→交给系统安装确认。存在已下载的待安装包时直接提示安装。 |
| 自动更新：开/关 | 默认开。开启时由 JobScheduler 每 6 小时检查一次（App 启动时若超过 6 小时也会安排一次），发现新版本自动下载校验并通知；关闭后停止周期任务，但保留已下载的待安装包。 |
| 开机自动恢复 | 默认开启；开机后由 `BootReceiver` 延迟 3 秒再自动尝试恢复（若需要）。 |
| 说明 | 位于右上角开机自动恢复旁；点击弹出使用说明，内容包含当前端口、自动授权与立即重启框架等提示。页面底部不再常驻显示说明文字。 |

成功时状态区会直接给出（端口以实际检测/配置为准，默认 5555）：

```text
ADB 状态：运行中（端口 5555）
连接的设备：192.168.1.20:52344
ADB 访问地址：192.168.1.13:5555
电脑连接命令：adb connect 192.168.1.13:5555
```

### 动态端口、模拟器与自动维护

- **动态端口**：网络 ADB 不一定是 5555。端口解析按 `service.adb.tcp.port`、`persist.adb.tcp.port`、默认 5555、本机 LISTEN 端口（优先 shell/root 身份，并用 ADB 握手确认）的顺序发现；本地 ADB 功能（活动监视器、软件管理、APK 显示权限）都使用发现到的实际端口，连接命令也显示实际端口。
- **模拟器识别**：结合系统属性和 QEMU 网卡签名（如 `10.0.2.15`、MAC `52:54:00:xx`）判断，覆盖属性被伪装成真机的模拟器。模拟器上网络 ADB 已可达时直接判定为已开启，复用连接，不写属性、不重启 adbd、不覆盖自定义端口；未连接时只维护 TCP 端口属性并启动 adbd，跳过投影仪专用的 USB 配置步骤。
- **状态判断**：以实际端口上的 ADB 握手为准（`CNXN` 表示本机可直接复用，`AUTH` 表示已开启但本机需要授权），`init.svc.adbd` 只作为辅助信息；部分环境普通应用读取该属性受限，不再因此误报“ADB 未开启”。
- **掉线自动维护**：在主界面、ADB 工具页、活动监视器可见期间，若之前已可达的网络 ADB 掉线，自动尝试恢复，同一掉线周期最多 3 次、每次至少间隔 30 秒；需要授权时不反复重启 adbd；用户主动关闭后不自动恢复；App 不在后台常驻监听。
- **开机保护**：开机广播先探测是否已有可用的网络 ADB，已有则跳过恢复，不重复写属性；端口为自定义时保持原端口。`开机自动恢复` 开关语义不变。

电脑端（与投影仪同一局域网）：

```sh
adb connect 192.168.x.x:5555
adb devices          # 状态应为 device
adb shell id         # 应返回 uid=2000(shell)
```

如弹出「允许 USB 调试」授权框，在投影仪上勾选「始终允许」并确定。
完整诊断仍写入投影仪 `/sdcard/Android/data/local.play5.adb/files/last-result.txt`。

## 遥控器操作

界面为横屏、大字号、深色主题，按钮带白色焦点框。**方向键**移动焦点，**OK** 执行。
若要用遥控器点到极米系统设置里的某些小控件，可临时接蓝牙鼠标。

## 适用范围与风险

- **设备范围**：目标设备为极米 Play5（GMUI 6.0 / Android 11）；不同固件版本对系统属性写入和框架重启的处理可能不同。如果开启失败，状态区与运行日志会显示「属性被拒绝 / 服务未就绪」等原因，可把日志发出来排查。
- **仅限可信局域网**：网络 ADB 开启后，同网段的设备都能尝试连接；不用时请点「关闭网络 ADB」。
- **不修改**：不 root、不删应用、不刷机、不改 SELinux、不改 ADB 认证策略（`ro.adb.secure`）。
- **不承诺持久**：部分固件会在冷启动时覆盖这些属性；「开机自动恢复」就是为这种情况准备的。
- 更新功能依赖你配置的服务器；服务器不可达时不影响 ADB 开启功能，日志中会记录失败原因。
- 与极米、联发科无隶属关系。软件按现状提供，使用风险由使用者自行承担。

## 工作原理

极米固件没有可用的 ADB 开关入口，但普通应用 UID 可以写入 ADB 相关系统属性，由 `init` 拉起 `adbd`：

```sh
setprop persist.adb.tcp.port 5555
setprop service.adb.tcp.port 5555
setprop persist.sys.usb.config adb
setprop sys.usb.config adb
setprop ctl.start adbd
```

本工具按顺序执行以上命令，并检查：

- 实际网络 ADB 端口（默认 5555，可能来自属性或本机监听端口发现）是否能建立 TCP 连接；
- 该端口上的 ADB 协议握手是否有响应（`CNXN` 或 `AUTH`）；`init.svc.adbd` 只作为辅助信息。

真机/投影仪若一次不成功，会依次尝试 `ctl.restart adbd`、`svc usb setFunctions adb` 再确认一遍；模拟器上跳过这些投影仪专用步骤，并优先复用已经存在的网络 ADB。
ADB 工具只做「打开调试」这一件事，不碰其他系统属性；软件管理通过本地 ADB shell 执行应用管理操作。

参考实现：[code-ant/z7x-adb](https://github.com/code-ant/z7x-adb)（极米 ADB 开启器）、
[Lpaipai/xgimi-adb-guide](https://github.com/Lpaipai/xgimi-adb-guide)（NEW Z6X 的同类属性方案）。

## 活动监视器数据来源

- 运行内存：读取 `/proc/meminfo`（MemTotal/MemAvailable，缺失时用 Free+Buffers+Cached）；圆环内显示“已用 / 总共”，右侧图例显示已用与可用的大小、占比，并显示 Swap。
- 系统内存（内部存储）：`StatFs(/data)` 的总量/可用/已用；圆环内显示“已用 / 总共”，右侧分类图例显示“应用、应用数据、图片、视频、音频、下载、其他、可用”的大小与占比。分类来自本地 ADB 执行 `dumpsys diskstats`（App Size、App Data Size、Photos/Video/Audio/Downloads Size），“其他”为已用减去已知分类；本地 ADB 不可用时回退为“已用/可用”两段。
- CPU 核心：采样 `/proc/stat`，按两次采样差值计算总占用与每个核心占用；频率读取 `scaling_cur_freq`。
- 正在运行的应用：设备 `/proc` 挂载为 `hidepid=2`，普通应用无法读取其他进程的 `/proc/<pid>`，因此通过本机实际网络 ADB 端口（默认 5555，可自定义）的本地 ADB shell 执行固定只读命令（`ps`、`/proc/[0-9]*/stat`、`dumpsys activity processes` 的 `lastPss` 与 `dumpsys netstats detail`），按 UID+进程名匹配应用包名与标签，显示 7 列：应用、启动时间、PID、CPU、运行内存、已发送数据、已接收数据；使用 `QUERY_ALL_PACKAGES` 解析应用名。
- 启动时间是进程启动时间，由 `/proc/[pid]/stat` 的 `starttime` 换算为本地时间 `MM-dd HH:mm`；运行内存列显示 PSS（本应用自身实时 PSS，其他进程系统缓存 `lastPss`，取不到显示 `—`，不以 RSS 冒充）；点击能解析包名的应用行（方向键 OK 或触屏）打开应用详情，无法解析包名的进程给出提示。
- 已发送/已接收数据取 `dumpsys netstats detail` 的 `UID stats`，按 UID 汇总 `DEFAULT`+`FOREGROUND`（及 `BACKGROUND`，若系统提供）历史桶的 `tb`/`rb`，为开机以来累计值（不是实时速率，同一 UID 多进程相同）；shell 端先用固定 `awk` 只输出 UID 汇总，netstats 不可用时两列显示 `—`，统计成功但该 UID 无记录时显示 `0 B`。
- 应用类型筛选按钮位于运行应用列头之上，可选 全部 / 系统应用 / 工具 / 娱乐 / 游戏 / 社交 / 其他。系统应用按系统 flag 单独筛选，与工具、娱乐等按功能分类的结果可以重叠；功能分类优先采用系统声明的 `ApplicationInfo.category`，未声明或未知时按应用名/包名关键词兜底，最后归入“其他”。筛选后的列表仍按 CPU 降序、PSS 降序和 PID 排序。
- 本地 ADB 不可用（网络 ADB 未开启或 `ro.adb.secure=1` 需要授权）时，页面显示提示与“开启网络 ADB 并刷新”按钮，不自动开启 ADB；其他模块仍可用。
- 能耗：读取 `/sys/class/power_supply` 的 AC/USB 与电池信息（`present` 以系统 BatteryManager 为准）；无电池时不显示硬件功耗行，有电池时显示电池与硬件功耗（无传感器则显示不可用）；“CPU 相对能耗”按系统 CPU 使用率估算并明确标注，不代表实测瓦数；能耗卡片高度随内容收缩。
- 进程 CPU% 为相对总 CPU 容量（0–100%）的区间平均值，首次采样显示“—”。
- 低高度自适应：完整布局下，剩余高度用于放大运行内存/系统内存卡片和圆环；窗口高度不足时，内存卡片改为同一行并排，隐藏标题、图例和 Swap，CPU 核心区隐藏进度条，改为「核心 N + 百分比 + 频率」的单列数字行；单列显示不下全部核心时，改为两列网格，每格显示「核心 N：实际百分比」，全部核心保持可见且不使用写死的占位值；极端高度下由左侧信息区上下滚动，右侧应用列表保持独立滚动。完整、紧凑和网格布局都会用卡片高度填满左列，CPU 与能耗卡片之间只保留固定间距，不出现弹性空白。
- 页面可见时每 2 秒采样；方向键聚焦应用列表后可滚动，未聚焦时列表保持在顶部；采样走后台线程，ADB 连接复用长连接；筛选切换回顶部，采样刷新时按 PID 尽量保持当前选中应用；无匹配时显示空提示。

## 内存与流畅性

- 软件管理列表不再为全部应用常驻图标：`AppIconCache` 按可见行异步加载，生成缩小后的 Bitmap 后放入按字节限制的 LruCache（上限约 2MB），并在 `onTrimMemory`、`onLowMemory` 和页面销毁时清理；应用详情复用该缓存。
- 扫码页二维码直接绘制到 RGB_565 Bitmap，不再生成整张 `int[]` 临时数组；页面隐藏/销毁时释放二维码与上传图标引用；上传服务停止时关闭当前上传 Socket 并释放 Activity 回调引用。
- 主界面、设置和更新调度只加载轻量 `UpdateConfig`；下载、校验、补丁和安装等重模块仅在软件更新页或更新任务执行时加载。更新/上传/补丁保持流式读写，补丁元数据限制为 2MB。
- 关闭应用层硬件加速以降低图形缓冲与相关库的常驻 PSS；界面使用轻量扁平视图并保留原有方向键交互。按页面稳定后（约 2 秒采样间隔）验收，`dumpsys meminfo local.play5.adb` 的 TOTAL PSS 峰值不超过 35MB。
- 软件日志通过显式分类写入，不再为每条日志抓取完整堆栈；ADB 命令读取线程复用有上限的 daemon 执行器。

## 软件管理

### 入口与导航

- 从主界面进入「软件管理」后，页面显示两个左右并排模块：左「软件安装」、右「软件卸载」；两个模块按钮与主页模块采用同一套五等分栅格、相同尺寸（含相同的焦点放大效果）；方向键选择、OK 进入。
- 点击「软件安装」后进入独立的软件安装入口页，页面同样是两个与主页同尺寸的模块按钮：左「本地安装」、右「扫码安装」；点击后分别进入本地安装页和扫码安装页。
- 「软件卸载」页展示已安装应用列表（用户应用优先），右上角有「显示系统应用：关/开」按钮；默认关闭只显示用户应用，点击切换为开显示系统应用，再次点击切回关。进入页面默认关闭，同一页面内进入详情返回时保持当前开关状态。

### 本地安装

- 本地安装页面通过本地 ADB 扫描 `/storage`（最多 5 层）下的 `.apk` 文件；覆盖内部共享存储与 U 盘卷。
- 使用 `stat` 读取文件大小和修改时间，按修改时间倒序显示；过滤隐藏目录（如 `.Trashes`）与 `._*` 文件。
- 点击文件后弹对话框，提供「删除」和「安装」两个按钮：删除会先确认再移除该 APK 文件；安装确认后通过本地 ADB 将文件复制到 `/data/local/tmp/play5_local_<时间戳>.apk`，执行 `pm install -r`，最后删除临时文件；安装成功后会自动删除原安装包并刷新列表。路径使用 shell 单引号安全转义，支持空格和中文文件名。
- 本地安装依赖本地 ADB；不可用时提示到 增强功能 → ADB 工具 开启网络 ADB。设备没有可用的系统文件选择器，因此不使用 SAF 选择文件。

### 已安装应用与详情

- 应用列表使用 `PackageManager.getInstalledPackages()`（已申请 `QUERY_ALL_PACKAGES`）读取，用户应用排在前面，其余按名称排序；显示图标、名称、包名、版本。
- 软件卸载默认隐藏系统应用，并在列表上方显示「共 N 个用户应用 · 已隐藏 M 个系统应用」；点击右上角「显示系统应用：关」切换为「显示系统应用：开」后显示全部应用（含系统应用），再次点击切回关闭。按钮状态会在同一页面内保留。
- 应用详情顶部应用卡片内显示应用图标、名称，**包名和应用类型直接显示在名称下方，与名称共用同一容器**；其余类目分别使用独立圆角容器：版本、UID、SDK、运行状态、首次安装、最近更新；应用本体大小、应用数据、应用缓存各占一个容器；APK 路径为单独的卡片。详情区可滚动，操作区固定在底部。
- 三个大小来自 `StorageStatsManager.queryStatsForPackage()`（Android 8+，本机为 Android 11）：应用本体大小=`getAppBytes()`、应用数据=`getDataBytes()`、应用缓存=`getCacheBytes()`；统计的是内部存储。应用清单中已声明 `PACKAGE_USAGE_STATS`；若查询失败，会尝试通过本地 ADB 执行 `appops set local.play5.adb GET_USAGE_STATS allow` 后重试；仍失败时应用本体大小回退为 APK 文件长度，数据/缓存显示「—」并给出提示。
- 运行状态每 2 秒通过本地 ADB 的 `ps -A -o NAME` 检查一次；页面不可见时停止轮询。显示运行中、未运行或未知（需要本地 ADB）。
- 列表在页面恢复时重新加载，卸载后返回会自动刷新。

### 清除缓存

- 本应用自身直接清理自己的缓存目录。
- **Android 11/12**：该版本的 `pm clear --cache-only` 会忽略 `--cache-only` 并清空应用全部数据（本机 Android 11 实测）；为了不误删数据，点击「清除缓存」只弹出说明并打开系统应用信息页面，由用户手动清除缓存，不执行 `pm clear`。
- **Android 13+**：才通过本地 ADB shell 执行 `pm clear --cache-only <package>`。
- 需要网络 ADB 已开启且可无授权连接（`ro.adb.secure=0`）；不可用时页面会提示错误并建议到 增强功能 → ADB 工具 开启 ADB。
- 失败时显示 `pm` 命令的原始返回信息。

### 清除数据

- 仅对非系统、非本应用自身的应用开放；按钮在系统应用和本应用详情中禁用。
- 点击后二次确认，说明将清除全部数据（包括缓存、登录状态和设置）且不可恢复。
- 确认后通过本地 ADB shell 执行 `pm clear <package>`；成功后会刷新三个大小指标并立即将运行状态置为未运行；需要本地 ADB，失败时显示返回信息。
- Android 13+ 的 `pm clear --cache-only` 不会在这里使用，避免混淆「清缓存」与「清数据」。

### 强行停止

- 通过本地 ADB shell 执行 `am force-stop <package>`，执行后立即用 `ps` 确认进程是否已结束。
- 按钮只在同时满足以下条件时可点击：应用运行中、非本应用自身、没有其他操作进行中。未运行、检测中、未知（本地 ADB 不可用）时按钮禁用且不可聚焦；运行状态每 2 秒检测，应用启动/停止后按钮状态会自动更新。
- 强行停止不弹确认框；成功后运行状态变为未运行，按钮立即禁用；失败时显示错误。
- 系统应用运行中时允许强行停止；清除数据与卸载仍受上面的安全限制。

### 卸载应用

- 仅允许卸载用户应用；系统应用与本应用自身的卸载按钮会被禁用。
- 点击「卸载应用」会二次确认，然后通过本地 ADB shell 执行 `pm uninstall <package>` 静默卸载；本地 ADB 不可用时回退到系统卸载确认（`ACTION_DELETE`）。
- 卸载成功返回列表并刷新；系统应用与本应用自身的卸载按钮禁用，`pm` 返回失败时显示错误信息。

### 扫码安装

1. 在「软件管理 → 软件安装 → 扫码安装」页面，页面启动一个仅在该页面可见期间存在的局域网 HTTP 服务（随机端口 + 128-bit 一次性 token）。
2. 页面显示二维码与链接 `http://<投影仪局域网IP>:<端口>/?t=<token>`；手机连接同一 Wi-Fi/局域网后扫码，用浏览器打开网页。
3. 手机端仅接受 `.apk` 文件名：文件选择器提示 APK，选择或上传其他扩展名文件时页面立即提示「只允许上传 APK 安装包文件（.apk）」并清空选择，不发起上传。服务端也要求文件名以 `.apk` 结尾，否则返回 HTTP 415 拒绝；读取请求后还会用 `PackageManager.getPackageArchiveInfo` 校验 APK 内容，非法内容返回「不是有效的 APK 安装包，已拒绝上传」；`Content-Length` 限制 2 GB，并拒绝安装工具箱自身。
4. 自动安装：优先通过本地 ADB shell 把 APK 流式写入 `/data/local/tmp/play5_upload_<时间戳>.apk`，执行 `pm install -r`，完成后删除临时文件；成功则手机页面显示「安装成功」。
5. 本地 ADB 不可用或需要授权时，回退到 PackageInstaller 系统安装确认：投影仪弹出系统安装界面，手机页面提示「已提交系统安装确认」；需要允许安装未知应用（会尝试打开对应系统设置）。
6. 退出扫码安装页面（`onPause`）即关闭 HTTP 服务并让链接失效；刷新二维码会更换端口和 token；同一时刻只处理一个上传请求。

### 当前安装的应用与状态

- 扫码安装页面右侧上下等分：上半部分保持原有「手机上传安装」说明、扫描链接状态和刷新二维码按钮；下半部分为「当前安装的应用」与「安装状态」。
- 上传的 APK 通过校验后，服务端用 `PackageManager.getPackageArchiveInfo` 解析应用名称、版本和图标（图标渲染成 128×128 位图传给界面），APK 文件大小取自上传长度；界面显示图标、名称、版本（vX）与大小（自动格式化为 B/KB/MB/GB）。
- 每次开始接收新的上传时清空上一次应用信息并显示等待上传；上传、校验和安装状态在上下两个状态区同步显示，成功/失败使用不同颜色。
- 无效文件或安装失败时，当前应用信息保持为空，状态区显示拒绝/失败原因。

> 注意：扫码安装页面开放期间，任何拿到该 URL/token 且与投影仪同一局域网的人都能上传并触发安装；只应在可信网络中使用，用完即退出页面。本地 ADB 的自动安装不经过系统确认，风险更高，请只上传可信 APK；需要手动确认时请先关闭网络 ADB。

## APK 显示权限

极米资源管理器（`com.xgimi.filemanager`，当前设备版本 5.4.3.2）会在 `FileSearcher#canShowFile` 中过滤 APK：只有 APK 所在路径以 `QNYK` 结尾、或 `InfoApi.isOverseas()` 为 true、或 `InfoApi.isCommercial()` 为 true 时才显示。后两项分别读取：

- `ro.vendor.xgimi.system.isatv`（值为 `true` 时视为海外版）；
- `ro.vendor.xgimi.rangelist`（内容包含 `commercial` 时视为商用版）。

设备默认两个属性为空，所以 `Download`、U 盘等普通目录中的 APK 不会显示。增强功能 → APK 显示权限页面：

- 读取并显示当前两个属性值，以及与资源管理器一致的开启判断；
- 「开启 APK 显示」通过本地 ADB shell 执行 `setprop` 设置两个属性，回读验证后强制停止并重新打开资源管理器，验证通过后普通目录 APK 即可显示；
- 「恢复默认」尝试清空属性；由于 `ro.*` 属性在首次写入后通常不允许在本次开机内再次修改，清除失败时页面会明确提示需要重启设备，重启后属性恢复默认；
- 操作依赖本地网络 ADB；未开启时请先到「增强功能 → ADB 工具」开启；
- 不修改固件分区、不获取 root、不替换资源管理器，也不做开机自动应用。

> 注意：这两个属性会让其他系统组件也可能把设备识别为海外版 / ATV / 商用模式，可能出现非预期行为；如有异常，重启设备即可还原。属性只在本次开机有效，重启后需要重新执行「开启 APK 显示」。

## ADB 授权

（系统“允许 USB 调试”弹窗）

ADB 授权由 **Android 框架的 UsbDebuggingManager** 负责，普通应用无法拦截 ADB 协议，也不能自己画出或伪造系统的“允许 USB 调试”弹窗。本工具能做的是把框架切换到正确的状态：

| `ro.adb.secure` | 含义 | 需要做什么 |
| --- | --- | --- |
| `0`（部分新款极米，如 Android 13 机型） | 没有授权确认环节，任何能连上 5555 的主机直接拿 shell | 无需操作，`adb connect` 即 `device` |
| `1`（旧款极米，如 Android 8 NEW Z6X、部分 Android 11 机型） | adbd 虽在监听，但密钥授权由框架负责；框架未重新加载 ADB 状态时电脑会 `unauthorized`，且极米固件不弹确认框 | 点『自动授权：开/关』，在弹窗中点『立即重启框架』，或等开启成功后自动弹出的提示；框架重启并重新读取 `persist.sys.usb.config=adb` 后，极米固件会**免弹窗自动放行有效公钥** |

流程：开启 ADB 成功 → 若 `ro.adb.secure=1` 弹出确认框 → 选「立即重启」→ 所有应用短暂关闭、画面可能闪烁 → 回到桌面后重新打开本应用并进入 ADB 工具页（会自动重新拉起 adbd）→ 电脑重新 `adb connect` → 等它从 `unauthorized` 变成 `device`（可能需几十秒）。

> 这意味着在 `ro.adb.secure=1` 的极米固件上，“自动同意”是**固件本身的行为**；本工具只负责触发框架重启，不修改 `/data/misc/adb/adb_keys`、不改 ADB 认证策略，也不向框架注入任何密钥。请只在可信局域网使用。

## 自动更新

APK 默认更新源为 **GitHub Releases**：

`https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest/download/`

`releases/latest/download/` 会指向本仓库最新 Release 的资产。每个 Release 至少附带 `update.json` 和 `Play5-Toolbox-v<version>.apk`；App 读取清单后下载 APK，校验签名与 SHA-256，再交给系统安装确认。

### 总体流程

```text
开发机：改版本号 → ./build.sh → ./tools/publish-github.sh
        ├─ build.sh 生成 dist/Play5-Toolbox-vX.Y.Z.apk，并把 GitHub 更新地址写入 UpdateDefaults
        ├─ tools/make_update.py 生成 dist/update.json
        ├─ gh release create vX.Y.Z，上传 APK 与 update.json
        └─ Release 标记为 Latest
                    │
投影仪：每 6 小时 / 启动时到期检查，或点『检查更新』
        ├─ GET https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest/download/update.json
        ├─ 与本机 versionCode 比较
        ├─ 下载清单中指定的 APK（如清单带适用补丁，也可走增量补丁）
        ├─ 校验包名、versionCode、SHA-256 与签名证书（必须与当前 App 一致）
        └─ 保存待安装包 → 通知/弹窗 → PackageInstaller 系统确认安装
```

### GitHub Releases 发布

`tools/publish-github.sh` 会：

1. 读取 `AndroidManifest.xml` 的 `versionCode` / `versionName`；
2. 生成 `dist/update.json`；
3. 创建或更新 `v<versionName>` 标签对应的 GitHub Release；
4. 上传 `dist/Play5-Toolbox-v<versionName>.apk` 与 `dist/update.json`，并标记为 Latest。

使用前需要执行 `gh auth login`。建议先提交并推送包含新版本源码与 APK 的 commit，再执行：

```sh
./tools/publish-github.sh
./tools/publish-github.sh --no-build
./tools/publish-github.sh --no-build --changelog "修复问题"
```

发布新版本时请同步更新：

- `app/src/main/AndroidManifest.xml` 的 `versionCode` / `versionName`；
- `CHANGELOG.md`；
- `dist/Play5-Toolbox-v<version>.apk`（README 下载链接同步到最新版本）；
- 运行 `tools/publish-github.sh` 创建 Release。

`build.sh` 默认将 `https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest/download/` 写入 APK；fork 到其他账号时，发布脚本会按当前仓库自动生成对应地址。也可以通过 `publish.env` 的 `UPDATE_BASE_URL` 覆盖为自建更新服务器。

### Release 资源结构

每个 GitHub Release 至少包含：

- `update.json`：当前版本清单；
- `Play5-Toolbox-v<versionName>.apk`：完整包；
- 可选：`patch-<baseVersionCode>-<versionCode>.p5patch`。

`update.json` 中的 `apk` 字段只允许文件名，App 会相对于 `UPDATE_BASE_URL` 拼接下载地址。当前 v1.9.4 清单示例：

```json
{
  "schema": 1,
  "package": "local.play5.adb",
  "versionCode": 24,
  "versionName": "1.9.4",
  "apk": "Play5-Toolbox-v1.9.4.apk",
  "apkSha256": "d5807c5ba09df64dbbf05ed313d2c8254403b06b206b55f5246a7bce8d32842a",
  "apkSize": 261641,
  "changelog": "更新至 v1.9.4",
  "publishedAt": "..."
}
```

`patch` 字段可省略；存在且 `patch.baseVersionCode` 等于当前安装版本、当前 APK 的 SHA-256 等于 `baseSha256` 时，App 优先使用增量补丁，失败后自动回退完整包。

### 可选：自建更新源（WebDAV/HTTP）

如果不想使用 GitHub Releases，可复制 `publish.env.example` 为 `publish.env`，填写自己的 `UPDATE_BASE_URL` 与 WebDAV 凭据，然后：

```sh
./tools/publish.sh
./tools/publish.sh --no-build
./tools/publish.sh --local
./tools/publish.sh --changelog "修复..."
```

- `UPDATE_BASE_URL` 会写入 APK（`build.sh` 生成 `UpdateDefaults`），改地址后必须重新构建并安装。
- `WEBDAV_USER` / `WEBDAV_PASS` 只用于发布脚本的 PUT，不会写进 APK；若下载需要认证，`UPDATE_AUTH_USER` / `UPDATE_AUTH_PASS` 会嵌入 APK，请评估风险。
- 上传顺序为补丁 → APK → `update.json`，`update.json` 最后上传，避免客户端先看到引用不存在文件的新清单。
- `publish.sh` 会以 `releases/` 中版本号最高的旧 APK 为基包生成增量补丁；`--local` 只在 `server/` 生成文件，不上传。

### 补丁格式

`.p5patch` 是一个 zip：

- `meta.json`：`format`、`baseSha256`、`targetSha256`、`targetSize`、`ops`（`["copy",旧文件偏移,长度]` 或 `["add",长度]`）、`dataSize`；
- `data.bin`：所有 `add` 操作的数据按顺序拼接。

生成（`tools/patch_tool.py make OLD NEW PATCH`）：新 APK 按 1KB 分块，在旧 APK 中任意偏移查找相同字节块，命中则 `copy`，否则 `add`；相邻同类操作合并。App 端 `PatchApplier` 流式还原新 APK，并在完成后校验大小与 SHA-256；任何失败都会自动回退完整 APK。生成器与应用器都有校验，`tools/patch_tool.py --self-test` 可做往返自测。

### 安装与限制

- 普通应用无法静默安装。App 通过 `PackageInstaller` 提交安装，Android 会显示系统安装确认界面，需要用户点确认。
- 首次更新时若未授予「安装未知应用」，App 会打开系统设置页（`设置 → 应用 → 特殊应用权限 → 安装未知应用 → 极米 Play5 工具箱`），允许后回到 App 点『检查更新』重试。
- 自动更新服务发现新版本后会下载并校验，然后发通知「发现新版本 vX，点击安装」；点击通知或下次打开 App 会提示安装。
- 更新包必须与当前 App 使用同一签名证书，否则拒绝。
- 支持 HTTP 明文目录（manifest 中 `usesCleartextTraffic=true`），但建议 HTTPS；由于始终校验签名，明文传输下也无法注入非本人签名的 APK。
- Android 13+ 的通知需要运行时权限（`POST_NOTIFICATIONS`），Play5 是 Android 11（targetSdk 30），不受影响。

## 运行日志

- 增强功能 → 软件日志模块实时显示运行日志（每 1.5 秒刷新，有变化才重绘）；设置页也提供「查看软件日志」入口。日志页右上角提供「清空日志」，确认后清空内存显示与内部日志文件（不影响 ADB 配置与更新设置）。日志详情页可按来源分类筛选：全部 / ADB / 安装 / 更新 / APK 权限 / 设置 / 其他，分类按产生日志的模块归属（例如设置页写入的「设置：自动更新=开」归入「设置」）；分类视图仅显示本次运行的内存日志。ADB 工具页面不再显示运行日志；活动监视器改为系统监控面板，不再显示日志框。
- 记录内容：App 启动/前后台切换、按钮操作、ADB 开启/检查/关闭/重启框架的完整结果、更新检查/下载/补丁应用/安装状态、自动更新任务执行、ADB 服务与实际端口状态变化、检测到的 ADB 客户端连接/断开、模拟器复用与掉线自动维护结果。
- 日志同时追加到 App 内部文件 `files/logs/app.log`（每行带 `[MM-dd HH:mm:ss]` 前缀），超过 256KB 轮转为 `app.log.1`；不记录账号密码。
- 客户端连接监测在界面可见时每 3 秒采样：优先读取 `/proc/net/tcp(6)` 中**实际网络 ADB 端口**的 ESTABLISHED 连接；读不到时回退 `netstat/ss`；都受限时记录一次「系统限制」并仅监测 adbd/端口状态。App 关闭后无法在后台监听连接。
- 历史诊断仍保留在 `/sdcard/Android/data/local.play5.adb/files/last-result.txt`。

## 连接排错

工具显示「ADB 已开启」只说明**投影仪本机的实际网络 ADB 端口（默认 5555）在监听且 ADB 握手有响应**，不代表电脑已经连得上。先在电脑上跑（自定义端口时把 5555 换成实际端口）：

```sh
./verify-connection.sh 投影仪IP 5555
```

它会打印电脑本机 IP、ping / 端口 / adb connect / adb devices / adb shell id 的结果。

最常见的问题是电脑和投影仪**不在同一个子网**：例如电脑 `10.81.30.72/24`、投影仪 `10.81.20.13/24`。
虽然都连着 Wi-Fi，但路由器把 2.4G / 5G / 访客网络 / 不同 SSID 分到了不同 VLAN，或者开了 AP 隔离，
此时 ping 和 5555 端口都会超时（`adb connect` 卡住）。处理办法：

- 让两台设备连**同一个 SSID**（注意不是访客网络）；若 2.4G/5G 被路由器分成不同子网，选同一个频段。
- 在路由器里关闭 AP 隔离 / 客户端隔离。
- 或者用手机/电脑开热点，让投影仪连热点，再用热点网段的 IP 连接。
- 也可以直接用 U 盘，不受网络影响。

其他状态：

| `adb devices` 显示 | 含义与处理 |
| --- | --- |
| `device` | 正常，继续 `adb shell id` 应返回 `uid=2000(shell)` |
| `unauthorized` | 投影仪弹授权框时勾选「始终允许」；极米不弹框时用『自动授权：开/关』弹窗中的『立即重启框架』；然后 `adb disconnect IP:5555` 再 `adb connect` |
| `offline` | `adb disconnect IP:5555` 后重连 |
| 列表为空 | 未连通：检查子网 / AP 隔离 / 投影仪是否还在线；`adb connect` 卡住超时也属于这一类 |

## 从源码重新构建

需要本机 Android SDK（build-tools 34 / platform 30）与 JDK 8+：

```sh
./build.sh
```

脚本从 `AndroidManifest.xml` 读取 versionCode/versionName，并生成 `UpdateDefaults`（默认更新源为 GitHub Releases；如果存在 `publish.env` 且设置了 `UPDATE_BASE_URL`，以 `publish.env` 为准）。随后依次执行 aapt2 编译与链接资源 → javac → d8 → zipalign → apksigner，输出 `dist/Play5-Toolbox-v<versionName>.apk`。仓库不包含签名私钥；若本地没有 `keystore/play5-adb.jks`，脚本会自动生成新的签名密钥，新密钥签出的 APK 与原发布包签名不同，通常无法直接覆盖已安装的原版，需要先卸载或使用作者另行提供的密钥。

签名口令与别名可通过环境变量覆盖：`KS_PASS`、`KS_ALIAS`、`KS_DNAME`。

主机侧测试：

```sh
python3 tools/patch_tool.py --self-test
./tools/publish.sh --local --no-build
python3 -m http.server 8000 --directory server   # 另开终端
```

## 目录结构

```text
XGIMI-Play5-Box/
├─ app/src/main/                  Android 源码（Java）
├─ dist/Play5-Toolbox-v1.9.4.apk  最新已签名安装包
├─ screenshots/                   软件截图与验证截图
├─ tools/
│  ├─ publish-github.sh           发布到 GitHub Releases（默认更新源）
│  ├─ publish.sh                  发布到自建 WebDAV/HTTP 更新源
│  ├─ patch_tool.py               补丁生成/应用
│  └─ make_update.py              生成 update.json
├─ third_party/                   第三方许可证（Nayuki QR Code，MIT）
├─ build.sh                       离线构建脚本
├─ verify-connection.sh           连接检查脚本
├─ publish.env.example            更新服务器配置模板
├─ LICENSE                        非商业许可证
├─ CHANGELOG.md                   版本更新记录
└─ README.md
```

本地构建或发布时会生成以下内容，它们默认不随仓库提交：

- `keystore/play5-adb.jks`：签名私钥
- `publish.env`：更新服务器地址与凭据
- `build/`：构建中间文件
- `dist/` 中除最新发布版之外的 APK 与 `.idsig`
- `releases/`：历史发布 APK 存档（补丁基包）
- `server/`：`publish.sh --local` 生成的本地发布目录

## 许可证

本项目以 **PolyForm Noncommercial License 1.0.0** 授权，完整条款见 [LICENSE](LICENSE)。SPDX-License-Identifier: `PolyForm-Noncommercial-1.0.0`。

- 允许个人学习、研究、实验、业余项目等非商业用途。
- 允许为非商业目的修改和分发，但分发时必须附带许可证或许可证地址，并保留 `Required Notice`。
- 禁止未经作者授权的商业使用、商业分发，或将本项目作为商业产品或服务的一部分。
- 本项目是源码公开的非商业许可项目，不是 OSI 认可的开源许可证。
- 第三方组件继续保持各自许可证；例如内置的 Nayuki QR Code generator 采用 MIT，见 [third_party/NAYUKI_QR_LICENSE.txt](third_party/NAYUKI_QR_LICENSE.txt)。
- 商业授权请联系仓库作者（可通过 GitHub Issues 联系）。

以上为便于理解的摘要，法律效力以 [LICENSE](LICENSE) 英文原文为准。

## 开源项目与致谢

本应用内置 Project Nayuki 的 QR Code generator（MIT）用于生成扫码二维码；关于页面列出所使用的开源项目：

| 项目 | 许可证 | 用途 |
| --- | --- | --- |
| [Android Open Source Project](https://source.android.com) | Apache-2.0 | 运行平台（PackageInstaller、JobScheduler、PackageManager 等 API） |
| [code-ant/z7x-adb](https://github.com/code-ant/z7x-adb) | MIT | 极米 ADB 属性开启方式参考 |
| [Lpaipai/xgimi-adb-guide](https://github.com/Lpaipai/xgimi-adb-guide) | MIT | 极米 NEW Z6X 属性方案与框架重启授权参考 |
| [nayuki/QR-Code-generator](https://github.com/nayuki/QR-Code-generator) | MIT | 扫码安装页面的局域网链接二维码编码 |

## 更新日志

完整版本历史见 [CHANGELOG.md](CHANGELOG.md)。当前版本为 **v1.9.4**。
