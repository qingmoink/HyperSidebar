# HyperSidebar

[简体中文](README.md) | English

An LSPosed module that adds customization features to the **HyperOS game sidebar**.

[![Latest release](https://img.shields.io/github/v/release/qingmoink/HyperSidebar?label=release&color=277AF7)](https://github.com/qingmoink/HyperSidebar/releases/latest)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84)
![LSPosed API](https://img.shields.io/badge/LSPosed-API%20102-4E9BFF)
[![Miuix](https://img.shields.io/badge/UI-Miuix-277AF7)](https://github.com/compose-miuix-ui/miuix)

> An independent HyperOS sidebar enhancement module. It does not replace the stock Game Toolbox functionality; it adds performance panel content while preserving the stock views and data flow.

## Features

- **Customizable 1-minute curve card**:
  - replaces the stock circular FPS orb with a live readout and 1-minute curve card;
  - switch freely between `Frame rate (FPS)`, `SoC temperature (°C)`, `Battery temperature (°C)`, `Charge / discharge power (W)`, `Fan speed (RPM)`, and `Network latency (ms)` (shown as `Ping` in the sidebar);
  - records continuously while a game stays in the foreground, pauses when switching apps without killing the game, and resets automatically on game switch or restart.
- **Customizable performance metrics & detailed per-core mode**:
  - freely toggle `CPU usage`, `Memory usage`, `GPU usage`, `Fan speed`, `SoC temperature`, `Battery temperature`, and `Charging power` (disabled metrics are not polled);
  - dedicated "Detailed CPU core usage" mode supporting 10-core and up to 16-core SoCs;
  - distinct Balanced and Performance mode highlight colors.
- **Bypass charging quick toggle card**:
  - full-width card below Network Acceleration / Memory Optimization with responsive portrait & landscape layout, vector plug icon, and capsule switch (`Off / On`);
  - controls hardware bypass charging directly without interfering with stock automatic in-game activation, with bidirectional sync to HyperOS's floating "Smart charging active" notification.
- **Custom backgrounds (Game & Video Sidebars)**:
  - separate portrait / landscape backgrounds & opacity for both Game Sidebar and Video Toolbox, with one-tap bidirectional sync;
  - multi-image gallery (up to 20 per orientation) with in-app Miuix album picker (auto-dimming already-added photos), album slideshow (sequential / random per open), tap-to-switch, and long-press multi-select deletion;
  - video background history (up to 20), lossless range trimmer for videos >50 MB with real-time size estimation, and **playback position memory with last-frame seamless resume**;
  - full-bleed rendering across top tabs and secondary tool pages ("More tools"), and crisp blur-free rendering inside Video Toolbox.
- **Dynamic text/icon colors & custom fonts**:
  - three modes (`Stock default`, `Auto dynamic colors`, `Custom colors`) for both Game and Video Sidebars;
  - dynamic color extraction computes perceived luminance (accounting for opacity over frosted glass) and extracts a harmonious accent hue, with optional real-time video frame tracking and busy-background contrast shadow boost;
  - supports importing `.ttf` / `.otf` custom fonts with live in-app preview.
- **Sidebar materials & layout customization**:
  - switch Game Toolbox, Video Toolbox, and Smart Sidebar surfaces between **Light frosted**, **Soft glass**, and **Liquid glass** with interactive touch-following glow;
  - customize layout with **Hide top tab bar** (retaining top spacing and fixing mode-switch toast alignment), **Full capsule dock corners**, and **Landscape 2-column dock**.
- **Exclusive feature unlocks (Game Toolbox, Video Toolbox & Other)**:
  - automatically probes native support, hardware capabilities, and DSDA (Dual-SIM Dual-Active) support so native or inapplicable toggles are clearly indicated; enabling any scope-restart feature pops up a confirmation listing the required apps with one-tap automatic root restart;
  - Game Toolbox: Gunsight, Auto-Combo blacklist removal, Game Immersive Audio whitelist (requires System Framework scope), **Unlock GPU settings**, UPQ / VRS / Snapdragon GPU AI FRC (GFRC) / **Block Joyose cloud FPS limit (with live blocked-request counter)** (requires Joyose scope), Gyro Boost, Display Style / Game HDR, Wild Boost, Screen-off Hangup, Wi-Fi Low Latency, **Disable Secondary SIM** (requires Phone Services scope, with DSDA detection and confirmation dialog), and **Allow adding system apps** (requires System Service Plugin scope, supporting regular system apps plus Mini Game Service & Quick App Framework);
  - Video Toolbox & Audio: Screen-off Playback, Display Style & Full Display Style, Theatre Mode, Dual-Core Visual, MEMC, AI Super-Resolution, AI Picture Enhancement, Dolby Vision, Dolby Atmos, Xiaomi Immersive Sound, Head Tracking & whitelist, and 3D Surround / Vocal Enhancement;
  - Other: **Remove freeform app blacklist** (requires System Framework & Security Center scope, filtering out windowless system components and injecting a dedicated "Phone" dialer freeform shortcut into the sidebar).
- **Miuix UI & Appearance customization**:
  - home status card and device information;
  - "Customization" sub-menu organizing curve chart, display metrics, sidebar material & layout, custom background, and reset controls with instant live config sync;
  - "Appearance" section featuring theme modes (Follow system / Light / Dark), bottom navigation bar style (Standard / Floating), bottom bar label display (Icon and text / Icon only / Text only), unified material styles across bars & dropdown popups (`Light frosted` / `Soft glass` / `Liquid glass`), and a Predictive back animation toggle;
  - app language: Follow system / Simplified Chinese / English.
- **Restart scope**: selectively restart Security Center / System Service Plugin / Joyose / Phone Services via the refresh icon in the top bar; requires root.
- **In-app auto-updater & SHA-256 verification**: silently checks GitHub releases on launch, opens an update dialog with release notes only when a newer version is available, downloads the APK with live progress & speed, verifies the official SHA-256 hash on disk, and launches installation automatically.

## Requirements

- Android 12+ (API 31+; real-time top/bottom bar blur requires Android 13+)
- LSPosed with libxposed API 102
- Scope: `com.miui.securitycenter` (required); optional `System Framework (android)` for Game Audio Whitelist / Freeform App Blacklist Removal, `System Service Plugin (com.miui.securityadd)` for Game Space System Apps, `Joyose (com.xiaomi.joyose)` for GPU Settings / UPQ / VRS / Snapdragon GPU AI FRC / Cloud FPS Limit Blocker, and `Phone Services (com.android.phone)` for Disable Secondary SIM on non-DSDA devices
- A modern HyperOS Game Toolbox that supports `GameToolboxMainView.setRootView(...)`
- Root is only required for the app's "Restart scope" feature; the module itself does not require root

## Download and Installation

Download the latest APK from [GitHub Releases](https://github.com/qingmoink/HyperSidebar/releases/latest).

1. Install the APK.
2. Open LSPosed and enable **HyperSidebar**.
3. Select **Security Center** (`com.miui.securitycenter`) in the scope.
4. Reopen the Game Toolbox once so the Security Center process loads the module.
5. If the app's home screen shows "Waiting for Security Center process", open the Game Toolbox once.

You can also tap the refresh icon in the app's top bar to restart the Security Center scope.

## First Use

After opening the app:

- **Home status card**: shows Xposed connection, scope, and Security Center process status; tap to refresh.
- **Settings → Master switch**: when turned off, keeps the stock UI; changes take effect after reopening the sidebar.
- **Settings → Customization**:
  - pick the 1-minute curve metric;
  - open "Display metrics" to toggle individual telemetry items or enable "Detailed CPU core usage";
  - enable "Enable custom background", open "Custom background settings", open the Game Toolbox once for real captures, then select & crop portrait / landscape images or videos and adjust opacity;
  - use "Reset → Reset to default settings" to restore all customization defaults.
- **Settings → Appearance**: configure theme mode, bottom navigation bar style & label display, real-time blur & material style (Light frosted / Soft glass), and predictive back animation (applies only to the companion app UI).
- **Settings → Language**: switch between "Follow system / Simplified Chinese / English".

> Capturing the real Game Toolbox UI requires the Security Center process to have run once. Portrait and landscape previews require opening the Game Toolbox in the corresponding orientation once.

## Compatibility and Known Limitations

- Designed for the modern HyperOS Game Toolbox with `GameToolboxMainView.setRootView`; layouts or resource IDs may change between Security Center versions.
- GPU usage reads stock callbacks, sysfs/devfreq, and `miui.whetstone.mcd` first; on SELinux-restricted MediaTek devices (such as Dimensity 9400 / MT6991 blocking `/sys/kernel/ged` and `/proc/gpufreqv2`), falls back on demand to a lightweight root shell while the sidebar is open (auto-exits after 6 s idle, zero background overhead) if root is granted to the app.
- Fan RPM reads `miui.util.IMiCharge` and multi-path sysfs first, and lazily falls back to Xiaomi's optical tachometer sensor (`xiaomi.sensor.back_sync`, auto-unregistered when the sidebar closes) on built-in fan devices such as REDMI K90 Ultra where `real_speed` returns an invalid sentinel; devices without a fan or with the fan off show "No data".
- Charging power and bypass charging depend on device battery and `IMiCharge` support; charging power shows "No data" when unplugged.
- Custom background capture requires opening the Game Toolbox first; if an orientation has not been captured, the app's default ratio is used.
- In "Follow system" language mode, Chinese systems display Chinese and all other system languages display English.
- Restarting the scope requires root; denial or command timeout shows a message and does not modify other settings.

## Troubleshooting

**The module shows "Module inactive"**

Make sure the module is enabled in LSPosed and the scope includes `com.miui.securitycenter`; then restart Security Center or reopen the Game Toolbox.

**The page shows "Waiting for Security Center process"**

Xposed is connected, but the Security Center process has not loaded the module yet. Open the Game Toolbox once, wait for the sidebar to appear, then return to the app.

**No GPU / fan data**

First check whether the stock performance panel can display data. GPU data requires kernel nodes or stock callbacks; fan data requires a hardware fan and `IMiCharge` / sysfs availability.

**Custom background preview is blank**

Open the Game Toolbox once and wait for the real sidebar capture to be generated. Portrait and landscape captures require opening the Game Toolbox in each orientation.

**Tapping Restart says "Root access not granted"**

Restarting the scope uses `su -c`; make sure root access is granted. Other module features do not require root.

**Appearance changes do not affect the game sidebar**

The app's Appearance settings only customize the HyperSidebar companion app UI and do not change the game sidebar theme.

## How It Works

- Hooks `GameToolboxMainView.setRootView(...)` and power-service notification actions in `com.miui.securitycenter`.
- Reuses stock `tv_fps`, performance panel containers, and tool-card layout grids without breaking host update chains.
- Replaces the stock FPS orb inside `fl_pag_layer` with the customizable curve card and injects selected metric rows and the bypass-charging card.
- Continuously maintains 1-minute foreground chart history and lazily polls only enabled telemetry sources.
- Syncs custom backgrounds and live settings with Security Center via libxposed remote preferences / files and `PreviewProvider`.

## Build

Environment:

- JDK 17+
- Gradle 8.13+
- Android SDK 37
- The project can be imported directly into Android Studio

```bash
./gradlew :app:assembleRelease
```

Output:

`app/build/outputs/apk/release/app-release.apk`

## Project Structure

```text
app/src/main/java/com/qingmoink/hypersidebar/
├── ThemeEntry.kt            libxposed entry, host and service hooks
├── PanelTheme.kt            performance panel layout, curve / metric / card injection
├── ChartRecorder.kt         foreground 1-minute multi-metric chart recorder
├── FpsRecorder.kt           FPS sampling helper
├── FpsViews.kt              1-minute curve card renderer
├── MetricViews.kt           performance metrics and per-core CPU views
├── BypassPowerCard.kt       bypass charging card, hardware control, notification sync
├── Telemetry.kt             CPU / RAM / GPU / fan / temp / power / ping readers
├── SidebarBackground.kt     background files and live config sync
├── PreviewProvider.kt       real sidebar captures and live config provider
├── ThemePrefs.kt            remote preference keys and enums
├── MainActivity.kt          Miuix companion app UI and sub-pages
└── ui/                      AppController, appearance/blur materials, page transitions, cropper
```

## Third-party Components

- [Miuix](https://github.com/compose-miuix-ui/miuix): Compose Multiplatform component library. The UI uses Miuix 0.9.3 (including `miuix-blur`) and its official logo asset (Apache-2.0).
- [libxposed](https://github.com/libxposed/api): modern Xposed / LSPosed module API.

## License

This project's code is licensed under the [Apache License 2.0](LICENSE).
