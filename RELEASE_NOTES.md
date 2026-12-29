# Release Notes

## Thyme108 RAW — v1.2.0-beta · Pre-release (Beta) · versionCode 21

**Status:** locally built, officially signed, installed on the Mi 10S with the maintainer's authorization, and passed a cold-launch/live-camera-preview smoke. Fuller hands-on review and any publication decision remain with the maintainer. This document update does not push Git, create a tag or publish a GitHub Release.

The v1.2 line is cumulative over `v1.0.0-beta`: it adds the complete v1.1 filter/LUT/JPEG-bake feature set and its three field fixes, then adds the v1.2 108MP single-channel monochrome Linear DNG as a new Compute RAW mode. The camera still targets only Xiaomi Mi 10S (`thyme`, S5KHMX).

### v1.1.0-beta — Filter Presets, LUT Library and JPEG Bake

- **Built-in film presets and strength** — `f846001` added the look engine, `vivid`, `bw_gold`, `jp_fresh` and `cinematic` alongside the preserved legacy matrices, 0–100% preview strength, and the bounded parsed-cube cache. The UI exposes **Original plus eight built-in looks**: Vivid, High-Contrast B&W, Black Gold, Warm Film, Cool Cyan Negative, Fade Matte, Japanese Fresh and Teal & Orange.
- **Private multi-`.cube` library** — `f846001` added strict UTF-8 decimal `.cube` validation (2–33³, file ≤4 MB, finite outputs in `[0,1]`, ordered domain), one-time legacy migration, atomic manifest, ID-based file names, rename, favourite, ordering, deletion and active-LUT cleanup under app-private `files/luts/`. `6c96ba3` delivered the management UI, multi-file SAF import with per-file rejection, and the third settings page **滤镜预设**; Pro now shows a compact Look summary/link.
- **Fixed-seat live thumbnail strip** — `6c96ba3` added the bottom-right filter button, expanding row of real graded thumbnails, strength slider, JPEG-bake capsule, and soft double-sided edge fade. `be8f767` replaced the unstable dissolve/timed-recycle path with one `Image` per card showing the latest immutable bitmap, GC retirement for replaced published frames, native cadence 140 ms and UI acceptance at most every 180 ms. Sampling is on-demand and stops when collapsed, paused or replaced by mono RAW.
- **JPEG-only native bake** — `f846001` added the C `-O3` in-place NV21 look bake linked into `libthyme_sof3.so`. It is opt-in, affects only `jpeg_only` or the paired JPEG of `dng_jpeg`, and works in place by 2×2 chroma blocks with up to eight threads. Real 108MP measurements: Java heap increment **5.035–8.805 MB**, native transform + JPEG encode about **2.84–4.06 s**. DNG RAW16 and IFD0 preview remain ungraded; the baked-RAW payload comparison was byte-for-byte identical to its retained RAW temp file. A bake failure falls back to the original-colour JPEG without discarding the DNG.
- **Three measured field fixes** — `be8f767` moved the landscape optical R/P readout inward to **111u**, leaving positive clearance to the raw-stack marker, loupe and gyro warning; made a real `gyroWarn` stop blocking/collapsing the filter strip (0° expanded hides only the amber warning, other poses keep it visible without overlap); and removed the thumbnail flicker/black-frame pulse. The 7.4 s real screen recording showed no black frames or brightness collapse, and crash-buffer checks found no new RenderThread fault after the fix.

### v1.2.0-beta — 108MP Monochrome Linear DNG

- **A fifth Compute RAW mode, synthesized from CFA** — `3c414fa` adds mono108 for the existing 12032×9024 GRBG RAW16 capture. It is **a single-channel monochrome Linear DNG synthesized in the linear domain from the S5KHMX Bayer CFA**, not output from a hardware monochrome sensor without CFA. The normal CFA DNG path is untouched. The 27MP/12MP BIN, STACK and HDR modes remain three-channel colour RGB16 LinearRaw outputs.
- **Streaming linear kernel** — per-site real `linearBlackR/G/B` subtraction, exact linear-domain **5×5 Malvar-He-Cutler** demosaic, CFA-aware channel selection, inverse `AsShotNeutral` gains combined with normalized optical-filter weights, `scaleK=64`, `scaledWhite=61376` and `uint16` quantization. One corrected float band, one mono `uint16` band and one row scratch give an **18,701,888-byte** native working set. RAW16 is read in overlapping 256-row bands with a two-row halo, `pread` row windows and up to eight threads; no full RAW frame sits on the Java heap.
- **Five optical filter weight sets** — Neutral `0.2126/0.7152/0.0722`, Yellow `0.42/0.55/0.03`, Orange `0.65/0.34/0.01`, Red `0.85/0.14/0.01`, Green `0.12/0.80/0.08`. The selected weight set drives both the GPU monochrome preview and the synthesized DNG; the paired JPEG and IFD0 preview are neutral grey rather than colour. Leaving mono108 restores the previous colour preview look.
- **Standards-facing single-channel DNG** — `SamplesPerPixel=1`, `BitsPerSample=16` scalar, `PhotometricInterpretation=34892 (LinearRaw)`, scalar `BlackLevel=0`, `WhiteLevel=61376`, `PlanarConfiguration=1`, Compression 1 or 7. CFA metadata, OpcodeList2, ColorMatrix, AsShotNeutral, ForwardMatrix and ProfileLook tags are absent. Orientation, crop and opted-in EXIF/Artist/Copyright/GPS metadata remain.
- **Single-component SOF3** — 1692 tiles of 256×256 single-channel 16-bit predictor-1. Against the 217,153,536-byte uncompressed payload, real files saved **33.19%** on the neutral chart and **35.98% / 35.64% / 35.88%** on colour-scene neutral / red / green. Synthesis took 2.63 s uncompressed; SOF3 synthesis+encode took 4.04–5.88 s; heap delta 3.49–10.09 MB.
- **Independent decode evidence** — Five real DNGs (neutral uncompressed chart, neutral SOF3 chart, neutral/red/green colour scene) all opened in **LibRaw 0.22.2 / rawpy 0.28.0** as `Flat`, one colour, `(9024,12032) uint16`, post-processed to `(9024,12032,1)`. **darktable 5.6.2** exported **5/5**; its RGB PNG container differs between channels by at most 1/255 from rounding. Paired JPEGs and IFD0 previews had exact `R==G==B`, max channel range 0. The unresampled 100% neutral chart crop shows no Bayer checkerboard pattern.
- **Relative filter response** — wall-normalized separate neutral/red/green captures: Red vs Neutral measured **−31.30%** on the blue-model ROI and **+14.22%** on the pink-headphone ROI; Green vs Neutral measured **+5.57%** on the blue ROI; the yellow mouse changed slightly. These are relative ROI observations on sequential frames, not certified grey-card absolute colour measurements.
- **Release-prep polish** — the DEBUG-only `V110DebugHarness` moved from main to `app/src/debug/java`, with its `BuildConfig.DEBUG` command dispatch now reflection-only in main and no ProGuard exception. Release DEX scans show zero harness/debug markers. The transient mono108 system Toast was shortened to `计算 RAW · 黑白 · 108MP`; full disclaimer text remains inside the panel and settings. Transient `PreviewHint` now follows shortest-path four-way rotation. `nativeDebugProp` remains unchanged.

### Official signed release-prep package

| Item | Value |
|---|---|
| File | `Thyme108-RAW-v1.2.0-beta.apk` (stored outside Git) |
| Size | **3,998,136 bytes** |
| SHA-256 | `f3c0744968415f64cda2160709cd191dcf3ed51a8f7fa0fbf85d2a87f6e2fa7e` |
| Application id / version | `app.thyme108.compose` · versionCode **21** · versionName **1.2.0-beta** |
| SDK | minSdk 29 · targetSdk 33 · compileSdk 37.1 |
| Signature | `apksigner verify --verbose --print-certs`: Verifies; **v3 true**, v2 false, v1 false, v3.1/v4 false; one RSA-4096 signer `CN=L1daye`; certificate SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7` |
| Alignment | `zipalign -c -P 16 -v 4` successful |
| Badging | package/version match; no `debuggable` flag |
| Release DEX isolation | One `classes.dex`; zero hits for the V110 harness, suite names, `debug.thyme`, MCP bridge/job and SOF3 debug latches. Preexisting kept JNI leaf name `nativeDebugProp` remains once. |
| Build | `clean assembleRelease --console=plain`, R8 + resource shrink + `buildThymeSof3 -O3`, official external keystore; passwords were supplied only through masked in-memory dialogs/ephemeral process environment and were never written to the repo or reports. |

### Upgrade notes and prerequisites

- **Required runtime module:** true 108MP RAW/DNG still requires KernelSU plus the author's enabled **Thyme108 B2 Proxy `v0.3-dma-sync-integrity` (versionCode 3)** module. The app itself cannot enable the RAW path. After reinstall or a signing/UID change, open KernelSU Manager, refresh the superuser entry and grant the installed app; restart the app if its process cached the old denial. Without B2, ordinary JPEG capture remains available but DNG/SOF3/LinearRaw/mono108 do not.
- **Signature migration:** the official locally signed APK cannot overwrite an installed Debug build or a QA build signed with a different temporary/test certificate. Android will reject the update. If a data wipe is acceptable, back up first: uninstalling removes app-private SharedPreferences and the multi-LUT library under `files/luts/`. Preserve those before any Debug→official install; the maintainer has not authorized automatic uninstall or data deletion.
- **Existing settings:** legacy `skip_jpeg_on_dng` maps to the tri-state output. Legacy single `files/looks/imported.cube` is copied once into the LUT library without deleting the source. Existing v1.0/v1.1 presets remain compatible; `rawMonoFilter` is optional in the backup schema and defaults to `neutral` when absent.
- **DNG expectations:** ordinary CFA DNG remains the archival RAW path. JPEG bake is optional and JPEG-only. mono108 is a derived single-channel Linear DNG, not original Bayer CFA data and not a hardware monochrome capture.

### Known limitations in this Pre-release

- Yellow and Orange mono108 filters are implemented on the same weighted path but were **not individually photographed**; Neutral, Red and Green were captured. Filter ROI figures are wall-normalized sequential-frame evidence, not certified grey-card absolute chroma.
- SOF3 and uncompressed neutral chart images were separate real captures of the same target (Pearson r 0.9997367, MAE 0.729/255), not a same-frame bit-exact codec comparison.
- The release-prep source cleanup and two UI polish edits were verified by Debug/Release compile, R8, Release DEX scans and code-path review. After explicit authorization to uninstall the Debug build, the exact official signed APK was installed on the Mi 10S and cold-launched to the live Compose camera viewfinder: `CAMERA_PREVIEW_READY` with `recoveryAttempts=0`, process alive, no recent crash-buffer match, and a real-viewfinder screenshot recorded. This was a launch smoke, not a repeat of the full four-pose or RAW capture matrix; prior v1.2 captures remain evidence for the immediately preceding source state.
- v1.1 JPEG bake was measured across warm/custom/B&W full-resolution samples and fault fallback, not every LUT/preset combination on this final package. C1–C3 preset export/import interactions were not individually re-tested after adding optional `rawMonoFilter`.
- `v1.2.0-beta` is a Pre-release for one phone/firmware/sensor. The signed package passed the local launch smoke; fuller hands-on device review and an explicit decision to push/tag/release remain with the maintainer.

---

## Historical — Thyme108 RAW v1.0.0-beta · versionCode 18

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

**Root and the required B2 module (historical note corrected).** The two user-facing laboratory switches for exposure-window backlight-off and low-temperature charging are optional, require explicit consent and restore on exit. They are separate from the required KernelSU + **Thyme108 B2 Proxy v0.3** module: without that enabled module and its superuser grant, full-resolution RAW/DNG, SOF3 and LinearRaw are unavailable. Ordinary JPEG capture and the rest of the camera UI remain usable.

**What was measured on this build.** The final R8 package was exercised for the complete splash, triple-state still capture with real dual-save DNG + JPEG, Quick Review at FIT and 100% regional decode, SOF3 compression, BIN 2×2 Linear DNG, DEBUG-hook isolation, and the full recorded demo. The broader interaction matrix (three output states, Root authorization and restoration, themes/motion, SAF preset round-trip, focus loupe, false colour and metering overlays) was primarily collected on the R8 candidate immediately before the splash-resource keep fix; the final package re-verified the affected splash and the critical imaging paths rather than being presented as a rerun of every earlier sub-test.

**Known verification limits.** The Release package measured **SOF3** on a real capture (final test: 96,705,103-byte DNG; 2.2459× payload reduction, about 55.47% smaller) and **BIN 2×2** (6016×4512 Linear DNG, 162,866,704 bytes). **STACK 3-frame and three-exposure HDR were not recaptured in the Release validation** because a locked tripod was not confirmed; do not read their presence in the panel as a Release acceptance claim. The video is a hand-held demonstration, not a controlled stability or image-quality benchmark.

---

**Release notes summary: 0 breaking / 11 features / 7 fixes.**
