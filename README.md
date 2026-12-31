# Thyme108 RAW

**A true-Bayer, 108 MP RAW camera for the Xiaomi Mi 10S — built natively with Kotlin, Jetpack Compose and Material 3 Expressive.**

<p align="center">
  <img src="docs/media/banner.png" width="100%" alt="Thyme108 RAW — dark editorial banner with the camera aperture RAW emblem, subtitle 108MP True Bayer RAW Camera · Jetpack Compose M3E and sensor/format ruler 12032×9024 · 10-bit CFA / Linear DNG · SOF3 Lossless · S5KHMX">
</p>

<p align="center">
  <a href="RELEASE_NOTES.md"><img src="https://img.shields.io/badge/version-v1.3.0--beta-E4573B?style=flat-square&amp;labelColor=151820" alt="Version v1.3.0-beta"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-C7B27D?style=flat-square&amp;labelColor=151820" alt="License GPL-3.0"></a>
  <img src="https://img.shields.io/badge/stack-Kotlin%20%2B%20Jetpack%20Compose%20M3E-8A90E8?style=flat-square&amp;labelColor=151820" alt="Stack: Kotlin + Jetpack Compose M3E">
  <img src="https://img.shields.io/badge/device-Xiaomi%20thyme%20%2F%20S5KHMX-89A8A3?style=flat-square&amp;labelColor=151820" alt="Device: Xiaomi thyme / S5KHMX">
</p>

<p align="center"><strong>English</strong> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.ja.md">日本語</a></p>

**Thyme108 RAW is an open-source native Android camera for Xiaomi Mi 10S (`thyme`, S5KHMX).** It preserves full-resolution Bayer sensor samples as real DNG raw instead of accepting only a vendor-processed JPEG as the source of truth, then adds lossless compression, calibrated metadata and optional native compute output. This **v1.3.0-beta / versionCode 22 Pre-release** adds Fuji-inspired pure-luminance organic film grain, a read-only eight-film spektrafilm spectral LUT pack and an optional Quick Review → SpektraLab DNG handoff on top of the v1.1 filter/LUT/JPEG bake and v1.2 108MP mono108 Linear DNG. It is a focused, device-specific camera app, not a universal one.

## Contents

- [Why Thyme108 RAW exists](#why-thyme108-raw-exists)
- [RAW and imaging pipeline](#raw-and-imaging-pipeline)
- [Filter presets and LUT library (v1.1.0-beta)](#filter-presets-and-lut-library-v110-beta)
- [108MP monochrome Linear DNG (v1.2.0-beta)](#108mp-monochrome-linear-dng-v120-beta)
- [Organic film grain (v1.3.0-beta)](#organic-film-grain-v130-beta)
- [SpektraLab handoff and spectral LUT pack (v1.3.0-beta)](#spektralab-handoff-and-spectral-lut-pack-v130beta)
- [Architecture](#architecture)
- [What the Beta can do](#what-the-beta-can-do)
- [Screenshot tour](#screenshot-tour)
- [Build and signing](#build-and-signing)
- [Measured Release evidence](#measured-release-evidence)
- [Device scope and Beta limits](#device-scope-and-beta-limits)
- [Security and privacy](#security-and-privacy)
- [Contributing](#contributing)
- [License and attribution](#license-and-attribution)

## Why Thyme108 RAW exists

A conventional phone camera turns sensor measurements into a finished picture before the gallery ever sees it: demosaicing, denoising, sharpening, tone mapping and compression happen inside the vendor image-signal pipeline. That output is convenient, but its final pixels are no longer a faithful record of what the sensor measured.

Thyme108 RAW takes a different route on the one device it was engineered for. It retrieves the **12032×9024, 10-bit Bayer RAW16** frames through the phone's existing 108 MP capture environment and packages the CFA plane itself in a standalone DNG 1.4 container. The photographer can then decide how to demosaic, denoise, balance colour and render the image. Thyme108 supplies the capture, compression, calibration and inspection tools; it does not pretend that a phone is a general-purpose interchangeable-lens camera.

The system is a clean-room **Kotlin + Jetpack Compose Material 3 Expressive** application over a retained Camera2 engine (`app.camprobe`). There is no embedded browser UI. Its native processing core is compiled from the C sources in this repository.

## RAW and imaging pipeline

### From sensor frame to DNG

```text
 Xiaomi Mi 10S · S5KHMX
          │  KernelSU + flashed Thyme108 B2 Proxy module (required)
          ▼
 12032 × 9024 RAW16 Bayer · actual stream phase GRBG
          │  length / integrity checks; no vendor library bundled in this repo
          ▼
 ThymeDngWriter — standalone DNG 1.4 CFA writer
   ├─ uncompressed RAW16 (Compression 1)
   └─ adaptive SOF3 lossless (Compression 7) ──failure──▶ uncompressed fallback
          │  optional calibration/profile metadata; CFA pixels are not rewritten
          ▼
 MediaStore / DCIM · DNG (+ optional paired full-resolution JPEG)
          │
          ├─ Quick Review · IFD0 preview · 100% BitmapRegionDecoder on JPEG
          ├─ optional JPEG-only path: native -O3 in-place look bake → paired/only JPEG
          │    (DNG RAW16 and IFD0 preview stay ungraded)
          └─ optional before writing: LinearRaw compute
               ├─ RGB16 → BIN 2×2 / 3×3 · STACK · HDR (27MP / 12MP colour)
               └─ mono108 → single-channel linear monochrome Linear DNG (12032×9024)
```

- **Full-resolution CFA capture.** `LegacyActivity` arms the camera at `W = 12032`, `H = 9024`. The RAW frame is a one-channel Bayer mosaic with a nominal 10-bit range packed into `uint16` words (diagnostic range `0..1023`, black pedestal `64`). The real B2 stream is empirically **GRBG**, even though the platform reports RGGB; the metadata and LinearRaw kernels follow the validated GRBG phase. The uncompressed RAW payload is **217,153,536 bytes** (`12032 × 9024 × 2`).
- **Integrity before packaging.** The RAW path is intentionally conservative: the installed B2 proxy environment must match a known vendor-library hash, the app checks the returned frame length and samples for zero-filled or incomplete data, and refuses to publish an incomplete DNG. It never writes vendor library files; `ThymeB2Bridge` talks to the already-installed environment through `su`. If that bridge is unavailable, ordinary JPEG capture can continue, but it is **not** a 108 MP DNG capture.
- **Own DNG writer.** `ThymeDngWriter` writes the TIFF/DNG structures directly with `java.io`; it does not depend on Android's `DngCreator`. Calibration, orientation, exposure metadata, optional LSC opcodes, crop and look tags are described below. The native encoder reads the raw data read-only, and the published file is handed to MediaStore as `image/x-adobe-dng`.

### Required KernelSU module — Thyme108 B2 Proxy

> **The camera app does not enable 108 MP RAW by itself.** To use the true RAW/DNG pipeline, the Xiaomi Mi 10S must already run **KernelSU** and have the author's **Thyme108 B2 Proxy** KernelSU module installed, enabled and active. This is a **required runtime component**, not an optional accessory. No root binary, module binary, vendor proxy source or key is tracked in this Git repository.

Use the module release that matches this Beta: **Thyme108 B2 Proxy `v0.3-dma-sync-integrity` (versionCode 3)**, authored by **L1daye**. Its declared description is “Runtime raw16 proxy with DMA-BUF cache invalidation and bounded whole-frame completion gate; keep mode off for daily use.”

1. On the Mi 10S, open the project's [GitHub Releases page](https://github.com/L1daye/Thyme108-RAW/releases/tag/v1.0.0-beta) and download the module asset **`Thyme108-B2-Proxy-v0.3-dma-sync-integrity.zip`**. Verify its SHA-256 against the attached `SHA256SUMS.txt`. The module is distributed only as a Release asset for the matching device/firmware; it is never committed to source.
2. In **KernelSU Manager**, install that ZIP as a module, reboot the phone, and confirm **Thyme108 B2 Proxy** is listed, enabled and active. Back up your device and understand Root/module risks first; this is a device-side change outside the app.
3. Launch Thyme108 RAW. The first true RAW capture invokes `su`; approve the superuser request for **Thyme108 Compose** in KernelSU Manager when prompted. Without that grant the app reports that B2 is unavailable and falls back to ordinary JPEG.
4. The app arms the proxy only through its guarded RAW capture bridge and restores mode `off` after work; do not leave a diagnostic `raw16` mode enabled for everyday use. If the module is missing, disabled or unsupported, the app can still build, launch, preview and take ordinary JPEG, but **DNG, SOF3 and LinearRaw cannot be obtained**.

This module requirement is separate from the two optional user-facing Root laboratory switches described below: those switches control backlight/charging only after additional per-feature consent, while the B2 module and its initial KernelSU grant are prerequisites for full-resolution RAW capture.

### Three output modes

The output selector cycles through three states. It lives both in the Camera tools drawer and in Settings; legacy `skip_jpeg_on_dng` preferences migrate to the equivalent state, and the mode is also stored in preset backups.

| Mode | What is written | What happens in the app |
|---|---|---|
| **`dng_only`** — DNG only | One standalone **single-IFD** DNG. No paired JPEG is requested. | Pure RAW-first workflow. The DNG can still use SOF3 lossless compression. Quick Review shows a professional placeholder instead of an embedded preview and disables 100%; the true RAW statistics remain available. |
| **`dng_jpeg`** — Dual save *(default)* | A **dual-IFD DNG** (IFD0 reduced same-frame preview + SubIFD0 Bayer RAW) **and a paired full-resolution JPEG** at 12032×9024. | Best of both: the DNG keeps the original CFA for processing, the independent JPEG opens quickly and provides the sharp 100% inspection source. This is the mode exercised in the final recorded dual-save capture. |
| **`jpeg_only`** — JPEG only | One 12032×9024 JPEG. | The 108 MP B2/RAW/DNG path, RAW statistics, SOF3, LSC and LinearRaw are bypassed. The UI greys DNG-only controls. Quick Review decodes the independent JPEG itself and never pretends a DNG exists. |

The final Phase 5A R8 package was checked across the state machine. Its full paused/dual path wrote a real **217,301,072-byte DNG + 23,352,067-byte paired JPEG**. Candidate-package checks covered the three modes' distinct Quick Review cards, including linked deletion of the correct gallery/private objects.

### SOF3 lossless compression

SOF3 is a native C encoder built from [`sof3_jni.c`](app/src/main/jni/sof3_jni.c), [`sof3_k2_core.h`](app/src/main/jni/sof3_k2_core.h) and the Java bridge [`ThymeSof3.java`](app/src/main/java/app/camprobe/ThymeSof3.java), and compiled together with LinearRaw into `libthyme_sof3.so`. It is an opt-in setting; uncompressed DNG remains the fallback.

- **Lossless predictor-1 tiling.** The baseline CFA DNG is divided into **47 × 36 = 1,692 tiles of 256×256 samples** (the lower edge is zero-padded where necessary). Each tile is delta-predicted, counted and encoded with its own **adaptive canonical Huffman table** over 17 difference symbols, in JPEG SOF3 predictor-1 format. The codec is designed to reproduce the original 16-bit samples, not to discard noise as a lossy JPEG would.
- **Multithreaded by tile.** A native worker pool (up to six workers on the tested phone) claims tiles atomically. Each worker reuses its own `BitWriter` and `uint16` tile scratch buffer while reading the temp RAW through a read-only `mmap`.
- **Byte stuffing is part of the format.** Every emitted `0xFF` payload byte is followed by `0x00`, so compressed entropy data cannot be mistaken for a marker. The encoder writes the final tile lengths and a header-only DNG, avoiding a second full-size raw template on the success path.
- **Failure is safe.** If native encoding fails or returns invalid metrics, the app discards the partial compressed work and writes the ordinary uncompressed DNG instead. The shipped **Release** build strips the DEBUG-only fault-injection hooks; the fallback path itself is production code.
- **Measured, not projected.** On the final R8 package, a real 108 MP SOF3 capture produced **`THYME108_1798102153248.dng` — 96,705,103 bytes**, payload **96,689,487 bytes**, threads **6**, fallback **none**. That is **2.2459× smaller payload**, saving **55.47%** versus uncompressed RAW16. Compression speed depends on sensor noise and scene content; SOF3 is an optional way to keep RAW archive sizes practical, not a guarantee of a fixed ratio for every frame.

### LinearRaw compute path

The second native pipeline is for photographers who want a lower-resolution **16-bit RGB DNG** computed directly from RAW frames on-device. It is implemented in `linear_raw_jni.c` / `ThymeLinearRaw`. The C core streams each RAW16 input in bands; Java never holds a full raw frame, and the output accumulator is explicitly released after finalisation.

| Mode | Native operation | Output | Release validation |
|---|---|---|---|
| **BIN** | Single-frame centroid-aligned Bayer binning. 2×2 uses symmetric four-phase interpolation; 3×3 uses overlap symmetric normalisation and drops the two rightmost output columns. | **2×2 → 6016×4512, 27 MP**; **3×3 → 4010×3008, 12 MP**. Chunky RGB16 Linear DNG, fixed scaling `k=64`. | **BIN 2×2 was measured on the final Release package:** 162,866,704-byte DNG, payload 162,865,152 bytes, 6016×4512, `k=64`, one frame, compute ≈1.76 s, native accumulator freed and temp files gone. BIN 3×3 is present in the panel/code but was not the Release acceptance capture. |
| **STACK** | Multi-frame static averaging at the selected bin factor. The panel offers **3 or 5 frames**; the default is 3. | RGB16 Linear DNG at the corresponding binned size. | **Not recaptured in the Release validation round.** Requires a genuinely stationary camera for a meaningful test. |
| **HDR** | Three-exposure fusion (three frames, weighted RGB16 output with highlight headroom metadata). | RGB16 Linear DNG with HDR profile metadata. | **Not recaptured in the Release validation round.** The UI entry is not evidence of a completed Release test. |

Linear DNG is a different product from the 108 MP CFA DNG: it has already been demosaiced and scaled into RGB16. It is therefore not SOF3-compressed on this path, and the panel restores to OFF for ordinary 108 MP captures. The presence of the three modes in the UI must not be read as a claim that every mode was re-photographed on the final Release build.

### Calibration, metadata and lossless marks

Thyme108 writes data that a raw developer needs to interpret the capture, and clearly separates pixel-changing work from metadata-only choices.

- **Lens shading correction (LSC), optional.** `ThymeLsc` carries the calibrated original camera0 `13×17×4` LensShadingMap as four GRBG `GainMap` opcodes in **`OpcodeList2`, exactly 3,908 bytes**. Enabling LSC writes those opcodes into the CFA DNG; the candidate R8 build confirmed `opcodeBytes=3908` together with SOF3. It is experimental, default OFF, and skipped for neutral Linear DNG output. A raw developer must understand DNG GainMap opcodes for them to take effect; the app does not bake the correction into the Bayer numbers.
- **Calibrated colour, manual white balance.** The DNG carries `ColorMatrix1` and `ColorMatrix2` derived from the S5KHMX calibration (D65 / 6504 K and Standard Light A / 2856 K). Manual white balance builds a gain model by interpolating those matrices in **mired space**, multiplies the CIE white point through them, normalises to `G=1`, and applies tint as a green↔magenta trim. It uses this owned static calibration because the tested HAL leaves the runtime sensor colour-transform characteristics unavailable. The in-app manual WB UI covers 2000–10000 K and tint −50…+50, with a multi-frame grey-card sampling option for a measured neutral; it is not a claim of a universal calibrated illuminant.
- **`DefaultUserCrop` — framing without cropping pixels.** The Pro framing control offers 4:3, 3:2, 16:9, 65:24 and 1:1. The default 4:3 writes no crop tag. Other ratios write DNG **DefaultUserCrop `0xC7B5`** as RATIONAL[4] in stored RAW coordinates. RAW, embedded preview and paired JPEG pixels stay full-size; only the recommended composition is communicated to a DNG reader.
- **`ProfileLookTable` — a look hint, not a baked filter.** With “DNG lossless Look metadata” enabled and a built-in preview Look selected, the writer adds the Adobe profile tags to root IFD0 only: `ProfileName`, `ProfileLookTableDims`, `ProfileLookTableData` and `ProfileLookTableEncoding`. The Bayer pixels are untouched; a compatible raw developer may apply the look non-destructively. It is default OFF. A user-imported `.cube` is a preview-only feature and is not embedded as DNG metadata.
- **EXIF and privacy controls are opt-in.** The optional EXIF card can add artist, copyright and GPS only when explicitly enabled and populated; all are off by default. Camera and exposure tags needed to interpret the file are handled separately from those personal fields.

### True RAW diagnostics and Quick Review

- **True 10-bit RAW statistics with deterministic sampling.** After a raw frame is acquired, `ThymeRawStats.nativeAnalyze` maps the packed RAW16 Bayer data read-only across six native workers and returns 265 values. It samples **one in sixteen 2×2 GRBG blocks** on a checker-congruence grid, reading all four physical samples of each selected block: the verified frame examined **6,786,048 of 108,576,768 samples = 6.25%**. The UI reports clipped samples (nominal **≥1023**), zero-valued samples and their longest consecutive zero run, samples below the black floor (**<64**), min/max/mean and **64-bin histograms** for R, G, B and luma. These are measurements of the acquired RAW data, not an 8-bit preview estimate; because this diagnostic is sampled, a rare isolated defect can be missed, so it is distinct from the RAW integrity gate that protects DNG publication. Animated capture feedback is separate from these final numbers.
- **Quick Review without leaving the camera.** Saving updates the thumbnail. Tapping it uses a native Compose morph from the real thumbnail bounds to full-screen review. FIT mode loads the embedded IFD0 preview for a DNG, or the independent JPEG in `jpeg_only`; tapping 100% performs a genuine **1:1 regional decode with `BitmapRegionDecoder`** on the paired/private JPEG. Dragging reveals a different crop rather than stretching a low-resolution preview. The information card changes with the output mode:
  - **Dual / RAW:** “真 10-bit RAW · 参数卡”, real RAW histogram and diagnostics plus paired-JPEG information.
  - **JPEG only:** “全分辨率 JPEG · 信息卡 / JPEG ONLY · 独立输出”, with no RAW stats or SOF3 claims.
  - **DNG only:** a single-IFD professional placeholder; 100% is disabled because there is no embedded JPEG preview, while the DNG still carries real RAW statistics.
- **Linked delete is explicit.** Deleting a capture reconfirms and removes the matching MediaStore rows plus private working copies according to the mode (DNG + JPEG + private copies, or JPEG-only row + its private full-resolution file). It does not silently delete a different side of a pair.

## Filter presets and LUT library (v1.1.0-beta)

The v1.1 series moved creative grading into a dedicated third settings page and added an optional live filter strip over the viewfinder. Preview grading is GPU-side; destructive changes happen only to an explicitly opted-in JPEG, never to DNG RAW16.

<p align="center">
  <img src="docs/media/13_live_filter_strip.png" width="300" alt="Expanded live filter strip over the viewfinder with real graded thumbnails, intensity slider and JPEG bake toggle">
  <img src="docs/media/14_settings_look_presets.png" width="300" alt="Third settings page with Original plus eight built-in film presets, strength slider and private multi-cube LUT library">
</p>

### Built-in presets and strength

- **Original plus eight calibrated film looks.** The built-in grid contains Original (`off`), Vivid, High-Contrast B&W, Black Gold, Warm Film, Cool Cyan Negative, Fade Matte, Japanese Fresh and Teal & Orange. The original four legacy matrices stay unchanged; the newer looks are restrained additions driven by one source (`ThymeLooks`).
- **0–100% strength.** The slider blends each matrix from identity to the calibrated look, or mixes original and trilinearly sampled RGB inside the AGSL shader for a custom `.cube`. Zero is exactly the original look; changes update the GPU preview and the persisted strength without rebuilding a cube texture.
- **Preview and analysis stay separate.** False-colour, waveform, histogram, ETTR, grey-card sampling and true RAW diagnostics read ungraded data. Optional **DNG lossless Look metadata** writes an analytic `ProfileLookTable` for built-in looks only; custom `.cube` files are preview/JPEG-only and do not enter DNG metadata.

### Multi-`.cube` LUT library

Custom LUTs are managed in the app-private `files/luts/` directory with an atomic `manifest.json`; IDs rather than display names name the files. Imports use the Android system document picker, including multi-select with per-file rejection. The strict parser requires UTF-8, a decimal finite `.cube`, `LUT_3D_SIZE` from **2 to 33**, a file **≤ 4 MB**, ordered DOMAIN bounds inside `[0,1]`, and outputs inside `[0,1]`. The library supports **favouriting, ordering up/down, renaming, deletion with reconfirmation and selection**. Deleting the active custom LUT immediately clears it and restores Original. Legacy single-file `files/looks/imported.cube` data migrates once without deleting the source; a bounded parsed-cube LRU keeps at most 16 tables in memory.

### Live thumbnail strip

The viewfinder keeps a **fixed bottom-right filter button in every orientation**; only its glyph and the square card contents rotate in place. Tapping expands a horizontal row of real graded thumbnails with a strength slider and a JPEG-bake capsule. A multi-stop offscreen mask produces **soft fades on both sides** plus horizontal padding instead of a hard crop. Only visible cards are rendered, off-main, from one on-demand ungraded preview snapshot; native sampling is throttled to 140 ms and the UI accepts a visible batch at most every 180 ms. Each card owns one `Image` displaying the latest accepted immutable bitmap. There is no outgoing dissolve, opacity reset or per-frame scale pulse; replaced published bitmaps retire through GC and are never recycled on a timer. Collapsed or paused state does no strip sampling. Capture/outcome hints and non-upright false-colour collapse the strip; a gyroscope warning does not lock it. When mono108 owns the preview, colour-strip sampling is disabled and taps show a RAW-controlled hint.

### JPEG-only native bake

- **Opt-in and JPEG-only.** “JPEG bake” applies the snapshot look, strength and active LUT to the full 12032×9024 NV21 frame only when writing `jpeg_only`, or the paired JPEG of `dng_jpeg`. The native C core `look_bake_jni.c` is built with **`-O3`** into the same `libthyme_sof3.so`.
- **In-place, bounded memory.** Up to eight threads partition work by 2×2 chroma blocks and rewrite disjoint Y rows and VU pairs in the caller-owned NV21 buffer. There is no full-frame ARGB bitmap and no frame-sized native scratch buffer. On-device 108MP measurements recorded Java heap increments of **5.035–8.805 MB** (about 5–9 MB), with native transform plus JPEG encode around 2.84–4.06 s; these are measurements, not a fixed performance guarantee.
- **DNG remains ungraded.** The DNG RAW16 payload and its embedded IFD0 preview are written from independent ungraded buffers. A real baked `dng_jpeg` capture matched the retained RAW16 temp file byte-for-byte and kept the embedded preview neutral while its paired JPEG carried the warm look. A bake failure falls back to the original colour JPEG; it does not discard the DNG.

The v1.1.0-beta follow-up also fixed three field findings: the landscape optical R/P readout was moved inward to 111u to clear the raw-stack marker; a real `gyroWarn` no longer blocks or collapses the filter strip; and thumbnail flicker was removed by the single-image, GC-retired publish path described above.

## 108MP monochrome Linear DNG (v1.2.0-beta)

> **This is a single-channel monochrome Linear DNG synthesized in the linear domain from the S5KHMX Bayer CFA — not an image from a hardware monochrome sensor without CFA.** The physical sensor still captures the ordinary 12032×9024 GRBG RAW16 mosaic. Mono108 is an additional fifth **Compute RAW** mode; it does not replace the normal CFA DNG path, and the 27MP / 12MP BIN, STACK and HDR modes remain three-channel colour RGB16 LinearRaw outputs.

<p align="center">
  <img src="docs/media/15_mono108_panel.png" width="300" alt="Compute RAW panel in mono108 mode showing the Neutral Yellow Orange Red Green optical filter choices and full synthesis disclaimer">
</p>

### Linear synthesis and optical-filter weights

Mono108 is single-frame and streams the original RAW16 file in overlapping **256-row bands** with a two-row interpolation halo, clamped edges, `pread` row windows and up to eight native threads. For each physical Bayer site the kernel subtracts the matching real `linearBlackR/G/B`, performs an exact linear-domain **5×5 Malvar-He-Cutler demosaic**, selects channels according to the runtime CFA (GRBG on the tested sensor), and combines them using the inverse `AsShotNeutral` gains together with normalized optical-filter weights. The result is quantized to `uint16` with `scaleK=64` and `scaledWhite=61376`. Only one corrected float band, one mono `uint16` band and one row scratch are live: the measured working set is **18,701,888 bytes**, with no full-frame float×3 or RGB accumulator and no full RAW frame on the Java heap.

| Filter | Meaning | Normalized R / G / B weights |
|---|---|---|
| `neutral` | Panchromatic Rec.709-style neutral | 0.2126 / 0.7152 / 0.0722 |
| `yellow` | Yellow optical filter | 0.42 / 0.55 / 0.03 |
| `orange` | Orange optical filter | 0.65 / 0.34 / 0.01 |
| `red` | Red dramatic dark-sky monochrome | 0.85 / 0.14 / 0.01 |
| `green` | Green portrait monochrome | 0.12 / 0.80 / 0.08 |

The active filter is shared by the GPU monochrome preview, the synthesized DNG and its neutral-grey paired JPEG / IFD0 preview. Colour filters and Look metadata do not modify this path; leaving mono108 restores the previous colour preview look.

### Container, tags and SOF3

The output is a standalone DNG 1.4 LinearRaw image at **12032×9024**:

| Property | Written value |
|---|---|
| `SamplesPerPixel` / `BitsPerSample` / `PlanarConfiguration` | **1 / 16 (scalar) / 1** |
| `PhotometricInterpretation` | **34892 (`LinearRaw`)** |
| `BlackLevel` / `WhiteLevel` | **0 / 61376**, scalar |
| Compression | **1** (uncompressed) or **7** (SOF3) |
| CFA / Bayer metadata | **Absent** |
| OpcodeList2, ColorMatrix, AsShotNeutral, ForwardMatrix, ProfileLookTable / ProfileName | **Absent** |

EXIF, Artist/Copyright/GPS when opted in, Orientation, DefaultCrop and DefaultUserCrop remain available. No Bayer LSC opcode or colour matrix is written into a mono file. SOF3 uses **1692 single-component 256×256 16-bit predictor-1 tiles** (47×36, right/bottom padded) and is lossless by codec design. Against the 217,153,536-byte uncompressed payload, real SOF3 captures wrote **145,073,481 bytes** for the neutral chart (**33.19% smaller**) and **139,012,893 / 139,761,495 / 139,244,724 bytes** for the colour scene neutral / red / green (**35.98% / 35.64% / 35.88% smaller**). Corresponding DNG files were 145,259,033 bytes for the neutral chart and 139.17–139.92 MB for the colour scene. On-device synthesis took 2.63 s for the uncompressed sample and SOF3 total synthesis+encode took 4.04–5.88 s; Java heap deltas were 3.49–10.09 MB, all with eight native threads.

### Independent decode and measured filter response

Five real captures were checked: neutral uncompressed chart, neutral SOF3 chart, and neutral / red / green SOF3 of one coloured desk scene. **LibRaw 0.22.2 via rawpy 0.28.0** identifies every file as `RawType.Flat`, `num_colors=1`, raw shape `(9024,12032) uint16`, and post-processes to `(9024,12032,1)` — truly one channel. **darktable 5.6.2** exported **5/5** samples successfully. darktable writes an RGB PNG container; its channels differ by at most 1/255 (mean range about 2.7e-5, zero pixels above 1/255), which is output rounding, not source colour. The source DNG and LibRaw plane are single-channel. Every paired JPEG and embedded IFD0 preview has exact neutral grey **R==G==B**, max channel range 0, with Orientation matching RAW.

<p align="center">
  <img src="docs/media/16_mono108_filters_compare.png" width="100%" alt="Three LibRaw-decoded mono108 outputs of the same coloured desk scene: neutral, red filter darkens the blue model, green filter preserves blue tonal separation">
</p>

The neutral, red and green frames are separate real captures, so brightness was compared after dividing each frame by its own neutral-wall ROI. Relative to neutral, the red-filter frame measured **−31.30%** on the blue model ROI, **+14.22%** on the pink headphone ROI, and the green-filter frame measured **+5.57%** on the blue ROI; the yellow mouse changed only slightly. These are relative ROI trends from a wall-normalized sequential scene, **not certified grey-card absolute colour measurements**.

<p align="center">
  <img src="docs/media/17_mono108_detail_100pct.png" width="520" alt="Unresampled 1000 by 1000 pixel centre crop of the neutral SOF3 monochrome capture showing continuous chart edges and real grain without Bayer checkerboard artifacts">
</p>

The 100% chart crop above is shown at **1000×1000 native pixels without resampling**; the documentation copy is palette-compressed to 128 grey levels for repository size. It shows continuous edges and real sensor grain, with no Bayer checkerboard pattern. The uncompressed and SOF3 neutral chart are separate captures of the same target (Pearson r 0.9997367, MAE 0.729/255), not a same-frame bit-exact codec comparison.

## Organic film grain (v1.3.0-beta)

**v1.3.0-beta / versionCode 22** adds an optional Fuji-inspired organic film grain. The third settings page (`滤镜预设`) now contains a **Film grain / 胶片颗粒** card: strength **Off / Weak / Strong**, size **Fine / Coarse**, and an independent **bake grain into JPEG** switch. The bottom-right filter-strip layout is untouched; Pro's compact Look summary appends `· 颗粒 弱/强` only while grain is on. DNG RAW16 pixels and DNG IFD0 previews stay **100% grain-free**; only JPEG outputs are baked.

- **Shared model.** Two rotated layers of non-periodic value noise with smoothstep interpolation, now calibrated to tight organic silver-halide micro-clusters. Frequencies are cells per short edge `min(w,h)`: fine **1400 / 2300**, coarse **750 / 1250**; layer weights **0.78 / 0.30**. Midtone amplitude in 8-bit luma levels is weak **5.0 (fine) / 5.2 (coarse)**, strong **11.5 (fine) / 12.0 (coarse)**. Every integer lattice corner is evaluated directly by the same float-only product hash used in `GRAIN_AGSL`: two fractional coordinate streams `fract(x*0.1031 + fract(seed*12.9898))` and `fract(y*0.1031 + fract(seed*78.233))` feed `fract((px-2.23029)*(py+2.27309)*80.61391)`. There is no lattice table, no `malloc` and no per-call scratch: grain memory is **O(1), zero heap bytes**, independent of frequency or frame size. The hash is reduced to 24 seed bits before use and mapped by the odd function `h -> 2h-1`, so the distribution is symmetric about zero with expected mean exactly zero and no large-seed float collapse. The asymmetric BT.601 Y weight is zero at black and at Y ≥ 0.90, rises smoothly over 0..0.18 and plateaus through the midtones (~0.16–0.76). A fresh 32-bit seed is drawn per shutter; the GPU preview uses fixed seed `0x108A53`.
- **Native bake.** `look_bake_jni.c` adds **mode 2**: a pure Y-plane fast path that rewrites only the first `w*h` bytes and never reads or writes U/V. Fused **mode 0/1** adds the same luminance delta after the matrix / `.cube` grade in one traversal, including mono108 neutral grayscale. It covers `jpeg_only`, the paired JPEG of `dng_jpeg`, and the mono108 paired grayscale JPEG. Structured `GRAIN_JPEG_BAKE` logs record mode, strength, size, seed, dimensions, elapsed/native/encode milliseconds, heap delta, `uvUntouched` and `dngUntouched=true`; the native `THYME_LOOK_BAKE` log records `grainStateless=1 grainAllocBytes=0`. A grain failure falls back to original-colour (or no-grain mono gray) JPEG without discarding the DNG.
- **GPU preview.** API 33+ compiles `GRAIN_AGSL` as a `RuntimeShader`; `RenderEffect.createChainEffect` applies colour first (off / ColorMatrix / `CUBE_AGSL` / mono108 grayscale) then grain. The shader uses the same product hash, frequencies, weights and amplitudes as C. API 29–32 keeps the existing colour preview and leaves grain preview off with explicit UI copy. The settings card maps internal render modes to Chinese status text: `agsl_grain_only` → 「仅颗粒实时预览」, `agsl_chain_color_grain` → 「已串联色彩与颗粒预览」, `unsupported_api_*` → 「当前系统不支持实时颗粒预览（仅 JPEG 写入）」. Histograms, waveform, false-colour, ETTR and grey-card sampling continue to read ungraded camera analysis frames (`bitmapPathUntouched=true`).
- **Persistence and presets.** New keys `grain_strength` (`off` default), `grain_size` (`fine` default) and `grain_bake_jpeg` (`false` default, independent of `look_bake_jpeg`). They are optional fields in schemaVersion=1 preset backups: old exports still import, missing fields default to off/fine/false, and new exports carry 47 fields.
- **Measured on Mi 10S (Debug v1.3.0-beta).** Native harness: **15/15** checks. Mode 2 U/V byte diff **0**; midtone delta std strong fine **4.13**, strong coarse **4.32**, dark Y=10 **0.60**, highlight Y=240 **0**; weak &lt; strong variance monotonic; same seed byte-reproducible, different seeds differ; nine stress seeds all keep std **4.30–4.32**. On a resolvable 2048-px short-edge field, autocorrelation half-length is fine **1 px** / coarse **2 px** with lag-1 **0.421 / 0.770**; exact 12032×9024 strong-coarse ROI std **4.306**, autocorrelation half-length **8 px**, lag-1 **0.982**. On 8192×6144 the final clean-install run measured mode 2 **962 ms** versus **2134 ms** for the fused matrix + same-grain path (**2.22× faster**); matrix-only reference was 917 ms. Real 108MP mode 2 native bake **1265–1355 ms** (total transform+encode **2.72–2.80 s**, Java heap delta **3.44–4.41 MB**) versus the old ddabc66 table implementation's 766–798 ms / 2.23–2.28 s; removing all lattice allocation and recomputing the stateless hash trades native time for O(1) memory, while JPEG encode time is unchanged. Real `jpeg_only` file sizes changed by **−0.17% … +3.25%** versus the primary off frame and **+0.55% … +3.99%** versus the mean of four off frames (JPEG q95; restrained, no size blow-up). With the grain shader live the preview held **29.3–30.1 fps** with `grainError` empty. Wall 100% low-pass difference energy at k8 rises monotonically weak/fine → weak/coarse → strong/fine → strong/coarse; old ddabc66's long-range cloud energy at k32/k64 is roughly halved. The settings card now shows the mapped Chinese statuses, and grain on/off plus film_warm chained preview were verified on device. **Real DNG coverage:** `dng_jpeg` (film_warm + weak/fine + both bake switches) and mono108 (neutral + strong/coarse + grain bake) were recaptured with the final build. The regular DNG RAW16 payload is byte-for-byte identical to the retained same-frame B2 raw temp (217,153,536 bytes, SHA-256 `94b2b763…6c145`); its IFD0 preview is the ungraded `yuv_fast` RGB frame (267,002 bytes). Mono108 DNG RAW16 is 217,153,536 bytes (`PhotometricInterpretation=34892`) and its IFD0 preview is the grain-free `mono_yuv_fast` neutral gray (258,001 bytes). The mono paired JPEG carries strong/coarse grain: wall low-pass std k1/k2/k4/k8 **4.63 / 3.45 / 2.23 / 1.53** versus **3.98 / 2.84 / 1.81 / 1.34** in the IFD0 preview, so the grain stayed in JPEG.

## SpektraLab handoff and spectral LUT pack (v1.3.0-beta)

### Quick Review → SpektraLab external darkroom

Quick Review adds one full-width Material 3 pill below its three existing actions: a flask icon with **「用 SpektraLab 冲洗」**. It is enabled only for a real DNG record (`dngUri` non-empty and not `jpeg_only`); a JPEG-only record shows the greyed hint **「仅 DNG 支持外部暗房冲洗」** and cannot launch anything. The manifest change is limited to `<queries><package android:name="app.spektralab" /></queries>`, keeping every permission, exported activity, FileProvider and loopback-only network-security rule unchanged.

The click builds `Intent(ACTION_VIEW)` with `setPackage("app.spektralab")`, `setDataAndType(Uri.parse(dngUri), "image/x-adobe-dng")` and `FLAG_GRANT_READ_URI_PERMISSION`. If `resolveActivity` finds no handler for the exact DNG type it retries `image/*`; `ActivityNotFoundException` and `SecurityException` are caught. If neither resolves, a themed M3 dialog says **「未安装 SpektraLab（包名 app.spektralab），安装后即可一键传送 108MP DNG 进行物理光谱显影」**. The handoff does not call `onClose`, so QuickReview back, return-to-viewfinder and linked-delete logic remain intact. On the Mi 10S with installed SpektraLab **v1.7.4t**, the real log was `SPEKTRA_LAUNCH result=launched action=android.intent.action.VIEW package=app.spektralab type=image/x-adobe-dng data=content://media/external/images/media/1000070404 flags=0x1 grantRead=true`; after the MIUI app-link confirmation SpektraLab's `MainActivity` was foreground and displayed the captured PC-desk thumbnail. Returning showed the same QuickReview record/readout; the source DNG SHA-256 was unchanged (`52663527…f4fc6a`). No third-party APK was downloaded or installed by this work.

### Read-only spektrafilm spectral pack (CC BY-SA 4.0)

The APK bundles eight deterministic `.cube` derivatives of [spektrafilm](https://github.com/andreavolpato/spektrafilm) by **Andrea Volpato**, built offline from upstream commit **`3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`** (spektrafilm 0.3.4). Upstream publishes the profiles/LUTs/direct derivatives under **CC BY-SA 4.0** in its `SPEKTRAFILM_LICENSE.txt`; that file is copied byte-for-byte to [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt) at the repository root and inside `app/src/main/assets/luts/` (SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`). [`NOTICE`](NOTICE) records the attribution, source, commit, modifications and the separation between the app's GPL-3.0 original work and this CC BY-SA 4.0 asset pack. No spektrafilm source is vendored.

| Stable built-in id | Short label | Film / process |
|---|---|---|
| `builtin_fuji_provia_100f` | Provia | Fujifilm Provia 100F reversal — direct transparency scan, **no negative paper** |
| `builtin_fuji_velvia_100` | Velvia | Fujifilm Velvia 100 reversal — direct transparency scan, **no negative paper** |
| `builtin_fuji_pro_400h` | 400H | Fujifilm Pro 400H negative → Crystal Archive Type II |
| `builtin_fuji_c200` | C200 | Fujifilm C200 negative → Crystal Archive Type II |
| `builtin_kodak_portra_400` | Portra | Kodak Portra 400 negative → Endura Premier |
| `builtin_kodak_vision3_250d` | 250D | Kodak Vision3 250D negative → Kodak Vision 2383 |
| `builtin_kodak_gold_200` | Gold | Kodak Gold 200 negative → Endura Premier |
| `builtin_kodak_vision3_500t` | 500T | Kodak Vision3 500T negative → Kodak Vision 2383 |

All eight are **25×25×25**, **display-referred sRGB input → sRGB `[0,1]` output**, `1lut`, `stops_above_midgray=3.0`, `cam16ucs` output gamut compression, with `DOMAIN_MIN 0 0 0` / `DOMAIN_MAX 1 1 1`. The upstream exporter owns sRGB CCTF decode/encode; its default encoded-SDR `auto` (4.0 stops) looked washed on standard stills, while 3.0 kept source-like mean luma and film separation. Upstream's GUI sets `io.scan_film=True` for positive profiles, but this commit's CLI builder always runs the print chain; the offline bake subclasses only that pipeline choice so reversal films scan the film directly, while negative films keep their matched paper. Numeric LUT rows are preserved verbatim from upstream; only comments/TITLE were rewritten for accurate provenance. The exact script, upstream commit, license hash and per-film metadata live in the evidence bundle; [`app/src/main/assets/luts/manifest.json`](app/src/main/assets/luts/manifest.json) is the runtime/read-only provenance record.

### Runtime integration and evidence

- **One existing pipeline, zero duplicate encoders.** `ThymeLutLibrary` loads the APK asset manifest first and exposes built-ins ahead of the untouched private `files/luts/` user library. Built-in reads use the same bounded 16-table LRU `readCubeCached`, `renderLutStripPreview`, `CUBE_AGSL` GPU preview and native `nativeBakeCube` / `nativeBakeCubeGrain` JPEG path, so 0–100% strength, fused O(1) grain and JPEG bake work without a second codec. Asset length and SHA-256 are checked on cache miss. `builtin_*` is a reserved id prefix; rename, favourite, move/reorder and delete are rejected for built-ins, while all user import/edit/reorder/delete behaviour is unchanged. Preset JSON keeps `activeLutId`: an existing `builtin_*` id restores normally, and a missing/unknown id falls back to `off` through the existing apply check.
- **Order and UI.** The expanded strip is **Original → eight ColorMatrix looks → eight spectral films → user `.cube` imports**, with short visual labels `Provia / Velvia / 400H / C200 / Portra / 250D / Gold / 500T`. `SettingsLookPage` adds a compact four-column card **「光谱胶片预设 · spektrafilm · CC BY-SA 4.0」** with the author/repository/license credit, click-to-select tiles, and read-only status; strength, grain and JPEG bake remain the normal controls below.
- **Offline tone review.** Standard sRGB inputs — synthetic ColorChecker 24, astronaut skin, outdoor architecture/sky and coffee-table desktop — were rendered through the baked cubes. Provia stayed neutral; Velvia was visibly more saturated with deeper blues than Provia; Pro 400H was cooler/greener; Portra/Gold warmed skin and golden tones; Vision3 250D was darker with a cyan-warm cinematic balance. ColorChecker had **0 true-black / 0 white clipping** for all eight and the real photos had no white clipping; Vision3's dark toe clipped some already near-black background pixels, consistent with its lower-key film response, not inversion. Review boards are in the evidence `crops/` directory.
- **Build and on-device checks.** Final `clean assembleRelease assembleDebug` succeeded with R8, `isShrinkResources=true`, `lintVitalRelease`, and `buildThymeSof3 -O3`. The unsigned pre-signing control from **`0e12df2`** was **6,169,351 bytes**, **+2,182,139 bytes (+54.7284%)** over the 8f2e189 baseline 3,987,212 bytes and below 7 MiB; the final official-signed package is **6,198,023 bytes** (see Measured Release evidence). All eight cubes plus manifest/license are packaged and byte-identical to source. The 33³ experiment was 11,431,188 raw bytes (~4.83 MB deflate), so the shipped 25³ pack (4,988,409 raw bytes; 2,154,792 compressed in the APK) preserves the budget. The signed Release DEX has **0 debug-marker hits** and 41 production markers; `libthyme_sof3.so` is byte-identical to the v1.3.0 baseline (`F40A08E6…9B6BC0`). On device, built-ins loaded **8/8**, strict parse + LRU checks passed, read-only mutation rejection passed, cache suite **24/24**, grain suite **15/15**; the LUT suite was **34/35**, the sole miss being the pre-existing `legacy_migration_entry` fixture absent from this device state (all new built-in/user-order/manifest checks passed).
- **Real 108MP proof.** Six `dng_jpeg` pairs were captured from the PC-desk viewfinder: original, Provia 100F, Pro 400H, Portra 400, Vision3 250D, and Portra 400 with **strong/coarse O(1) grain + JPEG bake**. The graded JPEGs carry the LUT; `LOOK_JPEG_BAKE` logs the selected `builtin_*` id, `dngUntouched=true`, 100% intensity and ~3.8–4.1 s transform+encode for clean spectral frames. The grained frame logged `THYME_LOOK_BAKE native mode=cube+grain … grainStrength=2 grainSize=1 grainSeed=925017780 … grainStateless=1 grainAllocBytes=0` and fused `GRAIN_JPEG_BAKE mode=1 … ok=true dngUntouched=true` (native 4612.78 ms, total 5861.17 ms, heap delta 17.974 MB). Its DNG RAW16 payload is **217,153,536 bytes**, SHA-256 **`da0c6e116fa42dd27bd446ebdb3f29d1997900f943c322c0d24b8bd3dc86c4a8`**, byte-for-byte identical to the retained same-frame B2 raw temp; its IFD0 preview stayed neutral/ungraded. In a smooth wall ROI, native-pixel high-pass residual std rose from **0.700** (clean Portra JPEG) to **0.951** (grained JPEG, **1.359×**); the paired 100×100 k4 low-pass std rose **1.312 → 1.598 (1.218×)** while the paired DNG preview stayed essentially unchanged **5.846 → 5.952 (1.018×)**. All six pairs, extracted DNG previews, 100% grain crop and analysis JSON are retained in the evidence bundle; test rows/files were removed from the phone afterward and tombstones stayed **64/64 identical**.

## Architecture

| Layer | Main paths | Responsibility |
|---|---|---|
| **Host and entry** | `app/src/main/AndroidManifest.xml`, `ComposeCameraActivity.java` | Exported portrait launcher `app.thyme108.compose`; transparent native Compose view over the Camera2 preview; Java splash views; lifecycle, gyroscope and review host. |
| **Camera engine** | `app.camprobe.LegacyActivity`, `ThymeExposureController`, `ThymeB2Bridge`, `ThymeDngWriter`, `ThymeDngMetadata`, `ThymeRawStats`, `ThymeSof3`, `ThymeLinearRaw`, `ThymeWbCalib`, `ThymeLsc` | Preview and still capture, manual/auto exposure supervision, guarded sysfs supervisors, RAW bridge, DNG packaging, calibration, native codecs and diagnostics. |
| **Stable Java contract** | `app/src/main/java/app/thyme108/compose/bridge/CameraBridge.java`, `NativeCameraBridge.java` | The 48-method pure-Java camera contract and its 193-key `poll()` snapshot compatibility surface. The Kotlin UI observes this rather than owning Camera2. |
| **Compose UI and state** | `app/src/main/kotlin/app/thyme108/compose/` (`CameraShellHost`, `bridge/CameraState`, `ui/camera`, `ui/settings`, `ui/review`, `ui/theme`) | Material 3 Expressive camera screen, parameter rulers, overlays, drawer, live filter strip, three settings pages (Camera / Pro / Filter Presets), Quick Review, six themes and motion. `CameraState` is a read-only typed view over `CameraBridge.poll()`. |
| **Native codecs and bake** | `app/src/main/jni/sof3_jni.c`, `sof3_k2_core.h`, `linear_raw_jni.c`, `look_bake_jni.c` | Built at Gradle time by `buildThymeSof3` into one `libthyme_sof3.so` with `-O3 -pthread`; SOF3 tile encoder, LinearRaw streaming bin/stack/HDR, mono108 streaming synthesis, RAW analysis and in-place NV21 look bake. No prebuilt `.so` is tracked. |
| **Debug-only acceptance** | `app/src/debug/java/app/camprobe/V110DebugHarness.java` | Compiled only into Debug; reached from `BuildConfig.DEBUG` diagnostics by reflection. Release has no compile-time reference and R8 removes the debug command path; no ProGuard exception is needed. |
| **Release guardrails** | `app/build.gradle.kts`, `app/proguard-rules.pro`, `res/raw/keep.xml`, `res/xml/network_security_config.xml` | Version, optional external signing, R8 code/resource shrinking, JNI/reflection keep rules, dynamic splash keep rule and loopback-only cleartext policy. |

Design tokens follow one system: serif `FontFamily.Serif` typography with real 400/700 weights, `tabularNums()` for changing measurements, six dark tonal palettes, and shared slow spatial/effects springs. The cold-start splash is deliberately an independent Java `View` track and does not consume the Compose motion scheme.

## What the Beta can do

**RAW is the centre of the product; the rest is a complete camera interface around it.** The table maps every major feature group to its real screenshot. A screenshot shows one genuine UI state, so it may not depict every selectable setting mentioned in the description.

| Area | Capability | See |
|---|---|---|
| **Cold-start splash** | Independent Java splash: camera-aperture `raw` emblem fades in, the italic serif `Thyme` wordmark is revealed letter by letter under a brush mask, the emblem shrinks and flies into alignment with the landed wordmark, then a restrained FlowingPlate shimmer runs while visible and resumed. Splash speed is adjustable; normal shimmer is not a DEBUG hook. | `00` |
| **Main viewfinder** | Live Camera2 preview under native Compose: top flash/metering/menu controls, viewfinder guides and reticle, RAW/WAVEFORM/level feedback, five bottom parameter slots (`WB`, `F`, `S`, `ISO`, `EV`), M/A mode, flat shutter ring with a tight two-layer halo and bottom `Thyme` signature. Parameter slots reset on double tap where applicable; EV is read-only under full manual exposure. | `01`, `05`, `06` |
| **Flash and metering** | Four flash UI modes — off, auto, single still flash, torch — cycle from the top-left glyph. Three metering modes — average, centre-weighted, spot — have distinct reticle artwork in the top-centre control. | `01` (one live state) |
| **Electronic level** | Optional dual-axis roll/pitch level driven by real device rotation sensors. Precision optical style with round dial/corner brackets or minimal horizon style; gentle colour lock near level. The final Release was exercised with live R/P readings, not injected tilt. | `01` |
| **Common tools page** | Paged drawer with settings, **six reference grids** (off, thirds, golden, diagonal, centre cross, nine-grid + cross), timed burst and AEB setup, output-mode cycle, focus peaking and overexposure zebra. Timed burst offers 3/5/10/∞ shots at 0/3/5/10/30 s intervals. AEB offers 3/5 shots at ±0.5/±1/±2 EV. The visible card is configuration; the Phase 5A final video does not claim every armed capture mode was run. | `02`, `03` |
| **Quick tools page** | Swipe or tap from Common to Quick for one-tap electronic level, MF magnifier, false-colour, waveform, SOF3 lossless, LSC correction, handshake reminder, backlight-off Root and charge-limit Root. JPEG-only automatically disables the DNG-only entries. | `04` |
| **Exposure monitoring** | Six-zone Rec.709 false-colour IRE legend whose placement follows four reading orientations, plus a live luma waveform card with 0/25/50/75/100% IRE markings. Both can share the viewfinder with the level and MF loupe. False-colour temporarily yields to zebra; focus-peaking artwork stays on top. | `01`, `05` |
| **Manual focus tools** | Dragging the `F` ruler can show a **3.33× apparent centre loupe**, taken from a lease-protected preview ROI and withdrawn shortly after release — a view aid, not a crop of the saved RAW. The full-width focus ruler estimates depth of field; at infinity the screenshot state shows the amber diamond inline with `景深 3.21m–∞ · ◆超焦距3.21m · 估CoC≈0.0083mm`. DOF is an optical estimate, not a measurement of the scene. | `05`, `06` |
| **Compute RAW panel** | In-place morph exposes OFF / BIN / STACK / HDR / **mono108**, BIN factor 2×2·27MP or 3×3·12MP, and stack frame count. The mono tab shows five optical-filter chips (Neutral / Yellow / Orange / Red / Green) and the full synthesis disclaimer. RGB BIN/STACK/HDR remain colour; mono108 is the separate single-frame single-channel path described above. | `02`, `15` |
| **Filter presets and LUT library** | Original + eight ColorMatrix looks + eight read-only spektrafilm spectral LUTs (25³, sRGB → sRGB), 0–100% strength, and the untouched private multi-`.cube` library (`files/luts/`, 2–33³, ≤4 MB) with import, favourite, reorder, rename and delete. Dedicated third settings page and Pro summary link. | `13`, `14` |
| **Live strip and JPEG bake** | Fixed bottom-right live thumbnail strip with soft double-sided fade, stable single-image publishing, strength slider and bake toggle. Optional native `-O3` in-place full-resolution bake affects JPEG only; DNG RAW16 and IFD0 preview stay ungraded. | `13` |
| **108MP monochrome Linear DNG** | Mono108 synthesizes one-channel 12032×9024 linear monochrome from the Bayer CFA using 5×5 MHC demosaic and normalized optical-filter weights. DNG `SamplesPerPixel=1`, `PhotometricInterpretation=34892`; uncompressed or single-component SOF3. Paired JPEG and IFD0 preview are exact neutral grey. | `15`, `16`, `17` |
| **Quick Review** | Native Compose overlay from real thumbnail rectangle to full screen, FIT preview, loading state, then 100% regional inspection and pan on the full-resolution JPEG. Three output-aware information cards, linked delete, and optional one-tap **用 SpektraLab 冲洗** handoff of a real DNG via `ACTION_VIEW` + `content://` + read grant; JPEG-only shows the disabled DNG-only hint. | `07`, `08`, `10`, `12` |
| **Appearance and three-page settings** | Three tabs: Camera (`相机设置`), Pro (`专业控制`) and Filter Presets (`滤镜预设`). Six dark palettes — **Iris 鸢尾, Lagoon 潮汐, Graphite 石墨, Pine 松针, Ember 赤陶, Blueprint 蓝图** — recolour the whole UI. Motion has `expressive ↔ standard` rhythm and `fast / medium / slow` speed, persisted globally; splash speed is separate. | `09`, `14` |
| **Professional controls** | Pro page includes monitor/framing, Look summary/link, calibrated WB + grey-card sampling, AWB-L, AE-L, independent metering, minimum shutter, semi-auto ETTR highlight protection, gyro handshake reminder, tripod-stability shutter, focus bracketing and Compute RAW. Look editing now lives on the dedicated third page. Implemented controls are not all individually re-accepted on the final package; see limits. | `10` |
| **Presets and SAF** | C1–C3 store named parameter presets. Pro settings can export them as strict `schemaVersion=1` JSON through the Android system document picker and import them back. Phase 5A round-tripped a real C3 after reset; imported parameters matched the exported JSON and active camera state remained unchanged. Backups are plain JSON, not signed/encrypted secrets. | `03`, `10` (entry points) |
| **Root laboratory tools** | Two opt-in switches only: **exposure-window backlight off** and **low-temperature charge limiting**. Each ON requires the themed confirmation dialog explaining purpose, exact sysfs node and recovery; cancel/failure leaves it OFF. No UI confirmation is needed to turn OFF. | `11` |
| **Gyroscope aids** | Optional handshake warning monitors `TYPE_GYROSCOPE` only while enabled and resumed, scales its angular-rate threshold to shutter time, and unregisters on pause. Separate tripod-stability shutter waits for a stable hold before firing. Phase 5A verified register → pause/unregister → resume/callbacks on the final Release. No dedicated final amber shake-warning photo was taken. | `01`, `04` (feature tiles) |

Additional viewfinder assists visible in the tools are **focus peaking** (off / MF-only / always; four colours and three sensitivities) and **overexposure zebra stripes** (90/95/98% thresholds). Zebra is explicitly an 8-bit preview highlight warning that normally trips before true RAW 1023 clipping; use the post-capture true RAW diagnostics for the final answer. Optional 2/5/10 s self-timer, volume-key shutter, haptic profiles, save-state persistence and diagnostic export live in Settings as implemented controls; they are not all showcased separately above.

## Screenshot tour

All images below are real project captures, not mockups. They are stored as **480×1040, 256-colour optimized PNGs** in [`docs/media/`](docs/media) so the documentation stays light. The banner is a separate composed 1440×460 PNG; its official RGBA cover source is preserved as [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png).

<table>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/00_splash_icon.png" width="280" alt="Final Release video frame at 0.95 seconds: the aperture RAW emblem and the first handwritten letters of Thyme on black"><br><strong>00 · Cold-start splash</strong><br>The RAW emblem and first brush-revealed strokes, decoded from the final repaired Release video at 0.95 s.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/01_home_viewfinder.png" width="280" alt="Main viewfinder over a camera test chart with waveform, RAW DNG badge, electronic level, parameter slots, shutter halo and Thyme signature"><br><strong>01 · Main viewfinder</strong><br>Live preview, waveform card, RAW mode badge, roll/pitch level, five slots and the tight shutter halo.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/02_raw_compute_panel.png" width="280" alt="RAW compute panel expanded over viewfinder showing OFF BIN STACK HDR and BIN factor choices"><br><strong>02 · Compute RAW panel</strong><br>In-place panel with OFF / BIN / STACK / HDR and 2×2·27MP / 3×3·12MP choices.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/03_drawer_common_burst.png" width="280" alt="Common tools drawer with timer choices, six grid and tool tiles, and expanded timed burst versus AEB configuration"><br><strong>03 · Common tools and burst/AEB</strong><br>Readable tiles, grid shortcut, timed burst card, AEB tab and Pro quick chips.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/04_drawer_quick.png" width="280" alt="Quick tools page with nine tiles for level, MF loupe, false colour, waveform, SOF3, LSC, handshake reminder and Root tools"><br><strong>04 · Quick tools page</strong><br>Reached by a real horizontal swipe from Common; one-tap exposure, focus and Root entries.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/05_false_color_waveform_loupe.png" width="280" alt="Viewfinder with six-zone false colour legend, waveform, 3.3 times focus loupe and electronic level"><br><strong>05 · False colour, waveform and MF loupe</strong><br>Exposure monitoring and the 3.33× focus magnifier can coexist with the level.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/06_focus_ruler_hyperfocal.png" width="280" alt="Full-width focus ruler below viewfinder showing amber depth-of-field band and hyperfocal diamond with caption"><br><strong>06 · Focus ruler and hyperfocal marker</strong><br>Amber DOF band, inline ◆ and the estimated hyperfocal / circle-of-confusion caption at the demonstrated state.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/07_quick_review_dual_raw.png" width="280" alt="Quick Review FIT card for a dual-save DNG with real RAW histogram and file information"><br><strong>07 · Quick Review · RAW card</strong><br>FIT preview from the DNG IFD0, true RAW histogram and diagnostics, paired-JPEG information.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/08_quick_review_100_zoom.png" width="280" alt="Quick Review at 100 percent showing a sharp regional crop of the lens test target and pan readout"><br><strong>08 · Quick Review · 100% inspect</strong><br>Regional BitmapRegionDecoder crop of the paired JPEG at 1:1; dragging moves the region.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/09_settings_camera_themes.png" width="280" alt="Camera settings page in Graphite theme showing six palette swatches, splash speed and global motion style and speed"><br><strong>09 · Camera settings, themes and motion</strong><br>Six theme swatches, separate splash speed, global rhythm and speed controls.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/10_settings_pro_controls.png" width="280" alt="Blueprint-themed Pro settings page showing monitor and framing, preview look cards and varied pro controls"><br><strong>10 · Pro controls in Blueprint</strong><br>Blueprint-themed Pro page: frame metadata, false colour, waveform, preview Looks and more controls below the fold.</td>
<td width="50%" align="center" valign="top"><img src="docs/media/11_root_auth_dialog.png" width="280" alt="Material dialog asking confirmation for low-temperature charge limiting with Root and listing the exact sysfs node and recovery behavior"><br><strong>11 · Root consent dialog</strong><br>Real low-temperature charge-limit confirmation: reason, exact node, recovery and system authorization warning.</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/12_output_mode_jpeg_only.png" width="280" alt="Quick Review for JPEG-only mode showing independent full-resolution JPEG information card and JPEG Only indicator"><br><strong>12 · JPEG-only Quick Review</strong><br>Independent JPEG information card; RAW, SOF3 and LSC are explicitly absent and 100% decodes this JPEG.</td>
<td width="50%" align="center" valign="top"><br><br><strong>Video · full workflow</strong><br><a href="https://github.com/L1daye/Thyme108-RAW/releases">Watch the demo from the GitHub Releases page →</a><br><br>The MP4 is a Release asset and is not committed to Git. It is a 1080×2340 scrcpy 5.2 recording of the final repaired R8 build, 89.90 s, natural variable frame rate with a 60 fps request ceiling and an average of about 48.5 fps — not a constant 60 fps.</td>
</tr>
</table>

**Screenshot provenance — exact builds.** `00_splash_icon.png` is a frame decoded from the final repaired R8 package's video (`2e059f…`, SHA-256 below), showing the restored icon after the resource-shrinker keep fix. **`01–12` were captured on the immediately preceding R8 Release candidate `26f437…`**, whose normal camera/settings/review UI is the same but whose splash icon resource had been wrongly removed by shrinking. They were not re-photographed one by one on the final package; instead the final package was independently rechecked for the repaired splash, hook isolation, SOF3, BIN 2×2 and the complete recorded dual-save/Quick Review flow. The screenshots are honestly labelled candidate-origin normal UI, never substituted with older Debug art. The optional amber gyro-warning image was not captured and is not included.

The new `13_live_filter_strip.png` and `14_settings_look_presets.png` are compressed documentation copies of real v1.1.0-beta captures (the settings screenshot itself carries the v1.1.0-beta page label). `15_mono108_panel.png` is a compressed viewfinder-only crop of the v1.2.0-beta portrait mono108 capture; the bottom system Toast region is deliberately outside this documentation crop, and the shipped v1.2.0-beta build shortens that transient Toast while retaining the full disclaimer inside the panel and settings page. `16_mono108_filters_compare.png` is resized from the real LibRaw-decoded neutral/red/green comparison, and `17_mono108_detail_100pct.png` keeps the original 1000×1000 centre crop without resampling. All five new files are palette-optimized PNGs of 107–334 KB; the original full-resolution captures and DNGs remain outside Git.

## Build and signing

### Requirements

- **JDK 17+**. The v1.2.0-beta release-prep build used **Eclipse Temurin JDK 21.0.13**. Java/Kotlin bytecode targets Java 17.
- **Android SDK** with the configured **compileSdk 37.1**, `minSdk 29`, `targetSdk 33`. Gradle resolves AndroidX/Compose dependencies online on the first build.
- **Android NDK r28+** exported as `ANDROID_NDK_HOME`. The validated local NDK was **r28.0.13004108**. The `buildThymeSof3` task invokes the NDK's `aarch64-linux-android29-clang` with `-O3 -pthread` and 16 KB page-size alignment to produce the arm64-v8a library.
- Toolchain versions are pinned: Gradle wrapper **9.6.0**, Android Gradle Plugin **9.5.3** (built-in Kotlin; do not apply the old `org.jetbrains.kotlin.android` plugin), Kotlin Compose plugin **2.5.0**, Compose BOM **2026.12.00**. See [`gradle/libs.versions.toml`](gradle/libs.versions.toml) and [`app/build.gradle.kts`](app/build.gradle.kts).
- A supported **Xiaomi Mi 10S (`thyme`, S5KHMX)** is required to exercise the imaging paths. Building the APK does not require a phone. For real 108MP RAW you also need the matching KernelSU + **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** module described above. Without that flashed module the app can compile and launch but cannot obtain the true 108MP RAW DNG described here.

### Build from source

From a checkout of this repository on Windows PowerShell:

```powershell
git clone https://github.com/L1daye/Thyme108-RAW.git
Set-Location Thyme108-RAW

# Use your own SDK/NDK locations; never commit local.properties.
$env:ANDROID_HOME = "C:\Android\Sdk"
$env:ANDROID_NDK_HOME = "C:\Android\Sdk\ndk\28.0.13004108"

# Debug: includes the Compose tooling and DEBUG-only diagnostics.
.\gradlew.bat assembleDebug --stacktrace

# Release: R8 minify + resource shrink. Without signing env it stays unsigned.
.\gradlew.bat assembleRelease --stacktrace

# Optional: install the Debug APK on a USB-connected supported phone.
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

A successful Debug build reports `BUILD SUCCESSFUL` and writes `app/build/outputs/apk/debug/app-debug.apk`; launching it shows the cold-start splash followed by the viewfinder. On stock hardware the UI can run, but true RAW capture additionally needs the device prerequisite above. The POSIX wrapper is equivalent (`./gradlew assembleDebug --stacktrace`). `buildThymeSof3` is wired automatically before debug/release JNI merge and can also be invoked as `.\gradlew.bat buildThymeSof3`. Generated native output lands under `app/build/generated/jniLibs/arm64-v8a/libthyme_sof3.so`; APKs land under `app/build/outputs/apk/`. Gradle caches, APKs, `.so` files and `local.properties` are ignored and must not be committed.

The v1.2.0-beta release-prep verification used:

```powershell
.\gradlew.bat clean assembleRelease --console=plain
```

It completed with exit code 0 with R8 minification, resource shrinking and `buildThymeSof3` active. The formally signed output is kept outside Git as described below. No hosted CI run is claimed for this Pre-release.

### Optional external signing

Plain `assembleRelease` stays unsigned when no complete signing environment is supplied. Official local release signing reads **only ephemeral process environment variables**; there are no hard-coded key paths, aliases or passwords and no tracked signing properties:

```powershell
# Placeholders only. Use a keystore stored outside the repository.
$env:THYME_KEYSTORE_PATH = "<path-to-external-release-jks>"
$env:THYME_KEYSTORE_PASS = "<store-password>"
$env:THYME_KEY_ALIAS = "<key-alias>"
$env:THYME_KEY_PASS = "<key-password>"

.\gradlew.bat clean assembleRelease --stacktrace
```

When all four variables are present, the `officialRelease` signing config is created in memory and takes precedence. The v1.2.0-beta Gradle configuration enables v2 and v3; the verified release-prep artifact was signed with the maintainer's external 4096-bit RSA certificate and checked with `apksigner verify --verbose --print-certs`. The archived QA-only `releaseTest` path remains separate and is not a production identity. Never commit keys, passwords, `local.properties`, APK/AAB files or `.so` outputs.

## Measured Release evidence

### v1.3.0-beta official signed release-prep package

The current Pre-release is **`v1.3.0-beta` / versionCode 22**, application id `app.thyme108.compose`. The official locally signed package is archived outside Git until publication is separately authorized.

| Item | Measured result |
|---|---|
| Official locally signed APK | **6,198,023 bytes**, SHA-256 `527d3f42145ea0f0844141a924c30633e356c373fed662adc99f88788438a09b`. Built from source with `clean assembleRelease`, R8 + resource shrinking + `lintVitalRelease` + NDK `-O3`, signed with the maintainer's external official keystore. |
| Unsigned pre-signing control | Commit **`0e12df2`** produced **6,169,351 bytes** before official signing, **+2,182,139 bytes (+54.7284%)** over the `8f2e189` baseline 3,987,212 bytes. The signed artifact adds a 28,672-byte signing block: **+2,210,811 bytes (+55.4475%)** over baseline; both are below 7 MiB. |
| APK signature verification | `apksigner verify --verbose --print-certs`: **Verifies**; v3 scheme **true**; v2 **false**, v1 **false**, v3.1 **false**, v4 **false**. `zipalign -c -P 16 -v 4`: successful. One signer, certificate DN `CN=L1daye`, RSA **4096-bit**, certificate SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7` (same certificate as v1.2.0-beta). |
| Package badging | `aapt2 dump badging`: package `app.thyme108.compose`, `versionCode='22'`, `versionName='1.3.0-beta'`, `minSdkVersion='29'`, `targetSdkVersion='33'`, compileSdk 37, no `debuggable` flag. The manifest retains `<queries><package android:name="app.spektralab" /></queries>`. |
| Release isolation | Single `classes.dex` (**3,203,264 bytes**, 16,469 strings); **0** hits across debug-marker set; **41** production markers including the missing-app copy and format-warning strings; `nativeDebugProp` is the only pre-existing JNI leaf and occurs exactly **once**. |
| Packaged assets and native library | All eight `assets/luts/builtin_*.cube`, `manifest.json` and `LICENSE-SPEKTRAFILM.txt` are present and byte-identical to source; licence SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`. `lib/arm64-v8a/libthyme_sof3.so` SHA-256 `f40a08e6bb30c7734a1530f5137bcd7dd7b114d71f9f90b8cf03b46f259b6bc0`, byte-identical to baseline. |
| QuickReview SpektraLab guard | Debug three-state real capture passed with SpektraLab v1.7.8gn: `bin3` + SOF3 (`compression=7`) launched directly with `spektraCompactFormat=true` and no warning; 108MP CFA + SOF3 showed the themed warning **当前格式较大 / 当前格式：108MP CFA**, **取消** produced no launch and the required readout, **仍要打开** logged `SPEKTRA_LAUNCH result=launched` and brought SpektraLab forward; `jpeg_only` reported `spektraButtonEnabled=false` and the greyed **仅 DNG 支持外部暗房冲洗** with no launch on tap. Seven new MediaStore rows and four private JPEG copies were removed. |
| Official-package cold-launch smoke | After topmost authorization to uninstall Debug, the official APK was installed; pulled device base APK SHA-256 and certificate matched the archive. Cold start logged `CAMERA_OPENED dt_ms=21`, `CAMERA_PREVIEW_READY configureMs=199 totalOpenMs=221 recoveryAttempts=0`; live viewfinder screenshot captured. `logcat -b crash` was empty with 0 project hits; Dropbox held only the pre-existing 2026-12-29 v20 historical entry. Tombstones stayed **64/64 hash-identical**, SELinux `Enforcing`. UID changed 10491 → 10492; re-grant `su` in KernelSU Manager before RAW use. |

### Historical v1.2.0-beta release-prep package

This is the preceding signed release, retained as historical measured evidence rather than the current package.

| Item | Measured result |
|---|---|
| Official locally signed APK | **3,998,136 bytes**, SHA-256 `f3c0744968415f64cda2160709cd191dcf3ed51a8f7fa0fbf85d2a87f6e2fa7e`. Built from source with `clean assembleRelease`, R8 + resource shrinking + NDK `-O3`; signed with the external official keystore. |
| APK signature verification | `apksigner verify --verbose --print-certs`: **Verifies**, v3 scheme **true**, v2 **false**, v1 **false**, v3.1/v4 false. `zipalign -c -P 16 -v 4`: successful. One signer, certificate DN `CN=L1daye`, RSA 4096-bit, certificate SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`. |
| Package badging | `aapt2 dump badging`: package `app.thyme108.compose`, `versionCode='21'`, `versionName='1.2.0-beta'`, `minSdkVersion=29`, `targetSdkVersion=33`, no `debuggable` flag. |
| Release isolation | Single `classes.dex`; R8 mapping has no `V110DebugHarness`; Release DEX scans found **0** hits for `V110DebugHarness`, `V110_DEBUG_HARNESS`, `runLutSuite`, `runNativeSuite`, `runStripDump`, `runCacheSuite`, `debug.thyme`, `ThymeMcpBridgeServer`, `ThymeMcpBridgeJob`, `consumeFailOnce`, `consumeKeepRawOnce`. The pre-existing unreferenced JNI leaf name `nativeDebugProp` remains once by keep rule and is not a debug hook. |
| v1.1 JPEG bake | Real 108MP bake measured **5.035–8.805 MB** Java heap delta and about 2.84–4.06 s native transform + JPEG encode; `dngUntouched=true`, baked DNG RAW16 temp payload matched the DNG payload byte-for-byte, IFD0 preview stayed ungraded. |
| v1.2 mono108 | Five real captures; native working set **18,701,888 bytes**; uncompressed synthesis 2.63 s, SOF3 synthesis+encode 4.04–5.88 s, heap delta 3.49–10.09 MB; SOF3 payload saving **33.19%–35.98%**. LibRaw 0.22.2 decoded all as single-channel `Flat`; darktable 5.6.2 exported 5/5. |
| v1.2 UI cleanup and launch smoke | Mono108 system Toast shortened to `计算 RAW · 黑白 · 108MP`; full CFA-synthesis disclaimer remains in panel/settings/snapshot. Transient `PreviewHint` now follows the shortest-path four-way chrome rotation. After the authorized Debug uninstall, the exact official signed APK was installed on the Mi 10S, cold-launched to the live Compose camera viewfinder, logged `CAMERA_PREVIEW_READY` (recoveryAttempts=0), and showed no recent crash-buffer match. No new physical four-pose screenshot pass was performed on this exact commit. |

### Historical v1.0.0-beta baseline

The Phase 5A acceptance below was performed on **`v1.0.0-beta` / versionCode 18**, application id `app.thyme108.compose`. It is retained as historical measured evidence, not presented as a measurement of the v1.2 package.

| Item | Measured result |
|---|---|
| Final R8 Release validation APK | **3,847,944 bytes (3.85 MB)**, SHA-256 `2e059f644ef369767594d4668a546779ffa80e338af13152899ae8cee5bdee09`; arm64 `libthyme_sof3.so` 66,392 bytes inside the APK. This is a temporary-test-signed QA artifact, kept outside Git. |
| Same-round Debug APK | 68,624,058 bytes (68.6 MB). R8 Release removes **64,776,114 bytes — 94.39% smaller**; Debug is 17.83× Release. |
| Release isolation | R8 + resource shrinking enabled. DEBUG-only bridge files/commands, overlay injection, level fake, Root-test property, SOF3 fault latches and MCP startup are compiled out. Runtime probes on the final Release confirmed they do not respond. `keep.xml` pins the dynamically loaded splash drawable. |
| Network policy | Cleartext disabled by default; only exact loopback `127.0.0.1` and `localhost` allowed, without subdomains. Debug MCP bridge is loopback-only and refuses to start in Release. |
| Final R8 SOF3 capture | DNG **96,705,103 bytes**, payload 96,689,487, **2.2459× / 55.47% saved**, threads 6, fallback none. |
| Final R8 LinearRaw capture | BIN 2×2 **6016×4512 RGB16 Linear DNG, 162,866,704 bytes**, payload 162,865,152, `k=64`, one frame, compute ≈1.76 s, accumulator freed. Only BIN 2×2 was recaptured here; STACK3/HDR were not. |
| Final R8 dual-save | Real paired capture produced a **217,301,072-byte DNG** and **23,352,067-byte JPEG**. Quick Review opened from the thumbnail, loaded 100% (1000×1241 px region) and returned to the viewfinder; Fatal/ANR zero in that recording. |
| 30-second idle Release observation | Single-core-normalised CPU **84.3%**, 1,488 frames with **82 janky (5.51%)**, p50/p90/p95/p99 **11/15/16/19 ms**, average delivered **49.60 FPS**, no completed GC lines; battery 40.0→40.0 °C. Archived Debug v0.5.6 same-script baseline: CPU 98.47%, janky 11.37%, p95 20 ms, 43.44 FPS, battery 36.2 °C. This is an observed comparison of different builds, **not a same-commit controlled A/B**; the Release run began hotter. |

Demo video: [`Thyme108-RAW-v1.0.0-beta-demo.mp4`](https://github.com/L1daye/Thyme108-RAW/releases) is hosted on the **GitHub Releases page**, not in Git. It is 1080×2340 H.264, 89.90 s, 4,364 frames, no audio track, 31.3 MB. scrcpy 5.2 was requested with `--max-fps=60`; the recorded phone output is naturally variable and averages **≈48.5 fps**, so this project does not call it constant 60 fps. No frames were interpolated or duplicated to pretend otherwise. The signed APK and the required KernelSU module are separate Release assets, not Git-tracked files.

## Device scope and Beta limits

- **One phone only.** Xiaomi Mi 10S (`thyme`, S5KHMX) is the sole target. Sensor calibration tables, GRBG phase, B2 remosaic handoff, RAW16 dimensions and root-node names are hardware-specific. `minSdk 29` is a build manifest fact, not a compatibility promise for other Android phones. The tested device ran Android 13.
- **Beta quality.** `v1.2.0-beta` is a Pre-release. APIs, file formats and settings may change before a stable release. There is no public stable release or migration guarantee.
- **RAW environment requires the flashed module.** True 108MP DNG requires KernelSU plus the enabled **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** module and a granted superuser request for the installed app UID. A fresh reinstall with a new signing certificate changes that UID, so you may need to authorize it again in KernelSU Manager. The repository contains neither a root installer nor the module binary. Without the module/grant the app falls back to ordinary JPEG; it must not be presented as raw capture on an unmodified or module-less phone.
- **Root toggles are optional and narrow.** Only two feature switches invoke Root: exposure-window backlight off and low-temperature charge limit. Both default off and require confirmation. Their safeguards are described next. This optional-pair statement does not remove the B2 prerequisite above.
- **Coverage is explicit.** The historical v1.0.0-beta coverage is listed below. For v1.2.0-beta, the five mono108 DNG captures, LibRaw/darktable decode, ROI filter response, UI four-pose screenshots, OFF/`jpeg_only` recovery and 64/64 unchanged tombstones were measured on the immediately preceding v1.2 source state. Release prep then moved the debug harness, shortened one Toast, rotated transient hints and changed signing configuration; those final source edits were verified by Debug/Release build, R8/DEX scan and code-path review. The exact official signed APK later passed an authorized install and launch/camera-preview smoke on the Mi 10S; that smoke did not repeat the full four-pose or capture matrix.
- **Not measured in Release.** STACK 3/5-frame and three-exposure HDR were not re-photographed in Release validation because a fixed tripod was not confirmed. BIN 2×2 was measured; 3×3, focus bracket, every custom LUT branch and every possible legacy preset/malicious input were not individually recertified on the final package. Optional amber gyro-warning artwork was not captured.
- **RAW computation is not a quality guarantee.** Linear DNG modes trade spatial resolution or acquisition time for different RGB16 output. They are tools, not claims that one algorithm suits every scene. Performance figures come from one warm phone/window and are not universal battery or thermal guarantees.
- **Release binaries stay outside Git.** The archived Phase 5A QA APK used a throwaway local certificate. The official-release-signed APK is built/delivered separately with the maintainer's external key and verified before publication. Signed APKs, the flashable module ZIP, and the 31 MB MP4 are not tracked; they belong to GitHub Release assets, with checksums in `SHA256SUMS.txt`.
- **Mono108 filter evidence has a boundary.** Neutral, red and green were each captured on device. Yellow and orange are implemented on the same weighted synthesis path but were **not individually photographed**. The red/green ROI figures come from separate sequential frames normalized to the wall ROI, not a certified grey card or absolute chromaticity measurement. The SOF3 and uncompressed neutral chart were also separate captures, so no same-frame bit-exact codec comparison is claimed.
- **Mono108 is not hardware monochrome.** It is single-channel linear synthesis from Bayer CFA data. The ordinary CFA DNG path is unchanged; 27MP/12MP BIN, STACK and HDR outputs remain colour RGB16 LinearRaw and are not monochrome modes.
- **Filter coverage and Pre-release status.** The v1.1 JPEG bake measurements cover real 108MP warm/custom/B&W samples and a fault-injection fallback; they do not certify every custom LUT or every legacy preset on the final v1.2 package. C1–C3 preset export/import was not individually re-exercised after adding optional `rawMonoFilter`. v1.2.0-beta remains a Pre-release: the official signed package passed launch/camera-preview smoke, while fuller hands-on device experience and any push/tag/publication remain the maintainer's decision.

## Security and privacy

- **Local-first camera.** Captures are written to the device's MediaStore/private working storage for processing and Quick Review. The project contains no analytics SDK, advertising SDK, cloud account or upload service. Optional personal EXIF (artist, copyright, GPS) is off by default and only added when explicitly enabled and populated.
- **No blanket cleartext.** [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) sets `cleartextTrafficPermitted=false` globally and permits cleartext only for exact `127.0.0.1` / `localhost`, `includeSubdomains=false`. The only HTTP-JSON bridge is a DEBUG diagnostic bound strictly to `127.0.0.1`; its startup is compiled out of Release and `start()` independently refuses non-DEBUG builds.
- **No secret or proprietary binary in Git.** Signing keys, keystores, APKs, compiled `.so`, captures and MP4 belong outside version control. The app's native library is built from checked-in C. `ThymeB2Bridge` only talks through `su` to the device's installed vendor environment after a known-hash check and never modifies vendor files. The required B2 proxy module is a separately hosted Release asset, not part of the app's Git source.
- **Root laboratory feature 1 — backlight off during exposure.** Default OFF. After the user confirms and Root probe succeeds, the app saves the original brightness and writes `0` to `/sys/class/backlight/panel0-backlight/brightness` only inside the capture/exposure window to reduce sensor dark-current/leak light and heat. It restores the original value on touch, second shutter/cancel, capture or sequence completion, background, exit, disabling or the bounded watchdog; read/write/read-back failure rolls back and leaves the switch OFF. Phase 5A real Root window read back brightness `0` and restored original `596 / 2047` after the capture.
- **Root laboratory feature 2 — low-temperature charge limiting.** Default OFF. After explicit confirmation the app saves the prior state of `/sys/class/qcom-battery/restrict_chg` (baseline `0`), verifies `su -c id`, writes `1`, and read-backs it. It remains only while enabled and in the foreground; disabling, background, screen-off, exit or watchdog restores the original value. Failure, timeout, or evidence that another program already changed the node leaves the toggle OFF with a reason. This limits charging current; it is not a 0 mA bypass. The dialog and recovery text are shown in screenshot `11`.
- **No vendor/allowlist mutation by the app.** The project's Android code never writes vendor libraries or KernelSU allowlist entries. Root for the two lab switches is checked only after consent; full RAW capture additionally depends on the separately installed B2 module and its app-specific superuser grant.

## Contributing

Issues and focused pull requests are welcome through the [target repository](https://github.com/L1daye/Thyme108-RAW). Because this Beta is tightly coupled to one sensor and vendor environment, a useful bug report includes the phone model, build fingerprint/Android version, app versionName and versionCode, whether output was DNG/dual/JPEG, exact reproduction steps, expected versus observed result and relevant logcat lines. Remove personal paths, serial numbers, capture metadata and other private information before posting logs or images.

Keep changes device-honest and reviewable: preserve the `app.camprobe` JNI-compatible names, the CameraBridge/CameraState snapshot contracts, GRBG handling, colour calibration and existing failure rollbacks unless the change explicitly justifies and tests them. Do not attach APKs, compiled native binaries, keystore files, proprietary vendor libraries, large videos or unrelated personal captures. Run the Gradle build you can (Debug at minimum; Release when changing shrinking or JNI) and describe what was tested on real hardware versus compile-only. For security-sensitive findings, avoid publishing exploitable details or private device data in a public issue first; use the repository's private reporting channel if GitHub offers one for the target repository.

## License and attribution

- **Project license:** [GNU General Public License v3.0](LICENSE) (GPL-3.0). The full license text is in [`LICENSE`](LICENSE). Source and redistribution must comply with its terms; there is no warranty for this Beta.
- **Copyright and artwork:** Copyright (C) 2026 **L1daye (@L1daye)**. The launcher foreground, adaptive icon renditions, `ic_thyme_splash.png`, official RGBA cover artwork and derived banner are project artwork published with this repository under the attribution recorded in [`NOTICE`](NOTICE). The cold-start icon is pinned by `app/src/main/res/raw/keep.xml`; the original RGBA cover source is available at [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png).
- **Third-party software:** Jetpack Compose, Material 3 / AndroidX, Kotlin and Gradle are attributed in [`NOTICE`](NOTICE) under the Apache License 2.0. They remain under their own licenses; the project's GPL notice does not replace them. No third-party source and no proprietary Xiaomi remosaic library is bundled in this Git repository. The separately hosted KernelSU module contains the device-specific runtime components needed for RAW capture and is not part of the app source.
- **spektrafilm spectral LUT pack (CC BY-SA 4.0):** The eight `app/src/main/assets/luts/builtin_*.cube` files are direct derivatives of spektrafilm profiles/LUT output by **Andrea Volpato**, source [github.com/andreavolpato/spektrafilm](https://github.com/andreavolpato/spektrafilm) at commit `3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`, licensed **Creative Commons Attribution-ShareAlike 4.0 International**. The verbatim upstream license is [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt); attribution, bake parameters and modifications are recorded in [`NOTICE`](NOTICE), the asset manifest and the third settings page. These assets remain CC BY-SA 4.0; the project's original code/artwork remains GPL-3.0.
- **Release history:** See [`RELEASE_NOTES.md`](RELEASE_NOTES.md) for the commit-traceable `v1.0.0-beta` baseline and the consolidated `v1.1.0-beta` / `v1.2.0-beta` changes, official signed APK checksum, known limits and Pre-release caveats. The [GitHub Releases page](https://github.com/L1daye/Thyme108-RAW/releases) hosts the published v1.0.0-beta snapshot, demo video and required **Thyme108 B2 Proxy v0.3** module asset; this local v1.2.0-beta prep has not been pushed, tagged or published.
