# Engineering & UI Rules — NEW PRO MOD

1. **Official Android SDK & XML Only (Zero 3rd-Party UI Libraries)**
   - Do not add AppCompat, Material Components, Compose, or third-party shimmer/animation libraries.
   - Use standard `android.*` widgets (`LinearLayout`, `FrameLayout`, `ScrollView`, `TextView`, `Switch`, `SeekBar`, `Button`, `ImageView`, `ImageButton`, `ProgressBar`) and official `android.transition.*` / `android.view.animation.*`.

2. **100% XML Centralization for UI, Colors, and Strings**
   - Every UI layout belongs in `app/src/main/res/layout/*.xml` and drawables in `app/src/main/res/drawable/*.xml`.
   - Every color code belongs in `app/src/main/res/values/colors.xml` (referenced via `@color/...` in XML and `getColor(R.color....)` in Kotlin).
   - Every user-visible string, tab name, button label, switch label, status field name, notification, and toast belongs in `app/src/main/res/values/strings.xml`.

3. **Keep `EspOverlayView` on Pure `Canvas`**
   - Never replace `EspOverlayView.kt` drawing with XML views; 300Hz ESP rendering requires direct `Canvas` draw calls.

4. **Service XML Inflation Rule**
   - Always wrap `FloatingMenuService` inflation in `ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar)` so official `Switch` and `SeekBar` widgets render properly on MIUI/HyperOS/ColorOS/AOSP.

5. **Responsive Overlay Sizing Rule**
   - Never hardcode fixed dp menu dimensions in `WindowManager.LayoutParams`. Compute bounds from `resources.displayMetrics` and `resources.configuration.orientation` and handle `onConfigurationChanged()`.

6. **R8 / ProGuard & JNI Safety Rules**
   - Keep `-keep class com.google.android.ext.syshelper.** { *; }` in `app/proguard-rules.pro` so Release builds (`isMinifyEnabled = true`, `isShrinkResources = true`) never rename `EspOverlayView.onEngineTick()` or JNI classes.
   - Always check `env->ExceptionCheck()` and call `env->ExceptionClear()` after JNI `GetMethodID` / `CallVoidMethod` in `engine_core.cpp`.
   - Always guard `NativeEngine.start()` in `FloatingMenuService` with `try/catch (Throwable)` and check `::view.isInitialized` in `onDestroy()`.

7. **User-Facing Cleanliness & Config Persistence Rules**
   - Never expose internal technical terms (`C++`, `JNI`, `KPM`, `PhysWalk`, `il2cpp`) in user-facing UI labels.
   - All feature switches must default to `false` (OFF) on fresh install and persist immediately to `SharedPreferences` via `ModConfig.save(context)`.
   - When the menu opens, hide `floatIconView`; when the menu closes, restore `floatIconView`.
