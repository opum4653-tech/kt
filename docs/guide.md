# Developer & Build Guide — NEW PRO MOD

## 1. Repository Layout
```
kt/
├── .github/workflows/build.yml          # CI: JDK 17 + Android SDK/NDK r26c + Gradle 8.7
├── app/
│   ├── build.gradle.kts                 # minSdk 26, targetSdk 34, ABI: armeabi-v7a + arm64-v8a
│   ├── proguard-rules.pro               # -keep com.google.android.ext.syshelper.**
│   └── src/main/
│       ├── AndroidManifest.xml          # SYSTEM_ALERT_WINDOW + FOREGROUND_SERVICE_SPECIAL_USE
│       ├── cpp/                         # Native C++17 engine (CMake 3.22.1)
│       │   ├── CMakeLists.txt
│       │   ├── engine_core.cpp
│       │   ├── engine_state.hpp
│       │   ├── jni_bridge.cpp
│       │   ├── kpm_client.hpp
│       │   ├── math.hpp
│       │   └── offsets.hpp
│       ├── java/com/google/android/ext/syshelper/
│       │   ├── MainActivity.kt
│       │   ├── FloatingMenuService.kt
│       │   ├── EspOverlayView.kt
│       │   ├── NativeEngine.kt
│       │   ├── ModConfig.kt
│       │   ├── AutoLogger.kt
│       │   └── QuaternionMath.kt
│       └── res/
│           ├── drawable/                # XML shapes, vectors, switch/seekbar & skeleton_pulse
│           ├── layout/                  # activity_main.xml, overlay_menu.xml, overlay_float_icon.xml
│           ├── mipmap-anydpi-v26/       # ic_launcher.xml, ic_launcher_round.xml
│           └── values/                  # colors.xml, strings.xml
└── docs/                                # memory.md, rules.md, skill.md, guide.md
```

## 2. How to Customize
- **Change App/Menu Name or Any Text:** Edit `app/src/main/res/values/strings.xml`.
- **Change Theme or ESP Colors:** Edit `app/src/main/res/values/colors.xml`.
- **Update Game Offsets:** Edit `app/src/main/cpp/offsets.hpp` (and `NativeEngine.kt` `GAME_FACADE` constants if `GameFacade` changes).

## 3. Building & Downloading APKs
- Push to `main` on `opum4653-tech/kt`.
- GitHub Actions automatically runs `gradle assembleDebug assembleRelease --no-daemon --console=plain` and uploads both APKs under the run's **Artifacts**.

## 4. Device Verification Checklist
1. Install APK (`app-debug.apk` or `app-release.apk`) on rooted Android device with `NinMods.kpm` loaded.
2. Open **NEW PRO MOD**, grant Overlay Permission if prompted, tap **START OVERLAY**.
3. Tap the borderless `NEW` floating icon -> verify `NEW PRO MOD` centered animated header, `STATUS` tab only, and **`START`** button.
4. Tap **`START`** -> verify `ProgressBar` appears, engine starts, and `AutoTransition` switches to `ESP` / `AIM` / `SYS` tabs.
5. Toggle ESP/Aim/Streamer Mode -> close & reopen app -> verify settings persist via `SharedPreferences`.
6. In `com.dts.freefiremax`, verify Red FOV circle, Red ESP lines, boxes, AimBot, and `/sdcard/Download/new_kpm_log.txt` if diagnostics are needed.
