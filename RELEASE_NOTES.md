# Release Notes

## Thyme108 RAW — v1.0.0-beta · Pre-release (Beta)

**Thyme108 RAW is the first open-source beta of Thyme108 Compose**, a native Android camera that keeps the clean-room Jetpack Compose Material 3 Expressive UI and replaces the legacy browser layer with a direct Camera2 and JNI imaging stack. It is built for one device only: **Xiaomi Mi 10S (`thyme`, S5KHMX)**.

This is a **Pre-release (Beta)**, not a stable or general-phone release. It is the first public open-source version, so there is no earlier public API to migrate from.

## Features

- **Native camera foundation** — `a1847a4` ported the Camera2 engine to `app.camprobe`, made the closed-source-free JNI sources buildable into `libthyme_sof3.so`, and connected the engine through `CameraBridge` to a live Compose preview.
- **Compose M3E camera interface** — `8363cb1` delivered the native Material 3 Expressive main camera UI, camera controls, overlays and the launcher artwork.
- **Two-page settings and Pro controls** — `16ef36a` added native Compose camera and professional-control settings pages and closed the Phase 3.5 polish items.
- **Cold-start splash and slow motion** — `fc4c8d2` completed the Phase 4.5 splash sequence and M3E slow-motion behavior, together with Phase 4 fixes.
- **Motion controls and immersive polish** — `33aeb66` added persisted motion style and speed settings, an edge-to-edge presentation, and the v0.5.0 interface and visual polish pass.
- **True RAW statistics and capture feedback** — `1995b92` surfaced real Bayer RAW measurements (including highlight/zero diagnostics in a 64-bin analysis) and added animated capture feedback, with further visual polish.
- **Performance and clarity pass** — `403dfa0` rebuilt hot UI paths so idle animation, histogram work and RAW-stat reads do less repeated work, and clarified the optional backlight feature in v0.5.2.
- **Flat shutter ring, four-way seats and smoother level** — `77daf2a` shipped a flat Canvas capture arc, measured four-way placement for capture status and RAW-stat feedback, and a smoother 60 Hz electronic-level pipeline.
- **Native Quick Review** — `2d0d705` added the native Compose Quick Review experience and v0.5.4 polish, including more precise splash landing geometry and the landing shimmer hand-off.
- **Tight rim glow and Quick Review morph** — `a350fbb` added the two-layer rim glow around the shutter, adjusted the RAW reading layout for the 270° orientation, and animated Quick Review from the real thumbnail rectangle to full screen.
- **Tri-state output and consented Root tools** — `889be76` added `dng_only`, `dng_jpeg` and `jpeg_only` output with legacy-setting migration and preset support, serialized preview-layer readbacks on the UI thread to remove the deferred-layer race, and put Root activation behind explicit consent, background checks and rollback.

## Fixes

- **Closer visual alignment with the M3E design** — `9391428` corrected the Compose main camera UI across the controls, parameter rulers, overlays and tonal palette to align closely with the v0.9.36 M3E design.
- **Viewfinder and preview hotfix** — `f53e051` fixed v0.4.2 viewfinder transparency, added a preview alpha fallback, and corrected `min_shutter` truncation.
- **Reading-view placement** — `95ab135` fixed capture-status seat pixel conversion and re-seated the WAVEFORM and RAW cards for the reading view.
- **RAW panel clipping** — `b2a4574` fixed RAW-panel rendering by clipping and scaling its content during the container transform.
- **Hardware-core fixes** — `d08d243` delivered the v0.5.6 batch: a real gyroscope handshake warning, lease-safe 3.33× manual-focus loupe snapshots, explicit flash-mode requests for preview/still/torch, and corrected flash and metering cycling.
- **Overlay polish** — `45af667` refined v0.5.7 overlays: corrected the three-style metering reticle, placed the hyperfocal diamond inside the depth-of-field legend, clipped gesture overlays to the viewfinder, and separated transient mode hints from real capture progress/outcomes.
- **Drawer and overlay polish** — `6fc8ab6` fixed the coloured overlay being erased when the UI tick outran the preview sequence, kept grid cycles and hints committed together, and refined paged-drawer, AEB presentation and false-colour legend/reading-view behavior for v0.5.8.

## Release packaging and performance

The user-visible release-engineering chore `0d78cad` prepares **`v1.0.0-beta` / versionCode 18** and is described here outside the conventional feature count. It enables R8 code shrinking and resource shrinking, adds the native/reflection keep rules, compiles DEBUG-only bridge, overlay, Root-test, SOF3-failure and MCP hooks out of Release, and replaces blanket cleartext permission with a loopback-only network security configuration. The dynamic splash drawable is pinned by `keep.xml` so resource shrinking cannot remove it.

Phase 5A validation of this release measured the R8 APK at **3,847,944 bytes (3.85 MB)** versus **68,624,058 bytes (68.6 MB)** for the same-round Debug build: **64,776,114 bytes smaller, a 94.39% reduction**. In a 30-second idle Release observation, single-core-normalized CPU was **84.3%**, janky frames **5.51%**, p95 **16 ms**, and average delivered frame rate **49.60 FPS**, versus **98.47% / 11.37% / 20 ms / 43.44 FPS** in the archived Debug v0.5.6 run. This is an observed comparison, not a same-commit controlled A/B, and the Release run started hotter.

## Release assets

| Release asset | Where it lives | What you are getting |
|---|---|---|
| **Demo video** | GitHub Releases page — **not committed to Git** | `Thyme108-RAW-v1.0.0-beta-demo.mp4`, a 1080×2340 scrcpy 5.2 capture of the final repaired R8 build. It requests a 60 fps ceiling but records the phone's natural variable frame rate: **about 48.5 fps on average**, not a constant 60 fps. No frames were interpolated or duplicated to claim 60 fps. |
| **R8 Release APK — QA validation artifact** | GitHub Releases only after maintainer signing, never tracked in Git | The archived Phase 5A validation build is `Thyme108-v1.0.0-beta-code18-release-testsigned.apk` (3,847,944 bytes; SHA-256 `2e059f644ef369767594d4668a546779ffa80e338af13152899ae8cee5bdee09`). It proves the R8 build and device regression, but it uses a **temporary local test signing certificate**, not a production release identity. The repository contains no private key. Before attaching an APK to a public release, the maintainer must build with their own external signing configuration and re-verify the signed artifact. |

## Beta scope and limitations

**Device support.** This beta targets only Xiaomi Mi 10S (`thyme`, S5KHMX). The DNG writer, sensor phase, calibration, vendor remosaic handoff and measured image pipeline are device-specific; other phones are not supported by this release.

**Root is optional and limited.** Root is used only for two opt-in laboratory features: briefly turning off the display backlight during exposure, and restricting charging to reduce heat. Each feature requires explicit consent and is restored when disabled or when capture ends. Root is not required for ordinary RAW capture, SOF3, Linear DNG or the rest of the camera UI.

**What was measured on this build.** The final R8 package was exercised for the complete splash, triple-state still capture with real dual-save DNG + JPEG, Quick Review at FIT and 100% regional decode, SOF3 compression, BIN 2×2 Linear DNG, DEBUG-hook isolation, and the full recorded demo. The broader interaction matrix (three output states, Root authorization and restoration, themes/motion, SAF preset round-trip, focus loupe, false colour and metering overlays) was primarily collected on the R8 candidate immediately before the splash-resource keep fix; the final package re-verified the affected splash and the critical imaging paths rather than being presented as a rerun of every earlier sub-test.

**Known verification limits.** The Release package measured **SOF3** on a real capture (final test: 96,705,103-byte DNG; 2.2459× payload reduction, about 55.47% smaller) and **BIN 2×2** (6016×4512 Linear DNG, 162,866,704 bytes). **STACK 3-frame and three-exposure HDR were not recaptured in the Release validation** because a locked tripod was not confirmed; do not read their presence in the panel as a Release acceptance claim. The video is a hand-held demonstration, not a controlled stability or image-quality benchmark.

---

**Release notes summary: 0 breaking / 11 features / 7 fixes.**
