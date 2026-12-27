# HyperSidebar

简体中文 | [English](README_EN.md)

为 **HyperOS 游戏侧边栏**增加自定义功能的 LSPosed 模块。

[![Latest release](https://img.shields.io/github/v/release/qingmoink/HyperSidebar?label=release&color=277AF7)](https://github.com/qingmoink/HyperSidebar/releases/latest)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84)
![LSPosed API](https://img.shields.io/badge/LSPosed-API%20102-4E9BFF)
[![Miuix](https://img.shields.io/badge/UI-Miuix-277AF7)](https://github.com/compose-miuix-ui/miuix)

> 独立的 HyperOS 侧边栏增强模块，不替换原厂游戏工具箱功能；在保留原厂控件和数据链路的基础上增加性能面板内容。

## 功能

- **可自定义 1 分钟曲线卡片**：
  - 将原厂圆形帧率球替换为实时读数加 1 分钟曲线卡片；
  - 支持自由切换 `帧率（FPS）`、`SoC 温度（°C）`、`电池温度（°C）`、`充放电功率（W）`、`风扇转速（RPM）`、`网络延迟（ms）`（侧边栏显示 `Ping`）；
  - 游戏在前台运行期间持续采集 1 分钟曲线，切出未杀后台暂停、切换或重启游戏自动重置。
- **可自定义性能指标与详细核心模式**：
  - 支持自由勾选显示 `CPU 占用率`、`内存占用率`、`GPU 占用率`、`风扇转速`、`SoC 温度`、`电池温度`、`充电功率`，未开启项不进行轮询采集；
  - 支持「显示详细核心利用率」模式，适配 10 核及最多 16 核 SoC 的分核负载实时展示；
  - 均衡模式和狂暴模式拥有各自的高亮配色。
- **直驱供电快捷开关卡片**：
  - 在「网络加速 / 内存优化」下方提供横竖屏自适应的直驱供电长卡片与胶囊开关（`关闭 / 开启`）；
  - 直接控制硬件直驱供电且不干扰系统游戏自动开启逻辑，并与 HyperOS「智能充电生效中」弹出式通知双向联动。
- **自定义背景（游戏侧边栏 & 视频侧边栏）**：
  - 支持分别设置游戏侧边栏与视频侧边栏的横/竖屏独立背景与不透明度，并提供一键双向同步开关（同步游戏/视频侧边栏设置）；
  - 图片支持内置相册多选上传（最多 20 张、已添加自动置灰）、相册轮播（顺序/随机播放）、单选切换与长按批量删除；
  - 视频支持历史保存（最多 20 个）、超限（>50 MB）无损自由区间裁剪与实时体积估算，以及**记忆上次播放位置 + 最后一帧无缝续播**；
  - 图片与视频均完整铺满侧边栏顶部标题栏与「更多工具」等二级页面，视频工具箱无深灰模糊遮罩遮挡。
- **文字、图标动态取色与自定义字体**：
  - 支持「原厂默认 / 自动动态取色 / 手动自定义」三种配色模式，同时作用于游戏侧边栏与视频侧边栏；
  - 自动动态取色结合背景不透明度实时计算感知亮度与主色，自动切换深/浅文字、图标及高亮强调色，支持视频背景实时跟随取色与复杂背景对比度阴影增强；
  - 支持导入本地 `.ttf` / `.otf` 字体文件并实时预览。
- **专属功能解锁（游戏工具箱 & 视频工具箱）**：
  - 内置硬件/原生状态自动探测，原生支持项与硬件不支持项自动标识置灰；
  - 游戏工具箱支持解锁准星辅助、移除自动连招黑名单、解锁游戏沉浸声白名单（需勾选系统框架作用域）、UPQ 极清渲染 / VRS 可变速率着色 / 骁龙 GPU AI 插帧 (GFRC)（需勾选 Joyose 作用域）、体感陀螺仪增强、画面风格与游戏 HDR、狂暴引擎、动态性能调度、息屏挂机、自动亮度优化、Wi-Fi 低延迟与关闭副卡；
  - 视频工具箱与音效增强支持解锁息屏听剧、影像风格与完整影像风格、影院模式、双芯视效、动态画面补偿（MEMC）、AI 超分、AI 画质增强、杜比视界、杜比全景声、小米沉浸声、头部追踪及白名单、3D 环绕音与人声增强。
- **Miuix 界面与外观定制**：
  - 首页实时状态卡和设备信息；
  - 「自定义选项」二级菜单整合曲线图表、显示数据、背景自定义与重置功能，修改即时同步生效；
  - 「外观」分区支持主题模式（跟随系统 / 浅色 / 深色）、底部导航栏样式（标准底栏 / 悬浮底栏）、底部导航栏标签显示方式（图标和文本 / 仅图标 / 仅文字）、顶栏与底栏实时模糊效果（Android 13+，支持 `轻透磨砂` 与 iPhone 液态玻璃风格 `柔光玻璃`）以及预测性返回动画开关；
  - 应用语言支持跟随系统 / 简体中文 / English。
- **重启作用域**：通过顶部栏的刷新图标重启手机管家进程，需要 root 权限。
- **GitHub 主页与更新检查**：关于页支持检查更新并直接访问项目仓库。

## 环境要求

- Android 12+（API 31+；顶栏/底栏实时模糊需 Android 13+）
- LSPosed，libxposed API 102
- 作用域：`com.miui.securitycenter`（必选）；按需可选 `系统框架 (android)`（游戏沉浸声白名单）与 `Joyose (com.xiaomi.joyose)`（UPQ / VRS / 骁龙 GPU AI 插帧）
- 支持 `GameToolboxMainView.setRootView(...)` 的新版 HyperOS 游戏工具箱
- root 权限仅用于 App 内的“重启作用域”功能，模块本身不需要 root

## 下载与安装

从 [GitHub Releases](https://github.com/qingmoink/HyperSidebar/releases/latest) 下载最新 APK。

1. 安装 APK。
2. 打开 LSPosed，启用 **HyperSidebar**。
3. 作用域中勾选“手机管家”`com.miui.securitycenter`。
4. 重新打开一次游戏工具箱，让手机管家进程加载模块。
5. 如果 App 首页显示“等待手机管家进程”，打开一次游戏工具箱即可。

也可以在 App 顶部栏点击刷新图标重启手机管家作用域。

## 首次使用

打开 App 后：

- **首页状态卡**：显示 Xposed 连接、作用域、手机管家进程加载情况；点击状态卡可刷新。
- **设置 → 总开关**：关闭后保持原厂界面，重新打开侧边栏后生效。
- **设置 → 自定义选项**：
  - 切换 1 分钟曲线内容；
  - 进入「显示数据」自由勾选性能指标或开启「显示详细核心利用率」；
  - 开启「启用自定义背景」后进入「自定义背景设置」，打开一次游戏工具箱生成真实侧边栏预览，再选择并裁切竖屏 / 横屏图片或视频，调整不透明度；
  - 需要还原时可点击底部「重置 → 恢复默认设置」。
- **设置 → 外观**：调整主题模式、底栏样式与标签显示方式、实时模糊与材质风格（轻透磨砂 / 柔光玻璃）及预测性返回动画（仅影响 App 自身界面）。
- **设置 → 语言**：在“跟随系统 / 简体中文 / English”之间切换。

> 游戏工具箱的真实界面抓图需要手机管家进程运行过一次；竖屏和横屏分别需要打开对应方向的工具箱一次。

## 兼容性与已知限制

- 仅面向带有 `GameToolboxMainView.setRootView` 的现代 HyperOS 游戏工具箱；不同手机管家版本布局或资源 ID 可能变化。
- GPU 利用率优先读取原厂回调、sysfs/devfreq 与 `miui.whetstone.mcd`；在天玑等 SELinux 拦截 `/sys/kernel/ged` 与 `/proc/gpufreqv2` 的机型上，若已授予 App root 权限，会在侧边栏打开期间按需通过轻量化 root 会话读取（关闭侧边栏 6 秒后自动退出，零后台常驻）。
- 风扇转速优先读取 `miui.util.IMiCharge` 及多路径 sysfs，在部分内置风扇机型（如 REDMI K90 Ultra）`real_speed` 节点返回无效占位值时按需回退至系统光学测速传感器 `xiaomi.sensor.back_sync`（侧边栏关闭自动注销）；无风扇机型或关闭时显示“无数据”。
- 充电功率与直驱供电依赖设备电池与 `IMiCharge` 接口支持；未充电时充电功率显示“无数据”。
- 自定义背景抓图需要先打开游戏工具箱；未抓取到对应方向时使用 App 内默认比例。
- “跟随系统”语言模式下，中文系统显示中文，其他系统语言显示英文。
- 重启作用域需要 root；未授权或命令超时会弹出提示，不会修改其他设置。

## 常见问题

**模块显示“模块未激活”**

确认 LSPosed 已启用模块，并且作用域包含 `com.miui.securitycenter`；随后重启手机管家或重新打开游戏工具箱。

**页面显示“等待手机管家进程”**

Xposed 已连接，但手机管家进程尚未加载模块。打开一次游戏工具箱，等待侧边栏出现后再返回 App。

**GPU / 风扇没有数据**

先确认原厂性能面板本身是否能显示数据；GPU 数据需要设备内核暴露对应节点或原厂回调，风扇数据需要硬件风扇与 `IMiCharge` / sysfs 节点支持。

**自定义背景预览是空白**

先打开一次游戏工具箱，等待真实侧边栏抓图生成。竖屏和横屏需要分别打开对应方向的工具箱。

**点击重启按钮提示“未获取 root 权限”**

重启作用域使用 `su -c` 执行；请确认已授予 root 权限。模块其他功能不依赖 root。

**外观设置修改后游戏侧边栏没有变化**

App 的外观选项仅改变 HyperSidebar 管理界面本身，不会影响游戏侧边栏的主题样式。

## 工作原理

- Hook：`com.miui.securitycenter` 中游戏工具箱的 `GameToolboxMainView.setRootView(...)` 及通知关闭服务回调。
- 复用原厂 `tv_fps`、性能面板容器与工具卡片网格，保留宿主原有数据链路。
- 在原厂 `fl_pag_layer` 内替换曲线卡片，按需注入自定义性能指标行及直驱供电长卡片。
- 游戏在前台期间后台持续维护最近 1 分钟的曲线样本，并按需采集已开启的遥测指标。
- 自定义背景与实时配置通过 libxposed 远程偏好 / 远程文件及 `PreviewProvider` 与手机管家进程同步。

## 构建

环境：

- JDK 17+
- Gradle 8.13+
- Android SDK 37
- Android Studio 可直接导入项目

```bash
./gradlew :app:assembleRelease
```

产物：

`app/build/outputs/apk/release/app-release.apk`

## 项目结构

```text
app/src/main/java/com/qingmoink/hypersidebar/
├── ThemeEntry.kt            libxposed 入口、宿主与服务 Hook
├── PanelTheme.kt            性能面板布局、曲线 / 指标 / 卡片注入
├── ChartRecorder.kt         前台 1 分钟多指标曲线后台记录器
├── FpsRecorder.kt           FPS 采样记录
├── FpsViews.kt              1 分钟曲线卡片渲染
├── MetricViews.kt           性能指标与多核心利用率视图
├── BypassPowerCard.kt       直驱供电卡片、硬件控制与系统通知联动
├── Telemetry.kt             CPU / 内存 / GPU / 风扇 / 温度 / 功率 / Ping 采集
├── SidebarBackground.kt     背景文件与实时配置同步
├── PreviewProvider.kt       真实侧边栏抓图与实时配置共享
├── ThemePrefs.kt            远程偏好 key 与枚举定义
├── MainActivity.kt          Miuix App 主界面与二级设置页
└── ui/                      AppController、外观与模糊材质、页面过渡、裁剪页
```

## 第三方组件

- [Miuix](https://github.com/compose-miuix-ui/miuix)：Compose Multiplatform 组件库，本项目界面基于 Miuix 0.9.3（含 `miuix-blur`），使用其官方 logo 资源（Apache-2.0）。
- [libxposed](https://github.com/libxposed/api)：现代 Xposed / LSPosed 模块 API。

## 许可证

本项目代码采用 [Apache License 2.0](LICENSE)。
