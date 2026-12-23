# Thyme108 Compose

Thyme108 Compose is the clean-room Jetpack Compose (Material 3 Expressive) successor to
Thyme108's legacy embedded-browser camera UI. Phase 2 ports the Camera2 engine as 17 core Java
classes in package `app.camprobe`, builds the SOF3/LinearRaw JNI from source, and mounts a
minimal transparent Compose camera shell over the real TextureView preview via
`NativeCameraBridge implements CameraBridge`.

## Open-source goal

- Build the next Thyme108 UI on the official Android Jetpack Compose stack
  (`MaterialTheme` + `ExperimentalMaterial3ExpressiveApi`), without the legacy browser layer.
- Keep the camera engine behind a stable, pure-Java `CameraBridge` contract so the UI and the
  engine stay decoupled and independently reviewable.
- Publish a small, auditable source tree that contains only original code and
  Apache-2.0-compatible open-source dependencies (see `NOTICE`; `LICENSE` is a TODO placeholder
  awaiting the owner's choice of MIT / Apache-2.0 / GPL-3.0).

## Architecture / 架构分层

```
app/src/main
├── AndroidManifest.xml                       app.thyme108.compose · v0.2.0-compose · code 2
├── java/app/camprobe/                        17 core Camera2 Java classes (package app.camprobe)
│   └── ComposeCameraActivity.java            Phase 2 host: extends LegacyActivity, transparent ComposeView
├── jni/                                      sof3_jni.c · linear_raw_jni.c · sof3_k2_core.h
├── java/app/thyme108/compose/bridge/
│   ├── CameraBridge.java                     pure-Java contract — 48 method signatures (8 groups)
│   └── NativeCameraBridge.java               Phase 2 implementation (zero browser)
└── kotlin/app/thyme108/compose/
    ├── CameraShellHost.kt                    minimal transparent Compose camera shell (v0.2.0)
    ├── MainActivity.kt                       Phase 1 proof activity (not the launcher)
    ├── bridge/CameraState.kt                 snapshot state + fromSnapshotJson(String)
    └── ui/
        ├── DesignSystemScreen.kt             M3E design-system proof screen
        └── theme/
            ├── Color.kt                      six legacy seed palettes + variants
            ├── TonalMath.kt                  OKLCH tonal math → dark ColorScheme roles
            ├── Typography.kt                 FontFamily.Serif scale + tabularNums()
            ├── Motion.kt                     slow spatial/effects spring tokens
            └── Theme.kt                      MaterialTheme + MotionScheme.expressive()
```

Layers, top to bottom:

1. **Entry** — `app.camprobe.ComposeCameraActivity` extends the unmodified `LegacyActivity`
   engine; transparent full-screen ComposeView over the real TextureView preview.
2. **Presentation** — `CameraShellHost.kt` minimal validation chrome (top bar, live CameraState
   readout, M/A, shutter, thumbnail); Phase 1 `ui/DesignSystemScreen.kt` remains as a theme proof.
3. **Design system** — `ui/theme/`: six dark M3E ColorSchemes from the legacy seed colours
   (`iris #6750a4`, `lagoon #00696d`, `graphite #3f4750`, `pine #386a20`, `ember #b3261e`,
   `blueprint #0b57d0`), one unified `FontFamily.Serif` Typography with a `tnum` style
   extension, and `MotionScheme.expressive()` plus exported slow spring tokens.
4. **Contract** — `bridge/CameraBridge.java`: the Phase 0 Appendix A cut of the 48 method
   signatures. No Android / AndroidX / Kotlin types. `poll()` returns the 193-field snapshot JSON.
   `NativeCameraBridge implements CameraBridge` is the Phase 2 all-48 implementation.
5. **Engine** — `app.camprobe` 17 core Java classes (package preserved) + `jni/` sources
   compiled at build time to `app/build/generated/jniLibs/arm64-v8a/libthyme_sof3.so`.
6. **State** — `bridge/CameraState.kt`: light data classes for exposure, ISO, shutter, focus,
   white balance, histogram, level, raw compute, version and rotation.

## Environment requirements

- JDK 21 (17+), Gradle **9.6.0** via the checked-in wrapper (`gradle/wrapper/`)
- Android Gradle Plugin **9.5.3** (AGP 9.x built-in Kotlin — `org.jetbrains.kotlin.android` is not applied)
- Kotlin **2.5.0** via `org.jetbrains.kotlin.plugin.compose` 2.5.0 (built-in Kotlin aligns the KGP runtime to 2.5.0)
- Jetpack Compose BOM **2026.12.00** (material3 1.5.0, ui/foundation 1.13.1),
  activity-compose **1.13.1**, core-ktx **1.20.0**
- compileSdk **37** (minorApiLevel 1 = Android SDK Platform 37.1), build-tools **36.0.0**, minSdk **29**, targetSdk **33**
- Android SDK location from the `ANDROID_HOME` environment variable, or `sdk.dir` in
  `local.properties` (gitignored — never commit it).

## Build commands

```sh
./gradlew assembleDebug --stacktrace
```

On Windows:

```bat
.\gradlew.bat assembleDebug --stacktrace
```

The first build downloads the Compose/AndroidX artifacts from Google Maven and Maven Central.
Phase 1 is a build-only verification: no ADB is used, no device install is performed.

## Redistribution and compliance

- The Xiaomi closed-source remosaic library (libremosaiclib) is **not** part of this repository
  and must never be bundled or redistributed. Only an interface placeholder exists.
- No signing keystores, APKs, `.so` files, capture data or legacy Web vendor bundles belong in
  this repository. `.gitignore` blocks `local.properties`, `*.jks`, `*.keystore`, `build/`,
  `.gradle/`, `.idea/`, `*.apk`, `*.idsig`, `*.so`, `captures/` and `.DS_Store`.
- All scripts and configuration are path-neutral: use `ANDROID_HOME`, `JAVA_HOME` or
  project-relative paths. No personal absolute path is written into the repository.

## License

`LICENSE` is intentionally an unfilled TODO placeholder: the owner will pick
MIT / Apache-2.0 / GPL-3.0. `NOTICE` records the Apache-2.0 AndroidX and Kotlin dependencies.
