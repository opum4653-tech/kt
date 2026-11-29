# Verified Implementation Skills — NEW PRO MOD

## 1. Zero-Copy JNI Shared Ring (`SharedFrame`)
- **Pattern:** Allocate fixed `#pragma pack(push, 1)` structs in C++ (`g_hub.slots[4]` and `g_hub.liveVm[4][16]`) and expose them once to Kotlin via `env->NewDirectByteBuffer(...)` in `jni_bridge.cpp`.
- **Sync:** C++ writes to the next inactive slot, publishes `activeSlot.store(next, std::memory_order_release)`, and notifies `EspOverlayView.onEngineTick()` (`postInvalidateOnAnimation()`). Kotlin reads `ByteBuffer` directly with `ByteOrder.LITTLE_ENDIAN`.

## 2. Responsive Split-Pane XML Overlay in a `Service`
- **Inflation:** `LayoutInflater.from(ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar))`
- **Bounds:** Portrait `88%` width x `36%` height (clamped), Landscape `56%` width x `72%` height (clamped), updated dynamically in `onConfigurationChanged()`.
- **Pre-inflated Tabs:** All 4 panels (`panelStatus`, `panelEsp`, `panelAim`, `panelSys`) exist inside `contentFrame` and switch via `View.VISIBLE` / `View.GONE` with `TransitionManager.beginDelayedTransition(contentFrame, Fade())`.

## 3. Official Android Skeleton Loading (Zero 3rd-Party Deps)
- **Drawable:** `res/drawable/skeleton_pulse.xml` (`<animation-list>` alternating `@color/bg_card` and `@color/bg_sidebar_active` every `550ms`).
- **Lifecycle:** Start `AnimationDrawable` on skeleton placeholder `View`s, then once data is ready call `TransitionManager.beginDelayedTransition(container, Fade())`, set skeleton `View.GONE`, data `View.VISIBLE`, and stop the `AnimationDrawable`s.

## 4. Master `START` Gate with Real Engine Initialization
- Keep `tabEsp`, `tabAim`, `tabSys` as `View.GONE` on service start.
- On `btnMasterStart` click: swap button for official `ProgressBar` (`layoutStartProgress`), run `AutoLogger.ensureStarted()`, `NativeEngine.nativeTestKpm()`, and `NativeEngine.start(espView)` on a worker thread, then use `TransitionManager.beginDelayedTransition(menuRoot, AutoTransition())` to hide `tabStatus`/`panelStatus` and reveal `tabEsp`/`tabAim`/`tabSys`.

## 5. Live `FLAG_SECURE` Streamer Mode
- Store `espParams`, `iconParams`, `menuParams`.
- On toggle: set or clear `WindowManager.LayoutParams.FLAG_SECURE` on each `LayoutParams.flags` and call `wm.updateViewLayout(view, lp)` live without restarting the service. Also sync `MainActivity.window` flags in `onResume()`.

## 6. Dual-ABI (32-bit + 64-bit) NDK `syscall` Safety
- Never cast a 32-bit pointer directly to `uint64_t` with `reinterpret_cast<uint64_t>(&var)` (fails on `armeabi-v7a`). Always cast `static_cast<uint64_t>(reinterpret_cast<uintptr_t>(&var))`.
- Cast `NA_PRCTL_AUTH` with `static_cast<unsigned long>(NA_PRCTL_AUTH)` in variadic `syscall(__NR_prctl, ...)` so ARM32 EABI variadic register alignment is preserved.

## 7. GitHub Actions CI Error Capture
- In `.github/workflows/build.yml`, use `set +e` before `gradle ... > build.log 2>&1` (because GitHub `shell: bash` enables `-e` by default, which otherwise exits before `PIPESTATUS[0]`) and emit `::error::` lines so compiler errors appear in `annotations_partial`.
