# GD Overlay Bot v2 (Android)

Fixed and upgraded floating overlay bot & touch controller for **Geometry Dash** on Android (API 26+, no root required).

## What Was Fixed in v2
1. **Hollow Sensor Box**: Removed the `+` symbol and green fill inside the Vision sensor box so MediaProjection only reads Geometry Dash pixels—never its own overlay.
2. **Landscape Auto-Sync & Calibrated Thresholds**: Automatically detects when Geometry Dash rotates to landscape, rescales capture coordinates proportionally, lowers default spike threshold (`Sens: 72`, `THR: 16`), and shows a live **`SIG / THR`** readout on the HUD.
3. **Live Tap Verification (`TAP OK` + Blue Tap Ring)**: Shows whether Accessibility is actually active (`TAP OK` vs `NO ACC!`) and flashes a non-blocking blue ring at the tap point whenever a tap fires.
4. **New One-Tap Overlay Controls**:
   - **1-TAP**: Instant jump / tap test.
   - **2x TAP**: Rapid double-click (125 ms gap) for double-orbs and UFO jumps.
   - **HOLD**: True 1-click continuous press-and-hold (uses Android 8+ `StrokeDescription.continueStroke`) for smooth Ship, Robot, and Wave stretches—tap again to release.
   - **SPAM**: Rapid auto-tapping for UFO / fast wave spam sections.
   - **ACT selector (Vision mode)**: Choose whether Vision triggers a `1-TAP`, `2x TAP`, or `HOLD` (260 ms) when an obstacle enters the sensor box.

## Quick Setup
1. Open `GeometryDashOverlayBot` in **Android Studio**, build, and install on your phone.
2. Grant **Draw Over Other Apps** and enable **GD Overlay Bot Auto-Tapper** in Android Accessibility settings (note: Android turns Accessibility off when you reinstall an APK, so re-enable it after updating).
3. Tap **Launch Floating Overlay (Vision + Controls)** and open Geometry Dash.
4. Tap **1-TAP** inside a level first—you should see the blue ring flash and your cube jump.
5. For **Vision Auto-Jump**, drag the hollow green box 1.5–2 cube widths ahead of your cube, press **START**, and watch `SIG` vs `THR` to tune sensitivity.

## Honest Limits for Hard / Demon Levels
No external Android screen-overlay bot can automatically beat every Hard, Insane, or Demon level by itself—screen capture has ~30–60 ms latency and cannot read off-screen portals, upside-down gravity changes, or frame-perfect Demon timings. Use the overlay's **HOLD**, **2x TAP**, and **Macro** tools together with Geometry Dash's **Practice Mode** (turn off Auto-Checkpoints and drill one section at a time) to learn and master hard levels.
