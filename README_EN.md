# HyperSidebar

[简体中文](README.md) | English

An LSPosed module that adds customization features to the **HyperOS game sidebar**.

[![Latest release](https://img.shields.io/github/v/release/qingmoink/HyperSidebar?label=release&color=277AF7)](https://github.com/qingmoink/HyperSidebar/releases/latest)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84)
![LSPosed API](https://img.shields.io/badge/LSPosed-API%20102-4E9BFF)
[![Miuix](https://img.shields.io/badge/UI-Miuix-277AF7)](https://github.com/compose-miuix-ui/miuix)

> An independent HyperOS sidebar enhancement module. It does not replace the stock Game Toolbox functionality; it adds performance panel content while preserving the stock views and data flow.

## Features

- **Frame-rate card with a 1-minute graph**: replaces the stock circular FPS orb with a card containing the FPS value and a 1-minute graph.
- **GPU usage and fan RPM**: adds GPU and fan metric rows below the stock CPU / memory cells.
- **Mode colors**: Balanced and Performance modes use their own colors for the GPU / fan bars and the FPS graph.
- **Custom background**:
  - set separate portrait / landscape sidebar background images;
  - adjust background opacity;
  - automatically captures the real sidebar aspect ratio and previews the actual UI screenshot;
  - restore the default background with one tap.
- **Miuix UI**:
  - home status card and device information;
  - settings use Miuix cards, switches, sliders, and dropdown selection windows;
  - theme modes: follow system / light / dark;
  - app language: follow system / Simplified Chinese / English.
- **Restart scope**: restarts the Security Center process via the refresh icon in the top bar; requires root.
- **GitHub profile link**: opens the author's GitHub profile from the About page.

## Requirements

- Android 12+ (API 31+)
- LSPosed with libxposed API 102
- Scope: `com.miui.securitycenter`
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
- **Settings → Theme**: only changes the app's own UI, not the colors inside the game sidebar.
- **Settings → Language**: switch between "Follow system / Simplified Chinese / English".
- **Settings → Background**:
  1. Enable "Enable custom background".
  2. Open "Custom background settings".
  3. Open the Game Toolbox once to generate the real sidebar preview.
  4. Choose a portrait / landscape background image and crop it.
  5. Adjust opacity; use "Reset to default" to restore it.

> Capturing the real Game Toolbox UI requires the Security Center process to have run once. Portrait and landscape previews require opening the Game Toolbox in the corresponding orientation once.

## Compatibility and Known Limitations

- Designed for the modern HyperOS Game Toolbox with `GameToolboxMainView.setRootView`; layouts or resource IDs may change between Security Center versions.
- GPU usage depends on the device kernel and sysfs / stock callbacks; some devices may only report 0% or "No data".
- Fan RPM depends on `miui.util.IMiCharge` APIs; unavailable APIs show "No data".
- The FPS graph depends on the stock `tv_fps` continuing to update; if the host stops refreshing, the graph stays at the last valid value.
- Custom background capture requires opening the Game Toolbox first; if an orientation has not been captured, the app's default ratio is used.
- In "Follow system" language mode, Chinese systems display Chinese and all other system languages display English.
- Restarting the scope requires root; denial or command timeout shows a message and does not modify other settings.

## Troubleshooting

**The module shows "Module inactive"**

Make sure the module is enabled in LSPosed and the scope includes `com.miui.securitycenter`; then restart Security Center or reopen the Game Toolbox.

**The page shows "Waiting for Security Center process"**

Xposed is connected, but the Security Center process has not loaded the module yet. Open the Game Toolbox once, wait for the sidebar to appear, then return to the app.

**No GPU / fan data**

First check whether the stock performance panel can display data. GPU data requires kernel nodes or stock callbacks; fan data requires the `IMiCharge` API.

**Custom background preview is blank**

Open the Game Toolbox once and wait for the real sidebar capture to be generated. Portrait and landscape captures require opening the Game Toolbox in each orientation.

**Tapping Restart says "Root access not granted"**

Restarting the scope uses `su -c`; make sure root access is granted. Other module features do not require root.

**Theme switching does not change the game sidebar**

The app's theme mode only changes the HyperSidebar UI; it does not change the theme colors of the game sidebar.

## How It Works

- Hook: `GameToolboxMainView.setRootView(...)` in the `com.miui.securitycenter` Game Toolbox.
- Reuses the stock `tv_fps`, CPU / memory cells, and performance panel container so the host update chain is not interrupted.
- Replaces the FPS content inside the stock `fl_pag_layer` and adds GPU / fan rows below the CPU / memory cells.
- Samples FPS once per second and keeps roughly the last minute of data for the graph.
- Custom backgrounds and data are shared with the Security Center process through libxposed remote preferences / remote files.
- The app receives real sidebar captures from Security Center through an exported ContentProvider for preview and cropping.

## Build

Environment:

- JDK 17+
- Gradle 8.13+
- Android SDK 37
- The project can be imported directly into Android Studio

This repository does not include a Gradle Wrapper. Use an installed Gradle or Android Studio to build:

```bash
gradle :app:assembleRelease
```

Output:

`app/build/outputs/apk/release/app-release.apk`

## Project Structure

```text
app/src/main/java/com/qingmoink/hypersidebar/
├── ThemeEntry.kt            libxposed entry, host hooks
├── PanelTheme.kt            performance panel layout, FPS / metric row injection
├── FpsViews.kt              FPS card and 1-minute graph
├── MetricViews.kt           GPU / fan metrics and bars
├── Telemetry.kt             GPU / fan data reading
├── SidebarBackground.kt     background files and remote preferences
├── PreviewProvider.kt       receives real sidebar captures
├── ThemePrefs.kt            remote preference keys
├── MainActivity.kt          app main UI
└── ui/                      AppController, theme, language, and crop screens
```

## Third-party Components

- [Miuix](https://github.com/compose-miuix-ui/miuix): Compose Multiplatform component library. The UI uses Miuix 0.9.3 and its official logo asset (Apache-2.0).
- [libxposed](https://github.com/libxposed/api): modern Xposed / LSPosed module API.

## License

This project is licensed under the [Apache License 2.0](LICENSE).
