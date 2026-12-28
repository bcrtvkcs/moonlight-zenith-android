# Moonlight Zenith

**Moonlight Zenith** is a modernized fork of [Moonlight Android](https://github.com/moonlight-stream/moonlight-android) featuring **Liquid Glass** and **Material You** interfaces, customizable tinted backgrounds, a floating bottom navigation bar, flexible Client/Host audio routing, multi-language & smart keyboard input, in-stream quick actions, and sensor-driven landscape rotation.

## 📸 Screenshots

### 🫧 Liquid Glass UI

| PCs | Apps & Context Sheet | Settings |
| :---: | :---: | :---: |
| ![PCs](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20261125-032740_Moonlight%20Zenith.png) | ![Apps & Context Sheet](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20261125-032756_Moonlight%20Zenith.png) | ![Settings](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20261125-032746_Moonlight%20Zenith.png) |

| Desktop View + Attect Menu |
| :---: |
| ![Desktop View & Attect Menu](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20261125-032846_Moonlight%20Zenith.png) |

### 🎨 Material You Expressive UI

| PCs | Apps & Context Sheet | Settings |
| :---: | :---: | :---: |
| ![PCs](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20260613-224102_MoonlightZenith.png) | ![Apps & Context Sheet](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20260613-224037_MoonlightZenith.png) | ![Settings](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20260613-224054_MoonlightZenith.png) |

| Desktop View | Attect Menu |
| :---: | :---: |
| ![Desktop View](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20260613-224124_MoonlightZenith.png) | ![Attect Menu](https://raw.githubusercontent.com/bcrtvkcs/moonlight-zenith-android/refs/heads/master/screenshots/Screenshot_20260613-224131_MoonlightZenith.png) |

## ✨ Features

### 🫧 Liquid Glass UI
- **Real-Time Refractive Glass**: Switch between **Material You Expressive** and **Liquid Glass** (powered by [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)) across all screens, menus, dialogs, switches, sliders, and the in-stream quick menu.
- **Presets, 8 Live Controls & Preview**: Pick from **Frosted**, **Clear**, or **Tinted** presets, or fine-tune blur, refraction strength & height, chromatic aberration, 3D depth, surface opacity, edge highlight, and vibrancy with a live draggable preview.
- **Optimized Per-Frame GPU Performance**: Eliminates stacked double-blur passes across top bars, dialogs, idle switches, and cards; pre-computes custom background blur once into a static cached image for zero per-frame background blur overhead.
- **Zero Gameplay Overhead**: The in-stream floating button uses a lightweight static glass look while streaming, and opening the Liquid Glass quick menu keeps the game stream behind it completely sharp and unblurred.

### 🎨 Material You Expressive UI
- **Material You Expressive** and **Zenith Indigo** themes with an independent **Pure Black (AMOLED)** toggle that works with either theme.
- **Soft Indigo App Icon** and clean symmetric PC & App grids with automatic cover art centering.

### 🖼️ Custom Background & Phone Wallpaper
- Use the **Theme Default**, pick a **Custom Image** (local gallery or Google Photos), or show your **Phone Wallpaper** directly behind the interface.
- Customize **color tint** (9 options), **tint intensity**, and **static pre-blurred background blur** in both Material You and Liquid Glass modes.

### 🗂️ Tabbed or Floating Bottom Settings
- **7 Swipeable Categories**: Video, Audio, Gamepad, Input & Keyboard, On-Screen Controls, UI, and Advanced.
- Switch live between classic **Tabbed** navigation and a **Floating Bottom Bar** with smooth press-and-drag tab scrubbing.

### 🔊 Flexible Audio Output
- Independently toggle **This device (Client)** and **PC (Host)** audio to route sound to **Client only**, **Host only**, **Both simultaneously**, or **None (Muted)**—without claiming system audio focus when Client audio is off.
- Switch **Client audio** instantaneously mid-stream with zero interruption via the in-stream quick menu, or switch **Host audio** with an automatic ~1-second fast `/resume` without closing the running app.

### 🎮 In-Stream Quick Menu, Rotation & Touch
- **Floating Quick Menu (Attect)**: One-tap access to `ESC`, `WIN`, `Alt+F4`, Task Manager, Copy/Cut/Paste, Show Desktop, Task View, Nvidia Overlay, On-Screen Gamepad toggle, Touch/TouchPad switching, and keyboard toggle—plus live, persisted in-stream controls for **Audio Output**, **Smart Keyboard**, **Remote Mouse Mode**, and **Host Keyboard Layout**.
- **Sensor-Driven Landscape Rotation**: Automatically flips between normal and reverse landscape while streaming, even when system auto-rotate is disabled.
- **Touch, Mouse Speed & On-Screen Controls**: True 1:1 on-screen TouchPad cursor tracking with independent `0.2x`–`3.0x` mouse speed sliders for touchscreen trackpad, physical mice/touchpads, and gamepad mouse emulation, configurable long-press right-click (`300ms`–`1000ms`), dedicated `L3`/`R3` buttons, and live mid-stream gamepad hotplugging.

### ⌨️ Multi-Language & Smart Keyboard
- **Host PC Keyboard Layouts**: **Auto**, **English (US QWERTY)**, **Turkish**, **German**, **French**, **Spanish**, and **Italian**—with accurate regional letters, quotes, punctuation, dead-key-safe UTF-8 handling, and AltGr symbols without triggering unintended Windows `Alt` shortcuts.
- **Smart Keyboard Mode & Universal Shortcuts**: Incremental `O(change)` shadow buffer supporting **100,000+ characters** with Binder-safe IPC windowing, paced FIFO host packet dispatch (zero dropped packets or stuck modifiers on large pastes), full emoji/4-byte UTF-8 support, and full `Ctrl`/`Alt`/`Shift`/`Win` shortcut compatibility across Gboard, NextBoard, Unexpected Keyboard, Hacker's Keyboard, and other IMEs.

### 🌍 29 Languages
- Localized across **29 languages** including English, Turkish, German, French, Spanish, Italian, Chinese, Japanese, Korean, Russian, Ukrainian, Polish, Portuguese, Dutch, and more.

---

## 🙏 Credits
- Enhanced and modernized by me in collaboration with [Google Antigravity](https://antigravity.google).
- Based on the open-source work of the original [Moonlight Android](https://github.com/moonlight-stream/moonlight-android) team.
- Special thanks to:
  - [Kyant0 / AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) for the Liquid Glass backdrop engine.
  - [athlan20](https://github.com/athlan20/moonlight-android-L3R3) for L3/R3 button support.
  - [Attect](https://github.com/Attect/moonlight-android-Attect) for the in-stream floating menu and touch contributions.
- Thanks to the [Sunshine](https://github.com/LizardByte/Sunshine) project for enabling this ecosystem.
