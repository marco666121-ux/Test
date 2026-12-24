# GD Overlay Bot (Android)

A floating screen overlay auto-tapper bot for **Geometry Dash** on Android (no root required).

## Features
- **Floating Control Bar (`SYSTEM_ALERT_WINDOW`)**: Drag anywhere on screen, minimize to a tiny bar, or switch modes without leaving Geometry Dash.
- **Vision Auto-Jump Mode (`MediaProjection`)**: Drag the translucent green **Sensor Box** just ahead of your cube. When a spike or obstacle enters the box, it flashes red and dispatches a jump via `AccessibilityService`. Includes a live sensitivity slider, adaptive background tracking, and automatic portrait-to-landscape capture resizing.
- **Macro Record & Replay Mode**: Record custom tap/hold timing sequences (saved locally to `gd_macro_latest.json`) and replay them with press-and-hold support for cube, ship, and wave segments.

## How to Build & Install
1. Open the extracted `GeometryDashOverlayBot` folder in **Android Studio** (Jellyfish / Ladybug or newer).
2. Let Gradle sync, then connect your Android phone (Android 8.0+ / API 26+) with USB Debugging enabled and click **Run** (or **Build > Build Bundle(s) / APK(s) > Build APK(s)**).
3. Open **GD Overlay Bot** on your phone:
   - Tap **Grant Draw Over Other Apps** and allow permission.
   - Tap **Enable Accessibility Service** and turn on **GD Overlay Bot Auto-Tapper**.
   - Tap **Launch Floating Overlay Bot** and approve the screen capture prompt.
4. Open **Geometry Dash** (landscape mode):
   - **Vision Mode**: Drag the green **+** sensor box roughly 1.5–2 cube widths ahead of your icon, adjust the sensitivity slider, and tap **START**.
   - **Macro Mode**: Switch to **MACRO**, tap **REC** to record tap/hold timings on the pad (Android blocks overlays from intercepting and passing through live game touches simultaneously), then tap **START** when beginning an attempt.

## Practical Limitations
- Screen-capture vision on Android has ~30–60 ms capture + gesture latency, so Vision Mode works best on classic cube sections (e.g., Stereo Madness / Back on Track) and can be tricked by heavy flashing custom backgrounds or ship/wave portals.
- For frame-perfect Demon levels, PC or Geode-based bots that hook the game engine directly are required rather than external screen-overlay touch simulation.
