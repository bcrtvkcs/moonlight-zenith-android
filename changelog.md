# Changelog

All notable changes to **Moonlight Zenith Android** are documented in this file.

---

## [v3.9.0-zenith] - 2026-12-29

### 🖼️ Phase 5: 100% Native Android Vulkan 1.1 Video Upscaling & Post-Processing Pipeline
- **Feat (Standalone Native Vulkan 1.1 Presenter — `libzenith_video.so`):**
  - Built an isolated C++17 Vulkan 1.1 presenter (`app/src/main/jni/zenith-video/`) using dynamic `dlopen("libvulkan.so")` + `dlopen("libandroid.so")` (`AHardwareBuffer` APIs), importing decoded `MediaCodec` frames zero-copy via `ImageReader(PRIVATE, USAGE_GPU_SAMPLED_IMAGE)` → `VK_ANDROID_external_memory_android_hardware_buffer` + immutable `VkSamplerYcbcrConversion`.
  - Ported pure FP16 SPIR-V shaders with zero Wine/Proton/DLL dependencies: **Snapdragon GSR 1.0 (Fast & HQ)**, **AMD FSR 1.0 (EASU + RCAS)**, **NVIDIA Image Scaling (NIS Luma + NIS3)**, **FidelityFX CAS**, **Anti-Banding (Debanding)**, and **SDR Dynamic Contrast (Fake-HDR)**.
  - Preserved strict **zero-regression fast path**: when Upscaler & Post-Processing are OFF (default), on HDR10 streams (automatic 8-bit pipeline bypass with toast), or on devices below Android 10 (API 29), neither `VulkanVideoBridge` nor `libzenith_video.so` is instantiated/loaded and `MediaCodec → SurfaceView` hardware overlay runs untouched.
- **Feat (Settings, Attect Live Menu, Perf Overlay & Diagnostics):**
  - Added **Vulkan video upscaler**, **Upscaler sharpness**, **Anti-banding (Debanding)**, and **SDR dynamic contrast (Fake-HDR)** under Basic Settings with full Material 3, Liquid Glass, and EN/TR parity (auto-hidden below API 29).
  - Added live **Upscaler / Sharpness / Debanding / Fake-HDR** quick controls in both the Material 3 Attect overflow menu and the Liquid Glass Attect overlay for instant mid-stream switching without reconnecting.
  - Added active Vulkan pipeline badge + per-frame GPU pass time (`ms`) to the Performance Overlay when active, and added `Vulkan 1.1 Video Presenter (AHB+YCbCr)` probe + GPU name to **Codec & decoder diagnostics**.
- **Tests:**
  - Added `VulkanVideoConfigTest` JVM unit tests covering upscaler mode round-tripping, sharpness clamping, zero-copy default bypass, HDR10 & API < 29 automatic bypass, and active pipeline badge formatting.

---

## [v3.8.0-zenith] - 2026-12-29

### ⚡ Phase 4: Aggressive Frame Pacing (EWMA/Warp & RAW), Snappy Input & Experimental Async MediaCodec
- **Feat (Extended Frame Pacing Modes — `FramePacingController`):**
  - Preserved all 4 standard Moonlight frame pacing modes (`latency`, `balanced`, `cap-fps`, `smoothness`) unchanged as default.
  - Added **`Ultra Low Latency (EWMA / Warp)`** (`ultra-low-latency`): tracks decode duration and inter-arrival jitter via an EWMA filter, applying a tight adaptive presentation lead (`<= 2 ms`) on steady streams and warping straight to immediate presentation (`releaseOutputBuffer(index, true)`) whenever backlog frames are drained or decode+jitter approaches 75% of the frame budget.
  - Added **`RAW (Direct Present)`** (`raw`): drains stale queued frames and presents the newest frame immediately via `releaseOutputBuffer(index, true)` with zero cadence filtering or smoothing.
- **Feat (Optional `Snappy Input` Mode — `checkbox_snappy_input`):**
  - Added opt-in **Snappy input mode** under Input Settings (default off): skips obsolete sub-frame historical touch move batches to jump directly to the freshest touch coordinate, requests unbuffered dispatch on `ACTION_POINTER_DOWN` and `ACTION_HOVER_ENTER`, tightens trackpad tap movement/release thresholds (`100 ms → 40 ms`), boosts `HostInputDispatcher` worker thread priority & drain cadence (`6 ms → 2 ms`), and registers the UI input thread with Android 12+ ADPF when ADPF is active.
- **Feat (Experimental `AsyncMediaCodecDecoderRenderer` — `checkbox_async_video_decoder`):**
  - Added a standalone event-driven `MediaCodec.Callback` subclass (`AsyncMediaCodecDecoderRenderer.java`) under Advanced Settings (default off), keeping the synchronous `MediaCodecDecoderRenderer` untouched as default.
  - Uses a dedicated `THREAD_PRIORITY_URGENT_DISPLAY` callback `HandlerThread`, generation-tagged input buffer slots, ADPF + `DecoderWatchdog` + `FramePacingController` integration, async `flush() + start()` contract compliance, and automatic fallback to the synchronous decoder if a previous crash occurred.
- **Tests:**
  - Added `FramePacingControllerTest` JVM unit tests covering RAW direct presentation, standard mode preservation, EWMA steady-stream tight lead, and backlog/spike immediate warp decisions.

---

## [v3.7.0-zenith] - 2026-12-29

### 🔊 Phase 3: Native Low-Latency Audio Engine (Google Oboe `1.11.2` + Automatic `AudioTrack` Fallback)
- **Feat (Native C++ Oboe Engine — `libzenith_audio.so`):**
  - Integrated **Google Oboe `1.11.2`** (Apache-2.0) via Android Gradle Plugin Prefab (`prefab = true`, `APP_STL := c++_shared`) in an isolated native module (`app/src/main/jni/zenith-audio/`).
  - Implemented `OboeAudioEngine` with a lock-free SPSC ring buffer for real-time `onAudioReady()` playback, dynamic `oboe::LatencyTuner`, 2-burst MMAP Exclusive tuning, dedicated jitter-tolerant **Bluetooth A2DP / BLE Audio** profile (45 ms prime cushion, 160 ms ceiling, shared native mixer path, fade-in/out + adaptive re-priming, and live `AudioDeviceCallback` route switching), surround-sound `ChannelMask` mapping (Stereo / Quad / 5.1 / 7.1 on API 32+), progressive `Exclusive` → `Shared` → `Standard` open fallback, and automatic `onErrorAfterClose` recovery when headphones or Bluetooth devices connect/disconnect mid-stream.
  - Added `AudioRouteHelper` Bluetooth A2DP / BLE Audio detection to both `OboeAudioRenderer` and `AndroidAudioRenderer` (`AudioTrack`), avoiding tight low-latency 10 ms buffers and 40 ms drop thresholds on wireless Bluetooth outputs to eliminate periodic Bluetooth stuttering.
  - Added `OboeAudioRenderer` and generalized `SwitchableAudioRenderer` with automatic fallback to `AndroidAudioRenderer` (`AudioTrack`) if native initialization fails, preserving zero-interruption mid-stream Client audio toggling from the Attect menu and `AudioEffect` session compatibility.
- **Feat (Audio Engine Preference & Diagnostics):**
  - Added **Audio engine** (`list_audio_backend`: *Auto (Oboe Low-Latency)*, *Google Oboe*, *Android AudioTrack (Legacy)*) under Audio Settings with full Material 3, Liquid Glass, and EN/TR parity.
  - Extended **Codec & decoder diagnostics** (`CodecDiagnosticsHelper`) to display Oboe native availability and AAudio MMAP support.
- **Tests:**
  - Added `SwitchableAudioRendererTest` JVM unit tests covering backend selection matrix, Oboe primary path, automatic `AudioTrack` fallback on setup failure, and mid-stream client audio toggle lifecycle.

---

## [v3.6.0-zenith] - 2026-12-29

### 🧠 Phase 2: ADPF Performance Hints, MediaTek/AV1 Decoder Modernization, Watchdog & Codec Diagnostics
- **Feat (Android 12+ ADPF `PerformanceHintManager` Integration — `AdpfHintHelper`):**
  - Registers the active `Video - Renderer (MediaCodec)` and `Video - Choreographer` thread TIDs with Android 12+ (API 31+) `PerformanceHintManager.Session`, reporting real sub-millisecond decode work durations against the active stream frame budget (`1e9 / fps`) to stabilize SoC clocks and reduce governor-induced microstutter.
  - Added **Dynamic performance hints (ADPF)** toggle (`checkbox_enable_adpf`, default on) under Advanced Settings with automatic API-level/firmware capability detection and full Material 3 + Liquid Glass + EN/TR parity.
- **Perf (MediaCodecHelper Modernization — MediaTek Dimensity & Hardware AV1 Auto-Whitelist):**
  - Fixed the Android 11+ `FEATURE_LowLatency` early return in `MediaCodecHelper.setDecoderLowLatencyOptions()` so progressive fallback still applies `KEY_PRIORITY=0` plus Qualcomm `KEY_OPERATING_RATE=Short.MAX_VALUE` and MediaTek Dimensity `vdec-lowlatency` / `vendor.mtk.ext.vdec.lowlatency.enable` keys before falling back cleanly to bare `low-latency=1`.
  - Modernized `MediaCodecHelper.isDecoderWhitelistedForAv1()` and `MediaCodecDecoderRenderer.findAv1Decoder()` so hardware-accelerated, non-software AV1 decoders with Android 11+ `FEATURE_LowLatency` (or Android 12+ Media Performance Class Codec2 hardware decoders) are automatically eligible in `Auto` mode while preserving `Force H.264` / `Force HEVC` / `Force AV1` overrides.
- **Reliability (Hardware Decoder Stall Watchdog — `DecoderWatchdog`):**
  - Added a pure stall detector monitoring active input pressure (including blocked `dequeueInputBuffer` loops) against output dequeuing; escalates cleanly from `FLUSH` to `RESTART` via `MediaCodecDecoderRenderer`'s thread-quiesced recovery path with cooldown and session cap, eliminating silent HEVC/AV1 decoder freezes without closing the stream.
  - Also ensured `fetchNextInputBuffer()` exits its input wait loop promptly when codec recovery is scheduled, and disabled AV1 RFI alongside AVC/HEVC RFI on odd consecutive crash counts.
- **Feat (On-Device Hardware Codec & Decoder Diagnostics — `CodecDiagnosticsHelper`):**
  - Added **Codec & decoder diagnostics** (`pref_codec_diagnostics`) under Advanced Settings to inspect SoC, GPU, display refresh rates, ADPF availability, H.264/HEVC/AV1 hardware decoders, `FEATURE_LowLatency`, vendor low-latency keys, HDR10 Main10, RFI, and 1080p60–4K120 performance points locally without a host connection, with one-tap clipboard copy.
- **Tests:**
  - Added `AdpfHintHelperTest` and `DecoderWatchdogTest` JVM unit tests.

---

## [v3.5.0-zenith] - 2026-12-29

### ⚡ Phase 1: Enhanced Telemetry, High-Hz/Bitrate Unlocks, External Display Fix, ALLM & Native `-O3`
- **Feat (Upgraded Performance Overlay — Sub-ms Decode Time, Displayed Frame Age & 1% Low FPS):**
  - Rebuilt `VideoStats` and `MediaCodecDecoderRenderer` frame timing using a zero-allocation nanosecond submission ring buffer to separate true sub-millisecond **Average decoding time** from **Displayed frame age** (incorporating pacing queue delay and `MediaCodec.OnFrameRenderedListener` hardware render timestamps on API 23+).
  - Added rolling-window **1% low frame rate** calculation over rendered frame intervals.
  - Added **Performance overlay layout** (`list_perf_overlay_style`: **Detailed** vs. **Compact** 2-line HUD) under Advanced Settings with full Material 3, Liquid Glass, and EN/TR localization parity.
- **Feat (Higher Bitrate Ceiling & 144/165 FPS Support):**
  - Raised the video bitrate slider ceiling from `150 Mbps` to **`500 Mbps`** while preserving automatic default bitrate calculation.
  - Added **`144 FPS`** and **`165 FPS`** entries to the FPS selector (`arrays.xml`, `StreamSettings.java`), automatically filtered on displays below 144/165 Hz unless *Unlock all possible frame rates* is enabled.
- **Fix & Perf (External >60 Hz Display Handling & Android 11+ ALLM):**
  - Enabled Android 11+ **ALLM** (`Window.setPreferMinimalPostProcessing(true)`) in `Game.onCreate()` to signal TVs and monitors to enter minimal-latency Game Mode.
  - Fixed `Game.prepareDisplayForRendering()` so non-TV external high-refresh displays (USB-C / HDMI monitors) apply `preferredDisplayModeId` and Android 12+ LTPO / external displays do not clamp reported refresh rate to stale pre-switch 60 Hz idle values (still respecting Battery Saver mode).
- **Perf (Native `-O3` Optimization):**
  - Enabled `-O3` optimization for `moonlight-core` release builds in `app/src/main/jni/moonlight-core/Android.mk`.
- **Tests:**
  - Added `VideoStatsTest` JVM unit tests covering sub-ms decode time, displayed frame age fallback, outlier filtering, steady vs. stutter 1% low FPS, and rolling-window merge/copy/clear behavior.

---

## [v3.4.1-zenith] - 2026-12-29

### ⚙️ Settings Consistency, Grouping & Material 3 / Liquid Glass Polish
- **Gamepad Settings (`category_gamepad_settings`):**
  - Moved **Gamepad mouse emulation speed** (`seekbar_gamepad_mouse_speed`) from Input Settings into **Gamepad Settings** directly under *Analog stick for scrolling*, linked with `android:dependency="checkbox_mouse_emulation"`.
  - Added missing `dialogMessage` descriptions to `seekbar_deadzone` and `seekbar_vibrate_fallback_strength` slider dialogs.
  - Clarified Turkish label for `checkbox_gamepad_touchpad_as_mouse` to explicitly refer to the gamepad touchpad.
- **Input Settings (`category_input_settings`):**
  - Reorganized items into clean Touch (`checkbox_touchscreen_trackpad` → `seekbar_touch_mouse_speed` → long-press options), Mouse (`checkbox_absolute_mouse_mode` → `checkbox_mouse_nav_buttons` → `seekbar_physical_mouse_speed`), and Keyboard groups.
- **Liquid Glass & Language Settings (`StreamSettingsGlassScreen` + `LanguagePreference`):**
  - Fixed Android 13+ language selection in Liquid Glass mode to launch native `ACTION_APP_LOCALE_SETTINGS` (matching Material 3 behavior) with graceful fallback on older Android versions.
  - Changed `seekbar_glass_surface_opacity` (`defaultValue="24"`) and `seekbar_glass_highlight_intensity` (`defaultValue="78"`) to `step="1"` so XML defaults, `PreferenceConfiguration`, and all Liquid Glass presets align cleanly with zero rounding mismatch.
- **Material 3 UI & Cleanup:**
  - Added `M3ActionPreference` and migrated `pref_ui_background_pick_image` from a plain `<Preference>` to consistent Material 3 card styling.
  - Aligned `seekbar_osc_opacity` to display `@string/title_osc_opacity` in the list and `@string/dialog_title_osc_opacity` in its dialog, updated `SeekBarPreference` to honor `dialogTitle`, removed stray `layout_width`/`layout_height` attributes on `checkbox_show_guide_button`, and added the missing summary text for `checkbox_stretch_video`.

---

## [v3.4.0-zenith] - 2026-12-29

### 🖱️ Independent Mouse Speed Sliders & True 1:1 Touchscreen Trackpad Scaling
- **Feat & Fix (True 1:1 Default Trackpad Movement — `MouseSpeedScaler` + `RelativeTouchContext`):**
  - Replaced hardcoded `1280x720` trackpad scaling with true 1:1 on-screen finger-to-cursor mapping at `1.0x` across both **Remote desktop mouse mode** (`sendMouseMoveAsMousePosition` using direct view pixel deltas without the erroneous `1280/viewWidth` shrink) and **Standard relative mouse mode** (scaling by actual stream resolution `prefConfig.width × prefConfig.height` over `streamView` dimensions, eliminating speed distortion on 1080p/1440p/4K and non-16:9 screens).
  - Added fractional remainder accumulation (`MouseSpeedScaler.java`) to eliminate sub-pixel rounding loss and cumulative drift on high-polling-rate touchscreens and low/fractional multipliers, while isolating 2-finger scrolling on its own `720p`-normalized scaler.
- **Feat (3 Independent Mouse Speed Sliders in Input Settings — `0.2x` – `3.0x`, `0.1x` step, default `1.0x`):**
  - **Touchscreen trackpad mouse speed** (`seekbar_touch_mouse_speed`)
  - **Physical mouse speed** (`seekbar_physical_mouse_speed`, applied to captured USB/Bluetooth mice, hardware touchpads, and root `EvdevListener`)
  - **Gamepad mouse emulation speed** (`seekbar_gamepad_mouse_speed`, applied in `ControllerHandler` without affecting analog stick scrolling)
- **Fix (`SeekBarPreference`):**
  - Initialized `currentValue` from `defaultValue` and resolved persisted values safely in `getProgress()` so newly added slider preferences immediately display `1.0x` on first launch in both Material 3 and Liquid Glass settings screens.
- **Tests:**
  - Added `MouseSpeedScalerTest` JVM unit tests covering 1:1 relative & remote-desktop scaling, non-16:9 aspect ratios, fractional accumulation accuracy, reverse-drag zero drift, and overflow clamping.

---

## [v3.3.0-zenith] - 2026-12-29

### ⌨️ Smart Keyboard Overhaul, 100K+ Char Incremental Engine & Universal Modifier Support
- **Feat & Perf (`StreamTextEngine` + `StreamInputConnection`):**
  - Replaced full-buffer `O(N)` diffing with a `TextWatcher`-driven dirty-range incremental diff engine (`StreamTextEngine.java`), supporting **100,000+ character** shadow buffers (`MAX_BUFFER_LENGTH = 250,000` with seamless sliding trim and zero `restartInput` flicker).
  - Added Binder-safe IPC windowing (`MAX_IPC_WINDOW_CHARS = 4,096`) to `getExtractedText`, `getTextBeforeCursor`, `getTextAfterCursor`, `getSurroundingText`, and `setInitialSurroundingText` so large buffers never hit Android's `TransactionTooLargeException`.
  - Fixed out-of-buffer deletions in `deleteSurroundingTextInCodePoints` (API 24+), fixed active-selection caret positioning in `deleteSurroundingText`, eliminated duplicate/premature `notifySelection()` calls caused by `BaseInputConnection` internal batching, added line-break handling for API 34+ `replaceText` and `setComposingText`, and implemented `performContextMenuAction` (Android clipboard paste + `Ctrl+A/X/C/V/Z/Y`).
  - Hardened `sendKeyEvent` / `mirrorKeyIntoBuffer` against `repeatCount > 0` desync, unhandled keys (`grabbedInput == false`), and modifier-held `DEL`/`FORWARD_DEL`/`DPAD_LEFT`/`DPAD_RIGHT`, plus added shadow-buffer resets on Attect shortcuts, root `EvdevListener`, `onWindowFocusChanged(false)`, `onPause()`, and PiP transitions.
  - Switched `Game.toggleKeyboard()` to `WindowInsetsController` on Android 11+ (API 30+), removed redundant `restartInput` on pre-R dismissal, and applied `SOFT_INPUT_ADJUST_NOTHING` to keep the stream surface steady on Android 15/16.
- **Feat & Fix (Paced FIFO Input Dispatcher & True RFC 3629 UTF-8 JNI):**
  - Added `HostInputDispatcher.java` to pace large text/delete/cursor bursts smoothly below `moonlight-common-c`'s 150-packet native queue limit with automatic `LBQ_BOUND_EXCEEDED` retry and synthetic Shift cleanup on cancellation.
  - Replaced JNI `GetStringUTFChars` (Modified UTF-8 / CESU-8) in `simplejni.c` with `sendUtf8TextBytes(byte[])` using standard `StandardCharsets.UTF_8`, fixing emojis and all 4-byte Unicode characters on Sunshine/Apollo hosts.
- **Feat & Fix (Universal `Ctrl`/`Alt`/`Shift`/`Win` Shortcuts — NextBoard & All IMEs):**
  - Removed blanket swallowing of virtual `Alt` events in `Game.java` (which broke `Alt+Tab`, `Alt+F4`, `Alt+Enter`, and standalone `Alt` from NextBoard and other soft keyboards) and replaced it with targeted deferred virtual `Alt` handling for legacy `Virtual.kcm` `ç`/`Ç` synthesis.
  - Added automatic synthetic modifier `KEY_DOWN`/`KEY_UP` synthesis for IMEs that deliver `KeyEvent`s with `META_CTRL_ON`/`META_ALT_ON`/`META_SHIFT_ON`/`META_META_ON` without separate modifier key events, and bypassed character layout overrides whenever shortcut modifiers (`Ctrl`, `Meta`, real `Alt`) are held.
  - Added explicit **English (US QWERTY)** (`en_US`) host keyboard layout with full US punctuation VK mappings, routed Turkish `'^'` dead key safely via UTF-8, fixed `hostShiftDown` reset and `CTRL`/`META` leakage in `sendTextToHost`, moved `hostKeyboardLayout` into `PreferenceConfiguration`, and added `KEYCODE_NUMPAD_ENTER`/`KEYCODE_NUMPAD_EQUALS` to `KeyboardTranslator`.

### 🎛️ In-Stream Attect Quick Controls & Live Audio Output Switching
- **Feat (Revamped Attect Row 3 — Material You Expressive & Liquid Glass):**
  - Removed the 4 virtual desktop shortcut buttons (*New Desktop*, *Delete Desktop*, *Left Desktop*, *Right Desktop*) from both Material XML (`game_overflow_menu.xml`) and Liquid Glass (`AttectGlassMenuHost.kt`).
  - Replaced them with 4 live, permanently persisted (`SharedPreferences`) stream controls:
    - **Audio Output:** Instant zero-interruption live toggling of **This device (Client)** via the new `SwitchableAudioRenderer.java`, and automatic ~1-second clean `stop` + `/resume` reconnection when **PC (Host)** audio changes (preserving the running PC app/desktop).
    - **Smart Keyboard:** Instant mid-stream on/off toggle with live active chip highlight.
    - **Remote Mouse Mode:** Instant mid-stream `absoluteMouseMode` on/off toggle with live active chip highlight.
    - **Host Keyboard Layout:** Live layout switcher (`Auto`, `US`, `TR`, `DE`, `FR`, `ES`, `IT`) with an inline Liquid Glass picker in Glass mode and Material dialog in Material You Expressive mode.

### ✅ Automated JVM Unit Tests
- Added JVM JUnit test suites for `StreamTextEngine` (including 100K-char stress & IPC windowing), `HostInputDispatcher`, and `HostKeyboardLayoutTranslator`, wired into `.github/workflows/build.yml`.

---

## [v3.2.0-zenith] - 2026-12-28

### 🔄 Upstream Synchronization (`moonlight-android` up to `ac389578`)
Merged all 38 upstream commits from [moonlight-stream/moonlight-android](https://github.com/moonlight-stream/moonlight-android) (`c726843c`, up to `ac389578`) while preserving all Zenith features:
- **Stable Server Identities & TLS/Certificate Security:**
  - Migrated to new stable cryptographic server identities (`serverId`), supporting CA-trusted HTTPS hosts (`isCaTrustedIdentity()`), SPKI matching with automatic cached certificate updates on rotation, case-insensitive DB lookups, HTTP/HTTPS `uniqueid` & `HttpsPort` consistency validation, and a shared `LimelightCryptoProvider`.
  - Excluded client identity files from Android Auto Backup (`backup_rules.xml`, `backup_rules_s.xml`) so identities are not synced across devices.
  - Fixed computer entry update, migration, and PC deletion concurrency races in `ComputerManagerService` and `PcView`, and removed obsolete legacy database migration readers.
  - Preserved Zenith's single active pairing guard, PIN dialog restoration, active `/pair` cancellation (`NvHTTP.cancelActivePairing()`), and one-shot `/unpair` + retry recovery for stale Sunshine/Apollo pairing sessions.
- **Security, JNI, XML & Network Hardening:**
  - Fixed a path traversal vulnerability in `PosterContentProvider`.
  - Hardened JNI code (`callbacks.c`, `simplejni.c`) against post-detach `JNIEnv` reuse, uncaught JNI exceptions, local reference leaks, missing null checks, and CheckJNI warnings.
  - Hardened XML/HTTP/mDNS parsing: rejected malformed XML/applist/serverinfo fields, capped `serverinfo` responses to 256 KB, ignored `PairState` over plain HTTP, disabled HTTP redirects, added OkHttp call timeouts, validated `LocalIP`/`ExternalIP` as IP literals, disallowed all-whitespace hostnames, and constructed query parameters via `HttpUrl.Builder`.
- **Native H.264 SPS Patcher & Verified Native Dependencies:**
  - Replaced Java `org.jcodec:jcodec` with the new native C submodule **`mini-sps-patcher`** (`cgutman/mini-sps-patcher`) for H.264 SPS patching, further reducing APK size.
  - Updated `moonlight-common-c` (`97dd7dd` → `b926036`, including `nanors` `5c1685d`) and bumped `moonlight-mobile-deps` to **`v4`** (adding `libssl`) with SHA-256 integrity verification in Gradle `setupDeps`.
- **Bug Fixes:**
  - Fixed STUN external address lookup when not using a VPN, inverted bit order in IPv4 subnet matching (`AddComputerManually`), unsigned clamping of controller motion report rates (`ControllerHandler`), HDR metadata synchronization, and CSD input buffer capacity checks (`MediaCodecDecoderRenderer`).

---

## [v3.1.4-zenith] - 2026-12-20

### 🔄 Upstream Synchronization (`moonlight-android` up to `10ce79fc`)
Merged all 21 upstream commits from [moonlight-stream/moonlight-android](https://github.com/moonlight-stream/moonlight-android) (`4fe4082b`, up to `10ce79fc`) while preserving all Zenith features:
- **Native Core, Pairing & Crypto Migration (`moonlight-common-c` `874ac95` → `97dd7dd`):**
  - Updated `moonlight-common-c` (and nested `enet` / `nanors` submodules) with frame drop / RFI / IDR fixes, C11 atomic and data-race fixes, RTSP/STUN validation fixes, and jumbo control packet support.
  - Migrated host pairing, PIN generation, and client keypair generation to `moonlight-common-c` native APIs (`MoonBridge.java`, `simplejni.c`, `PairingManager.java`, `AndroidCryptoProvider.java`), removing **BouncyCastle** completely for a smaller APK and cleaner ProGuard rules.
  - Now reports the device model (`Build.MODEL`) as the client name during pairing instead of `"roth"`, and defaults newly generated client certificates to **RSA 4096** (existing paired keys are preserved).
  - Preserved Zenith's active pairing cancellation (`NvHTTP.cancelActivePairing()` on `/pair`) and one-shot `/unpair` + retry recovery for stale Sunshine/Apollo pairing sessions.
- **Stability & Modern Android APIs:**
  - Migrated Picture-in-Picture (PiP) overlay handling in `Game.java` from `onConfigurationChanged()` to modern `onPictureInPictureModeChanged()` and Android 15+ `onPictureInPictureUiStateChanged()` callbacks, preserving Zenith's floating button visibility, OSC state, and PiP Windows media controls.
  - Added `isFinishing()` / `isDestroyed()` and `IllegalArgumentException` guards in `updatePipAutoEnter()`, null checks for early `onCreate()` exits in `Game.java`, and `RuntimeException` handling when updating controller LEDs (`ControllerHandler.java`).
  - Replaced deprecated `getDefaultDisplay()` calls with `UiHelper.getDisplay(Context)` (`Context.getDisplay()` on Android 11+) across `Game.java`, `ControllerHandler.java`, `MediaCodecDecoderRenderer.java`, and `StreamSettings.java`.
  - Moved `ShortcutManager` and TV channel operations in `ShortcutHelper.java` onto a background `Executor` to prevent main-thread ANRs, updating both pinned-shortcut call sites in `AppView.java`.
- **Build & Dependencies:**
  - Switched prebuilt native dependencies (`openssl`, `opus`, `libexpat`) to Gradle's automatic `setupDeps` download task (`moonlight-stream/moonlight-mobile-deps` `v1`) and removed committed native binaries/headers from the repository.
  - Updated AGP to `9.5.3`, Gradle wrapper to `9.9.4`, OkHttp to `5.5.1`, and jMDNS to `3.6.5`.

---

## [v3.1.3.1-zenith] - 2026-12-09

### 📦 Stable Download Links for Release APKs
- **Chore (Version-less APK Asset Names):**
  - Release APKs are now named `Moonlight-Zenith-nonRoot-release.apk` and `Moonlight-Zenith-root-release.apk` (no version in the file name), so third-party stores can use a permanent link that always serves the newest stable release:
    - `https://github.com/bcrtvkcs/moonlight-zenith-android/releases/latest/download/Moonlight-Zenith-nonRoot-release.apk`
    - `https://github.com/bcrtvkcs/moonlight-zenith-android/releases/latest/download/Moonlight-Zenith-root-release.apk`
  - Pre-releases (`-alpha`, `-beta`, `-rc`) are not served by `releases/latest`.
- No app code changes compared to v3.1.3-zenith.

---

## [v3.1.3-zenith] - 2026-12-09

### 🎬 Picture-in-Picture (PiP) Windows Media Controls
- **Feat (Isolated PiP Media Action Buttons):**
  - Added configurable Windows media control buttons directly to the Android Picture-in-Picture (PiP) overlay (`Game.java`, `KeyboardTranslator.java`), sending the global Windows media keys (`VK_MEDIA_PLAY_PAUSE`, `VK_MEDIA_PREV_TRACK`, `VK_MEDIA_NEXT_TRACK`) over the Moonlight input stream.
  - Added **Picture-in-Picture media controls** under **UI Settings** (dependent on PiP mode) with three options:
    - **Play/Pause & Previous/Next Track** *(Default)*
    - **Play/Pause only**
    - **Off (Observer only)**
  - **No KDE Connect / system MediaSession conflict:** uses only a package-scoped `PendingIntent` and a non-exported `BroadcastReceiver`, without creating a `MediaSession`, requesting audio focus, or intercepting hardware media keys.
- **Host requirements (Sunshine on Windows):**
  - **Sunshine v2026.914.233613 and older:** disable **Always Send Scancodes** (Web UI → Configuration → Input), otherwise the buttons type `Q` / `G` / `P`. The setting is host-wide and also affects other keys a client sends as non-normalized.
  - **Sunshine v2026.1207.215152 (pre-release) and newer:** no host setting change is needed.

---

## [v3.1.2-zenith] - 2026-12-04

### 🐛 Pairing PIN Dialog Stability, Stale Session Recovery & Dialog Thread Safety
- **Fix (Prevented Pairing PIN Dialog From Instantly Closing & Eliminated Concurrent Pairing Loops):**
  - Added a single active pairing guard (`pairingInProgress`) and immediate preparation spinner (`SpinnerDialog`) in `PcView.java` so tapping an unpaired PC while polling stops cannot launch duplicate concurrent `/pair` requests that trigger Sunshine/Apollo's `400: A pairing session with this uniqueid already exists` error and close the live PIN dialog.
  - Preserved the active pairing PIN across lifecycle transitions (`onStop` / `onResume`) so switching to another app (e.g., opening Sunshine/Apollo Web UI on the same device) and returning to Moonlight automatically restores the live PIN dialog instead of spawning a conflicting session.
  - Wired the PIN dialog's action button to explicitly cancel the active OkHttp pairing request (`NvHTTP.cancelActivePairing()`) and send `/unpair` best-effort so cancelled or destroyed pairing attempts do not leave stuck sessions on the host.
  - Added automatic one-shot `/unpair` + retry recovery in `PairingManager.java` when Sunshine/Apollo rejects a pairing attempt due to a stale `uniqueid` session, and surfaced unrecoverable pairing errors in a clear readable dialog instead of an obscured toast.
- **Fix (Dialog, Spinner & GlassDialogPortal Concurrency Hardening):**
  - Added generation-guarded, per-dialog idempotent dismissal in `Dialog.java` (`closeGeneration`, `displayDialogWithHandle`, UI-thread `dismiss()`) and `SpinnerDialog.java` (`dismissed` flag) to eliminate background-thread vs. UI-thread race conditions.
  - Switched `GlassDialogPortal.kt` state mutations to atomic `MutableStateFlow.update { ... }`.

---

## [v3.1.1-zenith] - 2026-11-27

### 🐛 Liquid Glass Toggle Parity, Bottom Bar Snap Fix & Seamless Status Bar Edge-to-Edge
- **Fix (Floating Bottom Bar Release Snap in `LiquidFloatingBottomBar`):**
  - Eliminated the coroutine race condition between active-tab drag scrolling (`scrollToPage`) and post-release settling (`animateScrollToPage`) by sequencing both inside a single `LaunchedEffect` owner, backed by a secondary idle safety-net effect so lifting a finger always smoothly animates to the nearest page and never leaves Settings paused halfway between tabs.
- **Fix (Transparent Edge-to-Edge Status Bar in Material You Expressive):**
  - Enabled true edge-to-edge layout (`setDecorFitsSystemWindows(false)` / `LAYOUT_FULLSCREEN | LAYOUT_HIDE_NAVIGATION`), transparent system bars (`Color.TRANSPARENT`), and disabled system contrast scrims (`setStatusBarContrastEnforced(false)` / `setNavigationBarContrastEnforced(false)` + `values-v21` & `values-v29` style updates) in Material You Expressive as well (`UiHelper.java`).
  - Kept `android.R.id.content` and the custom background layer (`moonlight_zenith_bg_layer`) unpadded while applying status bar / display cutout insets only to foreground layouts, ensuring nothing is drawn over or behind the status bar regardless of whether a custom photo, phone wallpaper, or solid theme surface is active.
  - Added navigation bar bottom inset clearance for the Material You Expressive floating bottom bar and Add PC FAB (`StreamSettings.java`, `UiHelper.java`).
- **Polish (Exact `Kyant0/AndroidLiquidGlass` `LiquidToggle` Parity):**
  - Replaced `LiquidGlassSwitch` with an exact port of `Kyant0/AndroidLiquidGlass`'s `LiquidToggle` + `DampedDragAnimation` (`64×28 dp` capsule track, `40×24 dp` thumb, `1.5x` press swell, asymmetric squash-and-stretch springs, velocity-coupled horizontal jelly physics, `rememberBackdrop` scaled track refraction, dynamic `blur` + chromatic `lens`, `Highlight.Ambient`, `Shadow`, and `InnerShadow`), customized with a neutral gray **`#808080`** active track color.

---

## [v3.1.0-zenith] - 2026-11-26

### ⚡ Liquid Glass Performance Overhaul, Static Pre-Blurred Backgrounds & 1:1 Synchronized Tab Animations
- **Perf (Static Pre-Computed Background Blur — `0.00 ms` GPU Blur/Frame):**
  - Replaced live per-frame GPU `BlurEffect` / `ImageView.setRenderEffect` on custom background images with a one-time background-thread static blurred `Bitmap` cache (`UiBackgroundManager.kt`, 3-pass separable box blur saved to `ui_background_blurred.webp` with metadata validation).
  - Keeps the master image (`ui_background_custom.webp`) untouched so changing blur strength never accumulates quality loss, provides fast downscaled live preview while dragging the slider, and brings custom background blur support to **all Android versions (API 23+)**.
- **Perf (Eliminated Stacked Multi-Pass Blurs & Offscreen Shadow FBOs):**
  - Removed the Liquid Glass FPS limiter (`list_glass_fps`) and offscreen `framePacedGlassCache` / `FramePacedLayerBackdrop` wrappers, restoring native zero-overhead `rememberLayerBackdrop()` / `.layerBackdrop(...)` everywhere.
  - Added lightweight `nestedGlassSurface` for buttons and rows nested inside already-blurred Liquid Glass containers (`GlassTopBar` icon buttons, `PcView` landscape nav rail buttons, `GlassModalDialog`, `GlassBottomSheetOverlay`, `GlassMenuOverlay`, `GlassDialogPortal`, `GlassWallpaperNoticeCard`, `AddComputerGlassScreen`), cutting dialog open/close glass passes from **11 down to 1**.
  - Optimized `LiquidGlassSwitch` and `LiquidGlassSlider` to use zero `LayerBackdrop` recording, AGSL shaders, or shadow FBOs while idle, activating full optical lens refraction instantly on touch/drag/toggle.
  - Eliminated triple-stacked full-screen blur in `LiquidFloatingBottomBar` (inner sliding lens now applies single-pass `lens()` directly over `dockContentBackdrop`), disabled heavy per-card offscreen `ShadowNode` FBOs on scrolling `PcCard` / `AppCard` grids, reduced chrome/sheet shadow radii (`12–16 dp`), and removed redundant second Gaussian blur on the 28 `AttectGlassMenuHost` shortcut buttons while preserving crisp single-pass optical lens refraction.
- **Fix & Feat (Tab Drag Stall Fix & 1:1 Synchronized Tab ↔ Page Animations):**
  - Fixed active-tab dragging stalling mid-transition in `LiquidFloatingBottomBar` by replacing repeated `animateScrollToPage` cancellations with a single conflated `snapshotFlow` driving `pagerState.scrollToPage(page, offsetFraction)` **1:1 with the finger**, snapping smoothly on release via a single tracked `Job`.
  - Bound the sliding lens bubble, tab icon/label color interpolation, and bar scroll directly to `pagerState.currentPage + pagerState.currentPageOffsetFraction` (eliminating secondary `animateFloatAsState` lag).
  - Rebuilt `GlassPillTabBar` (Tabbed mode) as a single Liquid Glass capsule with a 1:1 width-morphing sliding active lens pill (replacing 7 independent `drawBackdrop` pills).
  - Upgraded Material You Expressive's Floating Bottom Bar (`activity_stream_settings.xml`, `StreamSettings.java`) with a sliding M3 pill indicator and `onPageScrolled` 1:1 color & scroll synchronization.
- **Polish (Background Controls & Turkish Localization):**
  - Removed the redundant **Background opacity** (`seekbar_ui_background_opacity`) setting and its extra background `alpha` compositing layer; custom images & wallpapers render cleanly at full visibility beneath the optional color tint overlay.
  - Refined Turkish localization (`values-tr/strings.xml`): **`Arka plan renk tonu`**, **`Renk tonu yoğunluğu`**, and **`Renk Tonu Yok (Orijinal Renkler)`**.
  - Added `WallpaperManager.getWallpaperId(FLAG_SYSTEM)` change detection for cached static wallpapers on Android ≤12 while keeping zero-permission `FLAG_SHOW_WALLPAPER` on Android 13+.

---

## [v3.0.2-zenith] - 2026-11-25

### ⚡ True GPU-Saving Liquid Glass FPS Pacing & Floating Bottom Bar Polish
- **Fix & Perf (Genuine GPU Shader Frame Pacing for `list_glass_fps`):**
  - Replaced backdrop-only rate limiting with an offscreen GPU texture cache (`Modifier.framePacedGlassCache` using `GraphicsLayer` + `CompositingStrategy.Offscreen`) across `liquidGlassSurface`, `LiquidGlassSlider`, `LiquidGlassSwitch`, `LiquidFloatingBottomBar`, `AttectGlassMenuHost`, and `GlassDialogPortal`.
  - When a refresh rate cap (`15`, `30`, `60`, `90`, `120`, or `144` FPS) is selected, `DrawBackdropNode` and its GPU AGSL blur, lens refraction, vibrancy, and highlight shaders now execute **strictly at most N times per second**, skipping `drawContent()` completely on intermediate frames and blitting the cached offscreen texture instead (saving ~75% GPU glass shader work at 30 FPS and ~87.5% at 15 FPS on 120Hz displays).
  - Separated glass background surfaces from foreground interactive content (`GlassPreferenceItemRow`, `LiquidFloatingBottomBar`, `GlassModalDialog`, `GlassBottomSheetOverlay`, `AttectGlassMenuHost`) so scrolling, touch, text, switches, and sliders stay at full native display refresh rate while the Liquid Glass shaders pace cleanly to the chosen FPS.
  - Selecting `144+ (Unlimited)` bypasses the offscreen cache completely with zero extra VRAM or blit overhead.
  - Added defensive default value initialization (`"0"`) for `list_glass_fps` in `StreamSettings` on upgrades from earlier builds.
- **Polish (Floating Bottom Bar Active-Tab Swell):**
  - Refined the Liquid Glass floating bottom bar active-tab hold scale from `+7%` (`1.07x`) to a more balanced **`+5%` (`1.05x`)**.

---

## [v3.0.1-zenith] - 2026-11-25

### 🫧 Floating Bottom Navigation Bar Proportions & Elastic Liquid Glass Physics
- **Polish (20% Larger Default Floating Bottom Navigation Bar):**
  - Scaled up default floating bottom navigation bar dimensions by ~20% across both **Liquid Glass** (`LiquidFloatingBottomBar`: `80dp` capsule height, `90dp` tab width, `25dp` icons, `12.5sp` labels) and **Material You Expressive** (`activity_stream_settings.xml`, `StreamSettings.java`: `80dp` card height, `88×66dp` items, `25dp` icons, `12.5sp` labels), with matching `114dp` bottom list clearance.
- **Feat (Active-Tab Hold +7% Swell & Dynamic Horizontal Screen-Position Shift in Liquid Glass):**
  - Pressing and holding the active tab in the Liquid Glass floating bottom bar smoothly scales the entire capsule dock up by **+7%** (`1.07x`) with spring physics and returns it to normal size (`1.0x`) on release.
  - While holding and dragging the active tab, the entire bottom navigation bar dynamically shifts slightly right or left based on the finger's horizontal screen position relative to the horizontal screen center (zero shift at screen center, smooth proportional shift up to `±16dp` toward the screen edges, with automatic edge scrolling across all 7 categories), springing cleanly back to center when released.

---

## [v3.0.0-zenith] - 2026-11-25

### 🫧 Liquid Glass UI (`Kyant0/AndroidLiquidGlass`), Floating Bottom Bar, Custom Tinted Backgrounds & Flexible Audio Output
- **Feat (Dual-Engine Liquid Glass Interface via `io.github.kyant0:backdrop:2.0.1`):**
  - Integrated **Jetpack Compose (BOM `2026.09.00`)**, **Kotlin `2.4.10`** (`org.jetbrains.kotlin.plugin.compose`), and **`io.github.kyant0:backdrop:2.0.1`** (`Kyant0/AndroidLiquidGlass`) while keeping the existing **Material You Expressive** XML UI as the default with zero regressions (minimum SDK raised from `21` to `23` to align with Compose `1.12.1`, preserving `root` flavor `maxSdk 25`).
  - Added an **Interface style** selector (`list_ui_style`: **Material You Expressive** vs. **Liquid Glass**) under **UI Settings**.
  - Implemented a dual-layer `FramePacedLayerBackdrop` + `rememberCombinedBackdrop` rendering architecture (`LiquidGlassTheme.kt`, `LiquidGlassComponents.kt`, `LiquidGlassControls.kt`) with real-time AGSL optical lens refraction (`lens`), chromatic aberration, 3D depth effect, Gaussian backdrop blur, vibrancy, specular rim highlights, and depth shadows on Android 13+, hardware `RenderEffect` blur on Android 12, and a clean translucent fallback on older versions.
  - Built full Liquid Glass Compose screens with D-pad / Android TV focus navigation and edge-to-edge system bar insets across **`PcView`** (`PcViewGlassScreen.kt`), **`AppView`** (`AppViewGlassScreen.kt`), **`StreamSettings`** (`StreamSettingsGlassScreen.kt`), **`AddComputerManually`** (`AddComputerGlassScreen.kt`), animated **`GlassMenuOverlay`** bottom sheets / TV dialogs, and unified animated **`GlassDialogPortal`** (`Dialog`, `SpinnerDialog`, Quit & Delete PC confirmations).
  - Implemented authentic refractive **`LiquidGlassSwitch`** (`LiquidToggle` capsule thumb), **`LiquidGlassSlider`** (`LiquidSlider` magnifying drag capsule that stays active strictly until finger lift), and a zero-latency **`AttectGlassMenuHost`** rendering the in-stream Attect overflow panel and all **28** shortcut buttons in live Liquid Glass without blurring the game stream behind it.
- **Feat (Fine-Grained Liquid Glass Controls, Live Preview & Refresh Rate Limit):**
  - Added 3 synchronized presets (**Frosted Glass**, **Clear Glass**, **Tinted Glass**) plus automatic **Custom Parameters** mode (`list_liquid_glass_style`), an interactive draggable **Live Liquid Glass Preview** card, and **8** real-time optical parameter controls: **Glass blur radius** (`0–32 dp`), **Lens refraction amount** (`0–72 dp`), **Lens refraction height** (`0–40 dp`), **Chromatic aberration**, **3D lens depth effect**, **Glass surface opacity** (`5–75%`), **Specular edge highlight** (`0–100%`), and **Backdrop vibrancy**.
  - Added **Liquid Glass refresh rate (FPS)** (`list_glass_fps`: **`15`**, **`30`**, **`60`**, **`90`**, **`120`**, **`144`**, **`144+ (Unlimited)`**) powered by `FramePacedLayerBackdrop` to pace dynamic backdrop sampling while keeping scrolling and touch at full native display refresh rate.
- **Feat (Optional Settings Navigation Style — Tabbed vs. Floating Bottom Bar):**
  - Added **`list_settings_nav_style`** (*Settings navigation style*: **Tabbed** default vs. **Floating Bottom Bar**) under **UI Settings**, switching live without restarting Settings.
  - Renders a full-capsule sliding-lens Liquid Glass floating dock (`LiquidFloatingBottomBar`) in **Liquid Glass** mode and a pure Material 3 Expressive floating dock (`activity_stream_settings.xml`, `StreamSettings.java`) in **Material You Expressive** mode across all 7 categories with custom vector icons (`ic_nav_*.xml`).
- **Feat (Customizable Tinted Background Image & Phone Wallpaper Support):**
  - Added **`UiBackgroundManager.kt`** supporting **Theme Default** (adaptive ambient aurora mesh), **Custom Image** (modern `ActivityResultContracts.PickVisualMedia` supporting local gallery & Google Photos cloud media + `OpenDocument` fallback, single-stream staging, API 28+ `ImageDecoder` for JPEG/PNG/WebP/HEIC/AVIF/EXIF, and persistent WebP storage), and **Phone Wallpaper** (zero-permission `FLAG_SHOW_WALLPAPER` + Android 12+ `blurBehindRadius`).
  - Added **Background opacity** (`0–100%`), **Background color tint** (9 modes), **Tint intensity** (`0–90%`), and **Background blur** (`0–24 dp`, Android 12+) with live preview across both **Liquid Glass** and **Material You Expressive** modes.
- **Feat (Flexible Multi-Select Audio Output — Client, Host, Both, or Muted):**
  - Replaced the single *Play audio on PC* toggle with a 2-checkbox multi-select **Audio output** preference (`M3AudioOutputPreference`, key `pref_audio_output`) supporting **This device (Client)** and/or **PC (Host)** independently (`Client`, `Host`, `Client + Host`, or `None / Muted`), backed by **`SilentAudioRenderer`** when Client audio is disabled so no `AudioTrack` or system audio focus is taken.
  - Localized all new audio output strings across all **29** language locales (`values*/strings.xml`), and full EN/TR localizations for all UI & Liquid Glass settings.

---

## [v2.2.1-zenith] - 2026-11-23

### 🛠️ Build Toolchain & Native NDK Modernization
- **Chore (Latest Build Toolchain & NDK r30 LTS Upgrade):**
  - Upgraded **Gradle Wrapper** from `9.7.1` to **`9.9.2`** for security fixes and faster incremental Kotlin DSL compilation.
  - Upgraded **Android Gradle Plugin (AGP)** from `9.4.0` to **`9.5.1`**.
  - Upgraded **Android NDK** from `r29` (`29.0.14206865`) to **`r30` LTS (`30.0.16248370`)** across `app/build.gradle` and GitHub Actions CI/release workflows, verified cleanly on device across native `moonlight-core` and `evdev_reader` builds.
  - Upgraded GitHub Actions workflow steps to Node 24-native major releases (`actions/checkout@v7`, `actions/setup-java@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`, `softprops/action-gh-release@v3`) and switched to the runner's preinstalled Android SDK `cmdline-tools 20.0`.
  - Extended release tag matching (`v*-zenith*`) so pre-release tags (`-alpha`, `-beta`, `-rc`) are automatically published as GitHub Pre-releases.

---

## [v2.2.0-zenith] - 2026-11-23

### ⌨️ Smart Keyboard Mode (Gboard Glide Typing, Suggestions & Autocorrect)
- **Feat (Opt-In Smart Keyboard Mode for On-Screen IMEs):**
  - Added **`checkbox_smart_keyboard`** (*Smart keyboard mode* / *Akıllı klavye modu*) under **Input Settings** (`preferences.xml`, `PreferenceConfiguration.java`, `values/strings.xml`, `values-tr/strings.xml`), disabled by default so raw key-event behavior for games remains untouched unless enabled.
  - Implemented **`StreamInputConnection`** (`app/src/main/java/com/limelight/binding/input/StreamInputConnection.java`), a shadow-buffer `BaseInputConnection` with a real-time diff engine that translates IME text edits (`setComposingText`, `commitText`, `deleteSurroundingText`, `replaceText`, and spacebar cursor swiping via `setSelection`) directly into host cursor moves, backspaces, forward deletes, and keystrokes.
  - Updated **`StreamView`** (`onCheckIsTextEditor()`, `onCreateInputConnection()`) to expose a proper text editor configuration (`TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_AUTO_CORRECT | TYPE_TEXT_FLAG_CAP_SENTENCES | TYPE_TEXT_FLAG_MULTI_LINE`) with `IME_FLAG_NO_EXTRACT_UI | IME_FLAG_NO_FULLSCREEN` so Gboard enables glide typing, predictive suggestions, and autocorrect without covering the landscape stream in a fullscreen extract editor.
  - Refactored text delivery in **`Game.java`** (`sendTextToHost`) to route ASCII letters, digits, spaces, and `HostKeyboardLayoutTranslator` regional characters (TR-Q, DE, FR, ES, IT) directly through the low-latency keyboard VK channel (strictly ordered with backspaces and avoiding `LiSendUtf8TextEvent`'s 50ms flush delay), while batching remaining Unicode/emoji characters into unified UTF-8 sends.
  - Automatically resets the shadow text buffer on stream touch/mouse clicks, physical keyboard input, Enter/Tab/Esc, and IME dismissal (`WindowInsets.Type.ime()`) to prevent host cursor desynchronization.
  - Improved soft keyboard focus and toggle sequencing in **`Game.toggleKeyboard()`** and **`GameAttectActivity.kt`** (`toggleOverflowMenu()` before `toggleSoftKeyboardRunner()`, `restartInput`, and `showSoftInput` / `hideSoftInputFromWindow` on Android 11+).

### 🚀 Automated GitHub Actions CI & Release Pipeline
- **Feat (Cloud APK Builds & Signed Direct Releases):**
  - Added **`.github/workflows/build.yml`** for automated `master`/PR builds and manual `workflow_dispatch` APK builds (`nonRootDebug`, `debug`, `release`, `all`) uploaded directly to Actions Artifacts.
  - Added **`.github/workflows/release.yml`** triggered on `v*-zenith` tag pushes (or manual dispatch) to build both signed **`nonRootRelease`** and **`rootRelease`** APKs, verify signatures via `apksigner`, generate `SHA256SUMS.txt`, extract matching release notes directly from `CHANGELOG.md`, and publish the GitHub Release automatically.
  - Updated **`app/build.gradle`** (`signingConfigs.release`) to seamlessly support both local `local.properties` and CI environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), with safe default debug signing fallback when secrets are unavailable.
  - Added `*.jks` / `*.keystore` to **`.gitignore`** and enforced LF line endings for `gradlew` via **`.gitattributes`**.

---

## [v2.1.2-zenith] - 2026-11-11

### 🎨 Theme Engine Refinements, Material You System Surfaces & Soft Indigo App Icon
- **Feat (Independent Pure Black AMOLED Setting & 2-Theme Selector):**
  - Separated Pure Black (AMOLED) mode from the theme selector in `StreamSettings` (`preferences.xml`, `arrays.xml`, `PreferenceConfiguration.java`, `UiHelper.java`):
    - **`list_theme_mode`** now presents two core themes: **Material You (`dynamic`)** and **Zenith Indigo (`zenith`)**.
    - Added a dedicated **`checkbox_pure_black_theme`** (*Pure black background (AMOLED)*) switch directly below the theme selector that applies a true `#000000` OLED black surface overlay (`ThemeOverlay.Moonlight.DynamicAMOLED` / `ThemeOverlay.Moonlight.AMOLED`) on top of whichever theme is selected, with automatic migration for existing `dynamic_amoled` and `amoled` preferences.
- **Fix (Material You System Status Bar, Window Background & In-Stream Attect Menu Coloring):**
  - Added `UiHelper.applyWindowSurfaceColors(Activity)` to dynamically resolve `android.R.attr.colorBackground` and `colorSurfaceContainerLowest` after `DynamicColors` and AMOLED overlays are applied, fixing an issue where the system status bar, navigation bar, and window background remained on the static Zenith Indigo color (`#121318`) when **Material You** or **Pure Black (AMOLED)** was selected.
  - Replaced hardcoded Indigo colors in the in-stream Attect floating button (`m3_float_button_bg.xml`), overflow panel (`game_overflow_menu.xml`), and quick-action chips (`m3_overflow_chip_bg.xml`, `m3_overflow_primary_chip_bg.xml`, `m3_overflow_danger_chip_bg.xml`, `m3_overflow_nvidia_chip_bg.xml`) with dynamic Material 3 theme attributes (`?attr/colorSurfaceContainerHigh`, `?attr/colorPrimaryContainer`, `?attr/colorOnPrimaryContainer`, `?attr/colorOutlineVariant`) and applied `UiHelper.applyMaterial3Theme(this)` in `Game.onCreate`.
  - Added complete Turkish localization (`library-attect/src/main/res/values-tr/strings.xml`) for all in-stream floating menu actions.
- **Feat (Soft Indigo-Tinted Moonlight App Icon Everywhere):**
  - Softly tinted the standard Moonlight icon across all 23 PNG assets (`ic_launcher`, `ic_launcher_foreground`, `ic_pc_scut`, `ic_pc_scut_foreground` across `mdpi`–`xxxhdpi`, plus `app_icon`, `atv_banner`, and `ouya_icon`) and vector/color resources (`ic_launcher_background.xml`, `ic_pc_scut_background.xml`, `ic_lime_layer.xml`) with a refined slate-indigo (`#52597A`) background and soft ice-indigo (`#EEF0FF` / `#F0F2FF`) foreground, and removed `<monochrome>` from `ic_launcher.xml` and `ic_pc_scut.xml` so Android 13+ launchers always preserve the soft indigo icon design.

### ⌨️ Keyboard Quote (`'` / `"`) & Punctuation / Shift Synchronization Fixes
- **Fix (Single Quote `'` Typing `i` & Double Quote `"` Typing `é` on Turkish & European Keyboards):**
  - Added missing single-quote (`'`) mapping (`VK_2` `0x32` with `requiresShift = true` on Turkish Q) to `HostKeyboardLayoutTranslator`, fixing the bug where pressing `'` fell through to Android's US `KEYCODE_APOSTROPHE` (`VK_OEM_7` `0xDE`), which types **`i`** on a Windows Turkish Q keyboard.
  - Synchronized host `VK_LSHIFT` (`0x80A0`) and `VK_RSHIFT` (`0x80A1`) state in `Game.handleKeyDown`, `Game.handleKeyUp`, and `Game.handleKeyMultiple`:
    - When `override.requiresShift` is `false` (such as `"` on Turkish Q, which is unshifted `0xC0` on Windows Turkish Q, whereas Android's `Virtual.kcm` sends `VK_LSHIFT` `DOWN` prior to `KEYCODE_APOSTROPHE`), `VK_LSHIFT` (`0x80A0`) is explicitly released before sending the key press so Windows types **`"`** instead of `Shift + 0xC0` (**`é`**).
    - When `override.requiresShift` is `true` and Shift is not already held on the event (such as `'` on Turkish Q), `VK_LSHIFT` (`0x80A0`) is sent before the key down event and released on key up so Windows receives `Shift + 2` (**`'`**).
  - Added `HostKeyboardLayoutTranslator.resolveLayout` so the default `"auto"` keyboard setting automatically resolves to `tr_TR`, `de_DE`, `fr_FR`, `es_ES`, or `it_IT` from `Locale.getDefault().getLanguage()`.
  - Added complete number-row shifted punctuation (`!`, `^`, `+`, `%`, `&`, `/`, `(`, `)`, `=`, `?`, `_`, etc.) and direct UTF-8 injection (`TranslationResult.utf8`) for AltGr symbols (`@`, `#`, `$`, `[`, `]`, `{`, `}`, `\`, `|`, `` ` ``, `~`) across `tr_TR`, `de_DE`, `fr_FR`, `es_ES`, and `it_IT`.

### 🖥️ PC & App Grid Fixes, Reorganized Settings Categories & 29-Language Localization
- **Fix (PC Cards Stuck on `"Refreshing"` / `"Yenileniyor"` State):**
  - Updated `PcView.java` and `PcGridAdapter.java` so `inProgress` is initialized only when `details.state == ComputerDetails.State.UNKNOWN` and is immediately cleared whenever a PC transitions to `ONLINE` or `OFFLINE`, ensuring the loading spinner and `"Refreshing"` label disappear as soon as the host responds.
- **Fix (Desktop & Steam Cover Art Vertical Centering in `CenterContentImageView`):**
  - Enhanced `CenterContentImageView.findContentBounds()` with a dual-pass foreground bounding-box detector that identifies dual-tone silhouette posters (such as Sunshine's default `600x800` **Desktop** and **Steam** covers whose visual content occupies `y=152..534`) even when the background gradient reaches the outer border, mathematically centering the icon and title vertically and horizontally inside the card rectangle while keeping full-bleed multi-color game box art edge-to-edge.
- **Feat (Logical 8-Tab Settings Reorganization & Complete 29-Language Localization):**
  - Reorganized `preferences.xml` and `StreamSettings.java` into 8 logical categories: **Video Settings** (consolidated with HDR, Full Range, and Codec settings), **Audio Settings** (moved PC host audio toggles to Host Settings), **Gamepad Settings**, **Input & Keyboard Settings** (dedicated tab for keyboard layout, touchscreen trackpad, mouse navigation buttons, remote desktop mode, and stylus), **On-Screen Controls Settings**, **Host Settings**, **Interface & Theme Settings** (consolidated theme, Pure Black AMOLED toggle, sensor-driven landscape rotation, small icon mode, and language), and **Advanced Settings**.
  - Completed all missing translations across Turkish (`values-tr`) and all 27 other locale directories (**29 languages total**).

---

## [v2.0.0-zenith] - 2026-11-11

### 🎨 Material Design 3 (Material You) Complete UI Overhaul (`df94739d`)
- **Feat (Material Design 3 Theme Architecture & 3-Mode Theme Engine):**
  - Migrated the entire application from legacy Android 4.x Holo/DeviceDefault themes to **Material Design 3 (`com.google.android.material:material:1.12.0` & `androidx.appcompat:appcompat:1.7.0`)** across all screens, menus, dialogs, cards, switches, and overlays (`Theme.Moonlight.M3`, `Theme.Moonlight.M3.Stream`).
  - Added a configurable **Material 3 Theme Selector** (`list_theme_mode`) in `StreamSettings` (`UiHelper.applyTheme`) with three theme modes:
    - **Material You (`dynamic`):** Android 12+ (`API 31+`) dynamic wallpaper color extraction via `DynamicColors.applyToActivityIfAvailable`.
    - **Zenith Indigo (`zenith`):** Custom Material 3 Dark palette featuring Indigo/Violet primary accents (`#BAC3FF`) and layered tonal surface containers (`#121318`, `#1E1F26`, `#292A32`).
    - **Zenith AMOLED (`amoled`):** Pure black (`#000000`) background theme tailored for OLED screens with deep tonal cards.
- **Feat (Redesigned PC Grid & App Grid Screens with Symmetric Cards & Centered Visuals):**
  - Redesigned `PcView` (`activity_pc_view.xml`, portrait & landscape) and `AppView` (`activity_app_view.xml`) with Material 3 top app bars, tonal icon buttons (`materialIconButtonFilledTonalStyle`) for Back, Help, and Settings actions, a left-aligned `ExtendedFloatingActionButton` (`manuallyAddPc`) for manually adding a PC, and an elevated M3 empty-state discovery card with `CircularProgressIndicator`.
  - Unified the outer `MaterialCardView` dimensions (`174dp` height, `22dp` corner radius), grid column width (`160dp`), spacing (`14dp`), and symmetric horizontal padding (`16dp` start/end) across `pc_grid_item.xml`, `app_grid_item.xml`, `pc_grid_view.xml`, and `app_grid_view.xml` so PC and App cards share identical outer geometry and balanced screen margins.
  - Added `CenterContentImageView` (`com.limelight.ui.CenterContentImageView`) for `AppView` cards (`app_grid_item.xml`, `app_grid_item_small.xml`) to automatically detect foreground visual bounds (such as Sunshine's default **Desktop** and **Steam** box art icons and labels) and center them mathematically both vertically and horizontally inside the card rectangle while preserving full-bleed cover art cropping.
  - Added a `ViewHolder` pattern to `GenericGridAdapter` to eliminate repeated `findViewById` lookups during grid scrolling.
- **Feat (Swipeable Tabbed Settings Screen & Borderless M3 Preference Components):**
  - Redesigned `StreamSettings` (`activity_stream_settings.xml`, `StreamSettings.java`) from a single long scrolling page into a **Material 3 Scrollable Pill TabBar (`TabLayout` + `m3_tab_pill_indicator.xml`) and Swipeable `ViewPager2`** (`TabLayoutMediator`), allowing users to switch between settings categories either by swiping horizontally anywhere on the page surface or by tapping/focusing the pill tabs.
  - Built custom borderless Material 3 preference components (`m3_preference_item.xml`, `m3_preference_row_bg.xml`) with zero list dividers (`android:listDivider="@null"`) and zero card stroke lines:
    - **`M3SwitchPreference`:** Uses `MaterialSwitch` (`m3_preference_widget_switch.xml`) with a fixed `24dp` checkmark/cross thumb icon (`m3_switch_thumb_icon.xml`) and `cachedView` reuse to eliminate layout inflation and animation stutter during scrolling.
    - **`M3ListPreference`:** Displays the active value in a tonal pill badge (`m3_value_badge_bg.xml`) and opens a custom Material 3 single-choice dialog (`m3_dialog_single_choice_item.xml`) that highlights the currently selected option with a `MaterialRadioButton`, tonal container fill (`colorSecondaryContainer`), and trailing check icon (`ic_m3_check.xml`).
    - **`SeekBarPreference` & `ConfirmDeleteOscPreference`:** Migrated to `MaterialAlertDialogBuilder` with a custom M3 slider dialog (`m3_dialog_slider.xml`), live value badge updates, and `cachedView` reuse.
  - Removed the `android:dependency="checkbox_show_onscreen_controls"` lock from On-Screen Controls sub-settings (`checkbox_vibrate_osc`, `checkbox_only_show_L3R3`, `checkbox_show_guide_button`, `seekbar_osc_opacity`) so they remain freely configurable even when always-on OSC is disabled (such as when toggling OSC mid-stream via the floating menu), added uniform disabled-row opacity (`0.42f`) for dependent preferences, and added missing Turkish translations (`title_show_guide_button`, `summary_show_guide_button`).
- **Feat (Adaptive Context Menus, Add Computer Screen & M3 Dialogs):**
  - Created `M3MenuHelper` (`m3_menu_sheet.xml`, `m3_menu_row.xml`) to replace legacy context menus in `PcView` and `AppView` with an **M3 Modal Bottom Sheet** (`BottomSheetDialog`) on touch devices and a **Centered Material 3 Dialog** on TV / D-pad setups, featuring header status badges, semantic icons (`ic_m3_*`), primary action pills, and destructive action styling (`colorErrorContainer`).
  - Redesigned `AddComputerManually` (`activity_add_computer_manually.xml`) with a Material 3 top bar, outlined `TextInputLayout` / `TextInputEditText` address field, and full-width filled `MaterialButton`.
  - Migrated `Dialog` and `SpinnerDialog` (`m3_dialog_spinner.xml`) to `MaterialAlertDialogBuilder` and Material 3 `CircularProgressIndicator`.
- **Feat (In-Stream Floating Menu, HUD Overlays & Sensor-Driven Landscape Orientation):**
  - Redesigned the in-game Attect floating ball and overflow menu (`game_overflow_menu.xml`, `m3_float_button_bg.xml`, `m3_overflow_chip_bg.xml`, `m3_overflow_primary_chip_bg.xml`) and streaming performance/notification HUD overlays (`activity_game.xml`, `m3_perf_overlay_bg.xml`) with Material 3 dark glassmorphic pill surfaces.
  - **Sensor-Driven Landscape / Reverse-Landscape Switching (`checkbox_sensor_landscape`):** Updated `Game.setPreferredOrientationForCurrentDisplay()` to use `ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE` (enabled by default and configurable in `StreamSettings` under Basic Settings), enabling automatic real-time switching between normal landscape and reverse landscape via the device's physical orientation sensor while connecting and streaming—even when Android's system auto-rotate setting is turned off.
- **Chore (`.gitignore`)** (`9ce823fc`):
  - Added Android `.nomedia` tag to `.gitignore`.

---

## [v1.1.0-zenith] - 2026-10-20

### 🆕 Moonlight Zenith Improvements & Fixes
- **Fix (Turkish `ç` / `Ç` & Punctuation Mapping on Windows Hosts)** (`fc413b0e`, `38725e9b`):
  - Fixed a long-standing issue where `ç` and `Ç` would not type on Windows hosts (Sunshine) when the Turkish (`tr_TR`) keyboard layout was selected.
  - Corrected the `HostKeyboardLayoutTranslator` virtual key mapping for `ç`/`Ç` from `VK_OEM_5` (`0xDC`) to `VK_OEM_PERIOD` (`0xBE`, matching US English scancode `0x34` -> Turkish Q `ç`), and aligned `,`/`;` (`0xDC`) and `"`/`é` (`0xC0`).
  - Swallowed synthetic `KEYCODE_ALT_LEFT` / `KEYCODE_ALT_RIGHT` events generated by Android's `Virtual.kcm` (`Alt+C` / `Shift+Alt+C`) on software keyboards (such as Gboard and Hacker's Keyboard) before they reach the host PC, preventing Windows from interpreting them as `Alt` shortcuts or activating the window menu bar (`SC_KEYMENU`).

### 🔄 Upstream Synchronization up to **v12.2** (`97042bc7`, `b48494cb`) while preserving all Zenith features:
- **Android 15, 16 & 16.1 Keyboard Input:**
  - Added support for Android 16.1 native keyboard capture (`ddb674a9`).
  - Added support for newer keycodes introduced in Android 15 and Android 16 (`8974dcda`).
  - Fixed missing `Shift` modifier for the semantic `KEYCODE_PLUS` (`+`) key (`b9c5eddd`).
- **Video Decoding & Latency Optimizations:**
  - Disabled producer throttling on the video surface to reduce frame pacing latency (`6d4c64a5`).
  - Disabled H.264 bitstream constraint and `level_idc` modifications on Android 8.0 (Oreo) and later (`68adf9ec`).
- **Controller & Haptics Improvements:**
  - Fixed controller rumble not working due to a deprecated vibrator API call (`3c6a0d12`).
  - Fixed crashes and ANRs in controller LED handling (`abde6021`).
  - Added Xbox Series S/X controllers (`280454fd`) and 8BitDo controllers (`583f662a`) to the built-in Xbox One USB driver.
  - Synced SDL joystick controller database with upstream (`c2e224eb`).
  - Updated `UiHelper` to avoid failing on Meta Quest devices (`0711e236`).
- **Core Native Libraries & Toolchain Upgrades:**
  - Updated `moonlight-common-c` (`0dc4c4fe`), `libopus` to `1.6.1`, and `OpenSSL` to `4.0.2` (`31b70030`).
  - Updated `compileSdk` to `37`, `targetSdk` to `36` (`4b2221d3`, `9d8b073c`), NDK to `r29` (`1fa0e2a0`), AGP to `9.4.0` (`801dba1b`), Java compatibility to `JDK 17` (`9221a0ca`), and OkHttp to `5.5` (`98c12beb`).
  - Updated jMDNS and BouncyCastle dependencies (`b3a7e32a`) and enabled core library desugaring to fix mDNS host discovery on older Android versions (`4eb24a8d`).
  - Removed obsolete code paths for `< API 21` (`3df0103a`) and resolved Lint warnings (`ad861490`, `8d720748`, `5c0c2390`, `578f38f6`, `3f114ac7`).
- **Translations (Weblate)** (`4dc95b56`, `b55b4b6d`, `cc788e44`..`03bdf30d`):
  - Added new language entries and updated localization strings across Turkish, German, French, Spanish, Italian, Japanese, Korean, Russian, Ukrainian, Dutch, Portuguese (Standard & Brazil), Bulgarian, Hungarian, Indonesian, Latvian, Norwegian Bokmål, Tamil, and Esperanto.

---

## [v1.0.14-zenith] - 2026-06-15
- **Fix (On-Screen Controller Hotplug):** Fixed a bug where toggling the On-Screen Gamepad from the Attect menu would not work if the user had the Gamepad disabled in the Moonlight settings. The application now properly sends a Controller Arrival (Hotplug) event to the host PC when the gamepad is toggled dynamically mid-stream.

## [v1.0.13-zenith] - 2026-06-14
- **Fix (TouchPad Context Switch):** Fixed a critical bug where toggling "TouchPad Mode" from the floating menu mid-stream would not correctly switch the touch tracking mode, resolving the offset bug for users who did not have Absolute Mouse Mode enabled.

## [v1.0.12-zenith] - 2026-06-14
- **Fix (TouchPad Offset with Absolute Mouse Mode):** Refactored touch input coordinates to enforce offset adjustments correctly in `AbsoluteTouchContext` to fix the issue where TouchPad mode would jump to the right side of the screen when `absoluteMouseMode` was enabled.

## [v1.0.11-zenith] - 2026-06-14
- **Fix (Coordinate Precision):** Updated the touch handler to accumulate unreported sub-pixel fractional values for movement so that slow, precise cursor movements aren't lost in translation when rounding.

## [v1.0.10-zenith] - 2026-06-14
- **Fix (TouchPad Mode Precision):** Addressed a bug where TouchPad mouse coordinates were jumping erratically because relative movement was calculated using raw coordinates instead of scaled floating-point values.

## [v1.0.9-zenith] - 2026-06-14
- **Fix (Missing Material Library):** Re-added the missing `com.google.android.material:material:1.10.0` dependency that caused the app to crash on launch due to missing themes.
- **Native Touch Mode (Long-Press to Right-Click):** Added configurable long-press right-click support (300ms, 500ms, 800ms, 1000ms) in Native Touch mode.

## [v1.0.8-zenith] - 2026-06-14
- **Fixed `zenith.zenith` Package Name Bug:** Restored the base `applicationId` to `com.limelight.zenith` (and `com.limelight.root.zenith` for rooted devices).

## [v1.0.7-zenith] - 2026-06-13
- **Corrected Application IDs:** Updated internal `applicationId` to match Moonlight Zenith's identity.

## [v1.0.6-zenith] - 2026-06-13
- **Perfected Horizontal Symmetry & Fixed L3/D-PAD Overlap:** Shifted left and right on-screen control clusters inward and gave `L3` dedicated space in the bottom-left outer corner.

## [v1.0.5-zenith] - 2026-06-13
- **OSC Grid Coordinate Hotfix:** Rebuilt On-Screen Gamepad positioning logic to target the `0-72` vertical scale grid accurately.

## [v1.0.4-zenith] - 2026-06-13
- **OSC Layout Overhaul:** Refined analog stick, D-PAD, face button, and utility button sizes and margins.

## [v1.0.3-zenith] - 2026-06-13
- **Fixed On-Screen Gamepad Layout (L3/R3) & Production Keystore Migration:** Placed L3/R3 back into safe zones on wide-aspect ratio devices and migrated to a production keystore via `local.properties`.

## [v1.0.2-zenith] - 2026-06-13
- **Removed Enhanced Multi-Touch Subsystem:** Reverted experimental multi-touch subsystem in favor of stable touch handling.

## [v1.0.1-zenith] - 2026-06-13
- **OSC Layout Orientation Bug Fix:** Fixed oversized and shifted On-Screen Controller buttons when layout dimensions were requested before landscape rotation completed.

## [v1.0.0-zenith] - 2026-06-13
- **Initial Moonlight Zenith Release:** Added Host PC Keyboard Layout Selector (`tr_TR`, `de_DE`, `fr_FR`, `es_ES`, `it_IT`, `auto`), hardware-level Virtual-Key (`VK_`) translation, L3/R3 on-screen controls, Attect floating menu integration, dynamic Git versioning, and Zenith rebranding.
