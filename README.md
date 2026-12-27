<div align="center">
  <h1>HyperPanel Widgets</h1>
  <p><em>Add and resize standard third-party Android app widgets on the HyperOS App Vault (-1) panel without rebooting.</em></p>

  <p>
    <img src="https://img.shields.io/badge/Platform-HyperOS%20%2F%20Android%2015+-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="HyperOS / Android 15+" />
    <img src="https://img.shields.io/badge/Framework-Vector%20%2F%20libxposed%20API%20102-20232A?style=for-the-badge" alt="Vector / libxposed API 102" />
    <img src="https://img.shields.io/badge/Version-v1.1.0-0D84FF?style=for-the-badge" alt="Version v1.1.0" />
    <img src="https://img.shields.io/badge/License-MIT-4A5568?style=for-the-badge" alt="MIT License" />
  </p>
</div>

---

HyperPanel Widgets is a Vector / `libxposed` API 102 module scoped solely to App Vault (`com.miui.personalassistant`). It unlocks normal third-party Android widgets on the swipe-left `-1` panel, launches widget configuration screens automatically when needed, lets scrollable widgets scroll normally, and adds a long-press `Resize` menu option.

> [!WARNING]
> **AI-Coded / Vibe-Coded Disclaimer**
>
> This module was AI-coded (vibe-coded) with an AI coding agent by reverse-engineering App Vault (`com.miui.personalassistant`) and testing live on one device (`Redmi 25053RT47C` / `onyx`, CN ROM, HyperOS `OS4.0.4.0.XOLCNXM`, Android 17 / SDK 37, App Vault `25.41.91.00-11202016`).
>
> It hooks obfuscated internal App Vault classes and fields (`yf.e`, `f7.f`, `i6.a`, `com.miui.personalassistant.homepage.shortcut.k`, `com.miui.personalassistant.picker.util.s`, and `com.miui.personalassistant.utils.e1`). App Vault updates, Global ROM builds (`com.mi.globalminusscreen`), or other HyperOS versions can change those names and break hooks.
>
> Review the source code before installing any root or Xposed module. This project is provided as-is with no warranty. Nothing modifies system partitions, so disabling the module and force-stopping `com.miui.personalassistant` reverts everything cleanly.

---

## Features

- **Third-party widget picker:** Adds an `Android` button inside App Vault's `+` widget picker to browse installed third-party Android widgets (including widgets that require setup on add), with a live `Filter apps...` bar.
- **Automatic widget configuration:** Launches `WidgetConfigBridgeActivity` automatically when a widget declares a required configuration activity, and removes the widget and its database row if setup is cancelled.
- **Long-press Resize option:** Adds a `Resize` item to App Vault's native long-press menu for added third-party widgets only. Provides 8 quick size presets (`2x1` through `2x4`, `4x1` through `4x4`) and custom `W` (`1..4`) / `H` (`1..5`) steppers, persisted across App Vault restarts.
- **Scroll, sizing, and corner handling:** Passes vertical scroll gestures through to scrollable widgets (such as schedule/list widgets), populates `OPTION_APPWIDGET_SIZES` for responsive layouts, and clips corners to match App Vault card radii.
- **Native widgets untouched:** Built-in MIUI/HyperOS widgets keep their normal picker flow and do not show the `Resize` menu item.
- **Minimal footprint:** No `system_server` hook, no launcher (`com.miui.home`) hook, no native library, and no launcher icon (`MODULE_SETTINGS` keeps it reachable from Vector Manager). Works under temporary root without rebooting.

---

## Tested Environment & Compatibility

| Component | Tested Version |
| :--- | :--- |
| **Device** | Redmi `25053RT47C` (`onyx`) |
| **ROM** | HyperOS `OS4.0.4.0.XOLCNXM` (CN) |
| **Android** | Android 17 (SDK 37) |
| **App Vault** | `com.miui.personalassistant` `25.41.91.00-11202016` (`2541910`) |
| **Root / Framework** | KernelSU Next (temporary root) + NeoZygisk v2.4 + Vector v2.2 (`3080`, API 102) |

Compatibility with Global ROM App Vault (`com.mi.globalminusscreen`) or older/newer HyperOS versions is untested.

---

## Getting Started

### Prerequisites

- Rooted HyperOS device (permanent or temporary root) with Vector or an LSPosed fork supporting `libxposed` API 102.
- HyperOS App Vault (`com.miui.personalassistant`).
- On Android with temporary root, do not reboot after enabling the module; force-stop App Vault instead.

### Option 1: Install via GitHub Releases & Vector Manager

1. Download `HyperPanelWidgets-v1.1.0.apk` from the [Releases](https://github.com/tokitauhid/hyperos-panel-widgets/releases/tag/v1.1.0) page and install it.
2. Open Vector Manager, enable **HyperPanel Widgets**.
3. Set the scope to **App vault (`com.miui.personalassistant`) only**. Do not select System Framework or System Launcher.
4. Force-stop App Vault (`Settings > Apps > App vault > Force stop`, or via ADB below).

### Option 2: Install & Enable via ADB

```bash
# 1. Install the module APK
adb install -r HyperPanelWidgets-v1.1.0.apk

# 2. Enable and scope in Vector (App Vault only, no reboot)
adb shell "su -c '/data/adb/lspd/cli modules enable com.tokit.hyperwidgets'"
adb shell "su -c '/data/adb/lspd/cli scope set com.tokit.hyperwidgets com.miui.personalassistant/0'"

# 3. Restart only App Vault
adb shell "am force-stop com.miui.personalassistant"
```

---

## Usage

- **Add a widget:** Swipe right from Home page 1 to open the `-1` panel, tap `+`, tap the `Android` button at the top-left of the picker, filter if needed, select a widget, and add it to App Vault. If the widget requires setup, its configuration screen opens automatically.
- **Resize a widget:** Long-press any added third-party widget on the `-1` panel (for list widgets, long-press a non-scrollable header area), tap `Resize`, and choose a quick preset or adjust `W` / `H` and tap `Apply`. Built-in MIUI widgets do not show `Resize`.
- **Re-apply after reboot (temporary root):** Re-enable temporary root and start Vector as usual, then force-stop `com.miui.personalassistant` if it launched before Vector became active.

---

## How It Works

App Vault already includes an `AppWidgetHost` (`z5.c`, host ID `2048`) and `WidgetConfigBridgeActivity`, but its picker only serves server-supplied widgets and never launches configuration on initial add.

| File | Responsibility |
| :--- | :--- |
| [XposedEntry.kt](./app/src/main/java/com/tokit/hyperwidgets/XposedEntry.kt) | Module entry (`libxposed` API 102); hooks `PAApplication.onCreate` in `com.miui.personalassistant` only. |
| [PickerHooks.kt](./app/src/main/java/com/tokit/hyperwidgets/PickerHooks.kt) | Adds the `Android` button, merges third-party apps with a live filter bar, routes detail pages, and serves local previews via `f7.f.q`. Skips Smart Stack edit mode. |
| [WidgetCatalog.kt](./app/src/main/java/com/tokit/hyperwidgets/WidgetCatalog.kt) | Reads installed third-party `AppWidgetProviderInfo` entries (excluding MIUI-native and hidden providers) and maps them into App Vault picker models. |
| [WidgetPreviewLoader.kt](./app/src/main/java/com/tokit/hyperwidgets/WidgetPreviewLoader.kt) | Loads widget previews via `getWidgetPreview` (API 35+), legacy preview drawables, layout snapshots, or app icons. |
| [HostAndConfigureHooks.kt](./app/src/main/java/com/tokit/hyperwidgets/HostAndConfigureHooks.kt) | Launches `WidgetConfigBridgeActivity` on add, cleans up cancelled adds off the main thread, fills cards, sets `OPTION_APPWIDGET_SIZES`, clips corners, and passes vertical scroll touches through `BaseWidgetCardView.dispatchTouchEvent`. |
| [WidgetResizeHooks.kt](./app/src/main/java/com/tokit/hyperwidgets/WidgetResizeHooks.kt) | Hooks `HyperWidgetMenu` (`k.a` and `k.d`) to show `Resize` for non-stack third-party cards, displays a floating DayNight overlay attached to `cardView.rootView`, updates card/host sizing, and calls `CellLayout.Z` / `CellLayout.V` to reflow and persist to Room DB. |
| [ReflectionUtil.kt](./app/src/main/java/com/tokit/hyperwidgets/ReflectionUtil.kt) | Safe reflection and `ExceptionMode.PROTECTIVE` hook helpers. |

> **Why Smart Stack is not supported:** Third-party widgets that require `APPWIDGET_CONFIGURE` (for example, account pickers like Google Photos) show "Account not found" inside Smart Stack. In `com.miui.home` (`801030343`), Smart Stack addition lives inside compiled Flutter Dart AOT (`libapp.so`) and skips `APPWIDGET_CONFIGURE` completely. Patching Dart AOT and handling cancel rollback inside Flutter GetX state is fragile, so this module intentionally targets the App Vault panel only.

---

## Verification Notes

Tested live on `Redmi 25053RT47C` (`OS4.0.4.0.XOLCNXM`, App Vault `2541910`) with zero reboots:

- Built-in widgets stayed intact and did not show `Resize` on long-press.
- Tested adding widgets from 3 third-party apps (Google Calendar month and scrollable schedule, Breezy Weather with auto-configure, Chrome search bar) with live updates, tapping, and scrolling.
- Verified `Resize` menu item, floating DayNight overlay, quick preset (`4x4` to `4x3`), custom steppers (`4x3` to `3x2`), and persistence after `am force-stop com.miui.personalassistant`.
- Verified launcher icon is hidden (`CATEGORY_LAUNCHER` returns no activity; `MODULE_SETTINGS` opens `MainActivity` from Vector Manager).

Known minor quirks: some third-party widgets with dense multi-row layouts (such as Google Calendar schedule at `4x3` or `3x2`, or Breezy Weather at `4x2`) can have tight bottom inner padding inside standard App Vault cell heights.

---

## Building from Source

Requires JDK 21, Android SDK 36, and Gradle 8.13:

```bash
git clone https://github.com/tokitauhid/hyperos-panel-widgets.git
cd hyperos-panel-widgets

# Point Gradle at your local Android SDK
echo "sdk.dir=/path/to/android-sdk" > local.properties

# Build release APK (signed with your local debug keystore unless configured otherwise)
JAVA_HOME=/path/to/jdk-21 gradle clean assembleRelease
```

The output APK is written to `app/build/outputs/apk/release/app-release.apk`.

---

## Uninstall and Revert

No system files or APKs are modified:

```bash
adb shell "su -c '/data/adb/lspd/cli modules disable com.tokit.hyperwidgets'"
adb uninstall com.tokit.hyperwidgets
adb shell "am force-stop com.miui.personalassistant"
```

---

## License

MIT: see [LICENSE](./LICENSE).
