# GIF Lens — Master Design System

Generated with UI/UX Pro Max design intelligence rules and paired with native Android Jetpack Compose Liquid Glass & Spring Motion components.

## 1. Visual Direction
- **Theme**: Pitch-black GIPHY editorial canvas (`#000000`) layered with translucent dark Liquid Glass panels (`#141418` at 82% alpha) and specular top-left-to-bottom-right glass rims.
- **Accent Discipline**: Single primary action accent (`#00FF99` GIPHY Mint) reserved for the primary gesture per screen (Show Floating Button, Copy Top GIPHY Term, Next/Open CTA). Secondary accents (`#00CCFF`, `#9933FF`, `#FF6666`) are restricted to bubble border swatches and semantic alerts.
- **No Emoji Icons**: Use vector Material Icons and the custom pixel-art magnifying glass mark (`ic_giflens_logo`).

## 2. Accessibility & Touch Rules (CRITICAL)
- **Contrast**: Body text and primary controls maintain >= 4.5:1 contrast (`#FFFFFF` and `#B0B0B8` on `#000000` / `#141418`; `#000000` ink on `#00FF99` Mint buttons).
- **Touch Targets**: All interactive buttons, chips, toggles, and list rows enforce a `>= 48.dp` minimum touch target with `>= 8.dp` spacing between adjacent controls.
- **Semantic Status**: Status badges never rely on color alone; every state pairs an icon or dot with an explicit text label (`Active`, `Off`, `Ready`, `Needs Setup`).
- **Safe Areas**: All top bars, floating bottom navigation bars, and capture sheets apply `statusBarsPadding()` and `navigationBarsPadding()`.
- **Reflow**: Multi-chip rows use `FlowRow` wrapping to prevent horizontal clipping on narrow screens and large font scales.

## 3. Motion & Interaction System
- **Micro-Interactions**: `150–260ms` with critically damped or low-bounce Compose springs (`dampingRatio = 0.72f`, `stiffness = 520f`).
- **Tactile Press Feedback**: Interactive Liquid Glass buttons scale to `0.96f` on press within `< 100ms` with subtle haptic feedback.
- **Loading States**: Replace static spinners with animated diagonal shimmer skeletons during AI/GIPHY lookup.
- **Spatial Continuity**: Floating `LiquidBottomTabs` slides a spring-animated glass capsule between tabs; `HistoryTab` supports swipe-to-delete with animated coral reveal.
