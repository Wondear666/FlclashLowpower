# FlclashLowpower — Modifications & GPL-3.0 Notice

## License & Upstream Attribution
This repository is a modified derivative of **[chen08209/FlClash](https://github.com/chen08209/FlClash)** based on tag **`v0.8.98`** (commit `7c61c90ac20493b474d19c75ec96262b478b4b88`).

- **License:** GNU General Public License v3.0 ([LICENSE](LICENSE))
- **Modification Date:** 2026-12-13
- **Scope:** Android mobile client only. No Go core (`core/`) or desktop platform code was modified.

---

## Summary of Modifications

### 1. Default Per-App Proxy Whitelist (Dart Layer)
- **`lib/models/config.dart`** (and regenerated `lib/models/generated/config.*.dart`):
  - Changed `AccessControlProps` defaults to `enable = true` and `mode = AccessControlMode.acceptSelected`.
  - Pre-populated `defaultAcceptList` with 6 core apps when no user custom list exists:
    - `com.android.chrome`
    - `com.twitter.android`
    - `com.google.android.gms`
    - `com.google.android.gsf`
    - `com.android.vending`
    - `com.google.android.googlequicksearchbox`

### 2. Background Power-Saving & Polling Freeze (Dart Layer)
- **`lib/providers/actions/setup.dart`** & **`lib/manager/app_manager.dart`**:
  - Froze the 1-second `_runtimeTimer` (runtime + traffic polling) whenever Android leaves `AppLifecycleState.resumed`, resuming only when foregrounded.
  - Disabled automatic 7-endpoint concurrent IP detection on Android launch/resume (manual trigger on the dashboard card remains available).
- **`lib/common/task.dart`**:
  - Enforced fallback normalization for all `url-test` and `fallback` proxy groups in generated runtime YAML: `interval >= 600` (seconds) and `lazy: true`.
  - Forced `geo-auto-update: false` to prevent background GeoIP/GeoSite downloads.
- **`lib/models/config.dart`**:
  - Set `autoCheckUpdate = false` by default.

### 3. Android 16+ Live Updates & Screen-Off Notification Isolation (Android Native Layer)
- **`android/gradle/libs.versions.toml`**: Kept `compileSdk = 36` and set `targetSdk = 35`.
- **`android/app/src/main/AndroidManifest.xml`**: Added `android.permission.POST_PROMOTED_NOTIFICATIONS`.
- **`android/common/src/main/java/com/follow/clash/common/GlobalState.kt`** & **`Ext.kt`**:
  - Created dedicated silent high-visibility notification channel `flclash_vpn_live_status` (`IMPORTANCE_DEFAULT`, no sound/vibration/lights, `VISIBILITY_PUBLIC`).
- **`lib/models/state.dart`**, **`lib/providers/state/system.dart`**, **`android/app/src/main/kotlin/com/follow/clash/models/State.kt`**, **`ServiceStateMachine.kt`**, **`NotificationParams.kt`**:
  - Synced active selected proxy node name (`proxyName`) and proxy mode (`proxyMode`) to Android `NotificationParams`.
- **`android/service/src/main/java/com/follow/clash/service/modules/NotificationModule.kt`**:
  - Enabled `setRequestPromotedOngoing(true)` and `setShortCriticalText("VPN·<node>")` on Android 16+ (API 36+), with `setOngoing(true)`, `VISIBILITY_PUBLIC`, and `CATEGORY_STATUS`.
  - Registered an explicit `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF` `BroadcastReceiver` (cleanly unregistered in `stop()` / `VpnService.onDestroy()`): skips all `NotificationManager.notify(...)` updates while screen is off, syncs once on screen-on, and schedules a cancellable 30-second delayed `Core.forceGC()` after screen-off to reclaim idle Go core memory.

### 4. Build Configuration for Reusing Official Prebuilt Native Libraries
- **`pubspec.yaml`**: Disabled native build hooks (`setup.build_assets: false`, `rust_api.build_assets: false`) so official `v0.8.98` prebuilt `.so` files can be reused directly without recompiling Go/Rust.
- **`android/core/build.gradle.kts`** & **`android/app/build.gradle.kts`**: Skips CMake when prebuilt `android/core/src/main/jniLibs/<abi>/libcore.so` is present.

---

## Building Android arm64 APK
1. Download the official **`FlClash v0.8.98` `android-arm64-v8a`** Release APK from [chen08209/FlClash Releases](https://github.com/chen08209/FlClash/releases/tag/v0.8.98) and extract:
   - `lib/arm64-v8a/libclash.so` → `android/app/src/main/jniLibs/arm64-v8a/libclash.so`
   - `lib/arm64-v8a/librust_api.so` → `android/app/src/main/jniLibs/arm64-v8a/librust_api.so`
   - `lib/arm64-v8a/libcore.so` → `android/core/src/main/jniLibs/arm64-v8a/libcore.so`
2. Run:
   ```bash
   flutter pub get
   flutter build apk --release --target-platform android-arm64
   ```

## Platform Notes
- **Samsung One UI 8+ (Android 16+) / Pixel (Android 16+):** Supports standard Android 16+ `Live Updates` (`Now Bar` / status bar capsule / lockscreen live card).
- **vivo OriginOS 7 (CN):** Atomic Island capsule and lockscreen foreground service cards are restricted by OEM whitelist for sideloaded apps; all power-saving features and shade notification status cards work as expected.
