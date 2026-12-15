# HyperSidebar

简体中文 | [English](README_EN.md)

为 **HyperOS 游戏侧边栏**增加自定义功能的 LSPosed 模块。

[![Latest release](https://img.shields.io/github/v/release/qingmoink/HyperSidebar?label=release&color=277AF7)](https://github.com/qingmoink/HyperSidebar/releases/latest)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84)
![LSPosed API](https://img.shields.io/badge/LSPosed-API%20102-4E9BFF)
[![Miuix](https://img.shields.io/badge/UI-Miuix-277AF7)](https://github.com/compose-miuix-ui/miuix)

> 独立的 HyperOS 侧边栏增强模块，不替换原厂游戏工具箱功能；在保留原厂控件和数据链路的基础上增加性能面板内容。

## 功能

- **帧率卡片与 1 分钟曲线**：将原厂圆形帧率球替换为帧率数字加 1 分钟曲线的卡片。
- **GPU 占用率、风扇 RPM**：在原厂 CPU / 内存下方增加 GPU 与风扇指标行。
- **模式配色**：均衡模式和狂暴模式拥有各自的风扇 / GPU 横条与帧率曲线配色。
- **自定义背景**：
  - 分别设置竖屏 / 横屏侧边栏背景图；
  - 调整背景不透明度；
  - 自动抓取真实侧边栏宽高比，预览直接使用实际界面截图；
  - 一键恢复默认背景。
- **Miuix 界面**：
  - 首页实时状态卡和设备信息；
  - 设置页使用 Miuix 卡片、开关、滑块与下拉选择窗口；
  - 主题模式支持跟随系统 / 浅色 / 深色；
  - 应用语言支持跟随系统 / 简体中文 / English。
- **重启作用域**：通过顶部栏的刷新图标重启手机管家进程，需要 root 权限。
- **GitHub 主页入口**：关于页可直接打开项目作者主页。

## 环境要求

- Android 12+（API 31+）
- LSPosed，libxposed API 102
- 作用域：`com.miui.securitycenter`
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
- **设置 → 主题**：仅切换 App 自身界面，不影响游戏侧边栏里的配色。
- **设置 → 语言**：在“跟随系统 / 简体中文 / English”之间切换。
- **设置 → 背景自定义**：
  1. 打开“启用自定义背景”；
  2. 进入“自定义背景设置”；
  3. 打开一次游戏工具箱以生成真实侧边栏预览；
  4. 选择竖屏 / 横屏背景图并裁剪；
  5. 调整不透明度；如需还原，点击“恢复默认”。

> 游戏工具箱的真实界面抓图需要手机管家进程运行过一次；竖屏和横屏分别需要打开对应方向的工具箱一次。

## 兼容性与已知限制

- 仅面向带有 `GameToolboxMainView.setRootView` 的现代 HyperOS 游戏工具箱；不同手机管家版本布局或资源 ID 可能变化。
- GPU 利用率依赖设备内核和 sysfs / 原厂回调；部分设备可能只能显示 0% 或“无数据”。
- 风扇 RPM 依赖 `miui.util.IMiCharge` 相关接口；接口不可用时显示“无数据”。
- 帧率曲线依赖原厂 `tv_fps` 持续更新；宿主停止刷新时曲线会停在最后一次有效值。
- 自定义背景抓图需要先打开游戏工具箱；未抓取到对应方向时使用 App 内默认比例。
- “跟随系统”语言模式下，中文系统显示中文，其他系统语言显示英文。
- 重启作用域需要 root；未授权或命令超时会弹出提示，不会修改其他设置。

## 常见问题

**模块显示“模块未激活”**

确认 LSPosed 已启用模块，并且作用域包含 `com.miui.securitycenter`；随后重启手机管家或重新打开游戏工具箱。

**页面显示“等待手机管家进程”**

Xposed 已连接，但手机管家进程尚未加载模块。打开一次游戏工具箱，等待侧边栏出现后再返回 App。

**GPU / 风扇没有数据**

先确认原厂性能面板本身是否能显示数据；GPU 数据需要设备内核暴露对应节点或原厂回调，风扇数据需要 `IMiCharge` 接口可用。

**自定义背景预览是空白**

先打开一次游戏工具箱，等待真实侧边栏抓图生成。竖屏和横屏需要分别打开对应方向的工具箱。

**点击重启按钮提示“未获取 root 权限”**

重启作用域使用 `su -c` 执行；请确认已授予 root 权限。模块其他功能不依赖 root。

**主题切换后游戏侧边栏没有变化**

App 的主题模式只改变 HyperSidebar 界面外观，不会改变游戏侧边栏的主题颜色。

## 工作原理

- Hook：`com.miui.securitycenter` 中游戏工具箱的 `GameToolboxMainView.setRootView(...)`。
- 复用原厂 `tv_fps`、CPU / 内存 cell 和性能面板容器，避免截断宿主更新链路。
- 在原厂 `fl_pag_layer` 内替换 FPS 内容，并在 CPU / 内存下方增加 GPU / 风扇行。
- FPS 样本按秒采集，保留最近约 1 分钟的数据用于曲线。
- 自定义背景和数据通过 libxposed 远程偏好 / 远程文件与手机管家进程通信。
- App 通过导出的 ContentProvider 接收手机管家写入的真实侧边栏抓图，用于预览和裁剪。

## 构建

环境：

- JDK 17+
- Gradle 8.13+
- Android SDK 37
- Android Studio 可直接导入项目

本仓库没有提交 Gradle Wrapper，请使用已安装的 Gradle 或 Android Studio 构建：

```bash
gradle :app:assembleRelease
```

产物：

`app/build/outputs/apk/release/app-release.apk`

## 项目结构

```text
app/src/main/java/com/qingmoink/hypersidebar/
├── ThemeEntry.kt            libxposed 入口、宿主 Hook
├── PanelTheme.kt            性能面板布局、FPS / 指标行注入
├── FpsViews.kt              FPS 卡片与 1 分钟曲线
├── MetricViews.kt           GPU / 风扇指标与横条
├── Telemetry.kt             GPU / 风扇数据读取
├── SidebarBackground.kt     背景文件和远程偏好
├── PreviewProvider.kt       真实侧边栏抓图接收
├── ThemePrefs.kt            远程偏好 key 定义
├── MainActivity.kt          App 主界面
└── ui/                      AppController、主题、语言和裁剪页
```

## 第三方组件

- [Miuix](https://github.com/compose-miuix-ui/miuix)：Compose Multiplatform 组件库，本项目界面基于 Miuix 0.9.3，使用其官方 logo 资源（Apache-2.0）。
- [libxposed](https://github.com/libxposed/api)：现代 Xposed / LSPosed 模块 API。

## 许可证

本项目代码采用 [Apache License 2.0](LICENSE)。
