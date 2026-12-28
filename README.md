<div align="center">
  <h1>HyperPanel Widgets</h1>
  <p><em>Unlock and resize standard third-party Android widgets on the HyperOS App Vault (-1) panel — no reboot required.</em></p>

  <p>
    <img src="https://img.shields.io/badge/Platform-HyperOS%20%7C%20Android%2015+-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="HyperOS | Android 15+" />
    <img src="https://img.shields.io/badge/Vector-libxposed%20API%20102-20232A?style=for-the-badge" alt="Vector | libxposed API 102" />
    <img src="https://img.shields.io/badge/Version-v1.2.0-0D84FF?style=for-the-badge" alt="Version v1.2.0" />
    <img src="https://img.shields.io/badge/License-MIT-007ACC?style=for-the-badge" alt="MIT License" />
  </p>
</div>

---

HyperPanel Widgets is a lightweight Vector / `libxposed` API 102 module scoped solely to HyperOS **App Vault** (`com.miui.personalassistant`). It brings standard third-party Android app widgets back to the swipe-left `-1` screen, opens configuration screens automatically when needed, keeps scrollable widgets usable, and adds a native-feeling long-press **Resize** option.

> [!WARNING]
> **Heads up — AI-Assisted Project**
>
> Most of this module was vibe-coded with an AI coding agent after reverse-engineering App Vault on a single test device. It works reliably there, but it hooks obfuscated internal classes and fields (`yf.e`, `f7.f`, `i6.a`, `homepage.shortcut.k`, `picker.util.s`, `utils.e1`) that Xiaomi can rename in any App Vault or HyperOS update.
>
> Skim the source before installing any root/Xposed module on your phone. It is shared as-is with no warranty, though it never touches system partitions — disabling the module and force-stopping App Vault reverts everything cleanly.

---

## ✨ Features

- 🧩 **Third-Party Widget Picker** — Adds an `Android` pill button inside App Vault's `+` picker to browse installed Android widgets (including configurable ones), complete with a live `Filter apps...` bar.
- ⚙️ **Auto-Configuration & Clean Rollback** — Launches `WidgetConfigBridgeActivity` automatically whenever a widget requires initial setup, and removes both the widget and its database entry if you cancel.
- 📐 **Long-Press Resize** — Adds a `Resize` option directly inside App Vault's native popup menu for third-party widgets only. Includes 8 quick presets (`2×1`–`2×4`, `4×1`–`4×4`) and custom `W` (`1–4`) / `H` (`1–5`) steppers that persist across restarts.
- 📜 **Scroll & Layout Fixes** — Passes vertical scroll gestures through to scrollable widgets (such as agenda/list views), supplies `OPTION_APPWIDGET_SIZES` for responsive widgets, and clips corners to match App Vault cards.
- 🔄 **Instant Reload Button** — Includes a **Reload App Vault** button in the module GUI (opened from Vector Manager) that runs `am force-stop com.miui.personalassistant` via root without clearing data and reports success/PID status immediately.
- 🧼 **Minimal Footprint** — No `system_server` hook, no launcher (`com.miui.home`) hook, no native `.so` libraries, and no cluttered app drawer icon (settings remain reachable from Vector Manager via `MODULE_SETTINGS`). Works cleanly under temporary root.

---

## 🛠️ Tested Environment & Compatibility

| Component | Tested Version |
|---|---|
| **Device** | Redmi `25053RT47C` (`onyx`) |
| **ROM** | HyperOS `OS4.0.4.0.XOLCNXM` (CN) |
| **Android** | Android 17 (SDK 37) |
| **App Vault** | `com.miui.personalassistant` `25.41.91.00-11202016` (`2541910`) |
| **Root / Framework** | KernelSU Next (temporary root) + NeoZygisk v2.4 + Vector v2.2 (`3080`, API 102) |

Compatibility with Global ROM App Vault (`com.mi.globalminusscreen`) or other HyperOS builds is currently untested.

---

## ⚙️ How It Works

App Vault already ships with an `AppWidgetHost` (`z5.c`, host ID `2048`) and `WidgetConfigBridgeActivity`. Stock HyperOS simply hides standard third-party providers from the picker and skips launching configuration on initial add.

```
┌──────────────────────────────────┐
│ App Vault (+) Widget Picker      │  Adds "Android" button & live filter bar
└────────────────┬─────────────────┘
                 ▼
┌──────────────────────────────────┐
│ Local AppWidgetProviderInfo      │  Maps third-party widgets & local previews
└────────────────┬─────────────────┘
                 ▼
┌──────────────────────────────────┐
│ WidgetHostView / CellLayout      │  Auto-configure, scroll pass-through,
│                                  │  corner clipping & OPTION_APPWIDGET_SIZES
└────────────────┬─────────────────┘
                 ▼
┌──────────────────────────────────┐
│ HyperWidgetMenu ("Resize")       │  Presets / steppers → Room DB persistence
└──────────────────────────────────┘
```

| File | Responsibility |
|---|---|
| [`XposedEntry.kt`](./app/src/main/java/com/tokit/hyperwidgets/XposedEntry.kt) | `libxposed` API 102 entrypoint; installs hooks inside `com.miui.personalassistant` after `PAApplication.onCreate`. |
| [`PickerHooks.kt`](./app/src/main/java/com/tokit/hyperwidgets/PickerHooks.kt) | Injects the `Android` button and filter bar, merges third-party apps, routes detail pages, and serves local previews via `f7.f.q`. Skips Smart Stack edit mode. |
| [`WidgetCatalog.kt`](./app/src/main/java/com/tokit/hyperwidgets/WidgetCatalog.kt) | Enumerates non-MIUI, non-hidden `AppWidgetProviderInfo` entries and converts them into App Vault picker models. |
| [`WidgetPreviewLoader.kt`](./app/src/main/java/com/tokit/hyperwidgets/WidgetPreviewLoader.kt) | Resolves previews via `getWidgetPreview` (API 35+), legacy preview drawables, layout snapshots, or app icons. |
| [`HostAndConfigureHooks.kt`](./app/src/main/java/com/tokit/hyperwidgets/HostAndConfigureHooks.kt) | Auto-launches `WidgetConfigBridgeActivity`, cleans up cancelled widgets off the main thread, fills cards, sets `OPTION_APPWIDGET_SIZES`, clips corners, and hands scroll gestures to scrollable child views. |
| [`WidgetResizeHooks.kt`](./app/src/main/java/com/tokit/hyperwidgets/WidgetResizeHooks.kt) | Hooks `HyperWidgetMenu` (`k.a` / `k.d`) to show `Resize` for non-stack third-party cards, displays a floating DayNight overlay, updates host sizing, and triggers `CellLayout.Z` / `CellLayout.V` to reflow and persist to Room DB. |
| [`ReflectionUtil.kt`](./app/src/main/java/com/tokit/hyperwidgets/ReflectionUtil.kt) | Reflection helpers and `ExceptionMode.PROTECTIVE` hook wrappers. |

> **Why Smart Stack isn't supported:** Widgets that rely on `APPWIDGET_CONFIGURE` (such as account pickers like Google Photos) show "Account not found" when added into Smart Stack. On `com.miui.home` (`801030343`), Smart Stack addition lives inside compiled Flutter Dart AOT (`libapp.so`) and skips `APPWIDGET_CONFIGURE` altogether. Patching Dart AOT and handling GetX rollback is fragile, so this module sticks to the App Vault panel.

---

## 🚀 Getting Started

### Prerequisites

- A rooted HyperOS device (permanent or temporary root) running Vector or an LSPosed fork with `libxposed` API 102 support.
- HyperOS App Vault (`com.miui.personalassistant`).

### Option 1: GitHub Releases & Vector Manager

1. Grab `HyperPanelWidgets-v1.2.0.apk` from the [Releases](https://github.com/tokitauhid/hyperos-panel-widgets/releases/tag/v1.2.0) page and install it.
2. Open **Vector Manager** and enable **HyperPanel Widgets**.
3. Set scope to **App vault (`com.miui.personalassistant`) only** — leave System Framework and System Launcher unchecked.
4. Open **HyperPanel Widgets** settings from Vector Manager and tap **Reload App Vault** (grant root in KernelSU/Magisk if prompted), or force-stop App Vault manually (`Settings → Apps → App vault → Force stop`).

### Option 2: ADB & Vector CLI

```bash
# 1. Install the APK
adb install -r HyperPanelWidgets-v1.2.0.apk

# 2. Enable and scope in Vector (App Vault only, no reboot)
adb shell "su -c '/data/adb/lspd/cli modules enable com.tokit.hyperwidgets'"
adb shell "su -c '/data/adb/lspd/cli scope set com.tokit.hyperwidgets com.miui.personalassistant/0'"

# 3. Restart only App Vault
adb shell "am force-stop com.miui.personalassistant"
```

---

## 📖 Usage

- **Add a widget:** Swipe right from Home page 1 to open the `-1` panel, tap `+`, tap `Android` at the top-left of the picker, pick a widget, and add it to App Vault. Any required setup screen opens automatically.
- **Resize a widget:** Long-press an added third-party widget on the panel (for list widgets, long-press the header area), tap `Resize`, and pick a preset or adjust `W` / `H` and tap `Apply`. Built-in MIUI widgets never show `Resize`.
- **After a reboot (temporary root):** Re-enable root and start Vector as usual, then force-stop `com.miui.personalassistant` if it started before Vector was ready.

> **Layout note:** Widgets with dense multi-row layouts (for example, Google Calendar schedule at `4×3` / `3×2` or Breezy Weather at `4×2`) can have tight bottom padding inside standard App Vault cell heights. Outer card corners remain properly clipped.

---

## 🔨 Building from Source

Requires JDK 21, Android SDK 36, and Gradle 8.13:

```bash
git clone https://github.com/tokitauhid/hyperos-panel-widgets.git
cd hyperos-panel-widgets

# Point Gradle at your local Android SDK
echo "sdk.dir=/path/to/android-sdk" > local.properties

# Build the release APK
JAVA_HOME=/path/to/jdk-21 gradle clean assembleRelease
```

The built APK lands at `app/build/outputs/apk/release/app-release.apk`.

---

## 🗑️ Uninstallation

No system files or partitions are modified:

```bash
adb shell "su -c '/data/adb/lspd/cli modules disable com.tokit.hyperwidgets'"
adb uninstall com.tokit.hyperwidgets
adb shell "am force-stop com.miui.personalassistant"
```

---

## 📄 License

MIT — see [LICENSE](./LICENSE) for details.
