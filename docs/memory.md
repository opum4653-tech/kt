# Project Memory — NEW PRO MOD (`com.google.android.ext.syshelper`)

## 1. Core Architecture (Hybrid C++17 + Pure JNI + Kotlin XML)
- **Native Engine (`libnin_engine.so`):** `app/src/main/cpp/`
  - `kpm_client.hpp`: Direct `syscall(__NR_prctl, 0x4E41, ...)` client for `NinMods.kpm` (`NA_PRCTL_AUTH = 0x4E494E4D4F445331ULL`, `NA_CMD_READ_MEM = 1`, `NA_CMD_WRITE_MEM = 2`, `NA_CMD_GET_PID = 5`). Uses `uint64_t` addresses and `uintptr_t`-safe casts for both 32-bit (`armeabi-v7a`) and 64-bit (`arm64-v8a`) builds.
  - `offsets.hpp`: Free Fire MAX ARM64 offsets (`GameFacade = 0xAD68E18`, `GameFacade_Alt = 0xAD6DC18`, `BaseGame_Match = 0x90`, `Match_PlayerDict = 0xC0`, `Match_LocalPlayer = 0xD8`, `PhyXData = 0x1D60`, etc.).
  - `engine_core.cpp`:
    - `scraper_loop`: Resolves `GameFacade -> Match -> PlayerDict`, caches entity metadata, performs batched Unity `TransformMatrix` walks, runs `run_native_aim` (`Player::Rotation` writes), and publishes to a 4-slot lock-free `SharedFrame` ring.
    - `cam_loop`: Dedicated high-frequency (~300Hz) `ViewMatrix` reader writing into `g_hub.liveVm[4][16]` and calling `EspOverlayView.onEngineTick()` via JNI `CallVoidMethod`.
  - `engine_state.hpp`: Fixed packed ABI (`#pragma pack(push, 1)`): `EnemyEntry` = 80 bytes, `SharedFrame` header = 152 bytes, `kNumSlots = 4`, `kMaxEnemies = 48`.
  - `jni_bridge.cpp`: Exposes `NewDirectByteBuffer` for zero-copy `ByteBuffer` access from Kotlin (`nativeGetSlotBuffer`, `nativeGetVmBuffer`, `nativeGetActiveSlot`, `nativeGetActiveVmSlot`, `nativeInit`, `nativeShutdown`, `nativeSetTarget`, `nativeSetScreenSize`, `nativeSetConfig`, `nativeTestKpm`, `nativeGetPid`).

## 2. Android UI & Overlay (`app/src/main/java/com/google/android/ext/syshelper/`)
- **Entry (`MainActivity.kt` + `res/layout/activity_main.xml`):**
  - Loads persisted settings via `ModConfig.load(this)`.
  - Requests `SYSTEM_ALERT_WINDOW` permission and starts `FloatingMenuService` (`FOREGROUND_SERVICE_TYPE_SPECIAL_USE`).
  - Uses official Android XML `<animation-list>` (`skeleton_pulse.xml`) + `TransitionManager.beginDelayedTransition(..., Fade())` for initial status loading.
- **Floating Overlay (`FloatingMenuService.kt` + `res/layout/overlay_menu.xml` + `overlay_float_icon.xml`):**
  - 3 `WindowManager` windows: `espView` (`EspOverlayView`), `floatIconView` (borderless `NEW` floating button), `menuCardView` (Split-Pane Left Sidebar Rail).
  - **Master `START` Gate:** On initial launch, only `STATUS` tab + `START` button are visible. Clicking `START` shows an official Android `ProgressBar`, initializes `AutoLogger` + `NativeEngine.nativeTestKpm()` + `NativeEngine.start(espView)` on a background thread, then runs `AutoTransition` to hide `STATUS` and reveal `ESP`, `AIM`, `SYS` tabs.
  - **Responsive Sizing:** `applyResponsiveMenuBounds()` calculates width/height from `DisplayMetrics` & orientation (`PORTRAIT` vs `LANDSCAPE`) and updates live in `onConfigurationChanged()`.
  - **Streamer Mode:** Live toggles `WindowManager.LayoutParams.FLAG_SECURE` across all 3 overlay windows (`wm.updateViewLayout`) and `MainActivity` to block Android screen recording and screenshots when enabled.
  - **Persistence (`ModConfig.kt`):** All feature switches default to `false` on fresh install and persist immediately via `SharedPreferences("new_pro_cfg", MODE_PRIVATE)`.
- **ESP Renderer (`EspOverlayView.kt`):**
  - Pure `Canvas` `View` reading `NativeEngine.getActiveFrameBuffer()` and `NativeEngine.getActiveVmBuffer()`.
  - Draws FOV circle (`esp_fov`), ESP lines (`esp_line`), boxes, HP bars, names, distances, and enemy count pill using colors from `colors.xml`.

## 3. Theme & Branding
- **App / Menu Name:** `NEW PRO MOD` (centralized in `res/values/strings.xml`).
- **Main App Colors:** `#A30093` (`accent_purple_deep`) & `#E32BD1` (`accent_purple_light` / `accent_orange`), dark purple body `#EE110D1B` (`bg_root`), cards match body color (`#00000000`) with subtle `1dp` border (`#383E2B59`).
- **ESP Combat Colors:** Red FOV circle (`#DCFF2E4C`) and Red ESP lines (`#FFFF2E4C`).
- **Dual-ABI:** `armeabi-v7a` + `arm64-v8a` (`app/build.gradle.kts`). Note: 64-bit devices load `arm64-v8a` (full `NinMods.kpm` + ARM64 offsets); 32-bit-only devices load `armeabi-v7a` UI only.
